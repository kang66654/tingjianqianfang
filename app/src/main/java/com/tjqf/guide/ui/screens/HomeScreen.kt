package com.tjqf.guide.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tjqf.guide.ui.AppScreen
import com.tjqf.guide.ui.BackgroundKind
import com.tjqf.guide.ui.MicGlyph
import com.tjqf.guide.ui.PageBackground
import com.tjqf.guide.ui.TabBar
import com.tjqf.guide.ui.theme.Blue
import com.tjqf.guide.ui.theme.Green
import com.tjqf.guide.ui.theme.GreenDeep
import com.tjqf.guide.ui.theme.InkDeep
import com.tjqf.guide.ui.theme.Line
import com.tjqf.guide.ui.theme.LineSoft
import com.tjqf.guide.ui.theme.MicGradient
import com.tjqf.guide.ui.theme.MicListeningGradient
import com.tjqf.guide.ui.theme.SurfaceWhite
import com.tjqf.guide.ui.theme.Text2
import com.tjqf.guide.ui.theme.Text3
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    greeting: String,
    listening: Boolean,
    heardText: String?,
    places: List<String>,
    items: List<String>,
    availableItems: List<String>,
    onMicClick: () -> Unit,
    onPlaceClick: (String) -> Unit,
    onItemClick: (String) -> Unit,
    onAddPlace: (String) -> Boolean,
    onRemovePlace: (String) -> Unit,
    onAddItem: (String) -> Boolean,
    onRemoveItem: (String) -> Unit,
    onTab: (AppScreen) -> Unit
) {
    var showEditor by remember { mutableStateOf(false) }

    if (showEditor) {
        LibraryDialog(
            places = places,
            items = items,
            availableItems = availableItems,
            onDismiss = { showEditor = false },
            onAddPlace = onAddPlace,
            onRemovePlace = onRemovePlace,
            onAddItem = onAddItem,
            onRemoveItem = onRemoveItem
        )
    }

    PageBackground(BackgroundKind.Home) {
        Column(Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .statusBarsPadding()
                    .padding(top = 10.dp)
            ) {
                Column(Modifier.padding(horizontal = 22.dp)) {
                    Text(
                        text = greeting,
                        fontSize = 11.5.sp,
                        letterSpacing = 1.sp,
                        color = Text3
                    )
                    Text(
                        text = "需要去哪儿，\n或者找什么？",
                        modifier = Modifier.padding(top = 7.dp),
                        fontSize = 22.sp,
                        lineHeight = 30.8.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.3.sp,
                        color = InkDeep
                    )
                }

                // 麦克风放在剩余区域正中，盲人更容易一次点中
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    MicBlock(
                        listening = listening,
                        heardText = heardText,
                        onMicClick = onMicClick
                    )
                }
            }

            Column(Modifier.padding(horizontal = 22.dp)) {
                CommandSection(
                    places = places,
                    items = items,
                    onClickPlace = onPlaceClick,
                    onClickItem = onItemClick,
                    onEdit = { showEditor = true }
                )
            }
            Spacer(Modifier.height(14.dp))

            TabBar(active = AppScreen.Home, onSelect = onTab)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommandSection(
    places: List<String>,
    items: List<String>,
    onClickPlace: (String) -> Unit,
    onClickItem: (String) -> Unit,
    onEdit: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "常 用 指 令",
            modifier = Modifier.weight(1f),
            fontSize = 11.sp,
            letterSpacing = 1.sp,
            color = Text3
        )
        Text(
            text = "编辑",
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable(onClick = onEdit)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = Blue
        )
    }
    if (places.isEmpty() && items.isEmpty()) {
        Text(
            text = "还没有常用指令，点编辑添加地点或物品",
            modifier = Modifier.padding(top = 6.dp, start = 2.dp),
            fontSize = 11.5.sp,
            color = Text3
        )
    } else {
        FlowRow(
            modifier = Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            places.forEach { value ->
                LibraryChip(text = value, accent = Blue) { onClickPlace(value) }
            }
            items.forEach { value ->
                LibraryChip(text = value, accent = GreenDeep) { onClickItem(value) }
            }
        }
    }
}

@Composable
private fun LibraryChip(text: String, accent: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(accent.copy(alpha = 0.08f))
            .border(1.dp, accent.copy(alpha = 0.22f), RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(start = 13.dp, end = 15.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = "▸", fontSize = 9.sp, color = accent)
        Text(
            text = text,
            modifier = Modifier.padding(start = 6.dp),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = InkDeep,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryDialog(
    places: List<String>,
    items: List<String>,
    availableItems: List<String>,
    onDismiss: () -> Unit,
    onAddPlace: (String) -> Boolean,
    onRemovePlace: (String) -> Unit,
    onAddItem: (String) -> Boolean,
    onRemoveItem: (String) -> Unit
) {
    var draft by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceWhite,
        title = {
            Text(
                text = "编辑常用指令",
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
                color = InkDeep
            )
        },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                Text(
                    text = "点一下即可执行。地点用于导航，物品用于寻找，全部只保存在本机。",
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                    color = Text2
                )

                SectionTitle("地 点")
                if (places.isEmpty()) {
                    Text("尚未添加", modifier = Modifier.padding(vertical = 8.dp), fontSize = 12.sp, color = Text3)
                }
                places.forEach { value ->
                    LibraryEditRow(value = value, onRemove = { onRemovePlace(value) })
                }

                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it; error = "" },
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 14.sp, color = InkDeep),
                    cursorBrush = SolidColor(Blue),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFF2F5FA))
                        .border(1.dp, LineSoft, RoundedCornerShape(10.dp))
                        .padding(horizontal = 11.dp, vertical = 11.dp)
                )
                if (draft.isEmpty()) {
                    Text(
                        text = "例如：图书馆、三号教学楼、宿舍",
                        modifier = Modifier.padding(top = 6.dp),
                        fontSize = 10.sp,
                        color = Text3
                    )
                }
                if (error.isNotEmpty()) {
                    Text(
                        text = error,
                        modifier = Modifier.padding(top = 4.dp),
                        fontSize = 10.5.sp,
                        color = Color(0xFFD92D20)
                    )
                }
                TextButton(onClick = {
                    if (onAddPlace(draft)) {
                        draft = ""
                    } else {
                        error = "请输入至少两个字，且不能与现有地点重复"
                    }
                }) { Text("添加地点", color = Blue) }

                SectionTitle("物 品")
                if (items.isEmpty()) {
                    Text("尚未添加", modifier = Modifier.padding(vertical = 8.dp), fontSize = 12.sp, color = Text3)
                }
                items.forEach { value ->
                    LibraryEditRow(value = value, onRemove = { onRemoveItem(value) })
                }

                if (availableItems.isNotEmpty()) {
                    Text(
                        text = "可添加",
                        modifier = Modifier.padding(top = 12.dp),
                        fontSize = 10.5.sp,
                        letterSpacing = 1.sp,
                        color = Text3
                    )
                    FlowRow(
                        modifier = Modifier.padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        availableItems.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Green.copy(alpha = 0.09f))
                                    .border(1.dp, Green.copy(alpha = 0.25f), RoundedCornerShape(999.dp))
                                    .clickable { onAddItem(item) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(text = "＋", fontSize = 10.sp, color = GreenDeep)
                                Text(
                                    text = item,
                                    modifier = Modifier.padding(start = 5.dp),
                                    fontSize = 12.sp,
                                    color = InkDeep
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        }
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(top = 14.dp, bottom = 2.dp),
        fontSize = 11.sp,
        letterSpacing = 1.2.sp,
        fontWeight = FontWeight.Bold,
        color = Text2
    )
}

@Composable
private fun LibraryEditRow(value: String, onRemove: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 7.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFFF6F8FC))
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = InkDeep
        )
        Text(
            text = "删除",
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onRemove)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xFFD92D20)
        )
    }
}

@Composable
private fun MicBlock(
    listening: Boolean,
    heardText: String?,
    onMicClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(160.dp),
            contentAlignment = Alignment.Center
        ) {
            val transition = rememberInfiniteTransition(label = "rings")
            val ring1 by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(3000, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "ring1"
            )
            val ring2 by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(3000, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                    initialStartOffset = StartOffset(1500)
                ),
                label = "ring2"
            )

            Canvas(Modifier.fillMaxSize()) {
                val maxR = size.minDimension / 2f
                listOf(ring1, ring2).forEach { p ->
                    val radius = maxR * (0.86f + 0.32f * p)
                    drawCircle(
                        color = Blue.copy(alpha = 0.22f * (1f - p)),
                        radius = radius,
                        style = Stroke(width = 1.dp.toPx())
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(124.dp)
                    .shadow(
                        elevation = 22.dp,
                        shape = CircleShape,
                        ambientColor = if (listening) Color(0xFFF04438).copy(alpha = 0.5f)
                        else Blue.copy(alpha = 0.5f),
                        spotColor = if (listening) Color(0xFFF04438).copy(alpha = 0.55f)
                        else Blue.copy(alpha = 0.55f)
                    )
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            colors = if (listening) MicListeningGradient else MicGradient,
                            start = Offset.Zero,
                            end = Offset(160f, 160f)
                        )
                    )
                    .clickable(onClick = onMicClick),
                contentAlignment = Alignment.Center
            ) {
                MicGlyph(modifier = Modifier.size(44.dp))
            }
        }

        val listened = heardText
        var typed by remember { mutableStateOf("") }
        LaunchedEffect(listened) {
            typed = ""
            if (listened != null) {
                repeat(listened.length) { index ->
                    typed = listened.substring(0, index + 1)
                    delay(52)
                }
            }
        }

        val stateText = when {
            listened != null -> buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Blue)) { append("“") }
                append(typed)
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Blue)) { append("”") }
            }

            listening -> buildAnnotatedString {
                append("正在听… ")
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Blue)) { append("请说") }
            }

            else -> buildAnnotatedString { append("点一下麦克风，说出你要去的地方或要找的东西") }
        }

        Text(
            text = stateText,
            modifier = Modifier
                .padding(top = 16.dp, start = 24.dp, end = 24.dp)
                .height(20.dp),
            fontSize = 12.5.sp,
            letterSpacing = 0.3.sp,
            color = Text2,
            maxLines = 1
        )

        WaveBars(visible = listening, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun WaveBars(visible: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavePhase"
    )

    Canvas(modifier.size(31.dp, 20.dp)) {
        if (!visible) return@Canvas
        val barWidth = 3.dp.toPx()
        val gap = 4.dp.toPx()
        repeat(5) { index ->
            val t = ((phase + index * 0.12f) % 1f)
            val k = if (t < 0.5f) t * 2f else (1f - t) * 2f
            val barHeight = (6f + 13f * k) * density
            val left = index * (barWidth + gap)
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(Color(0xFF8FB4FF), Blue)),
                topLeft = Offset(left, size.height - barHeight),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}
