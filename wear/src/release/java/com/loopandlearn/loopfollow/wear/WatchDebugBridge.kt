package com.loopandlearn.loopfollow.wear

/** The emulator bridge exists only in debug builds. */
object WatchDebugBridge {
    val isConnected: Boolean get() = false

    fun start() = Unit

    suspend fun request(path: String, data: ByteArray, timeoutMillis: Long): WatchSession.RequestResult = WatchSession.RequestResult.NotDelivered
}
