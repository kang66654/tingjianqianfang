package com.tjqf.guide.core.detection

/**
 * 检测框坐标均为画面比例（0~1），与原型中按百分比定位的检测框一致。
 */
data class Detection(
    val label: String,
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val locked: Boolean = false,
    /** 跨帧跟踪编号，0 表示尚未分配；用于稳定方位播报。 */
    val trackId: Int = 0
)

/** 实时目标检测接口，由 ONNX 实现提供真实结果。 */
interface ObjectDetector {
    fun detect(): List<Detection>
    fun close() {}
}
