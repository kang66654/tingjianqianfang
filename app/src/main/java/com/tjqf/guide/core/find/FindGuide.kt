package com.tjqf.guide.core.find

import com.tjqf.guide.core.detection.Detection
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.roundToInt

/**
 * 一次真实引导的快照：由当前检测框 + 相机参数算出来，驱动找物页的文案与语音。
 */
data class FindHint(
    val direction: String,   // "右前方 · "
    val emphasis: String,    // "约两步"
    val sub: String,         // "向右侧转一点，朝水杯的方向走"
    val stepIndex: Int,      // 0..3，底部进度点
    val found: Boolean,
    val voice: String,       // 播报内容
    val distanceMeters: Float = 0f,
    val side: String = "正前" // 正前 / 左 / 右，用于丢失后的转向提示
)

/**
 * 单目测距 + 方位估算。
 *
 * 针孔模型：distance = 真实高度 × 焦距(px) / 检测框高度(px)
 * 其中 heightNorm 是按帧高归一化的框高，aspect = 帧宽/帧高，
 * 所以 distance = realH × focalRatio × aspect / heightNorm，
 * focalRatio = 镜头焦距(mm) / 传感器宽度(mm)，由 Camera2 读出，各机型自适应。
 */
object FindGuide {

    /** 常见找物类别的真实高度（米），COCO 类目之外的给默认值 */
    private val REAL_HEIGHT = mapOf(
        "水杯" to 0.14f,
        "瓶子" to 0.26f,
        "酒杯" to 0.20f,
        "碗" to 0.08f,
        "书本" to 0.24f,
        "笔记本电脑" to 0.23f,
        "电视" to 0.62f,
        "键盘" to 0.03f,
        "鼠标" to 0.05f,
        "遥控器" to 0.02f,
        "手机" to 0.15f,
        "椅子" to 0.92f,
        "沙发" to 0.80f,
        "床" to 0.55f,
        "餐桌" to 0.75f,
        "盆栽" to 0.35f,
        "时钟" to 0.30f,
        "花瓶" to 0.30f,
        "剪刀" to 0.18f,
        "背包" to 0.45f,
        "手提包" to 0.28f,
        "行李箱" to 0.65f,
        "雨伞" to 0.85f,
        "人" to 1.68f,
        // 户外/室内辅助类（训练新增的 10 类），给出门、楼梯等关键障碍的粗略真实高度
        "门" to 2.05f,
        "门把手" to 0.06f,
        "楼梯" to 0.18f,
        "垃圾桶" to 0.60f,
        "开关" to 0.08f,
        "插座" to 0.12f,
        "交通标志" to 0.70f,
        "轮椅" to 1.00f,
        "拐杖" to 1.00f,
        "眼镜" to 0.05f
    )

    private const val DEFAULT_REAL_HEIGHT = 0.25f

    /**
     * 云端方向通道 → 口语方向（1 左 2 中间 3 右）。
     * 用于精框到达前约 0.4 秒先播报转向，避免盲等。
     */
    fun regionVoice(region: Int): String? = when (region) {
        1 -> "左前方"
        2 -> "正前方"
        3 -> "右前方"
        else -> null
    }

    fun estimateDistance(det: Detection, frameAspect: Float, focalRatio: Float): Float {
        val realH = REAL_HEIGHT[det.label] ?: DEFAULT_REAL_HEIGHT
        val aspect = if (frameAspect > 0.05f) frameAspect else 0.75f
        val h = det.height.coerceAtLeast(0.01f)
        val d = realH * focalRatio * aspect / h
        return d.coerceIn(0.15f, 8f)
    }

    fun hint(
        label: String,
        det: Detection,
        distance: Float,
        focalRatio: Float,
        calibrationDegrees: Float = 0f,
        mirror: Boolean = false
    ): FindHint {
        // 目标中心相对画面中心的水平偏移 → 水平视角，再应用用户的持机标定。
        val dx = (det.left + det.width / 2f) - 0.5f
        val tanHalfFov = 0.5f / focalRatio.coerceAtLeast(0.2f)
        val rawAngle = Math.toDegrees(atan((dx * 2f * tanHalfFov).toDouble())).toFloat()
        val angle = (if (mirror) -rawAngle else rawAngle) + calibrationDegrees

        val side = if (angle < 0f) "左" else "右"
        val absAngle = abs(angle)
        val directionWord = when {
            absAngle < 9f -> "正前方"
            absAngle < 26f -> "${side}前方"
            else -> "${side}侧"
        }

        val arrived = distance <= 0.45f
        val emphasis = when {
            arrived -> "已到达"
            distance <= 0.85f -> "半步"
            distance < 1.4f -> "一步"
            else -> "约${(distance / 0.65f).roundToInt().coerceIn(2, 15)}步"
        }

        val stepIndex = when {
            arrived -> 3
            distance <= 0.9f -> 3
            distance <= 1.6f -> 2
            distance <= 2.6f -> 1
            else -> 0
        }

        val sub = when {
            arrived -> "${label}就在手边，伸手就可以拿到"
            absAngle < 9f -> "保持方向，慢慢往前"
            else -> "向${side}侧转一点，朝${label}的方向走"
        }

        val voice = when {
            arrived -> "已经到${label}旁边了，就在手边，伸手就能拿到。"
            absAngle < 9f -> "正前方，$emphasis，保持方向继续走。"
            else -> "$directionWord，$emphasis。向${side}转一点，慢慢走。"
        }

        return FindHint(
            direction = "$directionWord · ",
            emphasis = emphasis,
            sub = sub,
            stepIndex = stepIndex,
            found = arrived,
            voice = voice,
            distanceMeters = distance,
            side = when {
                absAngle < 9f -> "正前"
                angle < 0f -> "左"
                else -> "右"
            }
        )
    }

    /** 选中物体时的完整播报：物体在哪、有多远、接下来怎么走 */
    fun selectionVoice(label: String, hint: FindHint): String {
        if (hint.found) return "已锁定$label。它就在你手边，慢慢伸手就可以拿到。"
        val where = "$label 在你的${hint.direction.replace(" · ", "")}，${hint.emphasis}"
        val action = if (hint.side == "正前") {
            "保持方向，慢慢往前走，我会一直提示你。"
        } else {
            "先慢慢向${hint.side}转一点，对准它，再往前走。"
        }
        return "已锁定$where。$action"
    }

    /** 未选中时，告诉盲人目标在哪个方向 */
    fun detectVoice(label: String, hint: FindHint): String =
        "看到${label}了，在你的${hint.direction.replace(" · ", "")}，${hint.emphasis}。点一下屏幕，我带你过去。"

    /** 周期性提醒：当前位置 + 下一步动作 */
    fun reminderVoice(label: String, hint: FindHint): String {
        if (hint.found) return "$label 就在手边，伸手就能拿到。"
        val where = "${hint.direction.replace(" · ", "")}，${hint.emphasis}"
        val action = if (hint.side == "正前") "继续慢慢往前" else "向${hint.side}转一点，再往前"
        return "$label 还在你的$where。$action。"
    }

    /** 目标离开画面时的转向提示 */
    fun lostVoice(label: String, side: String): String =
        if (side == "正前") "看不到${label}了，请慢慢转动手机，重新扫一下前方。"
        else "看不到${label}了，请把手机慢慢向${side}侧转。"

    /** 初始提示：刚进入找物页时播报 */
    fun introVoice(label: String) =
        "正在寻找$label。请拿稳手机，让镜头朝向正前方，慢慢扫一圈。看到${label}后我会自动锁定，一步步带你过去。"
}
