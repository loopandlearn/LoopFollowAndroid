package com.loopandlearn.loopfollow.remote

import com.loopandlearn.loopfollow.helpers.LogManager
import com.loopandlearn.loopfollow.nightscout.NightscoutUtils
import com.loopandlearn.loopfollow.remotecore.ApnsDelivery
import com.loopandlearn.loopfollow.remotecore.ApnsJwt

private fun apnsLog(message: String) = LogManager.log(LogManager.Category.APNS, message)

/** ES256 tokens for APNs, cached for 55 minutes per key and team. */
object JWTManager {
    fun getOrGenerateJWT(keyId: String, teamId: String, apnsKey: String): String? = ApnsJwt.getOrGenerate(keyId, teamId, apnsKey, ::apnsLog)

    fun invalidateCache() = ApnsJwt.invalidateCache(::apnsLog)
}

typealias SecureMessenger = com.loopandlearn.loopfollow.remotecore.SecureMessenger

object APNSEnvironment {
    // ANDROID-DEVIATION: Debug builds can point pushes at a local test server; release builds always use Apple's servers.
    private val debugBaseURL = com.loopandlearn.loopfollow.storage.storageValue("debugApnsBaseURL", "")

    fun baseURL(production: Boolean): String {
        if (com.loopandlearn.loopfollow.BuildConfig.DEBUG && debugBaseURL.value.isNotEmpty()) return debugBaseURL.value
        return if (production) "https://api.push.apple.com" else "https://api.sandbox.push.apple.com"
    }
}

/** Sends one push through APNs; returns null on success, else the error message. */
object APNSDelivery {
    /** The largest payload APNs accepts. */
    const val MAX_PAYLOAD_BYTES = ApnsDelivery.MAX_PAYLOAD_BYTES

    fun tooLargeMessage(size: Int) = ApnsDelivery.tooLargeMessage(size)

    suspend fun send(
        body: String,
        deviceToken: String,
        topic: String,
        production: Boolean,
        keyId: String,
        teamId: String,
        apnsKey: String,
        expiration: String? = null,
        collapseID: String? = null,
    ): String? = ApnsDelivery.send(
        client = NightscoutUtils.client,
        baseURL = APNSEnvironment.baseURL(production),
        body = body,
        deviceToken = deviceToken,
        topic = topic,
        keyId = keyId,
        teamId = teamId,
        apnsKey = apnsKey,
        expiration = expiration,
        collapseID = collapseID,
        log = ::apnsLog,
    )

    fun message(status: Int): String = ApnsDelivery.message(status)
}

/** The message shown when a remote command cannot be sent because part of the setup is missing. */
object RemoteSetupMessage {
    /** Null when nothing is missing. */
    fun missing(app: String, apnsKey: Boolean, teamId: Boolean, device: Boolean, other: List<String> = emptyList()): String? {
        val items = buildList {
            if (!apnsKey) add("the APNS Key ID and APNS Key in Remote Settings")
            addAll(other)
            if (!teamId) add("the Team ID, which comes from the $app profile in Nightscout")
            if (!device) add("the $app device token and bundle ID, which come from the $app profile in Nightscout")
        }
        if (items.isEmpty()) return null
        return "Remote commands are not set up. Missing: ${items.joinToString("; ")}."
    }
}
