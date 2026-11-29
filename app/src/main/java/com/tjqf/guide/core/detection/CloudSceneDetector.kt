package com.tjqf.guide.core.detection

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

/**
 * 云端视觉检测：把低频关键帧发给多模态模型，返回带归一化坐标的物体框。
 *
 * 说明：视觉大模型做不到逐帧实时，本类只按 ~1Hz 出框；本地 YOLO 仍作为网络失败/无结果时的兜底。
 */
class CloudSceneDetector(private val apiKey: String) {

    private data class EncodedImage(
        val jpegBase64: String,
        val jpegBytes: ByteArray,
        val width: Int,
        val height: Int
    )

    private val _detections = mutableStateOf<List<Detection>>(emptyList())
    val detections: State<List<Detection>> = _detections

    @Volatile
    var lastResultAt: Long = 0L
        private set

    /** 最近一次有效结果对应的请求帧，保证目标框和跟踪模板来自同一画面。 */
    @Volatile
    var lastResultJpeg: ByteArray? = null
        private set

    @Volatile
    var lastErrorAt: Long = 0L
        private set

    @Volatile
    var lastLatencyMs: Long = 0L
        private set

    // —— 方向快速通道：只让模型回一个水平位置数字，1 个 token 即可返回 ——
    private val _fastRegion = mutableStateOf(-1)
    /**
     * -1 未知；0 表示模型没看到目标；1 左、2 中间、3 右。
     *
     * 实测九宫格（6 类）在 320px 下纵向极易判错，而水平三分类命中率明显更高，
     * 且水平方向正是「向左转/向右转」引导唯一需要的信息。
     */
    val fastRegion: State<Int> = _fastRegion

    @Volatile
    var fastRegionAt: Long = 0L
        private set

    @Volatile
    var fastLatencyMs: Long = 0L
        private set

    @Volatile
    private var lastFastSubmitAt = 0L

    private val fastInFlight = AtomicBoolean(false)

    val isConfigured: Boolean get() = apiKey.isNotBlank()

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    /** 在途请求上限：>1 形成流水线，避免上一帧未回就阻塞下一帧。 */
    private val inFlight = AtomicInteger(0)
    private val submitSeq = AtomicLong(0)
    private val latestAppliedSeq = AtomicLong(0)

    @Volatile
    private var lastSubmitAt = 0L

    /** 用户正在找的物品（非空时，云端请求会带上目标感知提示词，主动确认该物是否在画面中）。 */
    @Volatile
    var targetHint: String = ""

    private fun buildPrompt(): String {
        val hint = targetHint.trim()
        if (hint.isEmpty()) return PROMPT
        // 找物快速通道：不输出 label、只吐 4 个坐标，生成 token 从 ~40 降到 ~12，配合流式可提前出框。
        return """找「$hint」。只输出目标框 [x1,y1,x2,y2]，4 个 0~1 归一化坐标；看不到该物体就输出 []。不要输出任何解释。"""
    }

    /** 编码当前帧并异步请求；调用方仍持有 bitmap 的所有权。 */
    fun submit(bitmap: Bitmap) {
        if (!isConfigured) return
        val findMode = targetHint.isNotBlank()
        val now = System.currentTimeMillis()
        val interval = if (findMode) FIND_SUBMIT_INTERVAL_MS else SUBMIT_INTERVAL_MS
        if (now - lastSubmitAt < interval) return
        // 流水线：允许最多 MAX_IN_FLIGHT 个在途，回调里只采纳最新一帧的结果。
        if (inFlight.get() >= MAX_IN_FLIGHT) return
        lastSubmitAt = now
        val seq = submitSeq.incrementAndGet()

        val image = try {
            encode(bitmap, findMode)
        } catch (e: Exception) {
            Log.w(TAG, "编码失败: ${e.message}")
            return
        }
        inFlight.incrementAndGet()
        val startedAt = System.currentTimeMillis()
        request(MODELS[0], image, startedAt, 0, seq, findMode)
    }

    /**
     * 方向快速通道：只问「目标在画面左/中/右」，模型吐 1 个数字就返回，
     * 实测比完整出框快 400ms 左右，用于在精框到达前先给出转向。
     */
    fun submitFastRegion(bitmap: Bitmap, warmup: Boolean = false) {
        if (!isConfigured) return
        if (!warmup && targetHint.isBlank()) return
        val now = System.currentTimeMillis()
        if (!warmup && now - lastFastSubmitAt < FAST_REGION_INTERVAL_MS) return
        if (!fastInFlight.compareAndSet(false, true)) return
        if (!warmup) lastFastSubmitAt = now
        val image = try {
            encode(bitmap, true, maxEdge = FAST_REGION_MAX_EDGE, quality = 55)
        } catch (e: Exception) {
            fastInFlight.set(false)
            return
        }
        val startedAt = System.currentTimeMillis()
        val prompt = "找「${targetHint.trim().ifEmpty { "桌子" }}」。如果画面里有它，只输出一个数字表示它的水平位置：1左 2中间 3右。如果没有，只输出 0。不要输出其他字。"
        val content = JSONArray().apply {
            put(JSONObject().apply {
                put("type", "image_url")
                put("image_url", JSONObject().put("url", "data:image/jpeg;base64,${image.jpegBase64}"))
            })
            put(JSONObject().apply {
                put("type", "text")
                put("text", prompt)
            })
        }
        val body = JSONObject().apply {
            put("model", FAST_MODEL)
            put("temperature", 0.0)
            put("enable_thinking", false)
            put("max_tokens", 2)
            put("stream", true)
            put("messages", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("content", content)
            }))
        }.toString()
        val request = Request.Builder()
            .url(ENDPOINT)
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: java.io.IOException) {
                fastInFlight.set(false)
                Log.w(TAG, "区域通道失败: ${e.message}")
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    if (!response.isSuccessful) {
                        Log.w(TAG, "区域通道 HTTP ${response.code}: ${response.body?.string()?.take(120)}")
                        return
                    }
                    val source = response.body?.source() ?: return
                    val acc = StringBuilder()
                    while (true) {
                        val line = runCatching { source.readUtf8Line() }.getOrNull() ?: break
                        if (!line.startsWith("data:")) continue
                        val payload = line.substring(5).trim()
                        if (payload.isEmpty()) continue
                        if (payload == "[DONE]") break
                        val obj = runCatching { JSONObject(payload) }.getOrNull() ?: continue
                        val delta = obj.optJSONArray("choices")?.optJSONObject(0)
                            ?.optJSONObject("delta")?.optString("content").orEmpty()
                        if (delta.isEmpty()) continue
                        acc.append(delta)
                        val digit = acc.firstOrNull { it.isDigit() }?.digitToInt()
                        if (digit != null) {
                            if (!warmup) {
                                fastLatencyMs = System.currentTimeMillis() - startedAt
                                _fastRegion.value = digit.coerceIn(0, 3)
                                fastRegionAt = System.currentTimeMillis()
                                Log.d(TAG, "方向快速通道：$digit（${fastLatencyMs}ms）")
                            } else {
                                Log.d(TAG, "方向通道预热完成（${System.currentTimeMillis() - startedAt}ms）")
                            }
                            runCatching { call.cancel() }
                            break
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "区域通道解析失败: ${e.message}")
                } finally {
                    fastInFlight.set(false)
                    response.close()
                }
            }
        })
    }

    /**
     * 启动预热：用一张小图触发一次云端请求，把多模态模型「烧热」，
     * 避免用户首次找物时遇到 20 秒级冷启动。预热不更新检测结果。
     */
    fun warmup(bitmap: Bitmap) {
        if (!isConfigured) return
        if (inFlight.get() >= MAX_IN_FLIGHT) return
        val image = try {
            encode(bitmap, true)
        } catch (e: Exception) {
            return
        }
        val seq = submitSeq.incrementAndGet()
        inFlight.incrementAndGet()
        val startedAt = System.currentTimeMillis()
        request(MODELS[0], image, startedAt, 0, seq, true, updateResult = false)
        // 快速通道模型单独冷启动，一起预热，避免首次找物仍是 0.7s 级。
        submitFastRegion(bitmap, warmup = true)
        Log.d(TAG, "预热请求已发出")
    }

    private fun request(model: String, image: EncodedImage, startedAt: Long, attempt: Int, seq: Long, findMode: Boolean, updateResult: Boolean = true) {
        val streamed = findMode && updateResult
        val content = JSONArray().apply {
            put(JSONObject().apply {
                put("type", "image_url")
                put("image_url", JSONObject().put("url", "data:image/jpeg;base64,${image.jpegBase64}"))
            })
            put(JSONObject().apply {
                put("type", "text")
                put("text", buildPrompt())
            })
        }
        val body = JSONObject().apply {
            put("model", model)
            put("temperature", 0.0)
            put("enable_thinking", false)
            put("max_tokens", if (findMode) 24 else 400)
            if (streamed) put("stream", true)
            put("messages", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("content", content)
            }))
        }.toString()

        val builder = Request.Builder()
            .url(ENDPOINT)
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .post(body.toRequestBody("application/json".toMediaType()))
        if (streamed) builder.header("Accept", "text/event-stream")
        val request = builder.build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: java.io.IOException) {
                lastErrorAt = System.currentTimeMillis()
                inFlight.decrementAndGet()
                Log.w(TAG, "云端检测失败: ${e.message}")
            }

            override fun onResponse(call: Call, response: Response) {
                var handedOff = false
                try {
                    if (!response.isSuccessful) {
                        val text = response.body?.string().orEmpty()
                        // 模型名不可用时换备用模型，其余错误直接交给本地兜底
                        if (attempt + 1 < MODELS.size && (response.code == 400 || response.code == 404) &&
                            (text.contains("model", true) || text.contains("not exist", true))
                        ) {
                            Log.w(TAG, "模型 $model 不可用，HTTP ${response.code}，回退下一模型: ${text.take(180)}")
                            request(MODELS[attempt + 1], image, startedAt, attempt + 1, seq, findMode, updateResult)
                            handedOff = true
                            return
                        }
                        lastErrorAt = System.currentTimeMillis()
                        Log.w(TAG, "云端检测 HTTP ${response.code}: ${text.take(180)}")
                        return
                    }
                    if (streamed) {
                        consumeFindStream(call, response, model, image, startedAt, seq)
                        return
                    }
                    val text = response.body?.string().orEmpty()
                    // 流水线：只采纳最新提交帧的结果，更早的帧即使晚回来也丢弃，避免旧结果覆盖新结果。
                    if (seq < latestAppliedSeq.get()) {
                        Log.d(TAG, "丢弃过时结果 seq=$seq < applied=${latestAppliedSeq.get()}")
                        return
                    }
                    val finishedAt = System.currentTimeMillis()
                    lastLatencyMs = finishedAt - startedAt
                    if (updateResult) {
                        val objects = parseResponse(text, image.width, image.height)
                        latestAppliedSeq.set(seq)
                        lastResultJpeg = image.jpegBytes
                        _detections.value = objects
                        // 最后发布时间戳：volatile 写保证读取方看到本次 detections，避免新时间戳配旧空框。
                        lastResultAt = finishedAt
                        Log.d(TAG, "云端检测 ${objects.size} 个物体，${lastLatencyMs}ms，模型=$model" +
                            if (findMode) "（找物快速通道）" else "")
                    } else {
                        // 预热不是检测结果，不能推进 lastResultAt 让找物链路误消费。
                        Log.d(TAG, "预热完成 ${lastLatencyMs}ms，模型已热")
                    }
                } catch (e: Exception) {
                    lastErrorAt = System.currentTimeMillis()
                    Log.w(TAG, "解析失败: ${e.message}")
                } finally {
                    if (!handedOff) inFlight.decrementAndGet()
                    response.close()
                }
            }
        })
    }

    /**
     * 找物流式读取：模型吐完 4 个坐标就立刻初始化跟踪并取消请求，
     * 不必等整段 SSE 结束，省掉剩余生成时间。
     */
    private fun consumeFindStream(
        call: Call,
        response: Response,
        model: String,
        image: EncodedImage,
        startedAt: Long,
        seq: Long
    ) {
        val source = response.body?.source() ?: return
        val acc = StringBuilder()
        var applied = false
        while (true) {
            val line = runCatching { source.readUtf8Line() }.getOrNull() ?: break
            if (!line.startsWith("data:")) continue
            val payload = line.substring(5).trim()
            if (payload.isEmpty()) continue
            if (payload == "[DONE]") break
            val obj = runCatching { JSONObject(payload) }.getOrNull() ?: continue
            val delta = obj.optJSONArray("choices")?.optJSONObject(0)
                ?.optJSONObject("delta")?.optString("content").orEmpty()
            if (delta.isEmpty()) continue
            acc.append(delta)
            val box = runCatching { parseFastBox(acc.toString(), image) }.getOrNull()
            if (!box.isNullOrEmpty()) {
                applyResult(seq, image, startedAt, box, model, early = true)
                applied = true
                // 已经拿到可跟踪的目标框，后续 token 没有价值，直接取消连接。
                runCatching { call.cancel() }
                break
            }
        }
        if (!applied) {
            val finalBox = runCatching { parseFastBox(acc.toString(), image) }.getOrNull() ?: emptyList()
            applyResult(seq, image, startedAt, finalBox, model, early = false)
        }
    }

    private fun applyResult(seq: Long, image: EncodedImage, startedAt: Long, objects: List<Detection>, model: String, early: Boolean) {
        if (seq < latestAppliedSeq.get()) {
            Log.d(TAG, "丢弃过时结果 seq=$seq < applied=${latestAppliedSeq.get()}")
            return
        }
        val now = System.currentTimeMillis()
        lastLatencyMs = now - startedAt
        latestAppliedSeq.set(seq)
        lastResultJpeg = image.jpegBytes
        _detections.value = objects
        // 最后发布时间戳：volatile 写保证读取方看到本次 detections，避免新时间戳配旧空框。
        lastResultAt = now
        Log.d(
            TAG,
            "云端找物 ${objects.size} 个物体，${lastLatencyMs}ms" +
                (if (early) "（流式首框，已取消剩余生成）" else "（流式结束）") + "，模型=$model"
        )
    }

    /** 解析紧凑输出 [x1,y1,x2,y2]；[] 表示没有目标，尚未吐完返回 null。 */
    private fun parseFastBox(text: String, image: EncodedImage): List<Detection>? {
        val start = text.indexOf('[')
        if (start < 0) return null
        val end = text.indexOf(']', start)
        if (end < 0) return null
        val inside = text.substring(start + 1, end).trim()
        if (inside.isEmpty()) return emptyList()
        val nums = inside.split(',', '，', ' ').mapNotNull { it.trim().toFloatOrNull() }
        if (nums.size < 4) return null
        var x1 = nums[0]
        var y1 = nums[1]
        var x2 = nums[2]
        var y2 = nums[3]
        val peak = maxOf(x1, y1, x2, y2)
        when {
            peak > 1000f -> {
                x1 /= image.width.toFloat(); y1 /= image.height.toFloat()
                x2 /= image.width.toFloat(); y2 /= image.height.toFloat()
            }
            peak > 1.5f -> {
                x1 /= 1000f; y1 /= 1000f; x2 /= 1000f; y2 /= 1000f
            }
        }
        val left = minOf(x1, x2).coerceIn(0f, 1f)
        val top = minOf(y1, y2).coerceIn(0f, 1f)
        val right = maxOf(x1, x2).coerceIn(0f, 1f)
        val bottom = maxOf(y1, y2).coerceIn(0f, 1f)
        val w = right - left
        val h = bottom - top
        if (w < 0.01f || h < 0.01f) return emptyList()
        return listOf(Detection(targetHint.trim(), left, top, w, h))
    }

    private fun encode(
        bitmap: Bitmap,
        findMode: Boolean,
        maxEdge: Float = if (findMode) 320f else 640f,
        quality: Int = if (findMode) 60 else 75
    ): EncodedImage {
        // 找物快速通道使用实测仍能返回目标框的 320px；256px 虽更快但会漏检，不采用。
        // 通用模式降到 640px 平衡速度与识别（原 960px 生成慢且常超时）。
        val scale = minOf(maxEdge / bitmap.width, maxEdge / bitmap.height, 1f)
        val w = max(1, (bitmap.width * scale).toInt())
        val h = max(1, (bitmap.height * scale).toInt())
        val scaled = if (w == bitmap.width && h == bitmap.height) bitmap
        else Bitmap.createScaledBitmap(bitmap, w, h, true)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
        if (scaled !== bitmap) scaled.recycle()
        val bytes = out.toByteArray()
        return EncodedImage(Base64.encodeToString(bytes, Base64.NO_WRAP), bytes, w, h)
    }

    private fun parseResponse(raw: String, imageWidth: Int, imageHeight: Int): List<Detection> {
        val root = JSONObject(raw)
        val message = root.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
        val content = message.opt("content")
        val text = when (content) {
            is String -> content
            is JSONArray -> {
                val sb = StringBuilder()
                for (i in 0 until content.length()) {
                    sb.append(content.getJSONObject(i).optString("text"))
                }
                sb.toString()
            }
            else -> ""
        }
        val json = extractJson(text) ?: return emptyList()
        val array = json.optJSONArray("objects") ?: return emptyList()
        val result = ArrayList<Detection>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val label = item.optString("label").trim()
            val box = item.optJSONArray("box") ?: continue
            if (label.isEmpty() || box.length() < 4) continue
            var x1 = box.optDouble(0).toFloat()
            var y1 = box.optDouble(1).toFloat()
            var x2 = box.optDouble(2).toFloat()
            var y2 = box.optDouble(3).toFloat()
            val peak = maxOf(x1, y1, x2, y2)
            // 兼容归一化 0~1、千分比 0~1000、绝对像素三种返回
            when {
                peak > 1000f -> {
                    x1 /= imageWidth.toFloat(); y1 /= imageHeight.toFloat()
                    x2 /= imageWidth.toFloat(); y2 /= imageHeight.toFloat()
                }
                peak > 1.5f -> {
                    x1 /= 1000f; y1 /= 1000f; x2 /= 1000f; y2 /= 1000f
                }
            }
            val left = minOf(x1, x2).coerceIn(0f, 1f)
            val top = minOf(y1, y2).coerceIn(0f, 1f)
            val right = maxOf(x1, x2).coerceIn(0f, 1f)
            val bottom = maxOf(y1, y2).coerceIn(0f, 1f)
            val w = right - left
            val h = bottom - top
            if (w < 0.02f || h < 0.02f) continue
            result.add(Detection(label, left, top, w, h))
            if (result.size >= 20) break
        }
        return result
    }

    private fun extractJson(text: String): JSONObject? {
        val cleaned = text.replace("```json", "").replace("```", "").trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { JSONObject(cleaned.substring(start, end + 1)) }.getOrNull()
    }

    fun reset() {
        _detections.value = emptyList()
        lastResultJpeg = null
        lastResultAt = 0L
        _fastRegion.value = -1
        fastRegionAt = 0L
    }

    private companion object {
        const val TAG = "CloudSceneDetector"
        const val ENDPOINT = "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"
        const val SUBMIT_INTERVAL_MS = 1000L
        const val FIND_SUBMIT_INTERVAL_MS = 500L
        const val FAST_REGION_INTERVAL_MS = 600L
        // 实测 224px 与 320px 的 TTFT 几乎相同（服务端排队是主因），但 224px 上传更快；
        // 水平三分类在 224px 下仍稳定，故降到 224px 换更低的总延迟。
        const val FAST_REGION_MAX_EDGE = 224f
        const val MAX_IN_FLIGHT = 2
        // 已测：区域通道用 qwen3.5-flash 最快（TTFT 约 0.37~0.45s），精框仍用已验证的 qwen3-vl-plus。
        const val FAST_MODEL = "qwen3.5-flash"
        // 当前百炼业务空间已实测可用；Flash 返回 404，7B 返回 403，不再发无效请求增加延迟。
        val MODELS = arrayOf("qwen3-vl-plus")
        const val PROMPT = """你是盲人助行视觉检测器。快速找出画面中对出行或找物最重要的物体（人、车辆、门、台阶、桌椅、水杯、手机、包、行李箱、拖把、钥匙等），最多 6 个，按重要程度排序。只输出 JSON：{"objects":[{"label":"中文名","box":[x1,y1,x2,y2]}]}，label 用 2~4 字简体中文名词，box 为 0~1 归一化坐标并贴合物体边缘。没有明显物体时输出 {"objects":[]}。"""
    }
}
