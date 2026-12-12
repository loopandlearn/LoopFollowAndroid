package com.loopandlearn.loopfollow.wear

import android.content.Context
import android.hardware.input.InputManager
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.PI

/** The watch's rotating input (crown or bezel), measured in the pixels a RotaryScrollEvent reports. */
object Rotary {
    /** A floor for devices that report a resolution far too high, which would make a full turn a small nudge. */
    private const val MIN_FULL_TURN_PIXELS = 360f

    /**
     * Pixels reported for one full turn, or null when the watch has no rotating input. A rotary device's
     * scroll resolution is in axis units per radian, and the scroll factor turns axis units into pixels.
     */
    fun fullTurnPixels(context: Context): Float? {
        val inputManager = context.getSystemService(InputManager::class.java) ?: return null
        val factor = ViewConfiguration.get(context).scaledVerticalScrollFactor
        for (id in inputManager.inputDeviceIds) {
            val device = inputManager.getInputDevice(id) ?: continue
            if (!device.supportsSource(InputDevice.SOURCE_ROTARY_ENCODER)) continue
            val resolution = device.getMotionRange(MotionEvent.AXIS_SCROLL, InputDevice.SOURCE_ROTARY_ENCODER)?.resolution ?: continue
            if (resolution > 0) return maxOf((2 * PI * resolution * factor).toFloat(), MIN_FULL_TURN_PIXELS)
        }
        return null
    }

    fun hasRotaryInput(context: Context): Boolean = fullTurnPixels(context) != null
}
