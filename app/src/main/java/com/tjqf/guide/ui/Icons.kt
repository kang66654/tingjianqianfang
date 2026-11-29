package com.tjqf.guide.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp


/**
 * 按原型 SVG 的 viewBox 坐标绘制线性图标，保证与设计稿笔触一致。
 */
@Composable
fun LineIcon(
    color: Color,
    modifier: Modifier = Modifier,
    viewBox: Float = 20f,
    strokeWidth: Float = 1.7f,
    path: Path.() -> Unit
) {
    Canvas(modifier) {
        val s = size.minDimension / viewBox
        scale(s, s, pivot = Offset.Zero) {
            drawPath(
                path = Path().apply(path),
                color = color,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

/** 首页 Tab */
@Composable
fun TabHomeIcon(color: Color, modifier: Modifier = Modifier.size(19.dp)) = LineIcon(color, modifier) {
    moveTo(3.5f, 9.2f)
    lineTo(10f, 3.5f)
    lineTo(16.5f, 9.2f)
    lineTo(16.5f, 15.8f)
    quadraticBezierTo(16.5f, 17f, 15.3f, 17f)
    lineTo(12.1f, 17f)
    lineTo(12.1f, 13f)
    lineTo(7.9f, 13f)
    lineTo(7.9f, 17f)
    lineTo(4.7f, 17f)
    quadraticBezierTo(3.5f, 17f, 3.5f, 15.8f)
    close()
}

/** 找物 Tab */
@Composable
fun TabFindIcon(color: Color, modifier: Modifier = Modifier.size(19.dp)) {
    Canvas(modifier) {
        val s = size.minDimension / 20f
        scale(s, s, pivot = Offset.Zero) {
            val stroke = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawRoundRect(
                color = color,
                topLeft = Offset(3f, 3f),
                size = Size(11f, 11f),
                cornerRadius = CornerRadius(2f, 2f),
                style = stroke
            )
            drawCircle(color, radius = 2.6f, center = Offset(9f, 9f), style = stroke)
            drawLine(color, Offset(16f, 10.5f), Offset(16f, 17f), 1.7f, StrokeCap.Round)
            drawLine(color, Offset(12.8f, 13.8f), Offset(19.2f, 13.8f), 1.7f, StrokeCap.Round)
        }
    }
}

/** 导航 Tab */
@Composable
fun TabNavIcon(color: Color, modifier: Modifier = Modifier.size(19.dp)) = LineIcon(color, modifier) {
    moveTo(10f, 2.6f)
    lineTo(17f, 17f)
    lineTo(10f, 13.8f)
    lineTo(3f, 17f)
    close()
}

/** 设置 Tab */
@Composable
fun TabSettingsIcon(color: Color, modifier: Modifier = Modifier.size(19.dp)) {
    Canvas(modifier) {
        val s = size.minDimension / 20f
        scale(s, s, pivot = Offset.Zero) {
            val stroke = Stroke(1.7f, cap = StrokeCap.Round)
            drawCircle(color, radius = 3f, center = Offset(10f, 10f), style = stroke)
            drawCircle(color, radius = 6.4f, center = Offset(10f, 10f), style = stroke)
        }
    }
}

/** 麦克风（白色实心，用于首页大按钮） */
@Composable
fun MicGlyph(color: Color = Color.White, modifier: Modifier = Modifier.size(38.dp)) {
    Canvas(modifier) {
        val s = size.minDimension / 24f
        scale(s, s, pivot = Offset.Zero) {
            val cap = StrokeCap.Round
            drawRoundRect(
                color = color,
                topLeft = Offset(9f, 3f),
                size = Size(6f, 12.2f),
                cornerRadius = CornerRadius(3.2f, 3.2f)
            )
            drawArc(
                color = color,
                startAngle = 0f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(5.6f, 5f),
                size = Size(12.8f, 12.8f),
                style = Stroke(1.9f, cap = cap)
            )
            drawLine(color, Offset(12f, 17.8f), Offset(12f, 21f), 1.9f, cap)
            drawLine(color, Offset(8.6f, 21f), Offset(15.4f, 21f), 1.9f, cap)
        }
    }
}

/** 摄像头权限图标 */
@Composable
fun CameraIcon(color: Color, modifier: Modifier = Modifier.size(16.dp)) {
    Canvas(modifier) {
        val s = size.minDimension / 24f
        scale(s, s, pivot = Offset.Zero) {
            val p = Path().apply {
                moveTo(3f, 8.5f)
                lineTo(6f, 8.5f)
                lineTo(8f, 6f)
                lineTo(16f, 6f)
                lineTo(18f, 8.5f)
                lineTo(21f, 8.5f)
                lineTo(21f, 18.5f)
                lineTo(3f, 18.5f)
                close()
            }
            drawPath(p, color, style = Stroke(1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawCircle(color, radius = 3.2f, center = Offset(12f, 13f), style = Stroke(1.6f))
        }
    }
}

/** 麦克风权限图标（线稿） */
@Composable
fun MicOutlineIcon(color: Color, modifier: Modifier = Modifier.size(16.dp)) {
    Canvas(modifier) {
        val s = size.minDimension / 24f
        scale(s, s, pivot = Offset.Zero) {
            val cap = StrokeCap.Round
            drawRoundRect(
                color = color,
                topLeft = Offset(9f, 3f),
                size = Size(6f, 10f),
                cornerRadius = CornerRadius(3f, 3f),
                style = Stroke(1.6f, cap = cap)
            )
            drawArc(
                color = color,
                startAngle = 0f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(5.5f, 4.5f),
                size = Size(13f, 13f),
                style = Stroke(1.6f, cap = cap)
            )
            drawLine(color, Offset(12f, 17.5f), Offset(12f, 21f), 1.6f, cap)
            drawLine(color, Offset(8.5f, 21f), Offset(15.5f, 21f), 1.6f, cap)
        }
    }
}

/** 定位图标 */
@Composable
fun LocationIcon(color: Color, modifier: Modifier = Modifier.size(16.dp), strokeWidth: Float = 1.6f) {
    Canvas(modifier) {
        val s = size.minDimension / 24f
        scale(s, s, pivot = Offset.Zero) {
            val p = Path().apply {
                moveTo(12f, 21f)
                cubicTo(16.5f, 17.4f, 19f, 14f, 19f, 10f)
                cubicTo(19f, 6.13f, 15.87f, 3f, 12f, 3f)
                cubicTo(8.13f, 3f, 5f, 6.13f, 5f, 10f)
                cubicTo(5f, 14f, 7.5f, 17.4f, 12f, 21f)
                close()
            }
            drawPath(p, color, style = Stroke(strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawCircle(color, radius = 2.4f, center = Offset(12f, 10f), style = Stroke(strokeWidth))
        }
    }
}

/** 重听 / 循环 */
@Composable
fun RepeatIcon(color: Color, modifier: Modifier = Modifier.size(18.dp)) {
    Canvas(modifier) {
        val s = size.minDimension / 24f
        scale(s, s, pivot = Offset.Zero) {
            val cap = StrokeCap.Round
            drawArc(
                color = color,
                startAngle = -60f,
                sweepAngle = 285f,
                useCenter = false,
                topLeft = Offset(4f, 4f),
                size = Size(16f, 16f),
                style = Stroke(1.8f, cap = cap)
            )
            drawLine(color, Offset(8.6f, 2.2f), Offset(8.6f, 6.4f), 1.8f, cap)
            drawLine(color, Offset(8.6f, 2.2f), Offset(12.8f, 2.2f), 1.8f, cap)
        }
    }
}

/** 下一句 */
@Composable
fun ArrowForwardIcon(color: Color, modifier: Modifier = Modifier.size(18.dp)) = LineIcon(color, modifier, viewBox = 24f, strokeWidth = 1.8f) {
    moveTo(5f, 12f)
    lineTo(18f, 12f)
    moveTo(12.5f, 6.5f)
    lineTo(19f, 12f)
    lineTo(12.5f, 17.5f)
}

@Composable
fun CloseIcon(color: Color, modifier: Modifier = Modifier.size(15.dp)) = LineIcon(color, modifier, viewBox = 24f, strokeWidth = 1.9f) {
    moveTo(6f, 6f)
    lineTo(18f, 18f)
    moveTo(18f, 6f)
    lineTo(6f, 18f)
}

@Composable
fun WarningIcon(color: Color, modifier: Modifier = Modifier.size(14.dp)) = LineIcon(color, modifier, viewBox = 24f, strokeWidth = 1.8f) {
    moveTo(12f, 3f)
    lineTo(22f, 21f)
    lineTo(2f, 21f)
    close()
    moveTo(12f, 9f)
    lineTo(12f, 15f)
    moveTo(12f, 18f)
    lineTo(12f, 18.6f)
}

@Composable
fun CheckIcon(color: Color, modifier: Modifier = Modifier.size(30.dp)) = LineIcon(color, modifier, viewBox = 24f, strokeWidth = 2.4f) {
    moveTo(4f, 12.5f)
    lineTo(9.5f, 18f)
    lineTo(20f, 6.5f)
}

@Composable
fun ChevronLeftIcon(color: Color, modifier: Modifier = Modifier.size(14.dp)) = LineIcon(color, modifier, viewBox = 24f, strokeWidth = 1.9f) {
    moveTo(15f, 5f)
    lineTo(8f, 12f)
    lineTo(15f, 19f)
}

/** 手环提示 */
@Composable
fun WatchIcon(color: Color, modifier: Modifier = Modifier.size(11.dp)) = LineIcon(color, modifier, viewBox = 24f, strokeWidth = 1.8f) {
    moveTo(8f, 7f)
    lineTo(8f, 3f)
    lineTo(16f, 3f)
    lineTo(16f, 7f)
    moveTo(8f, 17f)
    lineTo(8f, 21f)
    lineTo(16f, 21f)
    lineTo(16f, 17f)
    moveTo(8f, 7f)
    lineTo(16f, 7f)
    lineTo(16f, 17f)
    lineTo(8f, 17f)
    close()
    moveTo(12f, 10.5f)
    lineTo(12f, 13.5f)
}

/** 实景导航：直行箭头 */
@Composable
fun ArrowUpIcon(color: Color, modifier: Modifier = Modifier.size(24.dp)) = LineIcon(color, modifier, viewBox = 24f, strokeWidth = 2f) {
    moveTo(12f, 20f)
    lineTo(12f, 5f)
    moveTo(6f, 11.5f)
    lineTo(12f, 5.5f)
    lineTo(18f, 11.5f)
}

/** 实景导航：左转箭头 */
@Composable
fun ArrowLeftIcon(color: Color, modifier: Modifier = Modifier.size(24.dp)) = LineIcon(color, modifier, viewBox = 24f, strokeWidth = 2f) {
    moveTo(20f, 12f)
    lineTo(5f, 12f)
    moveTo(11.5f, 6f)
    lineTo(5f, 12f)
    lineTo(11.5f, 18f)
}

/** 实景导航：终点旗 */
@Composable
fun FlagIcon(color: Color, modifier: Modifier = Modifier.size(24.dp)) = LineIcon(color, modifier, viewBox = 24f, strokeWidth = 2f) {
    moveTo(8f, 21f)
    lineTo(8f, 3f)
    moveTo(4f, 7f)
    lineTo(12f, 7f)
    lineTo(11f, 11f)
    lineTo(12f, 15f)
    lineTo(4f, 15f)
}

/** 品牌标志：同心圆 */
@Composable
fun BrandMark(modifier: Modifier = Modifier.size(46.dp)) {
    Canvas(modifier) {
        val stroke = size.minDimension / 64f
        drawCircle(Color(0x2E2F6BFF), radius = 29f * stroke, style = Stroke(1.2f * stroke))
        drawCircle(Color(0xE62F6BFF), radius = 21f * stroke, style = Stroke(2f * stroke))
        drawCircle(Color(0xBF6B5CFF), radius = 12.5f * stroke, style = Stroke(2f * stroke))
        drawCircle(Color(0xFF0B1324), radius = 4.6f * stroke)
    }
}

/** 允许在 DrawScope 中按 viewBox 单位绘制文本的辅助 */
internal fun DrawScope.drawLabel(
    text: String,
    x: Float,
    y: Float,
    size: Float,
    color: Int,
    typeface: android.graphics.Typeface = android.graphics.Typeface.DEFAULT
) {
    val paint = android.graphics.Paint().apply {
        isAntiAlias = true
        textSize = size
        this.color = color
        this.typeface = typeface
    }
    drawContext.canvas.nativeCanvas.drawText(text, x, y, paint)
}
