package com.tjqf.guide.core.detection

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import com.tjqf.guide.BuildConfig
import com.tjqf.guide.core.AppSettings
import com.tjqf.guide.core.LabelMatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 检测路由：本地 YOLO 始终高频推理，承担实时识别与已知类别找物；
 * 云端多模态模型只补充开放词表目标的首框，随后由本地跟踪器保持实时框。
 */
class HybridDetector(context: Context, private val settings: AppSettings) {

    private val local = OnnxDetector(context)
    private val cloud = CloudSceneDetector(BuildConfig.OMNI_API_KEY)
    private val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val cloudTracker = ByteTrackLite()
    private val findTracker = FindTracker()
    /** 已消费过的云端结果时间戳，避免同一帧重复初始化跟踪器。 */
    @Volatile
    private var handledCloudTs = 0L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _detections = mutableStateOf<List<Detection>>(emptyList())
    val detections: State<List<Detection>> = _detections

    /** 当前检测来源与云端状态，供 UI 显示，让用户清楚在用哪个模型、云端是否正常。 */
    private val _statusLabel = mutableStateOf("")
    val statusLabel: State<String> = _statusLabel

    private val _frameAspect = mutableStateOf(3f / 4f)
    val frameAspect: State<Float> = _frameAspect

    private val _focalRatio = mutableStateOf(0.72f)
    val focalRatio: State<Float> = _focalRatio

    /** 云端区域快速通道：-1 未知，0 未见目标，1~6 九宫格区域。用于精框到达前先报方向。 */
    val fastRegion: State<Int> = cloud.fastRegion

    val fastRegionAt: Long get() = cloud.fastRegionAt

    val fastLatencyMs: Long get() = cloud.fastLatencyMs

    val lowLight: State<Boolean> = local.lowLight

    @Volatile
    var lowLightEnhancement: Boolean = true
        set(value) {
            field = value
            local.lowLightEnhancement = value
        }

    /** 仅供 Omni 语音会话取图；云端出框时也由这里喂图，避免本地重复喂图。 */
    @Volatile
    var videoFrameListener: ((Bitmap) -> Unit)? = null

    /** 用户正在找的物品；设到云端，让云端请求带上目标感知提示词。空字符串表示不找特定物品。 */
    var findTargetHint: String = ""
        set(value) {
            val changed = field != value
            field = value
            cloud.targetHint = value
            if (changed) {
                // 换目标或退出找物：清空旧跟踪，重新等云端命中新目标。
                findTracker.reset()
                handledCloudTs = 0L
            }
        }

    private val isOnline: Boolean
        get() {
            val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }

    private val cloudActive: Boolean
        get() = settings.cloudScene && !settings.offline && cloud.isConfigured && isOnline

    init {
        local.videoFrameListener = { frame ->
            if (!cloudActive) runCatching { videoFrameListener?.invoke(frame) }
        }
        scope.launch {
            while (isActive) {
                val localDetections = local.detections.value
                val localHasTarget = findTargetHint.isNotBlank() && localDetections.any {
                    LabelMatcher.matches(findTargetHint, it.label)
                }
                _detections.value = if (!localHasTarget && findTargetHint.isNotBlank() &&
                    findTracker.state == FindTracker.State.Tracking && findTracker.box != null
                ) {
                    // 仅本地认不出的开放词表目标使用云端首框 + 本地跟踪。
                    listOf(findTracker.box!!)
                } else {
                    // 本地已识别目标优先，避免被云端旧首框或模板漂移覆盖。
                    localDetections
                }
                _statusLabel.value = computeStatus()
                delay(60)
            }
        }
    }

    /** 计算当前检测来源与实时性文案。本地始终实时，云端在找物时补充开放词表。 */
    private fun computeStatus(): String {
        val localMs = local.lastTotalMs
        val localPart = if (localMs > 0) "本地 ${localMs}ms" else "本地实时"
        if (findTargetHint.isNotBlank()) {
            return when {
                findTracker.state == FindTracker.State.Tracking -> "云端目标·实时跟踪中"
                cloudActive -> "$localPart·云端找物中"
                else -> "$localPart·本地找物"
            }
        }
        return if (cloudActive) "$localPart·云端待命" else localPart
    }

    fun setSensitivity(level: Int) = local.setSensitivity(level)

    fun updateFocalRatio(ratio: Float) {
        if (ratio > 0.1f) _focalRatio.value = ratio
        local.updateFocalRatio(ratio)
    }

    fun resetTracking() {
        local.resetTracking()
        cloudTracker.reset()
        findTracker.reset()
        handledCloudTs = 0L
        cloud.reset()
    }

    /** 启动预热云端多模态模型，避免首次找物冷启动 20 秒。 */
    fun cloudWarmup(bitmap: Bitmap) {
        cloud.warmup(bitmap)
    }

    fun submit(bitmap: Bitmap, rotationDegrees: Int) {
        val upright = rotate(bitmap, rotationDegrees)
        if (upright !== bitmap) bitmap.recycle()
        _frameAspect.value = upright.width.toFloat() / upright.height.toFloat()

        val finding = findTargetHint.isNotBlank()
        // 语音语义通道（Omni）按需取图
        if (cloudActive) runCatching { videoFrameListener?.invoke(upright) }

        // 找物：云端只在尚未锁定或跟踪丢失时参与；本地跟踪器实时保持云端首框。
        // 跟踪稳定后不再重复请求云端，避免旧结果反复重置模板并造成网络和电量浪费。
        if (finding) {
            val localHasTarget = local.detections.value.any {
                LabelMatcher.matches(findTargetHint, it.label)
            }
            val needsCloud = findTracker.state != FindTracker.State.Tracking && !localHasTarget
            if (cloudActive && needsCloud) {
                // 先发耗时最短的方向通道（1 个 token），再发精框请求，
                // 否则精框的 JPEG 编码会白占 30~50ms，把方向播报推过 500ms。
                cloud.submitFastRegion(upright)
                cloud.submit(upright)
                val cloudTs = cloud.lastResultAt
                if (cloudTs != handledCloudTs && cloudTs > 0) {
                    handledCloudTs = cloudTs
                    val hit = cloud.detections.value.firstOrNull {
                        LabelMatcher.matches(findTargetHint, it.label)
                    }
                    if (hit != null) {
                        // 云端框属于请求时的旧帧，模板也必须取自该帧，不能拿当前画面错位匹配。
                        val resultFrame = cloud.lastResultJpeg?.let { bytes ->
                            runCatching {
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            }.getOrNull()
                        }
                        findTracker.init(resultFrame ?: upright, hit)
                        resultFrame?.recycle()
                    }
                }
            } else if (!needsCloud) {
                // 跟踪期间返回的旧云端结果不再用于重定位，丢失后必须等待新帧结果。
                handledCloudTs = cloud.lastResultAt
            }
            findTracker.update(upright)
        }
        // 本地 YOLO 始终高频推理（~200ms/帧），承担 <500ms 实时识别；接管并回收 upright。
        local.submit(upright, 0)
    }

    fun close() {
        scope.cancel()
        local.close()
    }

    private fun rotate(src: Bitmap, degrees: Int): Bitmap {
        val d = ((degrees % 360) + 360) % 360
        if (d == 0) return src
        val matrix = Matrix().apply { postRotate(d.toFloat()) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    }
}
