package com.tjqf.guide.core.dialog

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tjqf.guide.core.AppSettings
import com.tjqf.guide.core.TtsSpeaker
import com.tjqf.guide.core.VoiceCommand
import com.tjqf.guide.core.VoiceCommandParser
import com.tjqf.guide.core.audio.MicStream
import com.tjqf.guide.core.local.LocalSpeechCommands
import com.tjqf.guide.core.omni.OmniRealtimeClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream

/**
 * 连续对话状态机：云端实时流优先；离线或云端失败时使用系统语音识别 + 本地规则解析，
 * 不再依赖手机跑不动的大模型。turnId 防止迟到回调与本地回退重复执行动作。
 */
class DialogueSession(
    private val settings: AppSettings,
    private val tts: TtsSpeaker,
    private val localSpeech: LocalSpeechCommands
) {

    enum class Phase { IDLE, LISTENING, THINKING, SPEAKING }

    data class UiState(
        val phase: Phase = Phase.IDLE,
        val engine: String = "",
        val message: String = ""
    )

    interface Listener {
        fun onIntent(intent: IntentResult)
        fun onError(message: String) {}
    }

    var listener: Listener? = null
    var uiState by mutableStateOf(UiState())
        private set

    val conversation = DialogueState()
    val isActive: Boolean get() = active

    /** 寻物页与导航页需要常驻监听：关闭 30 秒静默自动结束。 */
    var keepAlive: Boolean = false
        set(value) {
            field = value
            if (value) idleJob?.cancel() else scheduleIdleStop()
        }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mic = MicStream()
    private val cloud = OmniRealtimeClient()
    private var active = false
    private var destroyed = false
    private var cloudReady = false
    private var awaitingCloud = false
    private var speaking = false
    private var speechGeneration = 0
    private var sessionGeneration = 0
    private var pendingTurn = 0
    private var completedTurn = 0
    private var localProcessingTurn = 0
    private var pendingPcm: ByteArray? = null
    private var idleJob: Job? = null
    private var cloudTimeoutJob: Job? = null
    private var lastCloudIntentAt = 0L
    private var localFallback = false

    @Volatile
    private var lastImageAt = 0L

    private val shouldUseCloud: Boolean
        get() = !settings.offline && settings.cloudVoice && cloud.isConfigured

    init {
        localSpeech.listener = object : LocalSpeechCommands.Listener {
            override fun onText(text: String) {
                if (!active) return
                processLocalText(text)
            }

            override fun onError(message: String) {
                if (active) listener?.onError(message)
            }
        }

        mic.listener = object : MicStream.Listener {
            override fun onFrame(pcm: ByteArray) {
                if (active && cloudReady && localProcessingTurn == 0) cloud.appendAudio(pcm)
            }

            override fun onSpeechStart() {
                if (!active) return
                idleJob?.cancel()
                if (!speaking && localProcessingTurn == 0) {
                    uiState = UiState(Phase.LISTENING, currentEngine(), "正在听，请说出你的需求")
                }
            }

            override fun onSegment(pcm: ByteArray) {
                if (!active || speaking || localProcessingTurn != 0) return
                if (cloudReady) {
                    // 云端通常会在一秒内返回工具调用；保留同一段音频用于失败回退。
                    if (!awaitingCloud && System.currentTimeMillis() - lastCloudIntentAt < 1800L) {
                        return
                    }
                    pendingPcm = pcm
                    if (!awaitingCloud) pendingTurn = conversation.nextTurn()
                    awaitingCloud = true
                    uiState = UiState(Phase.THINKING, IntentResult.ENGINE_CLOUD, "正在理解你的意思")
                    scheduleCloudTimeout(pendingTurn)
                } else if (shouldUseCloud && !localFallback) {
                    // 云端还在握手：不退化到较慢的端侧模型，连上后请用户再说一次
                    uiState = UiState(Phase.LISTENING, IntentResult.ENGINE_CLOUD, "云端连接中，请稍候再说一次")
                }
            }
        }

        cloud.listener = object : OmniRealtimeClient.Listener {
            override fun onReady() {
                scope.launch {
                    if (!active) return@launch
                    cloudReady = true
                    uiState = UiState(Phase.LISTENING, IntentResult.ENGINE_CLOUD, "云端已连接，请说")
                }
            }

            override fun onSpeechStart() {
                if (!active) return
                idleJob?.cancel()
            }

            override fun onIntent(arguments: String) {
                scope.launch {
                    if (!active || !cloudReady || localProcessingTurn != 0) return@launch
                    val turn = if (pendingTurn > completedTurn) pendingTurn else conversation.nextTurn()
                    if (turn <= completedTurn || localProcessingTurn == turn) return@launch
                    awaitingCloud = false
                    cloudTimeoutJob?.cancel()
                    pendingPcm = null
                    pendingTurn = 0
                    lastCloudIntentAt = System.currentTimeMillis()
                    val intent = IntentResult.parse(arguments, IntentResult.ENGINE_CLOUD)
                    if (intent != null) {
                        processIntent(turn, intent)
                    } else {
                        fallbackToLocal("云端返回无法解析，已切换到离线语音指令", turn)
                    }
                }
            }

            override fun onText(text: String) {
                scope.launch {
                    if (!active || !cloudReady || localProcessingTurn != 0 || text.isBlank()) return@launch
                    val parsed = IntentResult.parse(text, IntentResult.ENGINE_CLOUD)
                        ?: IntentResult(IntentAction.CHAT, reply = text.take(120), engine = IntentResult.ENGINE_CLOUD)
                    val turn = if (pendingTurn > completedTurn) pendingTurn else conversation.nextTurn()
                    awaitingCloud = false
                    cloudTimeoutJob?.cancel()
                    pendingPcm = null
                    pendingTurn = 0
                    processIntent(turn, parsed)
                }
            }

            override fun onError(message: String) {
                scope.launch { handleCloudFailure(message) }
            }

            override fun onClosed() {
                scope.launch { handleCloudFailure("云端连接已断开") }
            }
        }
    }

    fun start() {
        if (active || destroyed) return
        active = true
        sessionGeneration++
        completedTurn = conversation.turnId
        pendingTurn = 0
        pendingPcm = null
        awaitingCloud = false
        localProcessingTurn = 0
        speaking = false
        cloudReady = false
        localFallback = !shouldUseCloud

        if (shouldUseCloud) {
            mic.setCaptureEnabled(true)
            mic.start()
            uiState = UiState(Phase.LISTENING, IntentResult.ENGINE_CLOUD, "正在连接云端，请稍候")
            cloud.connect(IntentPrompt.system(conversation))
        } else {
            mic.stop()
            uiState = UiState(Phase.LISTENING, IntentResult.ENGINE_LOCAL, "离线语音指令已开启，请说")
            localSpeech.start()
            if (settings.cloudVoice && !settings.offline && !cloud.isConfigured) {
                listener?.onError("云端业务空间未配置，已使用离线语音指令")
            }
        }
        scheduleIdleStop()
    }

    fun stop() {
        if (!active) return
        active = false
        sessionGeneration++
        speechGeneration++
        idleJob?.cancel()
        cloudTimeoutJob?.cancel()
        mic.stop()
        mic.setCaptureEnabled(false)
        localSpeech.stop()
        cloud.close()
        cloudReady = false
        awaitingCloud = false
        speaking = false
        localProcessingTurn = 0
        localFallback = false
        pendingPcm = null
        pendingTurn = 0
        uiState = UiState()
    }

    /** 所有引导播报都走这里，播报期间停止拾音，结束后恢复连续监听。 */
    fun speak(text: String, onDone: (() -> Unit)? = null) {
        if (!active) {
            tts.speak(text, onDone)
            return
        }
        idleJob?.cancel()
        val generation = ++speechGeneration
        speaking = true
        pauseListening()
        uiState = UiState(Phase.SPEAKING, currentEngine(), text)
        tts.speak(text) {
            scope.launch {
                if (generation != speechGeneration || !active) return@launch
                onDone?.invoke()
                if (generation != speechGeneration || !active) return@launch
                delay(RESUME_DELAY_MS)
                if (!settings.continuousDialogue) {
                    stop()
                    return@launch
                }
                speaking = false
                resumeListening()
                uiState = UiState(Phase.LISTENING, currentEngine(), "请继续说，或说退出")
                scheduleIdleStop()
            }
        }
    }

    fun cancelSpeaking() {
        speechGeneration++
        speaking = false
        tts.stop()
        if (active) {
            resumeListening()
            uiState = UiState(Phase.LISTENING, currentEngine(), "请说")
            scheduleIdleStop()
        }
    }

    /** 在检测线程内把最新帧编码为不超过 190KB 的 JPEG，按官方建议最多每秒一张。 */
    fun appendImage(frame: Bitmap) {
        if (!active || !cloudReady || !settings.cloudScene || settings.offline) return
        val now = System.currentTimeMillis()
        if (now - lastImageAt < 1_000L) return
        lastImageAt = now

        val scale = minOf(1f, 720f / maxOf(frame.width, frame.height))
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                frame,
                (frame.width * scale).toInt().coerceAtLeast(1),
                (frame.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            frame
        }
        val output = ByteArrayOutputStream()
        var quality = 76
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, output)
        while (output.size() > 190 * 1024 && quality > 42) {
            output.reset()
            quality -= 10
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, output)
        }
        if (scaled !== frame) scaled.recycle()
        if (output.size() <= 190 * 1024) cloud.appendImage(output.toByteArray())
    }

    fun syncContext() {
        if (cloudReady) cloud.updateInstructions(IntentPrompt.system(conversation))
    }

    fun destroy() {
        if (destroyed) return
        stop()
        destroyed = true
        mic.release()
        cloud.destroy()
        localSpeech.destroy()
        scope.cancel()
    }

    private fun processIntent(turn: Int, intent: IntentResult) {
        if (!active || turn <= completedTurn) return
        completedTurn = turn
        localProcessingTurn = 0
        pendingPcm = null
        pendingTurn = 0
        awaitingCloud = false
        conversation.update(intent)
        syncContext()

        when (intent.action) {
            IntentAction.STOP -> {
                speak("已结束连续对话") { stop() }
                return
            }
            IntentAction.UNKNOWN -> {
                speak(intent.reply.ifBlank { "我没有听清。你可以说带我去哪里，或帮我找什么。" })
                return
            }
            IntentAction.CHAT -> {
                speak(intent.reply.ifBlank { "我在，请直接说出你的需求。" })
                return
            }
            IntentAction.NAVIGATE if intent.destination.isBlank() -> {
                speak("你想去哪里？")
                return
            }
            IntentAction.FIND if intent.target.isBlank() -> {
                speak("你想找什么物品？")
                return
            }
            else -> Unit
        }

        listener?.onIntent(intent)
        if (!active) return
        if (!speaking) {
            resumeListening()
            uiState = UiState(Phase.LISTENING, currentEngine(), "请继续说，或说退出")
            scheduleIdleStop()
        }
    }

    private fun scheduleCloudTimeout(turn: Int) {
        cloudTimeoutJob?.cancel()
        cloudTimeoutJob = scope.launch {
            delay(CLOUD_TIMEOUT_MS)
            if (!active || !awaitingCloud || pendingTurn != turn) return@launch
            awaitingCloud = false
            cloudReady = false
            cloud.close()
            pendingPcm = null
            fallbackToLocal("云端响应超时，已切换到离线语音指令", turn)
        }
    }

    /** 云端不可用：切到系统语音识别 + 规则解析，不再等待大模型。 */
    private fun fallbackToLocal(message: String, turn: Int) {
        if (!active) return
        localFallback = true
        localProcessingTurn = 0
        awaitingCloud = false
        cloudTimeoutJob?.cancel()
        pendingPcm = null
        pendingTurn = 0
        cloudReady = false
        cloud.close()
        mic.stop()
        mic.setCaptureEnabled(false)
        listener?.onError(message)
        uiState = UiState(Phase.LISTENING, IntentResult.ENGINE_LOCAL, "离线语音指令，请说")
        localSpeech.start()
        if (speaking) localSpeech.pause()
        if (turn > completedTurn) {
            speak("云端暂时不可用，已切换到离线语音指令，请再说一次。")
        }
        scheduleIdleStop()
    }

    /** 系统语音识别的文字 → 规则意图，直接复用同一套动作执行。 */
    private fun processLocalText(text: String) {
        if (!active) return
        val t = text.trim().replace(" ", "")
        if (t.isEmpty()) return
        val turn = conversation.nextTurn()
        val stopWords = listOf("退出", "结束对话", "不用了", "停止对话")
        if (stopWords.any { t.contains(it) }) {
            processIntent(turn, IntentResult(IntentAction.STOP, engine = IntentResult.ENGINE_LOCAL))
            return
        }
        if (listOf("确认", "是的", "好的", "可以", "就这个").any { t.contains(it) }) {
            processIntent(turn, IntentResult(IntentAction.CONFIRM, confirm = true, engine = IntentResult.ENGINE_LOCAL))
            return
        }
        if (listOf("不是", "不要", "取消", "换一个").any { t.contains(it) }) {
            processIntent(turn, IntentResult(IntentAction.CONFIRM, confirm = false, engine = IntentResult.ENGINE_LOCAL))
            return
        }
        val intent = when (val cmd = VoiceCommandParser.parse(text)) {
            is VoiceCommand.Find ->
                IntentResult(IntentAction.FIND, target = cmd.target, engine = IntentResult.ENGINE_LOCAL)
            is VoiceCommand.Navigate ->
                IntentResult(IntentAction.NAVIGATE, destination = cmd.destination, engine = IntentResult.ENGINE_LOCAL)
            VoiceCommand.Describe -> IntentResult(IntentAction.DESCRIBE, engine = IntentResult.ENGINE_LOCAL)
            VoiceCommand.Repeat -> IntentResult(IntentAction.REPEAT, engine = IntentResult.ENGINE_LOCAL)
            is VoiceCommand.Unknown -> IntentResult.unknown(IntentResult.ENGINE_LOCAL, cmd.reason)
        }
        processIntent(turn, intent)
    }

    private fun handleCloudFailure(message: String) {
        if (!active || localFallback) return
        cloudReady = false
        cloudTimeoutJob?.cancel()
        val turn = pendingTurn
        awaitingCloud = false
        pendingPcm = null
        pendingTurn = 0
        fallbackToLocal("云端不可用：$message", turn)
    }

    private fun pauseListening() {
        if (localFallback || !shouldUseCloud) localSpeech.pause() else mic.setCaptureEnabled(false)
    }

    private fun resumeListening() {
        if (!active) return
        if (localFallback || !shouldUseCloud) localSpeech.resume() else mic.setCaptureEnabled(true)
    }

    private fun scheduleIdleStop() {
        idleJob?.cancel()
        if (keepAlive) return
        val generation = sessionGeneration
        idleJob = scope.launch {
            delay(IDLE_TIMEOUT_MS)
            if (active && generation == sessionGeneration && !speaking) {
                speak("暂时没有听到指令，连续对话已结束") { stop() }
            }
        }
    }

    private fun currentEngine(): String = when {
        localFallback -> IntentResult.ENGINE_LOCAL
        cloudReady -> IntentResult.ENGINE_CLOUD
        else -> if (shouldUseCloud) IntentResult.ENGINE_CLOUD else IntentResult.ENGINE_LOCAL
    }

    private companion object {
        // 云端超过此时长无响应就回退本地；本地现已支持任意物品找物，回退越快体感越顺。
        const val CLOUD_TIMEOUT_MS = 3_500L
        const val IDLE_TIMEOUT_MS = 30_000L
        const val RESUME_DELAY_MS = 300L
    }
}
