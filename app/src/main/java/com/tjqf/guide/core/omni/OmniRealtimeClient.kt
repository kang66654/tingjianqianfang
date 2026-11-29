package com.tjqf.guide.core.omni

import android.util.Base64
import android.util.Log
import com.tjqf.guide.BuildConfig
import com.tjqf.guide.core.dialog.IntentPrompt
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 百炼 Qwen3.8-Omni-Flash-Realtime 全双工客户端。
 *
 * 一个 WebSocket 连接里完成「听 + 理解」：麦克风 PCM 直接推流，
 * 服务端 VAD 判端点，模型用 function calling 返回结构化意图。
 *
 * 输出模态只开 text：语音播报交给系统 TTS，既省音频输出费用，
 * 也避免云端回声进入麦克风。
 */
class OmniRealtimeClient {

    interface Listener {
        /** session.updated 收到，连接可以推流 */
        fun onReady() {}

        /** 服务端检测到用户开始说话，可用于打断播报 */
        fun onSpeechStart() {}

        /** 模型通过工具返回的意图 JSON 原文 */
        fun onIntent(arguments: String) {}

        /** 模型没走工具时的纯文本回答 */
        fun onText(text: String) {}

        fun onError(message: String) {}

        fun onClosed() {}
    }

    var listener: Listener? = null

    private val client = OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private var ws: WebSocket? = null

    @Volatile
    private var ready = false

    @Volatile
    private var closedByUser = false

    /** 服务端要求先有音频再加图片；未推过音频前不发送图片。 */
    @Volatile
    private var hasAudio = false

    private val textBuffer = StringBuilder()
    private var toolCalled = false

    val isReady: Boolean get() = ready

    /** 连接地址：qwen3.8 必须用业务空间专属域名 */
    val endpoint: String
        get() {
            val model = BuildConfig.OMNI_MODEL.ifBlank { "qwen3.8-omni-flash-realtime" }
            val workspace = BuildConfig.OMNI_WORKSPACE.trim()
            require(workspace.isNotBlank()) { "Qwen3.8 实时模型需要配置百炼业务空间 WorkspaceId" }
            val host = "$workspace.${BuildConfig.OMNI_REGION}.maas.aliyuncs.com"
            return "wss://$host/api-ws/v1/realtime?model=$model"
        }

    val isConfigured: Boolean
        get() = BuildConfig.OMNI_API_KEY.isNotBlank() && BuildConfig.OMNI_WORKSPACE.isNotBlank()

    fun connect(instructions: String) {
        if (!isConfigured) {
            listener?.onError("未配置云端 API Key")
            return
        }
        if (ws != null) return
        closedByUser = false
        ready = false
        hasAudio = false
        val request = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer ${BuildConfig.OMNI_API_KEY}")
            .build()
        Log.d(TAG, "连接 $endpoint")
        ws = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.d(TAG, "WebSocket 已连接")
                send(buildSessionUpdate(instructions))
            }            override fun onMessage(webSocket: WebSocket, text: String) {
                handleEvent(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                ready = false
                ws = null
                val code = response?.code
                val detail = if (code != null) "HTTP $code" else (t.message ?: "连接失败")
                Log.w(TAG, "连接失败: $detail")
                if (!closedByUser) listener?.onError("云端连接失败：$detail")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                ready = false
                ws = null
                if (!closedByUser) listener?.onClosed()
            }
        })
    }

    /** 会话状态变化（例如候选列表更新）时刷新系统提示 */
    fun updateInstructions(instructions: String) {
        if (ready) send(buildSessionUpdate(instructions))
    }

    /** 推送一张 JPEG；云端会在下一轮语音理解时使用最新画面。 */
    fun appendImage(jpeg: ByteArray) {
        if (!ready || !hasAudio || jpeg.isEmpty()) return
        val event = JSONObject()
            .put("type", "input_image_buffer.append")
            .put("image", Base64.encodeToString(jpeg, Base64.NO_WRAP))
        send(event.toString())
    }

    /** 推送一帧 16kHz 单声道 PCM */
    fun appendAudio(pcm: ByteArray) {
        if (!ready || pcm.isEmpty()) return
        hasAudio = true
        val event = JSONObject()
            .put("type", "input_audio_buffer.append")
            .put("audio", Base64.encodeToString(pcm, Base64.NO_WRAP))
        send(event.toString())
    }

    fun close() {
        closedByUser = true
        ready = false
        hasAudio = false
        runCatching { ws?.close(1000, "bye") }
        ws = null
    }

    fun destroy() {
        close()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    private fun buildSessionUpdate(instructions: String): String {
        val tool = JSONObject().apply {
            put("type", "function")
            put("function", JSONObject().apply {
                put("name", IntentPrompt.TOOL_NAME)
                put("description", IntentPrompt.TOOL_DESCRIPTION)
                put("parameters", JSONObject(IntentPrompt.TOOL_PARAMETERS))
            })
        }
        val session = JSONObject().apply {
            // 只要文本与工具调用，播报交给系统 TTS
            put("modalities", JSONArray().put("text"))
            put("instructions", instructions)
            put("turn_detection", JSONObject().apply {
                put("type", "server_vad")
                put("threshold", 0.5)
                put("silence_duration_ms", 900)
            })
            put("audio", JSONObject().apply {
                put("input", JSONObject().apply {
                    put("format", JSONObject().apply {
                        put("type", "pcm")
                        put("sample_rate", 16000)
                    })
                })
            })
            put("video", JSONObject().apply {
                put("input", JSONObject().apply {
                    put("representation_compact", "normal")
                })
            })
            put("tools", JSONArray().put(tool))
        }
        return JSONObject().apply {
            put("type", "session.update")
            put("session", session)
        }.toString()
    }

    private fun handleEvent(text: String) {
        val event = runCatching { JSONObject(text) }.getOrNull() ?: return
        when (event.optString("type")) {
            "session.updated" -> {
                ready = true
                toolCalled = false
                Log.d(TAG, "会话已就绪")
                listener?.onReady()
            }

            "session.created" -> Unit

            "input_audio_buffer.speech_started" -> {
                textBuffer.clear()
                toolCalled = false
                listener?.onSpeechStart()
            }

            "response.function_call_arguments.done" -> {
                toolCalled = true
                val args = event.optString("arguments")
                Log.d(TAG, "意图参数: $args")
                if (args.isNotBlank()) listener?.onIntent(args)
            }

            "response.text.delta" -> textBuffer.append(event.optString("delta"))

            "response.done" -> {
                if (!toolCalled && textBuffer.isNotBlank()) {
                    val answer = textBuffer.toString().trim()
                    textBuffer.clear()
                    listener?.onText(answer)
                }
                toolCalled = false
            }

            "error" -> {
                val err = event.optJSONObject("error")
                val message = err?.optString("message").orEmpty().ifBlank { text }
                Log.w(TAG, "服务端错误: $message")
                // 图片早于音频属于可自纠的提示，不应中断整个会话
                if (message.contains("append image before append audio")) return
                listener?.onError(message)
            }
        }
    }

    private fun send(payload: String) {
        val ok = runCatching { ws?.send(payload) }.getOrNull() ?: false
        if (!ok) Log.w(TAG, "事件发送失败")
    }

    private companion object {
        const val TAG = "OmniRealtime"
    }
}
