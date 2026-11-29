package com.tjqf.guide.core.detection

import android.graphics.Bitmap
import android.util.Log
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 单目标轻量跟踪器：让「找物」在云端两次出框（约 1 秒）之间，
 * 仍能在本地实时更新目标框的位置，实现接近实时的引导。
 *
 * 工作方式：
 *  1. 云端首次识别到目标 → [init] 裁出模板，进入 Tracking；
 *  2. 每帧 [update] 在目标上一位置的邻域做灰度模板匹配，更新框；
 *  3. 匹配置信度连续低于阈值 → 置为 Lost，由上层触发云端重新寻找；
 *  4. 跟踪丢失后由上层重新请求云端，避免稳定跟踪时反复重置模板。
 *
 * 纯 Kotlin 实现、无外部依赖；为控制开销，内部在缩小灰度图上做粗到细搜索。
 */
class FindTracker {

    enum class State { Idle, Tracking, Lost }

    @Volatile
    var state: State = State.Idle
        private set

    /** 当前跟踪到的目标框（归一化坐标），Tracking 时每帧更新。 */
    @Volatile
    var box: Detection? = null
        private set

    /** 连续丢帧计数；上层据此决定是否需要云端重新搜索。 */
    @Volatile
    var lostFrames: Int = 0
        private set

    companion object {
        private const val TAG = "FindTracker"
        /** 内部搜索用的缩小图宽度（高度按比例），越小越快但越不精确。 */
        private const val SCALE_W = 288
        private const val SEARCH_RADIUS_RATIO = 1.6f  // 搜索半径 = 模板尺寸的倍数
        private const val NCC_THRESHOLD = 0.28f       // 低于此值视为匹配失败
        private const val MAX_LOST = 8                // 连续丢失帧数（@~120ms 约 1 秒）
        private const val MIN_TEMPLATE = 14
        private const val MAX_TEMPLATE = 44
        private const val COARSE_STEP = 4
        /** 找物跟踪框的固定 trackId，与 ByteTrack 分配的 id 区分开。 */
        const val FIND_TRACK_ID = -7
    }

    // —— 缩小灰度图缓存（每帧刷新）——
    private var smallGray: IntArray? = null
    private var smallW = 0
    private var smallH = 0
    private var pxBuffer: IntArray? = null

    // —— 模板 ——
    private var templ: IntArray? = null
    private var tW = 0
    private var tH = 0
    private var tMean = 0.0
    private var tStd = 0.0

    // —— 目标当前位置（归一化 0~1）——
    private var cx = 0f
    private var cy = 0f
    private var halfW = 0f
    private var halfH = 0f

    fun reset() {
        state = State.Idle
        box = null
        templ = null
        smallGray = null
        lostFrames = 0
        cx = 0f; cy = 0f; halfW = 0f; halfH = 0f
    }

    /** 用云端返回的目标框初始化或重校正跟踪。 */
    fun init(frame: Bitmap, det: Detection) {
        ensureSmall(frame)
        val gray = smallGray ?: return
        if (smallW <= 0 || smallH <= 0) return

        cx = (det.left + det.width / 2f).coerceIn(0f, 1f)
        cy = (det.top + det.height / 2f).coerceIn(0f, 1f)
        halfW = (det.width / 2f).coerceIn(0.01f, 0.5f)
        halfH = (det.height / 2f).coerceIn(0.01f, 0.5f)

        buildTemplate(gray)
        if (templ != null) {
            state = State.Tracking
            lostFrames = 0
            box = det.copy(trackId = FIND_TRACK_ID)
            Log.d(TAG, "init 跟踪目标=${det.label} 框=(${det.left},${det.top},${det.width},${det.height}) 模板=${tW}x${tH}")
        } else {
            Log.w(TAG, "init 失败：模板无纹理 目标=${det.label}")
        }
    }

    /** 每帧调用：在邻域搜索模板，更新目标框。 */
    fun update(frame: Bitmap) {
        if (state != State.Tracking) return
        ensureSmall(frame)
        val gray = smallGray ?: return
        val tpl = templ ?: return
        if (smallW <= 0 || smallH <= 0 || tW <= 0 || tH <= 0) return

        val ccx = cx * smallW
        val ccy = cy * smallH
        val radiusW = (tW * SEARCH_RADIUS_RATIO).toInt().coerceAtLeast(COARSE_STEP)
        val radiusH = (tH * SEARCH_RADIUS_RATIO).toInt().coerceAtLeast(COARSE_STEP)

        val x0 = max(0, (ccx - radiusW).toInt())
        val y0 = max(0, (ccy - radiusH).toInt())
        val x1 = min(smallW - tW, (ccx + radiusW).toInt())
        val y1 = min(smallH - tH, (ccy + radiusH).toInt())
        if (x1 <= x0 || y1 <= y0) {
            markLost()
            return
        }

        // 粗搜：大步长找最优点
        var bestScore = -1.0
        var bestX = x0
        var bestY = y0
        var y = y0
        while (y <= y1) {
            var x = x0
            while (x <= x1) {
                val s = ncc(gray, x, y, tpl)
                if (s > bestScore) { bestScore = s; bestX = x; bestY = y }
                x += COARSE_STEP
            }
            y += COARSE_STEP
        }
        // 精搜：最优点邻域小步长
        val fx0 = max(x0, bestX - COARSE_STEP)
        val fy0 = max(y0, bestY - COARSE_STEP)
        val fx1 = min(x1, bestX + COARSE_STEP)
        val fy1 = min(y1, bestY + COARSE_STEP)
        y = fy0
        while (y <= fy1) {
            var x = fx0
            while (x <= fx1) {
                val s = ncc(gray, x, y, tpl)
                if (s > bestScore) { bestScore = s; bestX = x; bestY = y }
                x++
            }
            y++
        }

        if (bestScore < NCC_THRESHOLD) {
            markLost()
            return
        }

        // 匹配成功：更新位置（缩小图坐标 → 归一化）
        cx = ((bestX + tW / 2f) / smallW).coerceIn(0f, 1f)
        cy = ((bestY + tH / 2f) / smallH).coerceIn(0f, 1f)
        lostFrames = 0
        // 尺寸按搜索到的位置保持原半宽（模板尺寸不变，避免尺度漂移累积）
        box = Detection(
            label = box?.label ?: "目标",
            left = (cx - halfW).coerceIn(0f, 1f),
            top = (cy - halfH).coerceIn(0f, 1f),
            width = (halfW * 2f).coerceAtMost(1f),
            height = (halfH * 2f).coerceAtMost(1f),
            trackId = FIND_TRACK_ID
        )
    }

    private fun markLost() {
        lostFrames++
        if (lostFrames == 1) Log.d(TAG, "匹配置信度不足，lostFrames=1")
        if (lostFrames >= MAX_LOST) {
            state = State.Lost
            Log.d(TAG, "连续丢失 $MAX_LOST 帧，进入 Lost，触发云端重搜")
        }
    }

    // —— 缩小灰度图 ——
    private fun ensureSmall(frame: Bitmap) {
        val w = frame.width
        val h = frame.height
        if (w <= 0 || h <= 0) return
        val scale = SCALE_W.toFloat() / w
        val sw = SCALE_W
        val sh = (h * scale).toInt().coerceAtLeast(1)
        if (smallW != sw || smallH != sh || pxBuffer == null || pxBuffer!!.size != w * h) {
            pxBuffer = IntArray(w * h)
            smallGray = IntArray(sw * sh)
            smallW = sw
            smallH = sh
        }
        val buf = pxBuffer!!
        frame.getPixels(buf, 0, w, 0, 0, w, h)
        val gray = smallGray!!
        // 最近邻降采样 + BT.601 灰度
        val xRatio = w.toFloat() / sw
        val yRatio = h.toFloat() / sh
        for (yy in 0 until sh) {
            val srcY = (yy * yRatio).toInt()
            for (xx in 0 until sw) {
                val srcX = (xx * xRatio).toInt()
                val p = buf[srcY * w + srcX]
                val r = (p shr 16) and 0xff
                val g = (p shr 8) and 0xff
                val b = p and 0xff
                gray[yy * sw + xx] = (r * 77 + g * 150 + b * 29) shr 8
            }
        }
    }

    private fun buildTemplate(gray: IntArray) {
        val pw = (halfW * 2f * smallW).toInt().coerceIn(MIN_TEMPLATE, MAX_TEMPLATE)
        val ph = (halfH * 2f * smallH).toInt().coerceIn(MIN_TEMPLATE, MAX_TEMPLATE)
        tW = pw
        tH = ph
        val tx = ((cx * smallW) - pw / 2f).toInt().coerceIn(0, smallW - pw)
        val ty = ((cy * smallH) - ph / 2f).toInt().coerceIn(0, smallH - ph)
        val t = IntArray(pw * ph)
        var sum = 0L
        var sumSq = 0L
        for (yy in 0 until ph) {
            for (xx in 0 until pw) {
                val v = gray[(ty + yy) * smallW + (tx + xx)]
                t[yy * pw + xx] = v
                sum += v
                sumSq += v.toLong() * v
            }
        }
        val n = pw * ph
        tMean = sum.toDouble() / n
        val varT = sumSq.toDouble() / n - tMean * tMean
        tStd = sqrt(max(0.0, varT))
        if (tStd < 1.0) { templ = null; return }  // 模板无纹理，放弃
        templ = t
    }

    /** 归一化互相关，返回 [-1, 1]。 */
    private fun ncc(gray: IntArray, x: Int, y: Int, tpl: IntArray): Double {
        var sum = 0L
        var sumSq = 0L
        var cross = 0.0
        for (yy in 0 until tH) {
            val rowOffset = (y + yy) * smallW + x
            val tRow = yy * tW
            for (xx in 0 until tW) {
                val v = gray[rowOffset + xx]
                val tv = tpl[tRow + xx]
                sum += v
                sumSq += v.toLong() * v
                cross += v * tv
            }
        }
        val n = (tW * tH).toDouble()
        val meanI = sum / n
        val varI = sumSq / n - meanI * meanI
        val stdI = sqrt(max(0.0, varI))
        if (stdI < 1.0) return -1.0
        val num = cross - n * meanI * tMean
        val den = n * stdI * tStd
        return if (den <= 0.0) -1.0 else num / den
    }
}
