package com.tjqf.guide.core.local

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * 轻量本地方案：使用系统内置语音识别（优先离线语言包）+ 本地规则解析，
 * 替代原来约 3.4GB、手机跑不动的 Gemma 音频大模型。
 *
 * 优点：无需下载大模型、占用小、中文识别由系统完成；
 * 边界：只能执行常见指令（找物、导航、重播、描述、退出），复杂问答仍走云端。
 */
class LocalSpeechCommands(private val context: Context) {

    interface Listener {
        fun onText(text: String)
        fun onError(message: String)
    }

    var listener: Listener? = null

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var running = false
    private var paused = false
    private var restartAttempts = 0
    private var reportedUnavailable = false

    private val restart = Runnable {
        if (running && !paused) startListening()
    }

    fun start() {
        if (running) return
        running = true
        paused = false
        restartAttempts = 0
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            running = false
            if (!reportedUnavailable) {
                reportedUnavailable = true
                listener?.onError("当前手机没有可用的系统语音识别，请连接网络或安装中文离线语音包")
            }
            return
        }
        ensureRecognizer()
        startListening()
    }

    fun pause() {
        paused = true
        main.removeCallbacks(restart)
        runCatching { recognizer?.cancel() }
    }

    fun resume() {
        if (!running) return
        paused = false
        startListening()
    }

    fun stop() {
        running = false
        paused = false
        main.removeCallbacks(restart)
        runCatching { recognizer?.cancel() }
    }

    fun destroy() {
        stop()
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private fun ensureRecognizer() {
        if (recognizer != null) return
        recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}

                override fun onError(error: Int) {
                    if (!running || paused) return
                    if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        listener?.onError("没有麦克风权限，无法使用离线语音识别")
                        return
                    }
                    val delayMs = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 250L
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 600L
                        else -> 800L
                    }
                    restartAttempts++
                    if (restartAttempts > 120) {
                        listener?.onError("系统语音识别暂时不可用，请检查中文离线语音包")
                        return
                    }
                    main.removeCallbacks(restart)
                    main.postDelayed(restart, delayMs)
                }

                override fun onResults(results: Bundle?) {
                    if (!running) return
                    restartAttempts = 0
                    val text = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (text.isNotEmpty()) listener?.onText(text)
                    main.removeCallbacks(restart)
                    main.postDelayed(restart, 300L)
                }
            })
        }
    }

    private fun startListening() {
        if (!running || paused) return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
        val ok = runCatching { recognizer?.startListening(intent) }.isSuccess
        if (!ok) main.postDelayed(restart, 800L)
    }
}
