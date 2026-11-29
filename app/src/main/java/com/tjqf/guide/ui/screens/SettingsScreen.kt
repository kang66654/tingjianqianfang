package com.tjqf.guide.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tjqf.guide.BuildConfig
import com.tjqf.guide.core.AppSettings
import com.tjqf.guide.ui.AppScreen
import com.tjqf.guide.ui.BackgroundKind
import com.tjqf.guide.ui.PageBackButton
import com.tjqf.guide.ui.PageBackground
import com.tjqf.guide.ui.SegmentedControl
import com.tjqf.guide.ui.SwitchPill
import com.tjqf.guide.ui.TabBar
import com.tjqf.guide.ui.theme.Blue
import com.tjqf.guide.ui.theme.InkDeep
import com.tjqf.guide.ui.theme.Line
import com.tjqf.guide.ui.theme.LineSoft
import com.tjqf.guide.ui.theme.SurfaceWhite
import com.tjqf.guide.ui.theme.Text2
import com.tjqf.guide.ui.theme.Text3

private enum class SettingsPage(val title: String) {
    Main("设置"),
    Calibration("视角标定"),
    Version("版本信息"),
    Safety("安全边界说明")
}

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onBack: () -> Unit,
    onTab: (AppScreen) -> Unit,
    onSpeechRateChange: (Int) -> Unit,
    onVibrationChange: (Int) -> Unit,
    onInteraction: () -> Unit
) {
    var page by remember { mutableStateOf(SettingsPage.Main) }
    val context = LocalContext.current
    val cloudConfigured = BuildConfig.OMNI_API_KEY.isNotBlank() && BuildConfig.OMNI_WORKSPACE.isNotBlank()
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "1.0"
    }
    val contentScroll = rememberScrollState()
    LaunchedEffect(page) { contentScroll.scrollTo(0) }

    // 系统返回键与左上角返回一致：子页先回主设置页
    BackHandler(enabled = page != SettingsPage.Main) { page = SettingsPage.Main }

    PageBackground(BackgroundKind.Settings) {
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .weight(1f)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 20.dp, top = 4.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PageBackButton(
                        onClick = {
                            onInteraction()
                            if (page == SettingsPage.Main) onBack() else page = SettingsPage.Main
                        }
                    )
                    Text(
                        text = page.title,
                        modifier = Modifier.padding(start = 12.dp),
                        fontSize = 21.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.5.sp,
                        color = InkDeep
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(contentScroll)
                        .padding(start = 18.dp, end = 18.dp, bottom = 10.dp)
                ) {
                    when (page) {
                        SettingsPage.Main -> {
                            GroupLabel("语 音 与 反 馈")
                            SettingCard {
                                SettingRow(title = "播报语速", desc = "调整系统中文语音的实际播放速度") {
                                    SegmentedControl(
                                        options = listOf("慢", "标准", "快"),
                                        selected = settings.speechRate,
                                        onSelect = {
                                            onInteraction()
                                            onSpeechRateChange(it)
                                        }
                                    )
                                }
                                SettingRow(title = "震动强度", desc = "轻触、危险和到达提示均生效", showDivider = true) {
                                    SegmentedControl(
                                        options = listOf("轻", "中", "强"),
                                        selected = settings.vibration,
                                        onSelect = {
                                            onInteraction()
                                            onVibrationChange(it)
                                        }
                                    )
                                }
                                SettingRow(title = "紧急提示音", desc = "近距危险时响铃并打断当前播报", showDivider = true) {
                                    SwitchPill(settings.emergencySound) {
                                        onInteraction()
                                        settings.updateEmergencySound(it)
                                    }
                                }
                                SettingRow(title = "连续对话", desc = "播报后自动继续聆听，30 秒静默自动结束", showDivider = true) {
                                    SwitchPill(settings.continuousDialogue) {
                                        onInteraction()
                                        settings.updateContinuousDialogue(it)
                                    }
                                }
                                SettingRow(
                                    title = "云端语音理解",
                                    desc = if (cloudConfigured) "Qwen3.8-Omni-Flash-Realtime 已配置" else "缺少百炼业务空间 WorkspaceId，将使用离线语音指令",
                                    showDivider = true
                                ) {
                                    SwitchPill(settings.cloudVoice) {
                                        onInteraction()
                                        settings.updateCloudVoice(it)
                                    }
                                }
                            }

                            GroupLabel("感 知 与 识 别")
                            SettingCard {
                                SettingRow(title = "避障灵敏度", desc = "直接调整检测置信度与近距障碍阈值") {
                                    SegmentedControl(
                                        options = listOf("保守", "平衡", "灵敏"),
                                        selected = settings.sensitivity,
                                        onSelect = {
                                            onInteraction()
                                            settings.updateSensitivity(it)
                                        }
                                    )
                                }
                                SettingRow(
                                    title = "画面检测方式",
                                    desc = when {
                                        settings.offline -> "离线模式已启用，当前使用本地检测"
                                        settings.cloudScene -> "联网时完全由大模型理解并标出物品，不使用本地 YOLO；仅离线时用本地检测"
                                        else -> "仅使用本地 YOLO26n，不发送云端检测请求"
                                    },
                                    showDivider = true
                                ) {
                                    SegmentedControl(
                                        options = listOf("本地检测", "云端优先"),
                                        selected = if (settings.cloudScene) 1 else 0,
                                        onSelect = {
                                            onInteraction()
                                            settings.updateCloudScene(it == 1)
                                        }
                                    )
                                }
                                SettingRow(title = "弱光增强", desc = "暗光下提高送入检测器的画面亮度", showDivider = true) {
                                    SwitchPill(settings.lowLight) {
                                        onInteraction()
                                        settings.updateLowLight(it)
                                    }
                                }
                                SettingRow(title = "离线模式", desc = "只用系统离线语音指令，不上传语音和画面", showDivider = true) {
                                    SwitchPill(settings.offline) {
                                        onInteraction()
                                        settings.updateOffline(it)
                                    }
                                }
                            }

                            GroupLabel("我 的")
                            SettingCard {
                                SettingRow(
                                    title = "视角标定",
                                    desc = "角度补偿和左右镜像会直接修正寻物播报",
                                    showDivider = false,
                                    onClick = { page = SettingsPage.Calibration }
                                ) {
                                    ValueText(
                                        if (settings.calibrationAngle == 0 && !settings.calibrationMirror) "未标定 ›"
                                        else "${settings.calibrationAngle}°${if (settings.calibrationMirror) " · 镜像" else ""} ›"
                                    )
                                }
                            }

                            GroupLabel("关 于")
                            SettingCard {
                                SettingRow(title = "版本", desc = "听见前方 · 双引擎连续对话", onClick = { page = SettingsPage.Version }) {
                                    ValueText("$versionName ›")
                                }
                                SettingRow(
                                    title = "安全边界说明",
                                    desc = "辅助工具，不替代盲杖与真人引导",
                                    showDivider = true,
                                    onClick = { page = SettingsPage.Safety }
                                ) {
                                    ValueText("›")
                                }
                            }

                            Text(
                                text = "识别结果仅供参考，请始终以盲杖、导盲犬与现场引导为准。",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 18.dp, bottom = 24.dp),
                                fontSize = 11.sp,
                                lineHeight = 17.sp,
                                color = Text3,
                                textAlign = TextAlign.Center
                            )
                        }
                        SettingsPage.Calibration -> CalibrationPage(settings, onInteraction)
                        SettingsPage.Version -> VersionPage(versionName, cloudConfigured)
                        SettingsPage.Safety -> SafetyPage()
                    }
                }
            }

            TabBar(
                active = AppScreen.Settings,
                onSelect = {
                    if (it == AppScreen.Settings) page = SettingsPage.Main
                    onTab(it)
                }
            )
        }
    }
}

@Composable
private fun CalibrationPage(settings: AppSettings, onInteraction: () -> Unit) {
    PageIntro("把手机按日常姿势持稳。若左右提示始终偏离，可调整角度；若左右完全相反，再开启镜像。")
    SettingCard {
        SettingRow(title = "水平角度补偿", desc = "当前 ${settings.calibrationAngle}°，范围 -30° 到 30°") {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionText("-5°") {
                    onInteraction()
                    settings.updateCalibration(settings.calibrationAngle - 5, settings.calibrationMirror)
                }
                ActionText("+5°") {
                    onInteraction()
                    settings.updateCalibration(settings.calibrationAngle + 5, settings.calibrationMirror)
                }
            }
        }
        SettingRow(title = "左右镜像", desc = "仅在播报左右完全相反时开启", showDivider = true) {
            SwitchPill(settings.calibrationMirror) {
                onInteraction()
                settings.updateCalibration(settings.calibrationAngle, it)
            }
        }
        SettingRow(title = "恢复默认", desc = "清除角度补偿并关闭镜像", showDivider = false) {
            ActionText("复位") {
                onInteraction()
                settings.updateCalibration(0, false)
            }
        }
    }
}

@Composable
private fun VersionPage(versionName: String, cloudConfigured: Boolean) {
    PageIntro("听见前方 $versionName")
    SettingCard {
        SettingRow(title = "云端模型", desc = if (cloudConfigured) "Qwen3.8-Omni-Flash-Realtime · 已配置" else "Qwen3.8-Omni-Flash-Realtime · 待配置业务空间") {
            ValueText("百炼")
        }
        SettingRow(title = "端侧方案", desc = "系统离线语音识别 + 本地规则解析", showDivider = true) {
            ValueText("GGUF")
        }
        SettingRow(title = "端侧推理", desc = "llama.cpp / mtmd · arm64-v8a", showDivider = false) {
            ValueText("本地")
        }
    }
}

@Composable
private fun SafetyPage() {
    PageIntro("本产品是视障辅助工具，不保证识别所有障碍、台阶、车辆或突发危险。")
    SettingCard {
        SafetyItem("行走安全", "始终使用盲杖或导盲犬，复杂路口、施工区和车流区域请寻求真人帮助。")
        SafetyItem("距离估算", "单目距离和方位会受持机角度、光照与物体大小影响，伸手前请先缓慢试探。")
        SafetyItem("隐私边界", "离线模式不上传语音或画面；云端模式仅在使用期间发送必要音频与低频图像。")
        SafetyItem("紧急处理", "本应用不能替代紧急呼救。遇到危险请立即联系现场人员或当地紧急服务。", false)
    }
}

@Composable
private fun SafetyItem(title: String, desc: String, divider: Boolean = true) {
    Column(Modifier.padding(horizontal = 13.dp, vertical = 12.dp)) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = InkDeep)
        Text(desc, modifier = Modifier.padding(top = 4.dp), fontSize = 11.5.sp, lineHeight = 18.sp, color = Text2)
    }
    if (divider) Box(Modifier.fillMaxWidth().height(1.dp).background(LineSoft))
}

@Composable
private fun PageIntro(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 10.dp, bottom = 12.dp),
        fontSize = 12.sp,
        lineHeight = 19.sp,
        color = Text2
    )
}

@Composable
private fun GroupLabel(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(start = 2.dp, top = 16.dp, bottom = 9.dp),
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.2.sp,
        color = Color(0xFF4A5668)
    )
}

@Composable
private fun SettingCard(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(2.dp, RoundedCornerShape(16.dp), ambientColor = Color(0x14101828), spotColor = Color(0x14101828))
            .clip(RoundedCornerShape(16.dp))
            .background(SurfaceWhite)
            .border(1.dp, Line, RoundedCornerShape(16.dp))
    ) {
        content()
    }
}

@Composable
private fun SettingRow(
    title: String,
    desc: String,
    showDivider: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = onClick != null) { onClick?.invoke() }
            .padding(horizontal = 13.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = InkDeep)
            Text(desc, modifier = Modifier.padding(top = 2.dp), fontSize = 11.sp, lineHeight = 16.sp, color = Text3)
        }
        Spacer(Modifier.width(8.dp))
        trailing()
    }
    if (showDivider) Box(Modifier.fillMaxWidth().height(1.dp).background(LineSoft))
}

@Composable
private fun ActionText(text: String, color: Color = Blue, onClick: () -> Unit) {
    Text(
        text = text,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = color,
        maxLines = 1
    )
}

@Composable
private fun ValueText(text: String) {
    Text(text, fontSize = 12.sp, color = Text2, maxLines = 1)
}
