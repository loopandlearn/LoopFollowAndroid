package com.loopandlearn.loopfollow.wear

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * The checks before insulin is sent from the watch: a screen lock, an unlocked watch, and either the off-body sensor
 * reporting it on the wrist or the screen-lock prompt.
 */
object WatchAuth {
    sealed class Outcome {
        data object Success : Outcome()
        data class Failure(val message: String) : Outcome()
    }

    private fun keyguard(context: Context) = context.getSystemService(KeyguardManager::class.java)

    /** For the crown confirmation: the watch has a screen lock and is unlocked. */
    fun checkUnlocked(context: Context): Outcome {
        val keyguard = keyguard(context) ?: return Outcome.Failure("Authentication failed.")
        if (!keyguard.isDeviceSecure) return Outcome.Failure(NO_LOCK)
        if (keyguard.isKeyguardLocked) return Outcome.Failure("Unlock the watch to send insulin.")
        return Outcome.Success
    }

    /**
     * True when the watch's off-body sensor reports it on the wrist, false when off it, null when the watch has no
     * such sensor or it gives no reading within a second and a half.
     */
    suspend fun isOnWrist(context: Context): Boolean? {
        val manager = context.getSystemService(SensorManager::class.java) ?: return null
        val sensor = manager.getDefaultSensor(Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT, true) ?: return null
        return withTimeoutOrNull(1500) {
            suspendCancellableCoroutine { continuation ->
                val listener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        manager.unregisterListener(this)
                        if (continuation.isActive) continuation.resume(event.values.firstOrNull() == 1f)
                    }

                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                }
                manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
                continuation.invokeOnCancellation { manager.unregisterListener(listener) }
            }
        }
    }

    /** For watches without a crown: the screen lock prompt, or null with [NO_LOCK] when the watch has none. */
    @Suppress("DEPRECATION")
    fun credentialIntent(context: Context): Intent? {
        val keyguard = keyguard(context) ?: return null
        if (!keyguard.isDeviceSecure) return null
        return keyguard.createConfirmDeviceCredentialIntent("LoopFollow", "Confirm to send insulin")
    }

    const val NO_LOCK = "Insulin can only be sent from a watch with a screen lock."
}
