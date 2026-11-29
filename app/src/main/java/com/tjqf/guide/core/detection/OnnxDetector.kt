package com.tjqf.guide.core.detection

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 基于 ONNX Runtime 的 YOLO26n 端到端检测器（Android 本地推理）。
 *
 * 模型：assets/models/yolo26n.onnx
 *  - 导出命令：yolo export model=yolo26n.pt format=onnx imgsz=480 nms=False simplify=True
 *  - 输入：(1, 3, 480, 480) float32，RGB，letterbox，/255
 *  - 输出：(1, 300, 6)，每行 [x1, y1, x2, y2, 置信度, 类别id]，坐标在 480 画布内
 *  - 无 NMS：one-to-one 头已去重，只需按置信度过滤
 */
class OnnxDetector(
    private val context: Context,
    private val inputSize: Int = 480,
    private val threshold: Float = 0.35f,
    private val maxDetections: Int = 8
) : ObjectDetector {

    private val _detections = mutableStateOf<List<Detection>>(emptyList())
    val detections: State<List<Detection>> = _detections

    /** 相机帧的宽高比（宽/高），用于把检测框按 FILL_CENTER 映射到预览画面 */
    private val _frameAspect = mutableStateOf(3f / 4f)
    val frameAspect: State<Float> = _frameAspect

    /** 焦距(mm) / 传感器宽度(mm)，由 Camera2 读出，用于单目测距 */
    private val _focalRatio = mutableStateOf(0.72f)
    val focalRatio: State<Float> = _focalRatio

    private val _lowLight = mutableStateOf(false)
    val lowLight: State<Boolean> = _lowLight

    @Volatile
    private var confidenceThreshold = threshold

    /** 最近一次本地端到端耗时（预处理+推理），用于界面证明实时性（<500ms）。 */
    @Volatile
    var lastTotalMs: Long = 0L
        private set

    @Volatile
    var lowLightEnhancement: Boolean = true

    /** 回调仅在推理线程内有效，禁止回收传入帧；用于 Omni 视频流按需取图。 */
    @Volatile
    var videoFrameListener: ((Bitmap) -> Unit)? = null

    fun setSensitivity(level: Int) {
        confidenceThreshold = when (level) {
            0 -> 0.50f
            2 -> 0.22f
            else -> 0.35f
        }
    }

    fun updateFocalRatio(ratio: Float) {
        if (ratio > 0.1f) {
            _focalRatio.value = ratio
            Log.d(TAG, "focalRatio=$ratio")
        }
    }

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession? = runCatching { createSession() }
        .onFailure { Log.w(TAG, "模型加载失败：${it.message}") }
        .getOrNull()
    val ready: Boolean get() = session != null

    private val inputName: String = session?.inputNames?.firstOrNull() ?: "images"
    private val busy = AtomicBoolean(false)
    private val executor = Executors.newSingleThreadExecutor()

    /** 跨帧跟踪，稳定 trackId；界面和播报据此判断“同一个物体”。 */
    private val tracker = ByteTrackLite()

    /** 优先使用训练管线导出的 labels.txt，未提供时回退到 COCO 80 类。 */
    private val labels: Array<String> = loadLabels()

    private fun loadLabels(): Array<String> {
        val custom = runCatching {
            context.assets.open("models/labels.txt").bufferedReader(Charsets.UTF_8)
                .readLines().map { it.trim() }.filter { it.isNotEmpty() }.toTypedArray()
        }.getOrNull()
        return if (custom != null && custom.isNotEmpty()) custom else LABELS
    }

    fun resetTracking() = tracker.reset()

    // letterbox 参数（推理线程内写入，postprocess 同线程读取）
    private var scale = 1f
    private var padX = 0f
    private var padY = 0f
    private var srcW = 1
    private var srcH = 1

    private fun createSession(): OrtSession {
        val bytes = context.assets.open(MODEL_PATH).use { it.readBytes() }
        // XNNPACK 自带 pthread 线程池：ORT 侧只留 1 个 intra-op 线程并关闭自旋，避免两套线程池抢核
        // （实测：NNAPI 335ms / XNNPACK 190ms，且 4 线程已足够，加到 6 无提升）
        runCatching {
            val opts = OrtSession.SessionOptions().apply {
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                setIntraOpNumThreads(1)
                addConfigEntry("session.intra_op.allow_spinning", "0")
                addXnnpack(mapOf("intra_op_num_threads" to "4"))
            }
            return env.createSession(bytes, opts)
        }
        val opts = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setIntraOpNumThreads(4)
        }
        return env.createSession(bytes, opts)
    }

    /**
     * 提交一帧做异步推理；调用方交出 Bitmap 所有权（内部会回收）。
     * 上一帧还没跑完时直接丢弃当前帧，避免堆积。
     */
    fun submit(bitmap: Bitmap, rotationDegrees: Int) {
        if (session == null) {
            bitmap.recycle()
            return
        }
        if (!busy.compareAndSet(false, true)) {
            bitmap.recycle()
            return
        }
        executor.execute {
            try {
                val rotated = rotate(bitmap, rotationDegrees)
                if (rotated !== bitmap) bitmap.recycle()
                val upright = enhanceIfNeeded(rotated)
                if (upright !== rotated) rotated.recycle()
                _frameAspect.value = upright.width.toFloat() / upright.height.toFloat()
                runCatching { videoFrameListener?.invoke(upright) }
                val t0 = SystemClock.elapsedRealtime()
                val input = preprocess(upright)
                val t1 = SystemClock.elapsedRealtime()
                val result = infer(input)
                val t2 = SystemClock.elapsedRealtime()
                lastTotalMs = t2 - t0
                _detections.value = result
                Log.d(
                    TAG,
                    "detections=${result.size} pre=${t1 - t0}ms infer=${t2 - t1}ms total=${t2 - t0}ms"
                )
                upright.recycle()
            } catch (e: Exception) {
                Log.w(TAG, "推理失败: ${e.message}")
                runCatching { bitmap.recycle() }
            } finally {
                busy.set(false)
            }
        }
    }

    private fun rotate(src: Bitmap, degrees: Int): Bitmap {
        val d = ((degrees % 360) + 360) % 360
        if (d == 0) return src
        val matrix = Matrix().apply { postRotate(d.toFloat()) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    }

    private fun infer(input: FloatArray): List<Detection> {
        val s = session ?: return emptyList()
        val shape = longArrayOf(1, 3, inputSize.toLong(), inputSize.toLong())
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), shape).use { tensor ->
            s.run(mapOf(inputName to tensor)).use { outputs ->
                @Suppress("UNCHECKED_CAST")
                val rows = outputs[0].value as Array<Array<FloatArray>>
                return postprocess(rows[0])
            }
        }
    }

    /** 真实增强送入检测器的暗光帧，不只是改变设置页文案。 */
    private fun enhanceIfNeeded(source: Bitmap): Bitmap {
        val sample = Bitmap.createScaledBitmap(source, 64, 64, true)
        val pixels = IntArray(64 * 64)
        sample.getPixels(pixels, 0, 64, 0, 0, 64, 64)
        sample.recycle()
        var luminance = 0.0
        for (color in pixels) {
            luminance += (0.2126 * ((color shr 16) and 0xFF) +
                0.7152 * ((color shr 8) and 0xFF) +
                0.0722 * (color and 0xFF)) / 255.0
        }
        luminance /= pixels.size
        val dark = luminance < 0.23
        if (_lowLight.value != dark) _lowLight.value = dark
        if (!dark || !lowLightEnhancement) return source

        val enhanced = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val matrix = ColorMatrix(
            floatArrayOf(
                1.35f, 0f, 0f, 0f, 12f,
                0f, 1.35f, 0f, 0f, 12f,
                0f, 0f, 1.35f, 0f, 12f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        Canvas(enhanced).drawBitmap(source, 0f, 0f, Paint().apply {
            colorFilter = ColorMatrixColorFilter(matrix)
        })
        return enhanced
    }

    private fun preprocess(bitmap: Bitmap): FloatArray {
        val size = inputSize
        srcW = bitmap.width
        srcH = bitmap.height
        scale = min(size.toFloat() / srcW, size.toFloat() / srcH)
        val nw = (srcW * scale).roundToInt()
        val nh = (srcH * scale).roundToInt()
        padX = (size - nw) / 2f
        padY = (size - nh) / 2f

        val canvasBitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(canvasBitmap).apply {
            drawColor(Color.rgb(114, 114, 114))
            drawBitmap(Bitmap.createScaledBitmap(bitmap, nw, nh, true), padX, padY, null)
        }
        val pixels = IntArray(size * size)
        canvasBitmap.getPixels(pixels, 0, size, 0, 0, size, size)
        canvasBitmap.recycle()

        val plane = size * size
        val input = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val c = pixels[i]
            input[i] = ((c shr 16) and 0xFF) / 255f
            input[plane + i] = ((c shr 8) and 0xFF) / 255f
            input[2 * plane + i] = (c and 0xFF) / 255f
        }
        return input
    }

    private fun postprocess(rows: Array<FloatArray>): List<Detection> {
        data class Item(val det: Detection, val conf: Float)

        val items = ArrayList<Item>()
        val sw = srcW.toFloat()
        val sh = srcH.toFloat()
        for (row in rows) {
            val conf = row[4]
            if (conf < confidenceThreshold || conf.isNaN()) continue
            val cls = row[5].toInt().coerceIn(0, labels.size - 1)
            val x1 = ((row[0] - padX) / scale / sw).coerceIn(0f, 1f)
            val y1 = ((row[1] - padY) / scale / sh).coerceIn(0f, 1f)
            val x2 = ((row[2] - padX) / scale / sw).coerceIn(0f, 1f)
            val y2 = ((row[3] - padY) / scale / sh).coerceIn(0f, 1f)
            val w = x2 - x1
            val h = y2 - y1
            if (w <= 0.02f || h <= 0.02f) continue
            val label = labels[cls]
            // 锁定高亮完全由界面层决定：检测器本身不把任何类别标成已锁定
            items.add(Item(Detection(label, x1, y1, w, h), conf))
        }
        val filtered = items.sortedByDescending { it.conf }.take(maxDetections).map { it.det }
        return tracker.update(filtered)
    }

    override fun detect(): List<Detection> = _detections.value

    override fun close() {
        runCatching { session?.close() }
        executor.shutdown()
    }

    private companion object {
        const val TAG = "YoloDetector"
        const val MODEL_PATH = "models/yolo26n.onnx"
    }
}

/** COCO 80 类中文名，顺序与模型输出一致 */
private val LABELS = arrayOf(
    "人", "自行车", "汽车", "摩托车", "飞机", "公交车", "火车", "卡车", "船", "红绿灯",
    "消防栓", "停车标志", "停车计时器", "长椅", "鸟", "猫", "狗", "马", "羊", "牛",
    "大象", "熊", "斑马", "长颈鹿", "背包", "雨伞", "手提包", "领带", "行李箱", "飞盘",
    "滑雪板", "单板滑雪", "球", "风筝", "棒球棒", "棒球手套", "滑板", "冲浪板", "网球拍", "瓶子",
    "酒杯", "水杯", "叉子", "刀", "勺子", "碗", "香蕉", "苹果", "三明治", "橙子",
    "西兰花", "胡萝卜", "热狗", "披萨", "甜甜圈", "蛋糕", "椅子", "沙发", "盆栽", "床",
    "餐桌", "马桶", "电视", "笔记本电脑", "鼠标", "遥控器", "键盘", "手机", "微波炉", "烤箱",
    "烤面包机", "水槽", "冰箱", "书本", "时钟", "花瓶", "剪刀", "泰迪熊", "吹风机", "牙刷"
)
