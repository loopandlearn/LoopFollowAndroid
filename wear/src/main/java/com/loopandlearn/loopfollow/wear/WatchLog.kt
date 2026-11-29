package com.loopandlearn.loopfollow.wear

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A small log file on the watch, so a session can be read back over adb. */
object WatchLog {
    private const val MAX_BYTES = 512 * 1024
    private var file: File? = null

    fun init(context: Context) {
        file = File(context.filesDir, "watch.log")
    }

    @Synchronized
    fun log(message: String) {
        Log.i("LoopFollowWatch", message)
        val f = file ?: return
        runCatching {
            if (f.length() > MAX_BYTES) f.writeText("")
            val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            f.appendText("[$time] $message\n")
        }
    }
}
