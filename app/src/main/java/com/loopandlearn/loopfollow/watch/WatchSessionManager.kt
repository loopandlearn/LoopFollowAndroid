package com.loopandlearn.loopfollow.watch

import android.content.Context
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.loopandlearn.loopfollow.LoopFollowApplication
import com.loopandlearn.loopfollow.engine.MainEngine
import com.loopandlearn.loopfollow.engine.StatsDisplayModel
import com.loopandlearn.loopfollow.helpers.nowSeconds
import com.loopandlearn.loopfollow.helpers.LogManager
import com.loopandlearn.loopfollow.storage.Observable
import com.loopandlearn.loopfollow.storage.Storage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

// ANDROID-DEVIATION: the Wear OS Data Layer (data item for the state, requests for state, credentials and commands)
// stands in for WatchConnectivity.
/**
 * Phone side of the watch link. Publishes [WatchState] as a Data Layer item and answers the
 * watch's requests (state, credentials, commands) through [WatchListenerService].
 */
object WatchSessionManager {
    /** A state equal to the last one is still sent this often, well inside the watch's 10 minutes before it treats the phone's data as stale. */
    private const val UNCHANGED_RESEND_SECONDS = 5 * 60.0

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var activated = false
    private var pending: Job? = null
    private var lastSentState: WatchState? = null
    private var lastStateUpdate = 0.0

    /** True while a watch with LoopFollow is connected over the Data Layer. */
    @Volatile
    private var watchConnected = false

    private val context: Context get() = LoopFollowApplication.instance

    fun activate() {
        if (activated) return
        activated = true
        observe()
        WatchDebugBridge.start(context)
        runCatching {
            val capabilities = Wearable.getCapabilityClient(context)
            capabilities.addListener({ info ->
                updateWatchConnected(info.nodes.isNotEmpty())
            }, WatchPaths.WATCH_CAPABILITY)
            capabilities.getCapability(WatchPaths.WATCH_CAPABILITY, CapabilityClient.FILTER_REACHABLE)
                .addOnSuccessListener { updateWatchConnected(it.nodes.isNotEmpty()) }
                .addOnFailureListener { LogManager.log(LogManager.Category.GENERAL, "[Watch] Data Layer unavailable: ${it.message}") }
        }.onFailure { LogManager.log(LogManager.Category.GENERAL, "[Watch] Data Layer unavailable: ${it.message}") }
        WatchCredentialsSync.start(scope)
    }

    private fun updateWatchConnected(connected: Boolean) {
        val changed = connected != watchConnected
        watchConnected = connected
        if (changed && connected) watchAppeared("watchConnected")
    }

    /** A newly reachable watch gets the full state and the credentials, whatever it had before. */
    fun watchAppeared(reason: String) {
        resendFullState(reason)
        WatchCredentialsSync.sendIfChanged(force = true)
    }

    /** True when a watch can receive data, over the Data Layer or the emulator bridge. */
    val hasWatch: Boolean get() = watchConnected || WatchDebugBridge.isConnected

    /** Schedules a state update. Safe to call often; requests are coalesced. */
    fun requestUpdate(reason: String) {
        if (!activated) return
        scope.launch {
            if (pending?.isActive == true) {
                // A request that arrives while a state is being sent gets one more send after it.
                if (publishing) requestedWhilePublishing = reason
                return@launch
            }
            pending = launch {
                delay(2000)
                publishing = true
                publish(reason)
                publishing = false
                requestedWhilePublishing?.let {
                    requestedWhilePublishing = null
                    requestUpdate(it)
                }
            }
        }
    }

    private var publishing = false
    private var requestedWhilePublishing: String? = null

    /** A newly connected watch may not have the last state, so the next one is sent even if it has not changed. */
    private fun resendFullState(reason: String) {
        scope.launch {
            lastStateUpdate = 0.0
            requestUpdate(reason)
        }
    }

    private fun observe() {
        val triggers: List<Flow<Any?>> = listOf(
            MainEngine.chartRevision,
            MainEngine.infoManager.tableData,
            StatsDisplayModel.flow,
            Observable.currentAlarm.flow,
            // "Snooze all" set or ended on the phone shows on the watch's snooze page at once.
            Storage.alarmConfiguration.flow,
            Storage.watchRemoteCommands.flow,
            Storage.remoteType.flow,
            Storage.colorBGText.flow,
            Storage.units.flow,
            Storage.mealWithBolus.flow,
            Storage.mealWithFatProtein.flow,
            Storage.infoDisplayItems.flow,
            Storage.graphTimeZoneEnabled.flow,
        )
        merge(*triggers.map { it.drop(1) }.toTypedArray())
            .onEach { requestUpdate("settings") }
            .launchIn(scope)
    }

    private suspend fun publish(reason: String) {
        if (!hasWatch || MainEngine.bgData.isEmpty()) return
        val state = WatchStateBuilder.build()
        val last = lastSentState
        // Most refreshes rebuild the chart without changing anything the watch shows; sending those would only wake the watch.
        if (last != null && state.sameContent(last) && nowSeconds() - lastStateUpdate < UNCHANGED_RESEND_SECONDS) {
            LogManager.log(LogManager.Category.GENERAL, "[Watch] state unchanged, not sent reason=$reason", isDebug = true)
            return
        }
        val bytes = state.encoded()
        WatchDebugBridge.send(WatchPaths.STATE, bytes)
        if (watchConnected) {
            runCatching {
                val request = PutDataMapRequest.create(WatchPaths.STATE).apply {
                    dataMap.putByteArray("state", bytes)
                }.asPutDataRequest().setUrgent()
                Wearable.getDataClient(context).putDataItem(request).await()
            }.onFailure {
                lastStateUpdate = 0.0
                LogManager.log(LogManager.Category.GENERAL, "[Watch] state update failed: ${it.message}")
                return
            }
        }
        lastStateUpdate = nowSeconds()
        lastSentState = state
        LogManager.log(LogManager.Category.GENERAL, "[Watch] state sent (${bytes.size} bytes) reason=$reason", isDebug = true)
    }

    /** Answers a request from the watch; null for an unknown path. */
    suspend fun handleRequest(path: String, data: ByteArray): ByteArray? = when (path) {
        // A process started for this request has no readings yet; an empty state would look fresh to the watch.
        WatchPaths.REQUEST_STATE -> if (MainEngine.bgData.isEmpty()) null else WatchStateBuilder.build().encoded()
        WatchPaths.REQUEST_CREDENTIALS -> WatchCredentialsSync.encodedCredentials()
        WatchPaths.COMMAND -> {
            val command = WatchCommand.decode(data)
            val reply = if (command == null) {
                WatchCommandReply(false, "Unknown request.")
            } else {
                WatchCommandHandler.handle(command)
            }
            requestUpdate("command")
            reply.encoded()
        }
        else -> null
    }
}
