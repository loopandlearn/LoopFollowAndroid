package com.loopandlearn.loopfollow.watch

import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Receives the watch's requests over the Data Layer, also while the app is in the background. */
class WatchListenerService : WearableListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onRequest(nodeId: String, path: String, request: ByteArray): Task<ByteArray>? {
        if (!path.startsWith("/loopfollow/")) return null
        val result = TaskCompletionSource<ByteArray>()
        scope.launch {
            WatchSessionManager.activate()
            val reply = runCatching { WatchSessionManager.handleRequest(path, request) }.getOrNull()
            if (reply != null) result.setResult(reply) else result.setException(IllegalArgumentException("Unknown request $path"))
        }
        return result.task
    }
}
