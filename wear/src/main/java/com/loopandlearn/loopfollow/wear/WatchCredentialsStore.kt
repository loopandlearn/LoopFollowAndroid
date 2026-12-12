package com.loopandlearn.loopfollow.wear

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.loopandlearn.loopfollow.watch.WatchCredentials
import com.loopandlearn.loopfollow.watch.WatchPaths
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Credentials the phone copies to the watch for fetching and sending on its own, kept in a file encrypted with a
 * key that never leaves the watch's keystore.
 */
object WatchCredentialsStore {
    private const val KEY_ALIAS = "loopfollow-watch-credentials"
    private const val FILE_NAME = "credentials.bin"

    private lateinit var context: Context

    @Volatile
    var current: WatchCredentials? = null
        private set

    fun load(context: Context) {
        this.context = context.applicationContext
        current = runCatching {
            val bytes = File(this.context.filesDir, FILE_NAME).readBytes()
            WatchCredentials.decode(decrypt(bytes))
        }.getOrNull()
    }

    fun receive(data: ByteArray) {
        val received = WatchCredentials.decode(data)
        if (received == null) {
            WatchLog.log("Could not decode credentials from the phone")
            return
        }
        current = received
        runCatching { File(context.filesDir, FILE_NAME).writeBytes(encrypt(received.encoded())) }
            .onFailure { WatchLog.log("Could not store credentials: ${it.message}") }
        WatchLog.log("Credentials received (remote commands: ${received.remote != null})")
    }

    /** Asks the phone for credentials when the watch has none, e.g. after a reinstall. */
    fun requestIfMissing() {
        if (current != null || !WatchSession.isReachable.value) return
        CoroutineScope(Dispatchers.Main.immediate).launch {
            WatchSession.request(WatchPaths.REQUEST_CREDENTIALS, ByteArray(0))?.let(::receive)
        }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    /** iv (12 bytes) followed by the ciphertext and tag. */
    private fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return cipher.iv + cipher.doFinal(plain)
    }

    private fun decrypt(data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data.copyOfRange(0, 12)))
        return cipher.doFinal(data.copyOfRange(12, data.size))
    }
}
