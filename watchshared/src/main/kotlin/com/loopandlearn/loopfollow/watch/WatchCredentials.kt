package com.loopandlearn.loopfollow.watch

import kotlinx.serialization.Serializable

/**
 * What the watch needs to keep working without the phone: read access to the data source and, when commands from
 * the watch are allowed, what the phone itself uses to send them. Sent only when it changes or the watch asks, and
 * kept encrypted on the watch.
 */
@Serializable
data class WatchCredentials(
    val nightscoutURL: String = "",
    val nightscoutToken: String = "",
    val dexcomUsername: String = "",
    val dexcomPassword: String = "",
    /** "US" or anything else for outside the US, as in the phone's Dexcom settings. */
    val dexcomServer: String = "US",
    /** Present only when remote commands from the watch are allowed. */
    val remote: Remote? = null,
) {
    @Serializable
    data class Remote(
        val kind: WatchRemoteConfig.Kind,
        /** Push target: the Loop or Trio app. */
        val deviceToken: String,
        val bundleID: String,
        val production: Boolean,
        /** The key the phone signs commands with. */
        val apnsKey: String,
        val keyID: String,
        val teamID: String,
        /** Trio Remote Control. */
        val user: String,
        val sharedSecret: String,
        /** Loop: the one-time-password QR code URL. */
        val loopQRCodeURL: String,
    )

    val hasDataSource: Boolean get() = nightscoutURL.isNotEmpty() || (dexcomUsername.isNotEmpty() && dexcomPassword.isNotEmpty())

    fun encoded(): ByteArray = WatchJson.encodeToString(serializer(), this).encodeToByteArray()

    companion object {
        fun decode(bytes: ByteArray): WatchCredentials? =
            runCatching { WatchJson.decodeFromString(serializer(), bytes.decodeToString()) }.getOrNull()
    }
}
