package com.loopandlearn.loopfollow.watch

import android.content.Context

/** The emulator bridge exists only in debug builds. */
object WatchDebugBridge {
    val isConnected: Boolean get() = false

    fun start(context: Context) = Unit

    fun send(path: String, data: ByteArray) = Unit
}
