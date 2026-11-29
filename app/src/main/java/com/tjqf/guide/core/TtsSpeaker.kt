package com.tjqf.guide.core

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * 系统 TTS 播报（中文）。语速跟随「设置 - 播报语速」。
 *
 * 兼容性处理：
 * 1. 部分机型 onInit 回调会在构造返回前同步触发，需要在赋值后再刷新状态；
 * 2. 部分机型系统默认 TTS 为空（tts_default_synth = null），需要枚举已安装引擎逐个尝试。
 */
class TtsSpeaker(context: Context) {

    private val appContext = context.applicationContext
    private var engine: TextToSpeech? = null
    private var ready = false
    private var failedThisAttempt = false
    private var pending: Pair<String, (() -> Unit)?>? = null
    private var toneGenerator: ToneGenerator? = null
    private var candidates: MutableList<String?> = mutableListOf()
    private var listenerAttached = false
    private var utteranceSeq = 0
    private val doneCallbacks = ConcurrentHashMap<String, () -> Unit>()

    var rate: Float = 1f

    init {
        candidates = discoverEngines()
        Log.d(TAG, "候选 TTS 引擎: $candidates")
        tryNextEngine()
    }

    private fun discoverEngines(): MutableList<String?> {
        val list = mutableListOf<String?>()
        runCatching {
            val pm = appContext.packageManager
            val intent = Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
            pm.queryIntentServices(intent, 0).forEach { info ->
                info.serviceInfo?.packageName?.let { list.add(it) }
            }
        }.onFailure { Log.w(TAG, "枚举 TTS 引擎失败: ${it.message}") }

        val defaultSynth = runCatching {
            Settings.Secure.getString(appContext.contentResolver, "tts_default_synth")
        }.getOrNull()
        if (!defaultSynth.isNullOrBlank()) list.add(0, defaultSynth)
        list.add(null) // 最后尝试系统默认

        return list.distinct().toMutableList()
    }

    private fun tryNextEngine() {
        if (candidates.isEmpty()) {
            Log.w(TAG, "没有可用的 TTS 引擎，语音将无法播报")
            val callback = pending?.second
            pending = null
            callback?.invoke()
            return
        }
        val name = candidates.removeAt(0)
        failedThisAttempt = false
        listenerAttached = false
        Log.d(TAG, "尝试 TTS 引擎: ${name ?: "系统默认"}")

        val listener = TextToSpeech.OnInitListener { status -> handleInit(status) }
        val tts = if (name == null) {
            TextToSpeech(appContext, listener)
        } else {
            TextToSpeech(appContext, listener, name)
        }
        engine = tts

        when {
            ready -> applyLanguageAndFlush()
            failedThisAttempt -> {
                failedThisAttempt = false
                runCatching { tts.shutdown() }
                engine = null
                tryNextEngine()
            }
        }
    }

    private fun handleInit(status: Int) {
        Log.d(TAG, "onInit status=$status")
        if (status == TextToSpeech.SUCCESS) {
            ready = true
            engine?.let { ensureUtteranceListener(it) }
            if (engine != null) applyLanguageAndFlush()
            return
        }
        failedThisAttempt = true
        if (engine != null) {
            runCatching { engine?.shutdown() }
            engine = null
            failedThisAttempt = false
            tryNextEngine()
        }
    }

    private fun applyLanguageAndFlush() {
        val tts = engine ?: return
        val result = runCatching { tts.setLanguage(Locale.SIMPLIFIED_CHINESE) }
            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        Log.d(TAG, "setLanguage result=$result")
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            runCatching { tts.setLanguage(Locale.CHINA) }
        }
        val (text, callback) = pending ?: return
        pending = null
        speak(text, callback)
    }

    /** 播报结束（或异常）时回调，用于「播报完再开始听」这类顺序流程 */
    private fun ensureUtteranceListener(tts: TextToSpeech) {
        if (listenerAttached) return
        listenerAttached = true
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}

            override fun onDone(utteranceId: String?) {
                utteranceId?.let { doneCallbacks.remove(it)?.invoke() }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                utteranceId?.let { doneCallbacks.remove(it)?.invoke() }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                utteranceId?.let { doneCallbacks.remove(it)?.invoke() }
            }
        })
    }

    fun speak(text: String, onDone: (() -> Unit)? = null) {
        val tts = engine
        if (tts == null || !ready) {
            pending = text to onDone
            Log.d(TAG, "引擎未就绪，暂存: $text")
            return
        }
        Log.d(TAG, "播报: $text")
        runCatching {
            doneCallbacks.clear()
            tts.stop()
            tts.setSpeechRate(rate)
            val id = "tjqf-${utteranceSeq++}"
            if (onDone != null) doneCallbacks[id] = onDone
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
        }.onFailure {
            Log.w(TAG, "播报失败: ${it.message}")
            onDone?.invoke()
        }
    }

    fun stop() {
        pending = null
        doneCallbacks.clear()
        runCatching { engine?.stop() }
    }

    fun emergencyTone() {
        runCatching {
            toneGenerator?.release()
            toneGenerator = ToneGenerator(AudioManager.STREAM_ALARM, 90).apply {
                startTone(ToneGenerator.TONE_PROP_PROMPT, 280)
            }
            Handler(Looper.getMainLooper()).postDelayed({
                runCatching { toneGenerator?.release() }
                toneGenerator = null
            }, 450L)
        }
    }

    fun shutdown() {
        pending = null
        ready = false
        runCatching { toneGenerator?.release() }
        toneGenerator = null
        runCatching {
            engine?.stop()
            engine?.shutdown()
        }
        engine = null
    }

    private companion object {
        const val TAG = "TtsSpeaker"
    }
}
