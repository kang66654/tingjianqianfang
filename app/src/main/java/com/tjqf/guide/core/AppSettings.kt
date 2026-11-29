package com.tjqf.guide.core

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 设置项持久化。原型里的 4 组开关/分段控件都在这里落地。
 */
class AppSettings(context: Context) {

    private val sp = context.applicationContext
        .getSharedPreferences("tjqf_settings", Context.MODE_PRIVATE)

    // 0 慢 / 1 标准 / 2 快
    var speechRate by mutableIntStateOf(sp.getInt(KEY_SPEECH, 1))
        private set

    // 0 轻 / 1 中 / 2 强
    var vibration by mutableIntStateOf(sp.getInt(KEY_VIBRATION, 1))
        private set

    var emergencySound by mutableStateOf(sp.getBoolean(KEY_EMERGENCY, true))
        private set

    // 0 保守 / 1 平衡 / 2 灵敏
    var sensitivity by mutableIntStateOf(sp.getInt(KEY_SENSITIVITY, 1))
        private set

    var cloudScene by mutableStateOf(sp.getBoolean(KEY_CLOUD, true))
        private set

    var lowLight by mutableStateOf(sp.getBoolean(KEY_LOW_LIGHT, true))
        private set

    var offline by mutableStateOf(sp.getBoolean(KEY_OFFLINE, false))
        private set

    var continuousDialogue by mutableStateOf(sp.getBoolean(KEY_CONTINUOUS, true))
        private set

    var cloudVoice by mutableStateOf(sp.getBoolean(KEY_CLOUD_VOICE, true))
        private set

    // 寻物方位标定：角度补偿与左右镜像都会直接参与 FindGuide 的计算。
    var calibrationAngle by mutableIntStateOf(sp.getInt(KEY_CALIBRATION_ANGLE, 0))
        private set

    var calibrationMirror by mutableStateOf(sp.getBoolean(KEY_CALIBRATION_MIRROR, false))
        private set

    // 是否已经看过欢迎页（首次启动才显示）
    var onboardingDone by mutableStateOf(sp.getBoolean(KEY_ONBOARDING, false))
        private set

    fun markOnboardingDone() {
        onboardingDone = true
        sp.edit().putBoolean(KEY_ONBOARDING, true).apply()
    }

    fun updateSpeechRate(value: Int) {
        speechRate = value
        sp.edit().putInt(KEY_SPEECH, value).apply()
    }

    fun updateVibration(value: Int) {
        vibration = value
        sp.edit().putInt(KEY_VIBRATION, value).apply()
    }

    fun updateEmergencySound(value: Boolean) {
        emergencySound = value
        sp.edit().putBoolean(KEY_EMERGENCY, value).apply()
    }

    fun updateSensitivity(value: Int) {
        sensitivity = value
        sp.edit().putInt(KEY_SENSITIVITY, value).apply()
    }

    fun updateCloudScene(value: Boolean) {
        cloudScene = value
        sp.edit().putBoolean(KEY_CLOUD, value).apply()
    }

    fun updateLowLight(value: Boolean) {
        lowLight = value
        sp.edit().putBoolean(KEY_LOW_LIGHT, value).apply()
    }

    fun updateOffline(value: Boolean) {
        offline = value
        sp.edit().putBoolean(KEY_OFFLINE, value).apply()
    }

    fun updateContinuousDialogue(value: Boolean) {
        continuousDialogue = value
        sp.edit().putBoolean(KEY_CONTINUOUS, value).apply()
    }

    fun updateCloudVoice(value: Boolean) {
        cloudVoice = value
        sp.edit().putBoolean(KEY_CLOUD_VOICE, value).apply()
    }

    fun updateCalibration(angle: Int, mirror: Boolean) {
        calibrationAngle = angle.coerceIn(-30, 30)
        calibrationMirror = mirror
        sp.edit()
            .putInt(KEY_CALIBRATION_ANGLE, calibrationAngle)
            .putBoolean(KEY_CALIBRATION_MIRROR, mirror)
            .apply()
    }

    private companion object {
        const val KEY_SPEECH = "speech_rate"
        const val KEY_VIBRATION = "vibration"
        const val KEY_EMERGENCY = "emergency_sound"
        const val KEY_SENSITIVITY = "sensitivity"
        const val KEY_CLOUD = "cloud_scene"
        const val KEY_LOW_LIGHT = "low_light"
        const val KEY_OFFLINE = "offline"
        const val KEY_CONTINUOUS = "continuous_dialogue"
        const val KEY_CLOUD_VOICE = "cloud_voice"
        const val KEY_CALIBRATION_ANGLE = "calibration_angle"
        const val KEY_CALIBRATION_MIRROR = "calibration_mirror"
        const val KEY_ONBOARDING = "onboarding_done"
    }
}

