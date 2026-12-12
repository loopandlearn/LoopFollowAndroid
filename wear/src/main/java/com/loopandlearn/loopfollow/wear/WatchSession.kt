package com.loopandlearn.loopfollow.wear

import android.content.Context
import android.net.Uri
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import com.loopandlearn.loopfollow.watch.WatchCommand
import com.loopandlearn.loopfollow.watch.WatchCredentials
import com.loopandlearn.loopfollow.watch.WatchPaths
import com.loopandlearn.loopfollow.watch.WatchRemoteConfig
import com.loopandlearn.loopfollow.watch.WatchState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Watch side of the phone link. The phone is the main source: it publishes [WatchState] and relays
 * commands. While the phone's data is stale and the phone does not answer, the watch fetches from
 * Nightscout or Dexcom itself and sends commands directly.
 */
object WatchSession {
    /** Phone data older than this hands over to the watch's own fetching. */
    const val PHONE_STALE_AFTER_SECONDS = 10 * 60.0

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var context: Context

    private val stateFlow = MutableStateFlow<WatchState?>(null)
    val state: StateFlow<WatchState?> = stateFlow.asStateFlow()

    private val phoneNode = MutableStateFlow<String?>(null)
    private val reachableFlow = MutableStateFlow(false)

    /** True while the phone app answers, over the Data Layer or the emulator bridge. */
    val isReachable: StateFlow<Boolean> = reachableFlow.asStateFlow()

    var lastPhoneBuiltAt = 0.0
        private set

    private val dataListener = DataClient.OnDataChangedListener { events ->
        for (event in events) {
            if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == WatchPaths.STATE) {
                DataMapItem.fromDataItem(event.dataItem).dataMap.getByteArray("state")?.let(::applyFromPhone)
            }
        }
    }

    fun activate(context: Context) {
        this.context = context.applicationContext
        val stored = WatchStateStore.load(this.context)
        stateFlow.value = stored
        lastPhoneBuiltAt = stored?.phoneBuiltAt ?: 0.0
        WatchCredentialsStore.load(this.context)
        WatchDebugBridge.start()
        runCatching {
            Wearable.getDataClient(this.context).addListener(dataListener)
            val capabilities = Wearable.getCapabilityClient(this.context)
            capabilities.addListener({ info -> updatePhoneNode(info.nodes.firstOrNull { it.isNearby }?.id ?: info.nodes.firstOrNull()?.id) }, WatchPaths.PHONE_CAPABILITY)
            capabilities.getCapability(WatchPaths.PHONE_CAPABILITY, CapabilityClient.FILTER_REACHABLE)
                .addOnSuccessListener { info -> updatePhoneNode(info.nodes.firstOrNull { it.isNearby }?.id ?: info.nodes.firstOrNull()?.id) }
            readStoredDataItem()
        }.onFailure { WatchLog.log("Data Layer unavailable: ${it.message}") }
    }

    /** The last item the phone published, which arrives while the watch app was not running. */
    private fun readStoredDataItem() {
        val uri = Uri.Builder().scheme(PutDataRequest.WEAR_URI_SCHEME).path(WatchPaths.STATE).build()
        Wearable.getDataClient(context).getDataItems(uri).addOnSuccessListener { buffer ->
            buffer.forEach { item -> DataMapItem.fromDataItem(item).dataMap.getByteArray("state")?.let(::applyFromPhone) }
            buffer.release()
        }
    }

    private fun updatePhoneNode(id: String?) {
        phoneNode.value = id
        updateReachable()
        if (id != null) {
            requestState()
            WatchCredentialsStore.requestIfMissing()
        }
    }

    fun updateReachable() {
        val reachable = phoneNode.value != null || WatchDebugBridge.isConnected
        if (reachable != reachableFlow.value) {
            reachableFlow.value = reachable
            WatchLog.log("Phone reachable: $reachable")
        }
    }

    /** True while the phone's latest state is recent enough to rely on. */
    val isPhoneDataFresh: Boolean
        get() = nowSeconds() - lastPhoneBuiltAt < PHONE_STALE_AFTER_SECONDS

    /** Asks the phone for fresh state; the stored data item covers the case where the phone is out of reach. */
    fun requestState() {
        if (!reachableFlow.value) return
        scope.launch {
            request(WatchPaths.REQUEST_STATE, ByteArray(0))?.let(::applyFromPhone)
        }
    }

    /** Result of a request to the phone. */
    sealed class RequestResult {
        data class Replied(val data: ByteArray) : RequestResult()

        /** The request never left the watch: no phone was connected. */
        data object NotDelivered : RequestResult()

        /** Sent, but no reply came; the phone may still have acted on it. */
        data object NoReply : RequestResult()
    }

    suspend fun request(path: String, data: ByteArray): ByteArray? =
        (requestWithResult(path, data, 15_000) as? RequestResult.Replied)?.data

    suspend fun requestWithResult(path: String, data: ByteArray, timeoutMillis: Long): RequestResult {
        if (WatchDebugBridge.isConnected) {
            return WatchDebugBridge.request(path, data, timeoutMillis)
        }
        val node = phoneNode.value ?: return RequestResult.NotDelivered
        val sent = runCatching { Wearable.getMessageClient(context).sendRequest(node, path, data) }.getOrNull()
            ?: return RequestResult.NotDelivered
        val reply = withTimeoutOrNull(timeoutMillis) {
            runCatching { sent.await() }
        } ?: return RequestResult.NoReply
        return reply.fold(
            onSuccess = { RequestResult.Replied(it) },
            onFailure = { error ->
                val notConnected = (error as? com.google.android.gms.common.api.ApiException)?.statusCode == com.google.android.gms.wearable.WearableStatusCodes.TARGET_NODE_NOT_CONNECTED
                if (notConnected) RequestResult.NotDelivered else RequestResult.NoReply
            },
        )
    }

    /** Minimum time between two fetches made by the watch itself. */
    private const val STANDALONE_INTERVAL_SECONDS = 60.0

    /**
     * After a command sent without the phone, the watch fetches this many seconds after the send instead of waiting
     * for its regular minute, until the change shows up.
     */
    private val directFollowUpDelays = listOf(10.0, 20.0, 40.0, 60.0)

    private var lastStandaloneAttempt = 0.0
    private var directFollowUp: Job? = null

    // ANDROID-DEVIATION: the Android app has no LoopFollow Hub mode, so the watch always asks the phone first.
    /** Fetches from Nightscout or Dexcom when the phone's data is stale and the phone does not answer. */
    suspend fun refreshIfNeeded() {
        if (isPhoneDataFresh) return
        if (reachableFlow.value) {
            requestState()
            delay(8000)
            if (isPhoneDataFresh) return
        }
        val credentials = WatchCredentialsStore.current
        if (credentials == null || !credentials.hasDataSource) {
            WatchLog.log("Phone data is stale, but the watch has no data source credentials yet")
            return
        }
        if (nowSeconds() - lastStandaloneAttempt < STANDALONE_INTERVAL_SECONDS) return
        val fetched = fetchStandalone(credentials) ?: return
        if (!isPhoneDataFresh) store(fetched)
    }

    private suspend fun fetchStandalone(credentials: WatchCredentials): WatchState? {
        lastStandaloneAttempt = nowSeconds()
        return runCatching { StandaloneFetcher.fetch(credentials, stateFlow.value) }
            .onSuccess { WatchLog.log("Standalone fetch: ${it.readings.size} readings") }
            .onFailure { WatchLog.log("Standalone fetch failed: ${it.message}") }
            .getOrNull()
    }

    /**
     * The phone did not send this command, so it does not fetch early for it. The watch fetches a few times itself,
     * even while the phone's last state is still fresh, and stops at the first fetch that shows the change.
     */
    fun followUpDirectCommand(action: WatchCommand.Action, credentials: WatchCredentials, config: WatchRemoteConfig) {
        if (!credentials.hasDataSource) return
        val arrived = arrivalCheck(action, config, nowSeconds()) ?: return
        val phoneBuiltAtSend = lastPhoneBuiltAt
        directFollowUp?.cancel()
        directFollowUp = scope.launch {
            var elapsed = 0.0
            for (wait in directFollowUpDelays) {
                delay(((wait - elapsed) * 1000).toLong())
                elapsed = wait
                var fetched = fetchStandalone(credentials) ?: continue
                // Once the phone is back, its states take over again; a fetch started before one arrived would
                // replace it with the watch's own.
                if (lastPhoneBuiltAt != phoneBuiltAtSend) return@launch
                // The watch's own fetch has no alarms. While the phone's last state is still fresh, its alarm stays shown.
                if (isPhoneDataFresh) fetched = fetched.copy(alarm = stateFlow.value?.alarm)
                store(fetched)
                if (arrived(fetched)) {
                    WatchLog.log("Direct ${action.name} showed up after ${wait.toInt()} s")
                    return@launch
                }
            }
        }
    }

    /**
     * True once a fetched state shows what the command changes. A check that never matches (a partial bolus, a
     * renamed preset) only means every follow-up fetch runs.
     */
    private fun arrivalCheck(action: WatchCommand.Action, config: WatchRemoteConfig, sentAt: Double): ((WatchState) -> Boolean)? = when (action) {
        is WatchCommand.Action.StartOverride -> {
            val name = config.overridePresets.firstOrNull { it.id == action.presetID }?.name ?: action.presetID
            { it.snapshot?.override?.contains(name) == true }
        }
        WatchCommand.Action.CancelOverride -> { s -> s.snapshot?.let { it.override == null } ?: false }
        is WatchCommand.Action.StartTempTarget -> {
            val target = config.tempTargetPresets.firstOrNull { it.id == action.presetID }?.targetMgdl
            { s ->
                val current = s.snapshot?.tempTargetMgdl
                current != null && (target == null || kotlin.math.abs(current - target) < 1)
            }
        }
        WatchCommand.Action.CancelTempTarget -> { s -> s.snapshot?.let { it.tempTargetMgdl == null } ?: false }
        is WatchCommand.Action.Bolus -> { s -> s.boluses.any { it.t >= sentAt - 60 && kotlin.math.abs(it.v - action.units) < 0.01 } }
        is WatchCommand.Action.Meal -> if (action.carbs <= 0) {
            { _ -> false }
        } else {
            { s -> s.carbs.any { kotlin.math.abs(it.t - action.consumedAt) < 5 * 60 && kotlin.math.abs(it.v - action.carbs) < 0.5 } }
        }
        WatchCommand.Action.SnoozeAlarm, is WatchCommand.Action.SnoozeAll -> null
    }

    fun applyFromPhone(bytes: ByteArray) {
        val incoming = WatchState.decode(bytes) ?: return
        if (incoming.builtAt <= lastPhoneBuiltAt) return
        lastPhoneBuiltAt = incoming.builtAt
        store(incoming)
    }

    fun store(incoming: WatchState) {
        val previous = stateFlow.value
        val newAlarm = incoming.alarm != null && incoming.alarm?.id != previous?.alarm?.id
        val complicationChanged = previous == null || complicationKey(incoming) != complicationKey(previous)
        stateFlow.value = incoming
        WatchStateStore.save(context, incoming.encoded())
        if (complicationChanged) Complications.requestUpdate(context)
        if (newAlarm && MainActivity.isActive) Haptics.notification(context)
    }

    private fun complicationKey(state: WatchState): String {
        val s = state.snapshot
        return "${s?.updatedAt ?: 0}|${s?.unit}|${state.lowMgdl}|${state.highMgdl}|${state.colorBGText}"
    }
}

fun nowSeconds(): Double = System.currentTimeMillis() / 1000.0
