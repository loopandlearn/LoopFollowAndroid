package com.loopandlearn.loopfollow.wear

import android.os.Build
import com.loopandlearn.loopfollow.watch.WatchPaths
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

// ANDROID-DEVIATION: emulator-only stand-in for the Data Layer; iOS simulators pair through Xcode.
/**
 * Debug builds on an emulator only: connects to the phone emulator's bridge at 10.0.2.2:7010 (forwarded with
 * `adb -s <phone> forward tcp:7010 tcp:7010`), a stand-in for the Data Layer. Frame format as on the phone.
 */
object WatchDebugBridge {
    private const val HOST = "10.0.2.2"
    private const val PORT = 7010

    @Volatile
    private var writer: OutputStreamWriter? = null
    private val pending = ConcurrentHashMap<String, CompletableDeferred<ByteArray>>()
    private val ids = AtomicLong()
    private val main = CoroutineScope(Dispatchers.Main.immediate)

    val isConnected: Boolean get() = writer != null

    private val isEmulator: Boolean
        get() = Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish"

    fun start() {
        if (!isEmulator) return
        thread(name = "WatchDebugBridge", isDaemon = true) {
            while (true) {
                runCatching { connect() }
                if (writer != null) {
                    writer = null
                    main.launch { WatchSession.updateReachable() }
                }
                pending.values.forEach { it.cancel() }
                pending.clear()
                Thread.sleep(3000)
            }
        }
    }

    private fun connect() {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(HOST, PORT), 2000)
            writer = OutputStreamWriter(socket.getOutputStream())
            WatchLog.log("Debug bridge connected")
            main.launch {
                WatchSession.updateReachable()
                WatchSession.requestState()
                WatchCredentialsStore.requestIfMissing()
            }
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            while (true) {
                val line = reader.readLine() ?: break
                val parts = line.split(" ")
                when (parts.firstOrNull()) {
                    "S" -> if (parts.size >= 3) {
                        val data = Base64.getDecoder().decode(parts[2])
                        main.launch {
                            when (parts[1]) {
                                WatchPaths.STATE -> WatchSession.applyFromPhone(data)
                                WatchPaths.CREDENTIALS -> WatchCredentialsStore.receive(data)
                            }
                        }
                    }
                    "R" -> if (parts.size >= 2) {
                        val data = if (parts.size >= 3) Base64.getDecoder().decode(parts[2]) else ByteArray(0)
                        pending.remove(parts[1])?.complete(data)
                    }
                }
            }
            WatchLog.log("Debug bridge disconnected")
        }
    }

    suspend fun request(path: String, data: ByteArray, timeoutMillis: Long): WatchSession.RequestResult {
        val out = writer ?: return WatchSession.RequestResult.NotDelivered
        val id = ids.incrementAndGet().toString()
        val reply = CompletableDeferred<ByteArray>()
        pending[id] = reply
        val sent = withContext(Dispatchers.IO) {
            runCatching {
                synchronized(this@WatchDebugBridge) {
                    out.write("Q $id $path ${Base64.getEncoder().encodeToString(data)}\n")
                    out.flush()
                }
            }.isSuccess
        }
        if (!sent) {
            pending.remove(id)
            return WatchSession.RequestResult.NotDelivered
        }
        val bytes = withTimeoutOrNull(timeoutMillis) { runCatching { reply.await() }.getOrNull() }
        pending.remove(id)
        return when {
            bytes == null -> WatchSession.RequestResult.NoReply
            bytes.isEmpty() -> WatchSession.RequestResult.NoReply
            else -> WatchSession.RequestResult.Replied(bytes)
        }
    }
}
