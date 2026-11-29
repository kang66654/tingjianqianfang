package com.tjqf.guide.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tjqf.guide.core.CameraPreview
import com.tjqf.guide.core.detection.Detection
import com.tjqf.guide.core.nav.NavArrow
import com.tjqf.guide.core.nav.NavRoute
import com.tjqf.guide.core.nav.PoiCandidate
import com.tjqf.guide.ui.ArrowLeftIcon
import com.tjqf.guide.ui.ArrowUpIcon
import com.tjqf.guide.ui.CheckIcon
import com.tjqf.guide.ui.CloseIcon
import com.tjqf.guide.ui.DetectionFrame
import com.tjqf.guide.ui.FlagIcon
import com.tjqf.guide.ui.LocationIcon
import com.tjqf.guide.ui.PageBackButton
import com.tjqf.guide.ui.PrimaryButton
import com.tjqf.guide.ui.WarningIcon
import com.tjqf.guide.ui.components.AmapMapView
import com.tjqf.guide.ui.drawLabel
import com.tjqf.guide.ui.theme.Blue
import com.tjqf.guide.ui.theme.Green
import com.tjqf.guide.ui.theme.GreenDeep
import com.tjqf.guide.ui.theme.InkDeep
import com.tjqf.guide.ui.theme.Line
import com.tjqf.guide.ui.theme.MapBlock
import com.tjqf.guide.ui.theme.MapGround
import com.tjqf.guide.ui.theme.MapPark
import com.tjqf.guide.ui.theme.MapRoad
import com.tjqf.guide.ui.theme.MapRoadLine
import com.tjqf.guide.ui.theme.MapTree
import com.tjqf.guide.ui.theme.MapWater
import com.tjqf.guide.ui.theme.MapWaterLine
import com.tjqf.guide.ui.theme.Orange
import com.tjqf.guide.ui.theme.Red
import com.tjqf.guide.ui.theme.RedDeep
import com.tjqf.guide.ui.theme.SurfaceWhite
import com.tjqf.guide.ui.theme.Surface2
import com.tjqf.guide.ui.theme.Text2
import com.tjqf.guide.ui.theme.Text3
import com.tjqf.guide.ui.theme.TextMuted
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlin.math.max

@Composable
fun NavScreen(
    cameraGranted: Boolean,
    onRequestCamera: () -> Unit,
    route: NavRoute,
    live: Boolean,
    stepIndex: Int,
    arrived: Boolean,
    planning: Boolean = false,
    liveInstruction: String = "",
    liveRemainMeters: Int = -1,
    detecting: Boolean = false,
    detections: List<Detection> = emptyList(),
    sourceAspect: Float = 0.75f,
    obstacle: String = "",
    candidates: List<PoiCandidate> = emptyList(),
    onFrame: (Bitmap, Int) -> Unit = { _, _ -> },
    onCameraInfo: (Float) -> Unit = {},
    onStart: (String) -> Unit,
    onSearchDestination: (String) -> Unit = {},
    onSelectCandidate: (PoiCandidate) -> Unit = {},
    onVoiceInput: () -> Unit = {},
    onLongPressFeedback: () -> Unit = {},
    onBack: () -> Unit = {},
    onEnd: () -> Unit
) {
    var query by remember { mutableStateOf("") }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            // 始终使用真实地图；未选择目的地时以当前位置为中心
            AmapMapView(
                route = route,
                candidates = candidates,
                modifier = Modifier.fillMaxSize()
            )

            // 左上角返回（与其余页面统一的返回按钮）
            PageBackButton(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = 16.dp, top = 4.dp),
                onClick = onBack
            )

            // 底部：目的地信息 + 输入框 + 开始导航（多候选时换成候选列表）
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 14.dp, vertical = 16.dp)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = SurfaceWhite.copy(alpha = 0.96f),
                border = BorderStroke(1.dp, Line),
                shadowElevation = 22.dp
            ) {
                Column(Modifier.padding(15.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Orange.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center
                        ) {
                            LocationIcon(Orange, Modifier.size(14.dp), strokeWidth = 1.7f)
                        }
                        Column(
                            Modifier
                                .weight(1f)
                                .padding(start = 9.dp)
                        ) {
                            Text(
                                text = when {
                                    candidates.isNotEmpty() -> "找到 ${candidates.size} 个相似地点"
                                    else -> route.destination.ifBlank { "未选择目的地" }
                                },
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (route.destination.isBlank() && candidates.isEmpty()) Text2 else InkDeep,
                                maxLines = 1
                            )
                            Text(
                                text = when {
                                    candidates.isNotEmpty() -> "上下滑动查看全部，点按或说“第几个”"
                                    route.destination.isBlank() -> "输入或长按说话，告诉我你要去哪"
                                    planning -> "正在连接高德规划步行路线…"
                                    else -> "高德步行路线"
                                },
                                modifier = Modifier.padding(top = 1.dp),
                                fontSize = 9.5.sp,
                                color = Text2,
                                maxLines = 1
                            )
                        }
                        if (route.destination.isNotBlank() && candidates.isEmpty()) {
                            Text(
                                text = buildAnnotatedString {
                                    withStyle(
                                        SpanStyle(
                                            fontSize = 17.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = InkDeep
                                        )
                                    ) { append("${route.distanceMeters}") }
                                    append(" 米 ")
                                    withStyle(
                                        SpanStyle(
                                            fontSize = 17.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = InkDeep
                                        )
                                    ) { append("${route.minutes}") }
                                    append(" 分钟")
                                },
                                fontSize = 10.sp,
                                color = TextMuted
                            )
                        }
                    }

                    if (candidates.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .padding(top = 9.dp)
                                .heightIn(max = 360.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            candidates.forEachIndexed { index, candidate ->
                                CandidateRow(
                                    index = index,
                                    candidate = candidate,
                                    onClick = { onSelectCandidate(candidate) }
                                )
                            }
                            Text(
                                text = "都不是？重新说一次目的地",
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(onClick = onVoiceInput)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                fontSize = 11.sp,
                                color = Blue
                            )
                        }
                    } else {
                        DestinationInput(
                            value = query,
                            onValueChange = { query = it },
                            onSearch = {
                                onSearchDestination(it)
                                query = ""
                            },
                            onVoiceInput = onVoiceInput,
                            onLongPressFeedback = onLongPressFeedback,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 11.dp)
                        )

                        PrimaryButton(
                            text = "开始导航",
                            onClick = {
                                onStart(query)
                                query = ""
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 11.dp),
                            height = 48.dp,
                            radius = 14.dp,
                            fontSize = 13
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = live,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(tween(400)),
            exit = fadeOut(tween(300))
        ) {
            LiveNavigation(
                cameraGranted = cameraGranted,
                onRequestCamera = onRequestCamera,
                route = route,
                stepIndex = stepIndex,
                arrived = arrived,
                liveInstruction = liveInstruction,
                liveRemainMeters = liveRemainMeters,
                detecting = detecting,
                detections = detections,
                sourceAspect = sourceAspect,
                obstacle = obstacle,
                onFrame = onFrame,
                onCameraInfo = onCameraInfo,
                onEnd = onEnd
            )
        }
    }
}

/** 目的地输入框：可键盘输入；长按任意位置直接语音输入，并放大 + 震动反馈 */
@Composable
private fun DestinationInput(
    value: String,
    onValueChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    onVoiceInput: () -> Unit,
    onLongPressFeedback: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    var active by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (active) 1.05f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "inputScale"
    )
    val lift by animateFloatAsState(
        targetValue = if (active) 9f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "inputLift"
    )
    // 长按时蓝色光晕循环闪烁（只在长按期间运行动画）
    val glowAlpha = if (active) {
        val transition = rememberInfiniteTransition(label = "inputGlow")
        val value by transition.animateFloat(
            initialValue = 0.15f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(600, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "glowAlpha"
        )
        value
    } else {
        0f
    }
    LaunchedEffect(active) {
        if (active) {
            delay(3200)
            active = false
        }
    }

    Row(
        modifier = modifier
            .height(46.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationY = -lift.dp.toPx()
            }
            .shadow(
                elevation = if (active) 16.dp else 0.dp,
                shape = RoundedCornerShape(14.dp),
                ambientColor = Blue.copy(alpha = 0.55f * glowAlpha),
                spotColor = Blue.copy(alpha = 0.75f * glowAlpha)
            )
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) Blue.copy(alpha = 0.08f) else Surface2)
            .border(
                width = if (active) 1.6.dp else 1.dp,
                color = if (active) Blue.copy(alpha = 0.30f + 0.70f * glowAlpha) else Line,
                shape = RoundedCornerShape(14.dp)
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                // 在 Initial 阶段截获按下事件：短按才聚焦输入框弹键盘，长按直接语音，避免长按时键盘闪现
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        down.consume()
                        val longPressed = try {
                            withTimeout(viewConfiguration.longPressTimeoutMillis) {
                                waitForUpOrCancellation(pass = PointerEventPass.Initial)
                                false
                            }
                        } catch (_: PointerEventTimeoutCancellationException) {
                            true
                        }
                        if (longPressed) {
                            active = true
                            onLongPressFeedback()
                            focusManager.clearFocus()
                            keyboard?.hide()
                            onVoiceInput()
                            waitForUpOrCancellation(pass = PointerEventPass.Initial)
                        } else {
                            focusRequester.requestFocus()
                        }
                    }
                }
        ) {
            if (value.isEmpty()) {
                Text(
                    text = if (active) "正在听，请说出目的地…" else "输入目的地，或长按说话",
                    fontSize = 11.5.sp,
                    color = if (active) Blue else TextMuted
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(fontSize = 12.sp, color = InkDeep, fontWeight = FontWeight.Medium),
                cursorBrush = SolidColor(Blue),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        val q = value.trim()
                        if (q.isNotEmpty()) onSearch(q)
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
            )
        }
    }
}

/** 候选目的地：大点击区域，序号 + 名称 + 距离 */
@Composable
private fun CandidateRow(
    index: Int,
    candidate: PoiCandidate,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Surface2)
            .border(1.dp, Line, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(Blue.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "${index + 1}",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = Blue
            )
        }
        Column(
            Modifier
                .weight(1f)
                .padding(start = 10.dp)
        ) {
            Text(
                text = candidate.name,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = InkDeep,
                maxLines = 1
            )
            Text(
                text = candidate.address ?: "距你 ${candidate.distanceMeters} 米",
                modifier = Modifier.padding(top = 1.dp),
                fontSize = 9.5.sp,
                color = Text3,
                maxLines = 1
            )
        }
        Text(
            text = "${candidate.distanceMeters} 米",
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = Text2
        )
    }
}

/* ---------------- 实景导航 ---------------- */

@Composable
private fun LiveNavigation(
    cameraGranted: Boolean,
    onRequestCamera: () -> Unit,
    route: NavRoute,
    stepIndex: Int,
    arrived: Boolean,
    liveInstruction: String,
    liveRemainMeters: Int,
    detecting: Boolean,
    detections: List<Detection>,
    sourceAspect: Float,
    obstacle: String,
    onFrame: (Bitmap, Int) -> Unit,
    onCameraInfo: (Float) -> Unit,
    onEnd: () -> Unit
) {
    val step = route.steps.getOrNull(stepIndex)
        ?: route.steps.firstOrNull()
        ?: com.tjqf.guide.core.nav.NavStep("直行", 0, "直行", NavArrow.Up)
    val instruction = liveInstruction.ifBlank { step.action }
    val remainMeters = if (liveRemainMeters >= 0) liveRemainMeters else step.remainMeters

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        CameraPreview(
            hasPermission = cameraGranted,
            onRequestPermission = onRequestCamera,
            modifier = Modifier.fillMaxSize(),
            onFrame = if (detecting) onFrame else null,
            onCameraInfo = onCameraInfo
        )

        // 检测框（与找物页同一套 FILL_CENTER 映射）
        if (detections.isNotEmpty()) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val w = maxWidth
                val h = maxHeight
                val aspect = if (sourceAspect > 0.05f) sourceAspect else 0.75f
                val vw = constraints.maxWidth.toFloat()
                val vh = constraints.maxHeight.toFloat()
                val k = maxOf(vw / aspect, vh)
                val drawW = aspect * k
                val drawH = k
                val offX = (vw - drawW) / 2f
                val offY = (vh - drawH) / 2f

                detections.forEach { det ->
                    val leftPx = det.left * drawW + offX
                    val topPx = det.top * drawH + offY
                    val boxW = det.width * drawW
                    val boxH = det.height * drawH
                    if (boxW > 0f && boxH > 0f) {
                        Box(
                            modifier = Modifier
                                .offset(
                                    x = with(androidx.compose.ui.platform.LocalDensity.current) {
                                        leftPx.toDp()
                                    },
                                    y = with(androidx.compose.ui.platform.LocalDensity.current) {
                                        topPx.toDp()
                                    }
                                )
                                .size(
                                    width = with(androidx.compose.ui.platform.LocalDensity.current) {
                                        boxW.toDp()
                                    },
                                    height = with(androidx.compose.ui.platform.LocalDensity.current) {
                                        boxH.toDp()
                                    }
                                )
                        ) {
                            DetectionFrame(det, Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }

        // 顶部：目的地 + 距离 + 转弯指令
        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = SurfaceWhite.copy(alpha = 0.94f),
            border = BorderStroke(1.dp, Line),
            shadowElevation = 12.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(Blue.copy(alpha = 0.09f))
                        .border(1.dp, Blue.copy(alpha = 0.22f), RoundedCornerShape(13.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    when (step.arrow) {
                        NavArrow.Up -> ArrowUpIcon(Blue, Modifier.size(23.dp))
                        NavArrow.Left -> ArrowLeftIcon(Blue, Modifier.size(23.dp))
                        NavArrow.Right -> ArrowLeftIcon(
                            Blue,
                            Modifier
                                .size(23.dp)
                                .rotate(180f)
                        )
                        NavArrow.Flag -> FlagIcon(Blue, Modifier.size(23.dp))
                    }
                }
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = 11.dp)
                ) {
                    Text(
                        text = instruction,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.2.sp,
                        color = InkDeep,
                        maxLines = 1
                    )
                    Text(
                        text = "剩余 $remainMeters 米 · ${route.destination}",
                        modifier = Modifier.padding(top = 2.dp),
                        fontSize = 10.sp,
                        color = Text2,
                        maxLines = 1
                    )
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFF2F5FA))
                        .clickable(onClick = onEnd),
                    contentAlignment = Alignment.Center
                ) {
                    CloseIcon(Text2, Modifier.size(15.dp))
                }
            }
        }

        // 障碍提醒（来自实时检测）
        if (obstacle.isNotBlank()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp)
                    .padding(top = 92.dp),
                shape = RoundedCornerShape(12.dp),
                color = Color(0xF5FFF1F0),
                border = BorderStroke(1.dp, Red.copy(alpha = 0.30f)),
                shadowElevation = 8.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WarningIcon(Red, Modifier.size(14.dp))
                    Text(
                        text = obstacle,
                        modifier = Modifier.padding(start = 8.dp),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = RedDeep
                    )
                }
            }
        }

        if (!detecting) {
            Text(
                text = "正在启动识别…",
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 26.dp),
                fontSize = 10.sp,
                color = Color(0xCCFFFFFF)
            )
        }

        if (arrived) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(SurfaceWhite.copy(alpha = 0.94f)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 30.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(66.dp)
                            .shadow(
                                24.dp,
                                CircleShape,
                                ambientColor = Green.copy(alpha = 0.4f),
                                spotColor = Green.copy(alpha = 0.4f)
                            )
                            .clip(CircleShape)
                            .background(Green.copy(alpha = 0.10f))
                            .border(1.dp, Green.copy(alpha = 0.35f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        CheckIcon(Green, Modifier.size(30.dp))
                    }
                    Text(
                        text = "已 到 达 ${route.destination}",
                        modifier = Modifier.padding(top = 18.dp),
                        fontSize = 21.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.5.sp,
                        color = InkDeep
                    )
                    Text(
                        text = "目的地就在前方，注意脚下。",
                        modifier = Modifier.padding(top = 7.dp),
                        fontSize = 12.sp,
                        lineHeight = 20.sp,
                        color = Text2,
                        textAlign = TextAlign.Center
                    )
                    PrimaryButton(
                        text = "完成",
                        onClick = onEnd,
                        modifier = Modifier
                            .padding(top = 22.dp)
                            .width(170.dp),
                        height = 46.dp
                    )
                }
            }
        }
    }
}
