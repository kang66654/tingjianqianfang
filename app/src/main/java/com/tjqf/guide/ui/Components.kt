package com.tjqf.guide.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tjqf.guide.core.detection.Detection
import com.tjqf.guide.ui.theme.Bg
import com.tjqf.guide.ui.theme.Blue
import com.tjqf.guide.ui.theme.Blue2
import com.tjqf.guide.ui.theme.ButtonGradient
import com.tjqf.guide.ui.theme.Green
import com.tjqf.guide.ui.theme.GreenDeep
import com.tjqf.guide.ui.theme.InkDeep
import com.tjqf.guide.ui.theme.Line
import com.tjqf.guide.ui.theme.Line2
import com.tjqf.guide.ui.theme.SurfaceWhite
import com.tjqf.guide.ui.theme.Text2
import com.tjqf.guide.ui.theme.Text3

/** 页面背景：与原型各屏的径向渐变/线性渐变一致 */
enum class BackgroundKind { Splash, Home, Settings, Plain }

@Composable
fun PageBackground(
    kind: BackgroundKind,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                when (kind) {
                    BackgroundKind.Splash -> {
                        drawRect(Brush.verticalGradient(listOf(Color(0xFFF8FAFF), Color.White)))
                        drawRect(
                            Brush.radialGradient(
                                listOf(Blue.copy(alpha = 0.14f), Color.Transparent),
                                center = Offset(size.width * 0.5f, -size.height * 0.08f),
                                radius = size.width * 1.2f
                            )
                        )
                        drawRect(
                            Brush.radialGradient(
                                listOf(Blue2.copy(alpha = 0.12f), Color.Transparent),
                                center = Offset(size.width * 0.92f, size.height * 1.1f),
                                radius = size.width * 0.9f
                            )
                        )
                    }

                    BackgroundKind.Home -> {
                        drawRect(Brush.verticalGradient(listOf(Color(0xFFFBFCFF), Color.White)))
                        drawRect(
                            Brush.radialGradient(
                                listOf(Blue.copy(alpha = 0.10f), Color.Transparent),
                                center = Offset(size.width * 0.5f, -size.height * 0.04f),
                                radius = size.width * 1.1f
                            )
                        )
                    }

                    BackgroundKind.Settings -> {
                        drawRect(Brush.verticalGradient(listOf(Color(0xFFF7F9FC), Color(0xFFF2F5FA))))
                    }

                    BackgroundKind.Plain -> drawRect(Bg)
                }
            },
        content = content
    )
}

/** 主按钮（渐变） */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 50.dp,
    radius: Dp = 16.dp,
    fontSize: Int = 14
) {
    val shape = RoundedCornerShape(radius)
    Box(
        modifier = modifier
            .shadow(
                elevation = 16.dp,
                shape = shape,
                ambientColor = Blue.copy(alpha = 0.35f),
                spotColor = Blue.copy(alpha = 0.55f)
            )
            .clip(shape)
            .background(Brush.linearGradient(ButtonGradient, Offset.Zero, Offset(620f, 80f)))
            .clickable(onClick = onClick)
            .height(height),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = fontSize.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp
        )
    }
}

/** 次按钮（白底描边） */
@Composable
fun GhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 50.dp,
    radius: Dp = 16.dp,
    fontSize: Int = 14
) {
    val shape = RoundedCornerShape(radius)
    Box(
        modifier = modifier
            .shadow(2.dp, shape, ambientColor = Color(0x14101828), spotColor = Color(0x14101828))
            .clip(shape)
            .background(SurfaceWhite)
            .border(1.dp, Line2, shape)
            .clickable(onClick = onClick)
            .height(height),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = Text2,
            fontSize = fontSize.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.4.sp
        )
    }
}

/** 玻璃卡片（白色半透明 + 细描边 + 阴影） */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    radius: Dp = 20.dp,
    padding: Dp = 14.dp,
    content: @Composable BoxScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(radius),
        color = SurfaceWhite.copy(alpha = 0.93f),
        border = BorderStroke(1.dp, Line),
        shadowElevation = 16.dp
    ) {
        Box(modifier = Modifier.padding(padding), content = content)
    }
}

/** 分段控件（慢/标准/快 这类） */
@Composable
fun SegmentedControl(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(Color(0xFFF2F5FA))
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEachIndexed { index, label ->
            val on = index == selected
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .then(
                        if (on) Modifier.shadow(
                            6.dp,
                            RoundedCornerShape(7.dp),
                            ambientColor = Blue.copy(alpha = 0.5f),
                            spotColor = Blue.copy(alpha = 0.5f)
                        ) else Modifier
                    )
                    .background(if (on) Blue else Color.Transparent, RoundedCornerShape(7.dp))
                    .clickable { onSelect(index) }
                    .defaultMinSize(minWidth = 32.dp)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    fontSize = 10.sp,
                    color = if (on) Color.White else Text3,
                    fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1
                )
            }
        }
    }
}

/** 开关 */
@Composable
fun SwitchPill(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 16.dp else 0.dp,
        animationSpec = tween(180),
        label = "switchThumb"
    )
    val track by animateColorAsState(
        targetValue = if (checked) Green else Color(0xFFD6DCE6),
        animationSpec = tween(180),
        label = "switchTrack"
    )
    Box(
        modifier = Modifier
            .size(38.dp, 22.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(track)
            .clickable { onCheckedChange(!checked) }
    ) {
        Box(
            modifier = Modifier
                .offset(x = 2.5.dp + thumbOffset, y = 2.5.dp)
                .shadow(1.dp, CircleShape)
                .size(17.dp)
                .background(SurfaceWhite, CircleShape)
        )
    }
}

/** 底部 Tab 栏 */
@Composable
fun TabBar(active: AppScreen, onSelect: (AppScreen) -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceWhite.copy(alpha = 0.96f))
    ) {
        Column(Modifier.navigationBarsPadding()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Line)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TabItem("首页", active == AppScreen.Home) { onSelect(AppScreen.Home) }
                TabItem("找物", active == AppScreen.Find) { onSelect(AppScreen.Find) }
                TabItem("导航", active == AppScreen.Nav) { onSelect(AppScreen.Nav) }
                TabItem("设置", active == AppScreen.Settings) { onSelect(AppScreen.Settings) }
            }
        }
    }
}

@Composable
private fun TabItem(label: String, active: Boolean, onClick: () -> Unit) {
    val tint = if (active) Blue else Text3
    Column(
        modifier = Modifier
            .width(60.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        when (label) {
            "首页" -> TabHomeIcon(tint)
            "找物" -> TabFindIcon(tint)
            "导航" -> TabNavIcon(tint)
            else -> TabSettingsIcon(tint)
        }
        Text(
            text = label,
            color = tint,
            fontSize = 9.5.sp,
            letterSpacing = 0.5.sp,
            maxLines = 1
        )
    }
}

/** 统一返回按钮：所有页面同一形状、尺寸与位置，方便低视力用户准确点击。 */
@Composable
fun PageBackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(46.dp)
            .shadow(
                10.dp,
                CircleShape,
                ambientColor = Color(0x1A1D2939),
                spotColor = Color(0x1A1D2939)
            )
            .clip(CircleShape)
            .background(SurfaceWhite.copy(alpha = 0.95f))
            .border(1.dp, Line, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        ChevronLeftIcon(InkDeep, Modifier.size(20.dp))
    }
}

/** 简易 Toast（白玻璃卡片） */
@Composable
fun ToastBar(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp),
        shape = RoundedCornerShape(14.dp),
        color = SurfaceWhite.copy(alpha = 0.97f),
        border = BorderStroke(1.dp, Line2),
        shadowElevation = 18.dp
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            fontSize = 12.sp,
            lineHeight = 19.sp,
            color = InkDeep
        )
    }
}

/** 检测框 + 标签（锁定时绿色高亮呼吸） */
@Composable
fun DetectionFrame(det: Detection, modifier: Modifier = Modifier) {
    val locked = det.locked
    val transition = rememberInfiniteTransition(label = "lock")
    val glow by transition.animateFloat(
        initialValue = 0.30f,
        targetValue = 0.52f,
        animationSpec = infiniteRepeatable(tween(1200), RepeatMode.Reverse),
        label = "lockGlow"
    )
    val shape = RoundedCornerShape(9.dp)
    val borderColor = if (locked) Green else Color(0x9EFFFFFF)

    Box(
        modifier = modifier
            .shadow(
                elevation = if (locked) 14.dp else 4.dp,
                shape = shape,
                clip = false,
                ambientColor = if (locked) Green.copy(alpha = glow) else Color(0x33101828),
                spotColor = if (locked) Green.copy(alpha = glow) else Color(0x33101828)
            )
            .border(if (locked) 1.8.dp else 1.3.dp, borderColor, shape)
    ) {
        Surface(
            modifier = Modifier
                .offset(y = (-18).dp)
                .align(Alignment.TopStart),
            shape = RoundedCornerShape(5.dp),
            color = if (locked) Green.copy(alpha = 0.96f) else SurfaceWhite.copy(alpha = 0.80f),
            border = if (locked) null else BorderStroke(1.dp, Line2),
            shadowElevation = 2.dp
        ) {
            Text(
                text = det.label,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                fontSize = 9.sp,
                lineHeight = 13.sp,
                color = if (locked) Color.White else InkDeep.copy(alpha = 0.9f),
                fontWeight = if (locked) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1
            )
        }
    }
}

/** 纯色小圆点 */
@Composable
fun Dot(color: Color, size: Dp = 5.dp, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(size)
            .background(color, CircleShape)
    )
}

/** 分组标题 */
@Composable
fun GroupLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(start = 2.dp, top = 13.dp, bottom = 7.dp),
        fontSize = 10.sp,
        letterSpacing = 1.6.sp,
        color = Color(0xFF6D7A8E)
    )
}

/** 仅供调试的网格背景，无实际使用 */
internal fun DrawScope.debugGrid() {
    val step = size.width / 8f
    var x = 0f
    while (x < size.width) {
        drawLine(Color(0x0A101828), Offset(x, 0f), Offset(x, size.height), 1f)
        x += step
    }
}

internal val InkGreen = GreenDeep
internal val AccentBlue2 = Blue2
