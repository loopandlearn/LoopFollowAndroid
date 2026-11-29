package com.loopandlearn.loopfollow.watch

import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Wearable
import com.loopandlearn.loopfollow.LoopFollowApplication
import com.loopandlearn.loopfollow.helpers.LogManager
import com.loopandlearn.loopfollow.storage.Storage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/** Copies what the watch needs to fetch and send on its own, when it changes. It never travels with the state updates. */
object WatchCredentialsSync {
    private var lastSent: WatchCredentials? = null

    fun build(): WatchCredentials {
        val remote = if (Storage.watchRemoteCommands.value) WatchRemoteConfigBuilder.remoteKind() else null
        return WatchCredentials(
            nightscoutURL = Storage.url.value,
            nightscoutToken = Storage.token.value,
            dexcomUsername = Storage.shareUserName.value,
            dexcomPassword = Storage.sharePassword.value,
            dexcomServer = Storage.shareServer.value,
            // ANDROID-DEVIATION: the Android app has no APNs key of its own, so commands are always signed with the
            // key, key ID and team entered in Remote Settings.
            remote = remote?.let {
                WatchCredentials.Remote(
                    kind = it,
                    deviceToken = Storage.deviceToken.value,
                    bundleID = Storage.bundleId.value,
                    production = Storage.productionEnvironment.value,
                    apnsKey = Storage.remoteApnsKey.value,
                    keyID = Storage.remoteKeyId.value,
                    teamID = Storage.teamId.value ?: "",
                    user = Storage.user.value,
                    sharedSecret = Storage.sharedSecret.value,
                    loopQRCodeURL = Storage.loopAPNSQrCodeURL.value,
                )
            },
        )
    }

    fun encodedCredentials(): ByteArray = build().encoded()

    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope) {
        val triggers: List<Flow<Any?>> = listOf(
            Storage.url.flow, Storage.token.flow, Storage.shareUserName.flow, Storage.sharePassword.flow, Storage.shareServer.flow,
            Storage.remoteType.flow, Storage.watchRemoteCommands.flow, Storage.deviceToken.flow, Storage.bundleId.flow,
            Storage.productionEnvironment.flow, Storage.teamId.flow, Storage.remoteApnsKey.flow, Storage.remoteKeyId.flow,
            Storage.user.flow, Storage.sharedSecret.flow, Storage.loopAPNSQrCodeURL.flow, Storage.device.flow,
        )
        merge(*triggers.toTypedArray())
            .debounce(2000)
            .onEach { sendIfChanged(force = false) }
            .launchIn(scope)
    }

    /** Sends the credentials when they differ from what was last sent, or when [force]d. */
    fun sendIfChanged(force: Boolean) {
        if (!WatchSessionManager.hasWatch) return
        val credentials = build()
        if (!force && credentials == lastSent) return
        val bytes = credentials.encoded()
        if (WatchDebugBridge.isConnected) {
            WatchDebugBridge.send(WatchPaths.CREDENTIALS, bytes)
            lastSent = credentials
        }
        val context = LoopFollowApplication.instance
        CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
            // Marked as sent only once delivered, so a failed send is tried again at the next change or connection.
            val delivered = runCatching {
                val nodes = Wearable.getCapabilityClient(context).getCapability(WatchPaths.WATCH_CAPABILITY, CapabilityClient.FILTER_REACHABLE).await().nodes
                for (node in nodes) Wearable.getMessageClient(context).sendMessage(node.id, WatchPaths.CREDENTIALS, bytes).await()
                nodes.isNotEmpty()
            }.getOrDefault(false)
            if (delivered) {
                lastSent = credentials
                LogManager.log(LogManager.Category.GENERAL, "[Watch] credentials sent")
            }
        }
    }
}
