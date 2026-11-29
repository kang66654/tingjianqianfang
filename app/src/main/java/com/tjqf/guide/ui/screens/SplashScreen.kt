package com.tjqf.guide.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tjqf.guide.ui.BackgroundKind
import com.tjqf.guide.ui.BrandMark
import com.tjqf.guide.ui.CameraIcon
import com.tjqf.guide.ui.LocationIcon
import com.tjqf.guide.ui.MicOutlineIcon
import com.tjqf.guide.ui.PageBackground
import com.tjqf.guide.ui.PrimaryButton
import com.tjqf.guide.ui.theme.Blue
import com.tjqf.guide.ui.theme.Blue2
import com.tjqf.guide.ui.theme.Green
import com.tjqf.guide.ui.theme.InkDeep
import com.tjqf.guide.ui.theme.Line
import com.tjqf.guide.ui.theme.Surface2
import com.tjqf.guide.ui.theme.Text2
import com.tjqf.guide.ui.theme.Text3

@Composable
fun SplashScreen(
    cameraGranted: Boolean,
    micGranted: Boolean,
    locationGranted: Boolean,
    onRequestAll: () -> Unit,
    onStart: () -> Unit
) {
    PageBackground(BackgroundKind.Splash) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 26.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(78.dp)
                    .shadow(
                        elevation = 22.dp,
                        shape = RoundedCornerShape(24.dp),
                        ambientColor = Blue.copy(alpha = 0.5f),
                        spotColor = Blue.copy(alpha = 0.5f)
                    )
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Blue.copy(alpha = 0.10f), Blue2.copy(alpha = 0.06f))
                        )
                    )
                    .border(1.dp, Blue.copy(alpha = 0.18f), RoundedCornerShape(24.dp)),
                contentAlignment = Alignment.Center
            ) {
                BrandMark(Modifier.size(46.dp))
            }

            Spacer(Modifier.height(22.dp))

            Text(
                text = "听见前方",
                fontSize = 32.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 4.sp,
                color = InkDeep
            )
            Text(
                text = "听 见 世 界 的 形 状",
                modifier = Modifier.padding(top = 6.dp),
                fontSize = 12.5.sp,
                letterSpacing = 2.4.sp,
                color = Text3
            )

            Text(
                text = buildAnnotatedString {
                    append("帮你")
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = InkDeep)) { append("看见") }
                    append("前方，帮你")
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = InkDeep)) { append("找到") }
                    append("东西，\n也带你")
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = InkDeep)) { append("走到") }
                    append("想去的地方。")
                },
                modifier = Modifier.padding(top = 16.dp),
                fontSize = 13.5.sp,
                lineHeight = 23.sp,
                color = Text2
            )

            Column(
                modifier = Modifier.padding(top = 24.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                PermissionRow(
                    title = "摄像头",
                    desc = "识别前方障碍物与物品",
                    granted = cameraGranted,
                    onClick = onRequestAll,
                    icon = { CameraIcon(Blue) }
                )
                PermissionRow(
                    title = "麦克风",
                    desc = "接收你的语音指令",
                    granted = micGranted,
                    onClick = onRequestAll,
                    icon = { MicOutlineIcon(Blue) }
                )
                PermissionRow(
                    title = "位置",
                    desc = "定位并规划步行路线",
                    granted = locationGranted,
                    onClick = onRequestAll,
                    icon = { LocationIcon(Blue) }
                )
            }

            PrimaryButton(
                text = "开始使用",
                onClick = onStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp)
            )

            Text(
                text = "本产品为辅助工具，不替代盲杖、导盲犬与真人引导。\n识别可能漏报，关键决策请保留人工兜底。",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp),
                fontSize = 10.sp,
                lineHeight = 16.5.sp,
                color = Text3,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    desc: String,
    granted: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Surface2)
            .border(1.dp, Line, RoundedCornerShape(14.dp))
            .clickable { if (!granted) onClick() }
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Blue.copy(alpha = 0.09f)),
            contentAlignment = Alignment.Center
        ) {
            icon()
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 11.dp)
        ) {
            Text(title, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = InkDeep)
            Text(
                desc,
                modifier = Modifier.padding(top = 1.dp),
                fontSize = 10.sp,
                color = Text3
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(5.dp)
                    .background(if (granted) Green else Text3, RoundedCornerShape(999.dp))
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = if (granted) "已开启" else "待授权",
                fontSize = 10.sp,
                color = if (granted) Green else Text3
            )
        }
    }
}
