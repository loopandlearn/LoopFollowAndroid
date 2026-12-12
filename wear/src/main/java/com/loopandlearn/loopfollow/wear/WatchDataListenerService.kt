package com.loopandlearn.loopfollow.wear

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.loopandlearn.loopfollow.watch.WatchPaths

/** Receives the phone's state and credentials while the watch app is not open. */
class WatchDataListenerService : WearableListenerService() {
    // The listener runs on a background thread; the session and its stores are used from the main thread.
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    override fun onDataChanged(events: DataEventBuffer) {
        for (event in events) {
            if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == WatchPaths.STATE) {
                val bytes = DataMapItem.fromDataItem(event.dataItem).dataMap.getByteArray("state") ?: continue
                main.post { WatchSession.applyFromPhone(bytes) }
            }
        }
    }

    override fun onMessageReceived(event: MessageEvent) {
        if (event.path == WatchPaths.CREDENTIALS) {
            val data = event.data
            main.post { WatchCredentialsStore.receive(data) }
        }
    }
}
