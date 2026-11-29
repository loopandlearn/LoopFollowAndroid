package com.loopandlearn.loopfollow.wear

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

object Haptics {
    private fun vibrate(context: Context, effect: VibrationEffect) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Vibrator::class.java)
            }
            vibrator?.vibrate(effect)
        }
    }

    fun notification(context: Context) = vibrate(context, VibrationEffect.createWaveform(longArrayOf(0, 120, 80, 120), -1))

    fun click(context: Context) = vibrate(context, VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))

    fun tick(context: Context) = vibrate(context, VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))

    fun success(context: Context) = vibrate(context, VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK))

    fun failure(context: Context) = vibrate(context, VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK))
}
