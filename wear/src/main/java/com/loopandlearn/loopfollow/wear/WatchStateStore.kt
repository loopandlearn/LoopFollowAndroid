package com.loopandlearn.loopfollow.wear

import android.content.Context
import com.loopandlearn.loopfollow.watch.WatchState
import java.io.File

/** Keeps the last state on the watch, so the app shows data at launch and the complications can read it. */
object WatchStateStore {
    private fun file(context: Context) = File(context.filesDir, "watch-state.json")

    fun save(context: Context, bytes: ByteArray) {
        runCatching {
            val tmp = File(context.filesDir, "watch-state.json.tmp")
            tmp.writeBytes(bytes)
            tmp.renameTo(file(context))
        }
    }

    fun load(context: Context): WatchState? =
        runCatching { WatchState.decode(file(context).readBytes()) }.getOrNull()
}
