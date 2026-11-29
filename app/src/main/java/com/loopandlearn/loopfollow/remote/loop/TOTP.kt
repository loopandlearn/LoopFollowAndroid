package com.loopandlearn.loopfollow.remote.loop

import com.loopandlearn.loopfollow.storage.ObservableValue

typealias TOTPGenerator = com.loopandlearn.loopfollow.remotecore.TOTPGenerator

/** Blocks reusing a one-time code for a second command within the same period. */
object TOTPService {
    val lastSentTOTP = ObservableValue<String?>(null)

    fun isTOTPBlocked(qrCodeURL: String): Boolean {
        val current = TOTPGenerator.extractOTPFromURL(qrCodeURL) ?: return false
        return current == lastSentTOTP.value
    }

    fun markTOTPAsUsed(qrCodeURL: String) {
        TOTPGenerator.extractOTPFromURL(qrCodeURL)?.let { lastSentTOTP.value = it }
    }

    fun resetTOTPUsage() {
        lastSentTOTP.value = null
    }
}
