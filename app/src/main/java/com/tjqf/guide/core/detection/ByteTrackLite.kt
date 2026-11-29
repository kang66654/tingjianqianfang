package com.tjqf.guide.core.detection

import kotlin.math.max
import kotlin.math.min

/**
 * 轻量 ByteTrack 风格跟踪器：按类别做 IoU 贪心匹配，为每个目标分配稳定 trackId。
 *
 * 手机端刻意不做完整 Kalman 滤波，只用速度外推参与匹配，开销不到 1ms；
 * 目的是让「同一个物体的左/前/右」可以跨帧关联，避免方向播报来回跳。
 */
class ByteTrackLite(
    private val iouThreshold: Float = 0.25f,
    private val maxLostFrames: Int = 20
) {

    private class Track(
        val id: Int,
        var label: String,
        var left: Float,
        var top: Float,
        var width: Float,
        var height: Float,
        var vx: Float,
        var vy: Float,
        var lost: Int = 0
    )

    private val tracks = ArrayList<Track>()
    private var nextId = 1

    fun reset() {
        tracks.clear()
        nextId = 1
    }

    fun update(detections: List<Detection>): List<Detection> {
        if (detections.isEmpty()) {
            tracks.forEach { it.lost++ }
            tracks.removeAll { it.lost > maxLostFrames }
            return emptyList()
        }

        // 贪心匹配：同类 + IoU 达标，按 IoU 从高到低一对一占用
        val pairs = ArrayList<Triple<Int, Int, Float>>()
        for ((di, det) in detections.withIndex()) {
            for ((ti, track) in tracks.withIndex()) {
                if (track.label != det.label) continue
                val score = iou(det, track)
                if (score >= iouThreshold) pairs.add(Triple(di, ti, score))
            }
        }
        pairs.sortByDescending { it.third }

        val matched = HashMap<Int, Track>()
        val used = HashSet<Int>()
        for ((di, ti, _) in pairs) {
            if (matched.containsKey(di) || used.contains(ti)) continue
            matched[di] = tracks[ti]
            used.add(ti)
        }

        for (ti in tracks.indices) {
            if (!used.contains(ti)) tracks[ti].lost++
        }

        val result = ArrayList<Detection>(detections.size)
        for ((di, det) in detections.withIndex()) {
            val track = matched[di]
            if (track != null) {
                val cx = det.left + det.width / 2f
                val cy = det.top + det.height / 2f
                val pcx = track.left + track.width / 2f
                val pcy = track.top + track.height / 2f
                track.vx = track.vx * 0.6f + (cx - pcx) * 0.4f
                track.vy = track.vy * 0.6f + (cy - pcy) * 0.4f
                track.left = det.left
                track.top = det.top
                track.width = det.width
                track.height = det.height
                track.lost = 0
                result.add(det.copy(trackId = track.id))
            } else {
                val created = Track(
                    nextId++, det.label,
                    det.left, det.top, det.width, det.height, 0f, 0f
                )
                tracks.add(created)
                result.add(det.copy(trackId = created.id))
            }
        }

        tracks.removeAll { it.lost > maxLostFrames }
        return result
    }

    /**
     * 无新检测帧时调用：用各轨迹的速度外推返回预测框，让两次云端出框之间
     * （通常间隔约 1 秒）画面上的框仍能连续移动，而不是卡住不动。
     * 只预测仍在 maxLostFrames 内的活跃轨迹。
     */
    fun predict(): List<Detection> {
        if (tracks.isEmpty()) return emptyList()
        val result = ArrayList<Detection>(tracks.size)
        for (track in tracks) {
            if (track.lost > maxLostFrames) continue
            val pl = (track.left + track.vx).coerceIn(0f, 1f)
            val pt = (track.top + track.vy).coerceIn(0f, 1f)
            val pw = track.width.coerceAtMost(1f - pl)
            val ph = track.height.coerceAtMost(1f - pt)
            result.add(Detection(track.label, pl, pt, pw, ph, trackId = track.id))
        }
        return result
    }

    private fun iou(det: Detection, track: Track): Float {
        // 用速度外推后的预测框参与匹配，快速移动时也能关联到同一个 trackId
        val predictedLeft = track.left + track.vx
        val predictedTop = track.top + track.vy
        val l = max(det.left, predictedLeft)
        val t = max(det.top, predictedTop)
        val r = min(det.left + det.width, predictedLeft + track.width)
        val b = min(det.top + det.height, predictedTop + track.height)
        val iw = r - l
        val ih = b - t
        if (iw <= 0f || ih <= 0f) return 0f
        val inter = iw * ih
        val union = det.width * det.height + track.width * track.height - inter
        return if (union <= 0f) 0f else inter / union
    }
}
