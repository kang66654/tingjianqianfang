package com.tjqf.guide.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.tjqf.guide.core.AppSettings
import com.tjqf.guide.core.Haptics
import com.tjqf.guide.core.QuickCommands
import com.tjqf.guide.core.TtsSpeaker
import com.tjqf.guide.core.UserLibrary
import com.tjqf.guide.core.LabelMatcher
import com.tjqf.guide.core.VoiceCommand
import com.tjqf.guide.core.VoiceCommandParser
import com.tjqf.guide.core.detection.Detection
import com.tjqf.guide.core.dialog.DialogueSession
import com.tjqf.guide.core.dialog.IntentAction
import com.tjqf.guide.core.dialog.IntentResult
import com.tjqf.guide.core.local.LocalSpeechCommands
import com.tjqf.guide.core.detection.HybridDetector
import com.tjqf.guide.core.find.FindGuide
import com.tjqf.guide.core.find.FindHint
import com.tjqf.guide.core.nav.AmapNavigator
import com.tjqf.guide.core.nav.NavRoute
import com.tjqf.guide.core.nav.NavTracker
import com.tjqf.guide.core.nav.PoiCandidate
import com.tjqf.guide.ui.screens.FindScreen
import com.tjqf.guide.ui.screens.HomeScreen
import com.tjqf.guide.ui.screens.NavScreen
import com.tjqf.guide.ui.screens.SettingsScreen
import com.tjqf.guide.ui.screens.SplashScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.concurrent.atomic.AtomicLong

private fun emptyNavRoute() = NavRoute(
    destination = "",
    distanceMeters = 0,
    minutes = 0,
    steps = emptyList()
)

/** 单个 trackId 的方位状态，用于跨帧滞回，避免方向来回跳。 */
private class TrackSideState(
    var cx: Float = -1f,
    var side: String = "",
    var candidate: String = "",
    var count: Int = 0
)

/**
 * 方位滞回：先对目标中心做 EMA 平滑，再要求新方位连续 2 帧才改口。
 * 这解决「物体已经从左边移到正前方，播报还在左边」和临界点左右抖动两个问题。
 */
private fun stableSide(
    states: MutableMap<Int, TrackSideState>,
    trackId: Int,
    rawCx: Float
): String {
    val state = states.getOrPut(trackId) { TrackSideState() }
    state.cx = if (state.cx < 0f) rawCx else state.cx * 0.65f + rawCx * 0.35f
    val raw = when {
        state.cx < 0.40f -> "左前方"
        state.cx > 0.60f -> "右前方"
        else -> "正前方"
    }
    if (state.side.isEmpty()) {
        state.side = raw
        state.candidate = raw
        return raw
    }
    if (raw == state.side) {
        state.candidate = raw
        state.count = 0
        return state.side
    }
    if (raw == state.candidate) {
        state.count++
        if (state.count >= 2) {
            state.side = raw
            state.count = 0
        }
    } else {
        state.candidate = raw
        state.count = 0
    }
    return state.side
}

@Composable
fun AppRoot() {
    val context = LocalContext.current
    val settings = remember { AppSettings(context) }
    val tts = remember { TtsSpeaker(context) }
    val haptics = remember { Haptics(context) }
    val localSpeech = remember { LocalSpeechCommands(context) }
    val dialogue = remember { DialogueSession(settings, tts, localSpeech) }
    val amap = remember { AmapNavigator(context) }
    val detector = remember { HybridDetector(context, settings) }
    val commands = remember { QuickCommands(context) }
    val library = remember { UserLibrary(context) }
    val scope = rememberCoroutineScope()

    // 启动 8 秒后预热云端多模态模型，避免用户首次找物时遇到 20 秒级冷启动。
    LaunchedEffect(Unit) {
        delay(8000)
        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(Color.GRAY)
        detector.cloudWarmup(bmp)
        bmp.recycle()
    }

    var screen by remember {
        mutableStateOf(if (settings.onboardingDone) AppScreen.Home else AppScreen.Splash)
    }
    var toast by remember { mutableStateOf<String?>(null) }
    var toastKey by remember { mutableIntStateOf(0) }
    var toastDuration by remember { mutableIntStateOf(2400) }

    // 权限状态
    var cameraGranted by remember { mutableStateOf(context.granted(Manifest.permission.CAMERA)) }
    var micGranted by remember { mutableStateOf(context.granted(Manifest.permission.RECORD_AUDIO)) }
    var locationGranted by remember { mutableStateOf(context.granted(Manifest.permission.ACCESS_FINE_LOCATION)) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        cameraGranted = context.granted(Manifest.permission.CAMERA)
        micGranted = context.granted(Manifest.permission.RECORD_AUDIO)
        locationGranted = context.granted(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    fun requestAllPermissions() {
        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.CAMERA,
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    fun requestCamera() {
        if (!context.granted(Manifest.permission.CAMERA)) {
            permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
        }
    }

    fun showToast(message: String, duration: Int = 2400) {
        toast = message
        toastDuration = duration
        toastKey++
    }

    /** 连续对话开启时，所有播报都会暂时关闭拾音，播完自动恢复。 */
    fun speak(text: String, onDone: (() -> Unit)? = null) {
        if (dialogue.isActive) dialogue.speak(text, onDone) else tts.speak(text, onDone)
    }

    fun stopSpeaking() {
        if (dialogue.isActive) dialogue.cancelSpeaking() else tts.stop()
    }

    LaunchedEffect(toastKey) {
        if (toast != null) {
            delay(toastDuration.toLong())
            toast = null
        }
    }

    // 设置项 → 播报 / 震动
    LaunchedEffect(settings.speechRate, settings.vibration) {
        tts.rate = when (settings.speechRate) {
            0 -> 0.86f
            2 -> 1.15f
            else -> 1f
        }
        haptics.level = settings.vibration
    }

    LaunchedEffect(settings.sensitivity, settings.lowLight) {
        detector.setSensitivity(settings.sensitivity)
        detector.lowLightEnhancement = settings.lowLight
    }

    // ===== 找物流程（真实检测驱动）=====
    var findTarget by remember { mutableStateOf("") }
    var findSelectedLabel by remember { mutableStateOf<String?>(null) }
    var findFound by remember { mutableStateOf(false) }
    var findHint by remember {
        mutableStateOf(FindHint("正前方 · ", "等待目标", "说出你要找的东西", 0, false, ""))
    }
    var smoothDistance by remember { mutableStateOf(0f) }
    var lastVoice by remember { mutableStateOf("") }
    var pendingVoice by remember { mutableStateOf("") }
    var pendingCount by remember { mutableIntStateOf(0) }
    var lastSpokenAt by remember { mutableStateOf(0L) }
    var lastSeenAt by remember { mutableStateOf(0L) }
    var warnedMissing by remember { mutableStateOf(false) }
    var lastSide by remember { mutableStateOf("正前") }
    var lastSceneKey by remember { mutableStateOf("") }
    var doorMode by remember { mutableStateOf(false) }
    var findLockedTrackId by remember { mutableIntStateOf(0) }

    fun resetFindState(target: String) {
        findTarget = target
        doorMode = false
        findSelectedLabel = null
        findLockedTrackId = 0
        findFound = false
        findHint = FindHint("正前方 · ", "等待目标", "说出你要找的东西", 0, false, "")
        smoothDistance = 0f
        lastVoice = ""
        pendingVoice = ""
        pendingCount = 0
        lastSpokenAt = 0L
        lastSeenAt = 0L
        warnedMissing = false
        lastSceneKey = ""
    }

    /** 进入寻物页；后续目标名称由同一会话直接理解，不再单独做一次 ASR。 */
    fun enterFind(target: String? = null) {
        stopSpeaking()
        val wanted = target?.trim().orEmpty()
        resetFindState(wanted)
        detector.findTargetHint = wanted
        detector.resetTracking()
        screen = AppScreen.Find
        haptics.tap()
        if (!dialogue.isActive && micGranted) dialogue.start()

        dialogue.conversation.findTarget = wanted
        dialogue.conversation.pendingOffer = if (wanted.isEmpty()) "等待用户说出要找的物品" else ""
        dialogue.syncContext()
        if (wanted.isNotEmpty()) {
            speak(FindGuide.introVoice(wanted))
        } else {
            speak("已进入寻物页面。我会告诉你画面里有哪些物体；单击物体听名字，双击锁定并带你过去。")
        }
    }

    /** 单击检测框：只播报物体名字，不做引导。 */
    fun speakObjectName(det: Detection) {
        haptics.tap()
        speak("这是${det.label}")
        showToast(det.label, 1500)
    }

    /** 「我在房间 / 我要出门」→ 找门模式：沿墙慢走并实时提示前方障碍。 */
    fun enterDoorGuide() {
        stopSpeaking()
        resetFindState("门")
        doorMode = true
        detector.findTargetHint = "门"
        detector.resetTracking()
        screen = AppScreen.Find
        haptics.tap()
        if (!dialogue.isActive && micGranted) dialogue.start()
        dialogue.conversation.findTarget = ""
        dialogue.conversation.pendingOffer = ""
        dialogue.syncContext()
        speak("好的，你想出门。请把手机朝向前方，用盲杖沿墙慢慢走，我会提醒你前方的障碍。门通常在你右手边或正前方。")
        showToast("出门模式 · 沿墙慢走", 3200)
    }

    fun listenFindTarget() {
        stopSpeaking()
        if (!dialogue.isActive && micGranted) dialogue.start()
        dialogue.conversation.pendingOffer = "等待用户说出要找的物品"
        dialogue.syncContext()
        speak("请说出你要找的东西，比如：帮我找水杯。")
    }

    /** 点屏选中某个检测框，开始逐句引导 */
    fun selectTarget(det: Detection) {
        val aspect = detector.frameAspect.value
        val focal = detector.focalRatio.value
        val distance = FindGuide.estimateDistance(det, aspect, focal)
        val hint = FindGuide.hint(
            det.label, det, distance, focal,
            calibrationDegrees = settings.calibrationAngle.toFloat(),
            mirror = settings.calibrationMirror
        )

        findSelectedLabel = det.label
        findLockedTrackId = det.trackId
        findFound = hint.found
        findHint = hint
        smoothDistance = distance
        lastSide = hint.side
        lastVoice = hint.voice
        lastSpokenAt = System.currentTimeMillis()
        pendingVoice = ""
        pendingCount = 0
        warnedMissing = false

        haptics.tap()
        speak(FindGuide.selectionVoice(det.label, hint))
        showToast("已锁定 ${det.label}", 1800)
    }

    fun repeatGuide() {
        if (findTarget.isBlank() && findSelectedLabel == null) {
            listenFindTarget()
            return
        }
        val voice = if (findHint.voice.isNotBlank()) findHint.voice else FindGuide.introVoice(findTarget)
        speak(voice)
        showToast("正在重播：$voice", 2200)
    }

    // ===== 导航流程（高德真实步行路线 + 实时定位）=====
    var route by remember { mutableStateOf(emptyNavRoute()) }
    var navLive by remember { mutableStateOf(false) }
    var navStep by remember { mutableIntStateOf(0) }
    var navArrived by remember { mutableStateOf(false) }
    var navRemain by remember { mutableIntStateOf(0) }
    var navInstruction by remember { mutableStateOf("") }
    var navPlanning by remember { mutableStateOf(false) }
    var navCandidates by remember { mutableStateOf<List<PoiCandidate>>(emptyList()) }

    val tracker = remember { NavTracker(context) }
    var lastTurnAnnounce by remember { mutableStateOf("") }
    var lastOffRouteAt by remember { mutableStateOf(0L) }
    var arriveAnnounced by remember { mutableStateOf(false) }
    var navObstacle by remember { mutableStateOf("") }
    var lastObstacleAt by remember { mutableStateOf(0L) }
    var lastObstacleSide by remember { mutableStateOf("") }
    var lastObstacleLabel by remember { mutableStateOf("") }
    var lastObstacleTrack by remember { mutableIntStateOf(0) }
    var focusedTrack by remember { mutableIntStateOf(0) }
    val trackSides = remember { mutableMapOf<Int, TrackSideState>() }
    val navRequest = remember { AtomicLong(0L) }

    fun resetNavState() {
        navRequest.incrementAndGet()
        stopSpeaking()
        tracker.stop()
        navLive = false
        navStep = 0
        navArrived = false
        arriveAnnounced = false
        navObstacle = ""
        lastObstacleSide = ""
        lastObstacleLabel = ""
        lastObstacleTrack = 0
        focusedTrack = 0
        trackSides.clear()
        route = emptyNavRoute()
        navRemain = 0
        navInstruction = ""
        navPlanning = false
        navCandidates = emptyList()
    }

    fun beginNavigation() {
        navLive = true
        detector.resetTracking()
        navStep = 0
        navArrived = false
        arriveAnnounced = false
        lastTurnAnnounce = ""
        navObstacle = ""
        lastObstacleSide = ""
        lastObstacleLabel = ""
        lastObstacleTrack = 0
        focusedTrack = 0
        trackSides.clear()
        navCandidates = emptyList()
        haptics.tap()

        navRemain = route.distanceMeters
        navInstruction = route.steps.firstOrNull()?.action ?: "直行"
        speak("导航开始。请沿当前方向直行，我会根据你的位置实时报路。")
        showToast("实时导航已开启 · 依赖 GPS 定位", 2600)
        tracker.start(route) { p ->
            navStep = p.stepIndex.coerceIn(0, route.steps.lastIndex)
            navRemain = p.remainMeters
            navInstruction = p.instruction

            if (p.arrived) {
                if (!arriveAnnounced) {
                    arriveAnnounced = true
                    navArrived = true
                    haptics.arrivedPattern()
                    speak("已到达${route.destination}附近。导航结束。")
                    tracker.stop()
                }
            } else {
                val key = "${p.stepIndex}-${if (p.toTurnMeters <= 10) "near" else "far"}"
                if (p.toTurnMeters in 1..35 && key != lastTurnAnnounce) {
                    lastTurnAnnounce = key
                    val msg = if (p.toTurnMeters <= 10) {
                        "现在${p.instruction}"
                    } else {
                        "前方${p.toTurnMeters}米，${p.instruction}"
                    }
                    speak(msg)
                    haptics.shortGuide()
                }
                if (p.offRoute) {
                    val now = System.currentTimeMillis()
                    if (now - lastOffRouteAt > 10_000L) {
                        lastOffRouteAt = now
                        speak("已偏离路线，请回到刚才的方向。")
                        haptics.dangerPattern()
                    }
                }
            }
        }
    }

    fun planCandidate(candidate: PoiCandidate, autoStart: Boolean) {
        val request = navRequest.incrementAndGet()
        navCandidates = emptyList()
        dialogue.conversation.destination = candidate.name
        dialogue.conversation.candidates = emptyList()
        dialogue.conversation.pendingOffer = ""
        dialogue.syncContext()
        navPlanning = true
        navInstruction = "正在规划步行路线"
        speak("正在规划到${candidate.name}的步行路线。")
        scope.launch {
            val planned = amap.planWalkTo(candidate)
            if (request != navRequest.get()) return@launch
            navPlanning = false
            if (planned == null) {
                speak("路线规划失败，请检查网络和定位，然后重新说出目的地。")
                showToast("规划失败，请检查网络/定位后重试", 2800)
                return@launch
            }
            route = planned
            navRemain = planned.distanceMeters
            navInstruction = planned.steps.firstOrNull()?.action ?: "直行"
            if (autoStart) {
                beginNavigation()
            } else {
                speak(
                    "已规划到${planned.destination}的步行路线，全程${planned.distanceMeters}米，" +
                        "约${planned.minutes}分钟。点击开始导航，我会一步一步报路。"
                )
            }
        }
    }

    /** 按关键字搜索目的地：唯一结果直接规划；多个相似结果全部标出来让人选择 */
    fun searchDestination(dest: String, autoStart: Boolean) {
        val keyword = dest.trim()
        if (keyword.isEmpty()) return
        resetNavState()
        val request = navRequest.get()
        screen = AppScreen.Nav
        navPlanning = true
        navInstruction = "正在搜索目的地"
        speak("正在搜索${keyword}。")
        scope.launch {
            val list = amap.findCandidates(keyword)
            if (request != navRequest.get()) return@launch
            if (list.isEmpty()) {
                navPlanning = false
                navInstruction = "没有找到结果"
                speak("没有找到${keyword}，请换个说法再试。")
                showToast("没有找到相关地点，请换个说法", 2600)
                return@launch
            }
            if (list.size == 1) {
                planCandidate(list.first(), autoStart)
                return@launch
            }
            navPlanning = false
            navCandidates = list
            dialogue.conversation.candidates = list.map { it.name }
            dialogue.conversation.pendingOffer = "等待用户从候选目的地中选择"
            dialogue.syncContext()
            navInstruction = "请选择目的地"
            val spoken = list.mapIndexed { index, candidate ->
                "${index + 1}，${candidate.name}，距离${candidate.distanceMeters}米"
            }.joinToString("；")
            speak("找到${list.size}个相似地点。$spoken。请点按屏幕选择，或者说出第几个。")
        }
    }

    /** 点击「开始导航」：输入框有内容就先搜索，成功后直接开始导航 */
    fun startNav(input: String = "") {
        val typed = input.trim()
        if (typed.isNotEmpty()) {
            searchDestination(typed, autoStart = true)
            return
        }
        if (route.destination.isBlank()) {
            speak("还没有目的地。请先输入或说出你要去的地方。")
            haptics.tap()
            return
        }
        if (!route.fromAmap || route.polyline.size < 2) {
            speak("路线还没有规划成功，请重新说一次目的地。")
            haptics.tap()
            return
        }
        beginNavigation()
    }

    /** 进入导航页；dest 为空表示只展示当前位置，等待用户输入目的地 */
    fun enterNav(dest: String? = null) {
        resetNavState()
        screen = AppScreen.Nav
        val wanted = dest?.trim().orEmpty()
        if (wanted.isEmpty()) {
            speak("这是导航页。请输入目的地，或长按输入框说出你要去的地方。")
            return
        }
        searchDestination(wanted, autoStart = false)
    }

    fun endNav() {
        navRequest.incrementAndGet()
        speak("导航已结束。")
        tracker.stop()
        navLive = false
        navArrived = false
        navObstacle = ""
        navCandidates = emptyList()
        screen = AppScreen.Home
    }

    /** 导航页麦克风：在同一会话里等待目的地。 */
    fun listenDestination() {
        stopSpeaking()
        if (!dialogue.isActive && micGranted) dialogue.start()
        dialogue.conversation.pendingOffer = "等待用户说出导航目的地"
        dialogue.syncContext()
        speak("请说出目的地。")
    }

    // ===== 首页与连续语音 =====
    val listening = dialogue.uiState.phase != DialogueSession.Phase.IDLE
    val heardText = dialogue.uiState.message.takeIf { listening && it.isNotBlank() }

    fun describeScene() {
        val list = detector.detections.value
        if (list.isEmpty()) {
            speak("还没有识别到画面内容。请先打开找物页面，把手机朝向前方，再问我前方有什么。")
            showToast("请先打开找物页面获取实时画面", 3000)
            return
        }
        val names = list
            .sortedByDescending { it.width * it.height }
            .map { it.label }
            .distinct()
            .take(4)
        val text = "前方识别到：" + names.joinToString("、") + "。"
        speak(text)
        showToast(text, 3200)
    }

    fun quickNav(dest: String = "图书馆") {
        stopSpeaking()
        searchDestination(dest, autoStart = true)
    }

    fun quickFind() {
        stopSpeaking()
        enterFind("水杯")
    }

    fun routeVoice(text: String) {
        when (val cmd = VoiceCommandParser.parse(text)) {
            is VoiceCommand.Find -> enterFind(VoiceCommandParser.normalizeFindTarget(cmd.target))
            is VoiceCommand.Navigate -> quickNav(cmd.destination)
            VoiceCommand.Describe -> describeScene()
            VoiceCommand.Repeat -> if (screen == AppScreen.Find) repeatGuide() else speak("现在没有正在进行的引导。")
            is VoiceCommand.Unknown -> speak("这条指令还不能执行。可以说：帮我找水杯，或者带我去图书馆。")
        }
    }

    fun handleDialogueIntent(intent: IntentResult) {
        when (intent.action) {
            IntentAction.NAVIGATE -> quickNav(intent.destination)
            IntentAction.FIND -> {
                val target = VoiceCommandParser.normalizeFindTarget(intent.target)
                if (target.contains("门") || target.contains("出去") ||
                    target.contains("出门") || target.contains("房间")
                ) {
                    enterDoorGuide()
                } else if (target.length >= 2) {
                    // 开放词表：任意非空物品都能找，云端大模型会主动理解并标出该物
                    enterFind(target)
                } else {
                    speak("没有听清要找什么，请说出物品名字，比如帮我找充电宝。")
                }
            }
            IntentAction.DESCRIBE -> {
                if (intent.engine == IntentResult.ENGINE_CLOUD && intent.reply.isNotBlank()) {
                    speak(intent.reply)
                } else {
                    describeScene()
                }
            }
            IntentAction.REPEAT -> when (screen) {
                AppScreen.Find -> repeatGuide()
                AppScreen.Nav -> if (navInstruction.isNotBlank()) speak(navInstruction) else speak("现在没有可重播的导航指令。")
                else -> speak("现在没有正在进行的引导。")
            }
            IntentAction.SELECT -> {
                val picked = navCandidates.getOrNull(intent.index - 1)
                    ?: navCandidates.firstOrNull { it.name == intent.destination }
                if (picked != null) planCandidate(picked, autoStart = true)
                else speak("没有这个序号，请从一到${navCandidates.size}中选择。")
            }
            IntentAction.CONFIRM -> {
                if (intent.confirm && route.destination.isNotBlank()) {
                    startNav()
                } else {
                    resetNavState()
                    dialogue.conversation.destination = ""
                    dialogue.conversation.candidates = emptyList()
                    dialogue.conversation.pendingOffer = "等待用户说出新的需求"
                    dialogue.syncContext()
                    speak("好的，已取消。请说新的目的地或需求。")
                }
            }
            IntentAction.ADD_COMMAND -> {
                val command = intent.command.trim()
                dialogue.conversation.pendingOffer = ""
                dialogue.syncContext()
                if (command.isEmpty()) {
                    speak("没有听清要添加的指令，请再说一次。")
                } else {
                    commands.add(command)
                    haptics.tap()
                    speak("已添加常用指令：$command")
                    showToast("已添加：$command", 2000)
                }
            }
            else -> Unit
        }
    }

    fun addCommandByVoice() {
        if (!micGranted) {
            permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            return
        }
        stopSpeaking()
        if (!dialogue.isActive) dialogue.start()
        dialogue.conversation.pendingOffer = "正在等待添加常用指令，下一句使用 add_command"
        dialogue.syncContext()
        speak("请说出要添加的常用指令，例如：带我去宿舍。")
    }

    fun startListening() {
        if (dialogue.isActive) {
            dialogue.stop()
            speak("已结束连续对话。")
            return
        }
        if (!micGranted) {
            permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            speak("请先允许使用麦克风。")
            return
        }
        haptics.tap()
        stopSpeaking()
        dialogue.start()
        speak("请说，我会连续听你说。说退出即可结束。")
    }

    LaunchedEffect(dialogue) {
        detector.videoFrameListener = { frame -> dialogue.appendImage(frame) }
        dialogue.listener = object : DialogueSession.Listener {
            override fun onIntent(intent: IntentResult) = handleDialogueIntent(intent)
            override fun onError(message: String) = showToast(message, 3600)
        }
    }

    // 寻物页与导航页常驻监听：随时可以打断并说出新的指令
    LaunchedEffect(screen, micGranted) {
        val persistent = screen == AppScreen.Find || screen == AppScreen.Nav
        dialogue.keepAlive = persistent
        if (persistent && micGranted && !dialogue.isActive) dialogue.start()
    }

    fun openTab(target: AppScreen) {
        haptics.tap()
        if (target != AppScreen.Find) detector.findTargetHint = ""
        when (target) {
            AppScreen.Home -> {
                stopSpeaking()
                findSelectedLabel = null
                screen = AppScreen.Home
            }

            AppScreen.Find -> enterFind()
            AppScreen.Nav -> enterNav()
            AppScreen.Settings -> {
                dialogue.stop()
                screen = AppScreen.Settings
            }

            AppScreen.Splash -> Unit
        }
    }

    fun finishFind() {
        speak(if (findFound) "已结束寻找，${findTarget}就在手边。" else "已退出寻找。")
        openTab(AppScreen.Home)
    }

    BackHandler(enabled = screen != AppScreen.Splash && screen != AppScreen.Home) {
        when (screen) {
            AppScreen.Find -> {
                findSelectedLabel = null
                detector.findTargetHint = ""
                screen = AppScreen.Home
            }

            AppScreen.Nav -> {
                if (navLive) {
                    navLive = false
                    navArrived = false
                    screen = AppScreen.Home
                } else {
                    screen = AppScreen.Home
                }
            }

            AppScreen.Settings -> screen = AppScreen.Home
            else -> Unit
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            tracker.stop()
            dialogue.destroy()
            tts.shutdown()
        }
    }

    DisposableEffect(Unit) { onDispose { detector.close() } }

    // 真实检测 → 逐句引导：每帧重算距离与方位，稳定后才播报
    // 实景导航：复用同一套检测结果，做真实障碍提醒
    LaunchedEffect(screen, navLive) {
        if (screen != AppScreen.Nav || !navLive) {
            navObstacle = ""
            return@LaunchedEffect
        }
        snapshotFlow { detector.detections.value }.collect { list ->
            val nearHeight = when (settings.sensitivity) {
                0 -> 0.22f
                2 -> 0.10f
                else -> 0.16f
            }
            val candidates = list.filter { it.height >= nearHeight }
            val focused = candidates.firstOrNull { it.trackId == focusedTrack && focusedTrack != 0 }
            val biggest = candidates.maxByOrNull { it.width * it.height }
            val near = when {
                focused == null -> biggest
                biggest == null || biggest.trackId == focused.trackId -> focused
                // 只有新目标明显更近（面积约 1.8 倍）才切换，避免在多个障碍之间来回跳
                biggest.width * biggest.height > focused.width * focused.height * 1.8f -> biggest
                else -> focused
            }
            if (near == null) {
                navObstacle = ""
                // 保留跟踪与方位状态，物体短暂消失再出现时不会重复播报
                return@collect
            }
            focusedTrack = near.trackId
            val rawCx = near.left + near.width / 2f
            // 同一 trackId 先平滑中心点，再要求连续两帧同向才改口
            val side = if (near.trackId > 0) {
                stableSide(trackSides, near.trackId, rawCx)
            } else {
                when {
                    rawCx < 0.40f -> "左前方"
                    rawCx > 0.60f -> "右前方"
                    else -> "正前方"
                }
            }
            val avoid = when (side) {
                "左前方" -> "向右"
                "右前方" -> "向左"
                else -> "向旁边"
            }
            navObstacle = "$side 有${near.label} · 请$avoid 避让"
            val now = System.currentTimeMillis()
            // 换目标、换方位时立即播报；同一目标最多每 2.5 秒复播一次
            val changed = near.trackId != lastObstacleTrack ||
                side != lastObstacleSide ||
                near.label != lastObstacleLabel
            val due = now - lastObstacleAt > 2500L
            if ((changed && now - lastObstacleAt > 900L) || due) {
                lastObstacleAt = now
                lastObstacleTrack = near.trackId
                lastObstacleSide = side
                lastObstacleLabel = near.label
                if (settings.emergencySound && near.height >= 0.30f) {
                    stopSpeaking()
                    tts.emergencyTone()
                }
                speak("$side 有${near.label}，请$avoid 绕开。")
                haptics.dangerPattern()
            }
        }
    }

    LaunchedEffect(screen, findTarget, findSelectedLabel) {
        if (screen != AppScreen.Find) return@LaunchedEffect
        if (findTarget.isBlank() || findSelectedLabel != null) return@LaunchedEffect
        // 精框要 0.7s 以上；方向快速通道约 0.4s 就能给出左/中/右，先播报避免盲等。
        var lastAt = 0L
        var lastName = ""
        var lastMissAt = 0L
        snapshotFlow { detector.fastRegion.value to detector.fastRegionAt }
            .collect { (region, at) ->
                if (at == lastAt) return@collect
                val hasLocalTarget = detector.detections.value.any {
                    LabelMatcher.matches(findTarget, it.label)
                }
                if (hasLocalTarget) return@collect
                if (region == 0) {
                    // 模型明确说画面里没有目标：提示继续扫，但最多每 5 秒一次，避免刷屏。
                    val now = System.currentTimeMillis()
                    if (now - lastMissAt >= 5000) {
                        lastMissAt = now
                        lastAt = at
                        speak("画面里还没看到${findTarget}，请慢慢转动手机继续找。")
                    }
                    return@collect
                }
                val voice = FindGuide.regionVoice(region) ?: return@collect
                if (lastName == voice) return@collect
                lastAt = at
                lastName = voice
                speak("目标在$voice，慢慢转过去。")
            }
    }

    LaunchedEffect(screen, findTarget, findSelectedLabel) {
        if (screen != AppScreen.Find) return@LaunchedEffect
        snapshotFlow { detector.detections.value to detector.frameAspect.value }
            .collect { (list, aspect) ->
                val label = findSelectedLabel
                if (label == null) {
                    // 出门模式：不做物体清单，改为沿墙行走时的前方障碍提示
                    if (doorMode) {
                        val now = System.currentTimeMillis()
                        val near = list
                            .filter { it.height >= 0.14f }
                            .maxByOrNull { it.width * it.height }
                        if (near != null) {
                            if (now - lastSpokenAt > 2500L) {
                                lastSpokenAt = now
                                speak("前方有${near.label}，请用盲杖确认并绕开。")
                            }
                        } else if (now - lastSpokenAt > 8000L) {
                            lastSpokenAt = now
                            speak("前方暂时没有明显障碍，继续沿墙慢慢走。")
                        }
                        return@collect
                    }
                    // 语音明确指定目标时，目标一出现就锁定并引导（同义别名/子串匹配）
                    if (findTarget.isNotBlank()) {
                        val exact = list.firstOrNull { LabelMatcher.matches(findTarget, it.label) }
                        if (exact != null) {
                            selectTarget(exact)
                            return@collect
                        }
                    }
                    // 未锁定时实时播报画面里的物体清单（单击听名字，双击锁定）
                    val now = System.currentTimeMillis()
                    val names = list.sortedByDescending { it.width * it.height }
                        .map { it.label }.distinct().take(5)
                    if (names.isNotEmpty()) {
                        val key = names.joinToString("、")
                        if (key != lastSceneKey && now - lastSpokenAt > 4000L) {
                            lastSceneKey = key
                            lastSpokenAt = now
                            speak("画面里有：$key。单击听名字，双击锁定。")
                        }
                    } else if (now - lastSpokenAt > 8000L) {
                        lastSpokenAt = now
                        speak("暂时没有识别到物体，请慢慢转动手机扫一下。")
                    }
                    return@collect
                }

                val candidates = list.filter { LabelMatcher.matches(label, it.label) }
                if (candidates.isEmpty()) {
                    val now = System.currentTimeMillis()
                    if (lastSeenAt == 0L) lastSeenAt = now
                    if (!warnedMissing && now - lastSeenAt > 2500L) {
                        warnedMissing = true
                        speak(FindGuide.lostVoice(label, lastSide))
                        lastSpokenAt = now
                    }
                    return@collect
                }

                warnedMissing = false
                lastSeenAt = System.currentTimeMillis()

                val best = candidates.firstOrNull { it.trackId == findLockedTrackId && findLockedTrackId != 0 }
                    ?: candidates.maxByOrNull { it.width * it.height }
                    ?: return@collect
                val focal = detector.focalRatio.value
                val raw = FindGuide.estimateDistance(best, aspect, focal)
                smoothDistance = if (smoothDistance <= 0f) raw else smoothDistance * 0.65f + raw * 0.35f

                val hint = FindGuide.hint(
                    label, best, smoothDistance, focal,
                    calibrationDegrees = settings.calibrationAngle.toFloat(),
                    mirror = settings.calibrationMirror
                )
                findHint = hint
                lastSide = hint.side

                if (hint.found && !findFound) {
                    findFound = true
                    haptics.foundPattern()
                    speak(hint.voice)
                    lastVoice = hint.voice
                    lastSpokenAt = System.currentTimeMillis()
                } else {
                    if (findFound && smoothDistance > 0.75f) findFound = false
                    if (!hint.found && hint.voice != lastVoice && hint.voice != pendingVoice) {
                        pendingVoice = hint.voice
                        pendingCount = 1
                    } else if (!hint.found && hint.voice == pendingVoice) {
                        pendingCount++
                    }
                    val now = System.currentTimeMillis()
                    if (!hint.found && pendingCount >= 3 && hint.voice != lastVoice && now - lastSpokenAt > 1800L) {
                        lastVoice = hint.voice
                        lastSpokenAt = now
                        pendingCount = 0
                        speak(hint.voice)
                        haptics.shortGuide()
                    } else if (!hint.found && now - lastSpokenAt > 6000L) {
                        // 6 秒没有新进展：主动复述位置与下一步动作，避免盲人失去方向感
                        lastSpokenAt = now
                        speak(FindGuide.reminderVoice(label, hint))
                    }
                }
            }
    }

    Box(Modifier.fillMaxSize()) {
        when (screen) {
            AppScreen.Splash -> SplashScreen(
                cameraGranted = cameraGranted,
                micGranted = micGranted,
                locationGranted = locationGranted,
                onRequestAll = { requestAllPermissions() },
                onStart = {
                    settings.markOnboardingDone()
                    requestAllPermissions()
                    screen = AppScreen.Home
                    speak("欢迎使用听见前方。请说出你要去的地方，或者要找的东西。")
                }
            )

            AppScreen.Home -> HomeScreen(
                greeting = greetingText(),
                listening = listening,
                heardText = heardText,
                places = library.places,
                items = library.items,
                availableItems = VoiceCommandParser.supportedTargets.filterNot { it in library.items },
                onMicClick = { startListening() },
                onPlaceClick = { place ->
                    stopSpeaking()
                    quickNav(place)
                },
                onItemClick = { item ->
                    stopSpeaking()
                    enterFind(item)
                },
                onAddPlace = { library.addPlace(it) },
                onRemovePlace = { library.removePlace(it) },
                onAddItem = { library.addItem(it) },
                onRemoveItem = { library.removeItem(it) },
                onTab = { openTab(it) }
            )

            AppScreen.Find -> FindScreen(
                cameraGranted = cameraGranted,
                onRequestCamera = { requestCamera() },
                detections = detector.detections.value,
                sourceAspect = detector.frameAspect.value,
                onFrame = { bitmap, rotation -> detector.submit(bitmap, rotation) },
                onCameraInfo = { detector.updateFocalRatio(it) },
                targetLabel = findSelectedLabel ?: findTarget,
                lockedLabel = findSelectedLabel.orEmpty(),
                targetCount = detector.detections.value.count { det ->
                    LabelMatcher.matches(findSelectedLabel ?: findTarget, det.label)
                },
                selected = findSelectedLabel != null,
                direction = findHint.direction,
                emphasis = findHint.emphasis,
                sub = findHint.sub,
                found = findFound,
                onSpeak = { speakObjectName(it) },
                onLock = { selectTarget(it) },
                onBack = { openTab(AppScreen.Home) },
                onRepeat = { repeatGuide() },
                onNext = { finishFind() },
                statusLabel = detector.statusLabel.value
            )

            AppScreen.Nav -> NavScreen(
                cameraGranted = cameraGranted,
                onRequestCamera = { requestCamera() },
                route = route,
                live = navLive,
                stepIndex = navStep,
                arrived = navArrived,
                planning = navPlanning,
                liveInstruction = navInstruction,
                liveRemainMeters = navRemain,
                detecting = navLive && cameraGranted,
                detections = detector.detections.value,
                sourceAspect = detector.frameAspect.value,
                obstacle = navObstacle,
                candidates = navCandidates,
                onFrame = { bitmap, rotation -> detector.submit(bitmap, rotation) },
                onCameraInfo = { detector.updateFocalRatio(it) },
                onStart = { startNav(it) },
                onSearchDestination = { searchDestination(it, autoStart = false) },
                onSelectCandidate = { planCandidate(it, autoStart = true) },
                onVoiceInput = { listenDestination() },
                onLongPressFeedback = { haptics.shortGuide() },
                onBack = {
                    resetNavState()
                    openTab(AppScreen.Home)
                },
                onEnd = { endNav() }
            )

            AppScreen.Settings -> SettingsScreen(
                settings = settings,
                onBack = { screen = AppScreen.Home },
                onTab = { openTab(it) },
                onSpeechRateChange = { settings.updateSpeechRate(it) },
                onVibrationChange = { settings.updateVibration(it) },
                onInteraction = { haptics.tap() }
            )
        }

        AnimatedVisibility(
            visible = toast != null,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 80.dp),
            enter = fadeIn(tween(200)) + slideInVertically(tween(200)) { it / 3 },
            exit = fadeOut(tween(150)) + slideOutVertically(tween(150)) { it / 3 }
        ) {
            ToastBar(text = toast.orEmpty())
        }
    }
}

private fun Context.granted(permission: String): Boolean =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

private fun greetingText(): String {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val greet = when (hour) {
        in 5..10 -> "上午好"
        in 11..13 -> "中午好"
        in 14..18 -> "下午好"
        else -> "晚上好"
    }
    return "$greet · 我在听你说"
}


