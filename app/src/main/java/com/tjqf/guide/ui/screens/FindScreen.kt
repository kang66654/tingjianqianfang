package com.tjqf.guide.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.graphics.Bitmap
import com.tjqf.guide.core.CameraPreview
import com.tjqf.guide.core.detection.Detection
import com.tjqf.guide.ui.ArrowForwardIcon
import com.tjqf.guide.ui.DetectionFrame
import com.tjqf.guide.ui.PageBackButton
import com.tjqf.guide.ui.RepeatIcon
import com.tjqf.guide.ui.theme.Blue
import com.tjqf.guide.ui.theme.ButtonGradient
import com.tjqf.guide.ui.theme.Green
import com.tjqf.guide.ui.theme.GreenDeep
import com.tjqf.guide.ui.theme.InkDeep
import com.tjqf.guide.ui.theme.Line
import com.tjqf.guide.ui.theme.SurfaceWhite
import com.tjqf.guide.ui.theme.Text2

@Composable
fun FindScreen(
    cameraGranted: Boolean,
    onRequestCamera: () -> Unit,
    detections: List<Detection>,
    sourceAspect: Float,
    onFrame: (Bitmap, Int) -> Unit,
    onCameraInfo: (Float) -> Unit,
    targetLabel: String,
    lockedLabel: String,
    targetCount: Int,
    selected: Boolean,
    direction: String,
    emphasis: String,
    sub: String,
    found: Boolean,
    onSpeak: (Detection) -> Unit,
    onLock: (Detection) -> Unit,
    onBack: () -> Unit,
    onRepeat: () -> Unit,
    onNext: () -> Unit,
    statusLabel: String = ""
) {
    Box(Modifier.fillMaxSize()) {
        CameraPreview(
            hasPermission = cameraGranted,
            onRequestPermission = onRequestCamera,
            modifier = Modifier.fillMaxSize(),
            onFrame = onFrame,
            onCameraInfo = onCameraInfo
        )

        // 单击物体听名字，双击锁定并开始引导（未命中检测框时用画面里最大的物体）
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(detections, sourceAspect) {
                    fun hitAt(offset: Offset): Detection? {
                        if (detections.isEmpty()) return null
                        val vw = size.width.toFloat()
                        val vh = size.height.toFloat()
                        val aspect = if (sourceAspect > 0.05f) sourceAspect else 0.75f
                        val k = maxOf(vw / aspect, vh)
                        val drawW = aspect * k
                        val drawH = k
                        val offX = (vw - drawW) / 2f
                        val offY = (vh - drawH) / 2f

                        fun left(d: Detection) = d.left * drawW + offX
                        fun top(d: Detection) = d.top * drawH + offY
                        fun width(d: Detection) = d.width * drawW
                        fun height(d: Detection) = d.height * drawH

                        val hit = detections.firstOrNull { d ->
                            offset.x in left(d)..(left(d) + width(d)) &&
                                offset.y in top(d)..(top(d) + height(d))
                        }
                        return hit ?: detections.maxByOrNull { it.width * it.height }
                    }

                    // 单击播报名字；700ms 内再次点同一个物体视为双击锁定（比系统 300ms 更宽容）
                    var lastTapAt = 0L
                    var lastLabel = ""
                    detectTapGestures { offset ->
                        val det = hitAt(offset) ?: return@detectTapGestures
                        val now = android.os.SystemClock.uptimeMillis()
                        if (now - lastTapAt <= 700L && det.label == lastLabel) {
                            lastTapAt = 0L
                            lastLabel = ""
                            onLock(det)
                        } else {
                            lastTapAt = now
                            lastLabel = det.label
                            onSpeak(det)
                        }
                    }
                }
        )

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val w = maxWidth
            val h = maxHeight

            // 把相机帧坐标映射到 FILL_CENTER 预览上（预览会被裁掉一部分）
            val viewW = w.value
            val viewH = h.value
            val aspect = if (sourceAspect > 0.05f) sourceAspect else 0.75f
            val fillScale = maxOf(viewW / aspect, viewH)
            val drawW = aspect * fillScale
            val drawH = fillScale
            val offX = (viewW - drawW) / 2f
            val offY = (viewH - drawH) / 2f
            fun mapX(n: Float) = (n * drawW + offX) / viewW
            fun mapY(n: Float) = (n * drawH + offY) / viewH

            detections.forEach { det ->
                val l = mapX(det.left)
                val t = mapY(det.top)
                val r = mapX(det.left + det.width)
                val b = mapY(det.top + det.height)
                Box(
                    modifier = Modifier
                        .offset(x = w * l, y = h * t)
                        .size(width = w * (r - l), height = h * (b - t))
                ) {
                    val highlight = lockedLabel.isNotBlank() && det.label == lockedLabel
                    DetectionFrame(
                        if (highlight) det.copy(locked = true) else det,
                        Modifier.fillMaxSize()
                    )
                }
            }

            // 顶部信息
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 18.dp, end = 18.dp, top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    PageBackButton(onClick = onBack)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = when {
                                targetLabel.isBlank() -> "未 指 定 目 标"
                                selected -> "已 锁 定 目 标"
                                else -> "正 在 寻 找"
                            },
                            fontSize = 9.5.sp,
                            letterSpacing = 1.6.sp,
                            color = InkDeep
                        )
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = targetLabel.ifBlank { "等待目标" },
                                modifier = Modifier.padding(top = 2.dp),
                                fontSize = 19.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.4.sp,
                                color = Color(0xFFD92D20)
                            )
                            Text(
                                text = when {
                                    targetLabel.isBlank() -> "请说出要找的东西"
                                    selected -> "已锁定"
                                    targetCount > 0 -> "目标 $targetCount 个"
                                    else -> "未发现"
                                },
                                modifier = Modifier.padding(start = 5.dp, bottom = 2.dp),
                                fontSize = 11.sp,
                                color = InkDeep
                            )
                        }
                    }
                }
                LiveTag(statusLabel.ifBlank { "实时识别" })
            }

            // 找到提示
            AnimatedVisibility(
                visible = found,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = h * 0.42f - 42.dp),
                enter = fadeIn(tween(300)) + scaleIn(tween(300), initialScale = 0.9f),
                exit = fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.9f)
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = SurfaceWhite.copy(alpha = 0.96f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Green.copy(alpha = 0.4f)),
                    shadowElevation = 18.dp
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 13.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "已 找 到 $targetLabel",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.sp,
                            color = GreenDeep
                        )
                        Text(
                            text = "就在手边 · 伸手即可拿到",
                            modifier = Modifier.padding(top = 3.dp),
                            fontSize = 10.sp,
                            color = Text2
                        )
                    }
                }
            }

            // 底部引导卡片
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                shape = RoundedCornerShape(20.dp),
                color = SurfaceWhite.copy(alpha = 0.93f),
                border = androidx.compose.foundation.BorderStroke(1.dp, Line),
                shadowElevation = 18.dp
            ) {
                Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AnimatedContent(
                            targetState = "$direction|$emphasis|$sub",
                            modifier = Modifier.weight(1f),
                            transitionSpec = {
                                (fadeIn(tween(280)) + slideInVertically(tween(280)) { it / 6 }) togetherWith
                                    fadeOut(tween(120))
                            },
                            label = "guide"
                        ) { key ->
                            val parts = key.split("|")
                            Column {
                                Text(
                                    text = buildAnnotatedString {
                                        append(parts.getOrElse(0) { "" })
                                        withStyle(
                                            SpanStyle(
                                                fontStyle = androidx.compose.ui.text.font.FontStyle.Normal,
                                                color = Green
                                            )
                                        ) { append(parts.getOrElse(1) { "" }) }
                                    },
                                    fontSize = 20.sp,
                                    lineHeight = 25.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.4.sp,
                                    color = InkDeep
                                )
                                Text(
                                    text = parts.getOrElse(2) { "" },
                                    modifier = Modifier.padding(top = 4.dp),
                                    fontSize = 11.5.sp,
                                    lineHeight = 17.sp,
                                    color = Text2
                                )
                            }
                        }

                        RoundButton(onClick = onRepeat) {
                            RepeatIcon(Color(0xFF475467), Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        RoundButton(onClick = onNext, primary = true) {
                            ArrowForwardIcon(Color.White, Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveTag(text: String) {
    val transition = rememberInfiniteTransition(label = "live")
    val alpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "blink"
    )
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Green.copy(alpha = 0.10f))
            .border(1.dp, Green.copy(alpha = 0.32f), RoundedCornerShape(999.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(4.dp)
                .background(Green.copy(alpha = alpha), CircleShape)
        )
        Text(
            text = text,
            modifier = Modifier.padding(start = 5.dp),
            fontSize = 9.sp,
            color = GreenDeep
        )
    }
}

@Composable
private fun RoundButton(
    onClick: () -> Unit,
    primary: Boolean = false,
    content: @Composable () -> Unit
) {
    val shape = CircleShape
    Box(
        modifier = Modifier
            .size(44.dp)
            .then(
                if (primary) Modifier.shadow(
                    10.dp,
                    shape,
                    ambientColor = Blue.copy(alpha = 0.55f),
                    spotColor = Blue.copy(alpha = 0.55f)
                ) else Modifier
            )
            .clip(shape)
            .background(
                if (primary) Brush.linearGradient(ButtonGradient)
                else Brush.linearGradient(listOf(Color(0xFFF2F5FA), Color(0xFFF2F5FA)))
            )
            .border(
                1.dp,
                if (primary) Color.Transparent else Line,
                shape
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
