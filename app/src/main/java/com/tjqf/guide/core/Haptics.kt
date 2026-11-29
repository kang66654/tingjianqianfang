package com.tjqf.guide.core

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * 震动反馈。强度跟随「设置 - 震动强度」。
 */
class Haptics(context: Context) {

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    // 0 轻 / 1 中 / 2 强
    var level: Int = 1

    private val amplitude: Int
        get() = when (level) {
            0 -> 70
            2 -> 255
            else -> 150
        }

    fun tap() = oneShot(14L)

    fun shortGuide() = oneShot(25L)

    fun foundPattern() = waveform(longArrayOf(0, 40, 60, 60, 40))

    fun arrivedPattern() = waveform(longArrayOf(0, 60, 80, 60))

    fun dangerPattern() = waveform(longArrayOf(0, 90, 70, 90, 70, 90))

    fun oneShot(ms: Long) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        runCatching { v.vibrate(VibrationEffect.createOneShot(ms, amplitude)) }
    }

    private fun waveform(timings: LongArray) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        val amps = IntArray(timings.size) { i -> if (i % 2 == 1) amplitude else 0 }
        runCatching { v.vibrate(VibrationEffect.createWaveform(timings, amps, -1)) }
    }
}
