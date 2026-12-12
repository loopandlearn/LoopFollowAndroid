package com.loopandlearn.loopfollow.watch

import android.content.Context
import android.os.Build
import com.loopandlearn.loopfollow.helpers.LogManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import kotlin.concurrent.thread

// ANDROID-DEVIATION: emulator-only stand-in for the Data Layer; iOS simulators pair through Xcode.
/**
 * Debug builds on an emulator only: a stand-in for the Data Layer, since two emulators pair only through the
 * Wear OS companion app from the Play Store. The phone listens on 127.0.0.1:[PORT]; with
 * `adb -s <phone> forward tcp:7010 tcp:7010` the watch emulator reaches it at 10.0.2.2:7010.
 * Frames are one line each: `S <path> <base64>` sends an item or message, `Q <id> <path> <base64>` asks,
 * `R <id> <base64>` answers (an empty payload means no answer).
 */
object WatchDebugBridge {
    const val PORT = 7010

    @Volatile
    private var writer: OutputStreamWriter? = null

    val isConnected: Boolean get() = writer != null

    private val isEmulator: Boolean
        get() = Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish"

    fun start(context: Context) {
        if (!isEmulator) return
        thread(name = "WatchDebugBridge", isDaemon = true) {
            runCatching {
                ServerSocket(PORT, 1, InetAddress.getByName("127.0.0.1")).use { server ->
                    LogManager.log(LogManager.Category.GENERAL, "[Watch] debug bridge listening on $PORT")
                    while (true) serve(server.accept())
                }
            }.onFailure { LogManager.log(LogManager.Category.GENERAL, "[Watch] debug bridge stopped: ${it.message}") }
        }
    }

    private fun serve(socket: Socket) {
        socket.use {
            val out = OutputStreamWriter(socket.getOutputStream())
            writer = out
            LogManager.log(LogManager.Category.GENERAL, "[Watch] debug bridge: watch connected")
            WatchSessionManager.watchAppeared("bridgeConnected")
            runCatching {
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                while (true) {
                    val line = reader.readLine() ?: break
                    val parts = line.split(" ")
                    if (parts.size < 3 || parts[0] != "Q") continue
                    val id = parts[1]
                    val payload = if (parts.size > 3) Base64.getDecoder().decode(parts[3]) else ByteArray(0)
                    val reply = runBlocking(Dispatchers.Main) { WatchSessionManager.handleRequest(parts[2], payload) }
                    write("R $id ${Base64.getEncoder().encodeToString(reply ?: ByteArray(0))}")
                }
            }
            writer = null
            LogManager.log(LogManager.Category.GENERAL, "[Watch] debug bridge: watch disconnected")
        }
    }

    fun send(path: String, data: ByteArray) {
        if (writer == null) return
        thread { write("S $path ${Base64.getEncoder().encodeToString(data)}") }
    }

    @Synchronized
    private fun write(line: String) {
        val out = writer ?: return
        runCatching {
            out.write(line + "\n")
            out.flush()
        }
    }
}
