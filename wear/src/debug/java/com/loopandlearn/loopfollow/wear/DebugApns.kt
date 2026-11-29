package com.loopandlearn.loopfollow.wear

import java.io.File

// ANDROID-DEVIATION: as on the phone, debug builds can point pushes at a local test server; release builds always use
// Apple's servers.
/** A test APNs base URL written to files/debug-apns-url over adb, or null. */
object DebugApns {
    fun baseURL(): String? = runCatching {
        File(WatchApp.instance.filesDir, "debug-apns-url").readText().trim().ifEmpty { null }
    }.getOrNull()
}
