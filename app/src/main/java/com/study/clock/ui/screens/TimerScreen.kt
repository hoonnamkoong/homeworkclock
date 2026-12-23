package com.study.clock.ui.screens

import android.app.Activity
import android.view.WindowManager
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import com.study.clock.data.HomeworkTask
import com.study.clock.ui.theme.*
import com.study.clock.utils.NotificationHelper
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun TimerScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val tasks by viewModel.confirmedTasks.collectAsState()
    val isRunning by viewModel.isRunning.collectAsState()
    val currentIndex by viewModel.currentIndex.collectAsState()
    val currentTaskTimeLeft by viewModel.currentTaskTimeLeft.collectAsState()
    val currentTask by viewModel.currentTask.collectAsState()
    val totalTimeLeft by viewModel.totalTimeLeft.collectAsState()
    val isSleepMode by viewModel.isSleepMode.collectAsState()
    val postureNudgeActive by viewModel.postureNudgeActive.collectAsState()
    val showCompletionDialog by viewModel.showCompletionDialog.collectAsState()
    val concentrationState by viewModel.currentConcentrationState.collectAsState()
    val isLoggingEnabled by viewModel.gazeLoggingEnabled.collectAsState()
    val sessionChartData by viewModel.sessionChartFlow.collectAsState()
    val sessionReport by viewModel.sessionReport.collectAsState()

    val totalSecondsAll = remember(tasks) { tasks.sumOf { it.totalSeconds } }
    
    val context = LocalContext.current
    val activity = context as? Activity
    val notificationHelper = remember { NotificationHelper(context) }

    LaunchedEffect(notificationHelper) {
        viewModel.setNotificationHelper(notificationHelper)
    }

    var hasCameraPermission by remember { mutableStateOf(true) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasCameraPermission = isGranted
    }

    LaunchedEffect(Unit) {
        permissionLauncher.launch(android.Manifest.permission.CAMERA)
    }

    DisposableEffect(isRunning) {
        if (isRunning) activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    val activeAlert by viewModel.activeAlert.collectAsState()
    val alertEscalated by viewModel.alertEscalated.collectAsState()
    // 번쩍임 오버레이의 현재 불투명도. 경고가 오면 몇 차례 깜빡인다.
    val alertFlash = remember { Animatable(0f) }

    LaunchedEffect(isSleepMode, postureNudgeActive, activeAlert) {
        activity?.window?.let { window ->
            val layoutParams = window.attributes
            // 경고 중에는 화면이 어두워져 있어도 즉시 최대 밝기로 되살린다 — 안 그러면 학생이 못 본다.
            layoutParams.screenBrightness = when {
                activeAlert != null -> 1.0f
                postureNudgeActive  -> 1.0f
                isSleepMode         -> 0.01f
                else                -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
            window.attributes = layoutParams
        }
    }

    // 환기 경고: 경고음 + 화면 번쩍임 3회 → 처리 후 비움
    LaunchedEffect(activeAlert) {
        val alert = activeAlert ?: return@LaunchedEffect
        if (viewModel.soundAlertEnabled.value) {
            com.study.clock.utils.SoundAlertHelper.playAlert(context, alertEscalated)
        }
        repeat(if (alertEscalated) 5 else 3) {
            alertFlash.animateTo(0.55f, animationSpec = tween(140))
            alertFlash.animateTo(0f, animationSpec = tween(260))
        }
        viewModel.clearAlert()
    }

    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent()
                        viewModel.resetSleepMode()
                    }
                }
            }
    ) {
        Scaffold(containerColor = BgPrimary) { padding ->

            if (isLandscape) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.safeDrawing)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 좌측 컨트롤 패널 (과제 정보, 과제 큐, 제어 버튼)
                    Column(
                        modifier = Modifier
                            .weight(1.2f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(0.dp)
                    ) {
                        // 1. 가로형 컴팩트 TopBar 카드
                        val borderColor = when (concentrationState) {
                            "FOCUSED", "ACTIVE_NOTE_TAKING" -> FocusGreen
                            "THINKING", "BALANCED_ADJUSTING" -> FocusYellow
                            "SPACING_OUT" -> FocusYellow
                            "DISTRACTED" -> FocusRed
                            "DROWSY", "FALLING_ASLEEP" -> FocusRed
                            "OUT_OF_FRAME" -> FocusYellow
                            "ABSENT" -> FocusGray
                            else -> FocusGray
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(32.dp))
                                .background(BgCard)
                                .border(1.dp, BgCardElevated, RoundedCornerShape(32.dp))
                                .padding(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = onBack) {
                                    Icon(Icons.Default.ArrowBack, contentDescription = null, tint = TextPrimary)
                                }
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    val task = currentTask
                                    val title = if (task != null) task.subject else "모든 과제 완료"
                                    Text(text = title, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                    if (task != null) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(top = 2.dp)
                                        ) {
                                            Text(
                                                text = "${currentIndex + 1} / ${tasks.size} 과목",
                                                color = TextSecondary,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .size(4.dp)
                                                    .clip(CircleShape)
                                                    .background(TextSecondary.copy(alpha = 0.4f))
                                            )
                                            Text(
                                                text = "상태: ${concentrationLabel(concentrationState)}",
                                                color = TextPrimary,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                                
                                Spacer(modifier = Modifier.width(8.dp))
                                
                                if (hasCameraPermission) {
                                    Box(
                                        modifier = Modifier
                                            .size(96.dp)
                                            .clip(CircleShape)
                                            .background(borderColor.copy(alpha = 0.15f))
                                            .border(2.dp, borderColor, CircleShape)
                                            .padding(2.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CameraPreview(
                                            config = viewModel.analysisConfig,
                                            isLoggingEnabled = isLoggingEnabled,
                                            onConcentrationResult = { result ->
                                                viewModel.handleConcentrationResult(result)
                                            }
                                        )
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(Color.Gray),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("카메라", color = Color.White, fontSize = 10.sp)
                                    }
                                }
                            }
                        }

                        // 2. 과제 큐 리스트 (남은 과목 미리보기)
                        if (tasks.isNotEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .padding(vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                tasks.forEachIndexed { index, task ->
                                    val isDone = index < currentIndex
                                    val isCurrent = index == currentIndex
                                    val subjectColors = mapOf(
                                        "수학" to SubjectMath, "영어" to SubjectEng,
                                        "국어" to SubjectKor, "과학" to SubjectSci, "사회" to SubjectSoc
                                    )
                                    val taskColor = subjectColors[task.subject] ?: FocusGray
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(
                                                when {
                                                    isCurrent -> taskColor.copy(alpha = 0.18f)
                                                    isDone -> BgCardElevated.copy(alpha = 0.4f)
                                                    else -> Color.Transparent
                                                }
                                            )
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(if (isDone) FocusGray else taskColor)
                                        )
                                        Text(
                                            text = task.subject,
                                            color = if (isDone) TextSecondary.copy(alpha = 0.5f) else if (isCurrent) taskColor else TextSecondary,
                                            fontSize = 12.sp,
                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                            modifier = Modifier.weight(1f)
                                        )
                                        val taskMin = task.totalSeconds / 60
                                        Text(
                                            text = "${taskMin}분",
                                            color = if (isDone) TextSecondary.copy(alpha = 0.4f) else TextSecondary,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                        if (isDone) {
                                            Text("✓", color = AccentGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }

                        // 3. 가로 최적화 프리미엄 버튼 패널
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(64.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (!isRunning && !showCompletionDialog && currentIndex < tasks.size) {
                                Button(
                                    onClick = { viewModel.startTimer() },
                                    colors = ButtonDefaults.buttonColors(containerColor = AccentPeach, contentColor = Color.White),
                                    shape = RoundedCornerShape(32.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp),
                                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp)
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("▶", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                        Text("집중 시작하기", fontWeight = FontWeight.Bold, fontSize = 14.sp, letterSpacing = 0.5.sp)
                                    }
                                }
                            } else if (isRunning && !showCompletionDialog) {
                                Button(
                                    onClick = { viewModel.finishEarly() },
                                    colors = ButtonDefaults.buttonColors(containerColor = BgCardElevated, contentColor = TextPrimary),
                                    shape = RoundedCornerShape(32.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, TextSecondary.copy(alpha = 0.15f))
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("⏹", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = FocusRed)
                                        Text("과제 완료 및 종료", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                                    }
                                }
                            } else if (currentIndex >= tasks.size) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            viewModel.resetTimerState(keepTasks = false)
                                            viewModel.selectedTab.value = 0
                                            onBack()
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = AccentPeach, contentColor = Color.White),
                                        shape = RoundedCornerShape(32.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp)
                                    ) {
                                        Text("확인", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    }
                                    
                                    Button(
                                        onClick = {
                                            viewModel.resetTimerState(keepTasks = false)
                                            viewModel.selectedTab.value = 1
                                            onBack()
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = BgPrimary),
                                        shape = RoundedCornerShape(32.dp),
                                        modifier = Modifier
                                            .weight(1.2f)
                                            .fillMaxHeight(),
                                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp)
                                    ) {
                                        Text("집중도 분석", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }

                    // 우측 타이머 다이얼 패널 — 기기 화면 높이에 맞춰 동적 크기
                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center
                    ) {
                        val dialSize = (maxHeight * 0.85f).coerceIn(160.dp, 260.dp)
                        androidx.compose.animation.AnimatedVisibility(
                            visible = tasks.isNotEmpty(),
                            enter = fadeIn() + expandIn(),
                            exit = fadeOut() + shrinkOut()
                        ) {
                            CozyTimerDial(
                                tasks = tasks,
                                currentIndex = currentIndex,
                                currentTaskTimeLeft = currentTaskTimeLeft,
                                totalTimeLeft = totalTimeLeft,
                                totalSecondsAll = totalSecondsAll,
                                dialSize = dialSize
                            )
                        }
                    }
                }
            } else {
                // 기존 세로 모드 UI 보존
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    TimerTopBar(
                        currentTask = currentTask,
                        currentIndex = currentIndex,
                        totalTasksCount = tasks.size,
                        onBack = onBack,
                        hasCameraPermission = hasCameraPermission,
                        concentrationState = concentrationState,
                        analysisConfig = viewModel.analysisConfig,
                        isLoggingEnabled = isLoggingEnabled,
                        onConcentrationResult = { result ->
                            viewModel.handleConcentrationResult(result)
                        }
                    )

                    Spacer(modifier = Modifier.weight(1f))

                    AnimatedVisibility(
                        visible = tasks.isNotEmpty(),
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(28.dp)
                        ) {
                            val showChart = showCompletionDialog || currentIndex >= tasks.size
                            androidx.compose.animation.AnimatedContent(
                                targetState = showChart,
                                transitionSpec = {
                                    fadeIn(tween(400)) togetherWith fadeOut(tween(200))
                                },
                                label = "dial_chart_switch"
                            ) { isChart ->
                                if (isChart) {
                                    SessionChartPanel(
                                        subject = currentTask?.subject ?: tasks.getOrNull(currentIndex - 1)?.subject,
                                        chartData = sessionChartData,
                                        report = sessionReport,
                                        modifier = Modifier.size(320.dp)
                                    )
                                } else {
                                    CozyTimerDial(
                                        tasks = tasks,
                                        currentIndex = currentIndex,
                                        currentTaskTimeLeft = currentTaskTimeLeft,
                                        totalTimeLeft = totalTimeLeft,
                                        totalSecondsAll = totalSecondsAll,
                                        dialSize = 320.dp
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(80.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!isRunning && !showCompletionDialog && currentIndex < tasks.size) {
                                    Button(
                                        onClick = { viewModel.startTimer() },
                                        colors = ButtonDefaults.buttonColors(containerColor = AccentPeach, contentColor = Color.White),
                                        shape = RoundedCornerShape(32.dp),
                                        modifier = Modifier
                                            .fillMaxWidth(0.85f)
                                            .height(56.dp),
                                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp)
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("▶", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                            Text("집중 시작하기", fontWeight = FontWeight.Bold, fontSize = 16.sp, letterSpacing = 0.5.sp)
                                        }
                                    }
                                } else if (isRunning && !showCompletionDialog) {
                                    Button(
                                        onClick = { viewModel.finishEarly() },
                                        colors = ButtonDefaults.buttonColors(containerColor = BgCardElevated, contentColor = TextPrimary),
                                        shape = RoundedCornerShape(32.dp),
                                        modifier = Modifier
                                            .fillMaxWidth(0.85f)
                                            .height(56.dp),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, TextSecondary.copy(alpha = 0.15f))
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("⏹", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = FocusRed)
                                            Text("과제 완료 및 종료", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextPrimary)
                                        }
                                    }
                                } else if (currentIndex >= tasks.size) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth(0.85f)
                                            .height(56.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Button(
                                            onClick = {
                                                viewModel.resetTimerState(keepTasks = false)
                                                viewModel.selectedTab.value = 0
                                                onBack()
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = AccentPeach, contentColor = Color.White),
                                            shape = RoundedCornerShape(32.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxHeight(),
                                            elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp)
                                        ) {
                                            Text("확인", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                        }
                                        
                                        Button(
                                            onClick = {
                                                viewModel.resetTimerState(keepTasks = false)
                                                viewModel.selectedTab.value = 1
                                                onBack()
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = BgPrimary),
                                            shape = RoundedCornerShape(32.dp),
                                            modifier = Modifier
                                                .weight(1.2f)
                                                .fillMaxHeight(),
                                            elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp)
                                        ) {
                                            Text("집중도 분석", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    
                    Spacer(modifier = Modifier.weight(1.2f))
                }
            }
        }

        // 환기 경고 번쩍임 — 화면 전체를 짧게 붉게 덮고 무엇 때문인지 알려준다.
        if (alertFlash.value > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(FocusRed.copy(alpha = alertFlash.value)),
                contentAlignment = Alignment.Center
            ) {
                val message = when (activeAlert) {
                    com.study.clock.concentration.engine.AlertKind.ABSENT     -> "자리로 돌아와 주세요"
                    com.study.clock.concentration.engine.AlertKind.LOW_SCORE  -> "집중이 흐트러졌어요. 다시 해볼까요?"
                    com.study.clock.concentration.engine.AlertKind.DISTRACTED -> "잠깐 쉬었다 할까요?"
                    null -> ""
                }
                if (message.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(32.dp))
                            .background(TextPrimary.copy(alpha = 0.9f))
                            .padding(horizontal = 28.dp, vertical = 16.dp)
                    ) {
                        Text(message, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    }
                }
            }
        }

        // 딴짓 경고 오버레이 (지속 표시). 소리는 경고 엔진이 쿨다운과 함께 일원 관리한다.
        val isDistracted = concentrationState == "SPACING_OUT" || concentrationState == "DISTRACTED"
        val feedbackEnabled by viewModel.realtimeFeedbackEnabled.collectAsState()

        androidx.compose.animation.AnimatedVisibility(
            visible = isRunning && isDistracted && feedbackEnabled,
            enter = fadeIn(animationSpec = tween(300)),
            exit = fadeOut(animationSpec = tween(500)),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(FocusRed.copy(alpha = 0.15f))
                    .border(6.dp, FocusRed.copy(alpha = 0.6f)),
                contentAlignment = Alignment.TopCenter
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = if (isLandscape) 20.dp else 80.dp)
                        .clip(RoundedCornerShape(32.dp))
                        .background(FocusRed.copy(alpha = 0.85f))
                        .padding(horizontal = 24.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "집중이 흐트러진 것 같아요",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        letterSpacing = 0.5.sp
                    )
                }
            }
        }

        // 자세 이탈(OUT_OF_FRAME) 안내 배너 — 자리엔 있으나 얼굴이 프레임을 벗어난 경우
        val isOutOfFrame = concentrationState == "OUT_OF_FRAME"
        androidx.compose.animation.AnimatedVisibility(
            visible = isRunning && isOutOfFrame,
            enter = fadeIn(animationSpec = tween(300)),
            exit = fadeOut(animationSpec = tween(500)),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(FocusYellow.copy(alpha = 0.12f)),
                contentAlignment = Alignment.TopCenter
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = if (isLandscape) 20.dp else 80.dp)
                        .clip(RoundedCornerShape(32.dp))
                        .background(TextPrimary.copy(alpha = 0.85f))
                        .padding(horizontal = 24.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "얼굴이 화면에서 벗어났어요. 자세를 바로 해볼까요?",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        letterSpacing = 0.5.sp
                    )
                }
            }
        }

        // 절전 모드 오버레이.
        // 경고·넛지 중에는 걷어낸다 — 이 검은 막이 맨 위에 있어서, 걷지 않으면 밝기를 최대로
        // 올려도 학생에게 보이는 건 까만 화면뿐이고 번쩍임과 안내 문구가 모두 묻힌다.
        if (isSleepMode && activeAlert == null && !postureNudgeActive) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.95f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { viewModel.resetSleepMode() },
                contentAlignment = Alignment.BottomCenter
            ) {
                Text(
                    "화면을 터치하면 깨어납니다",
                    color = Color.White.copy(alpha = 0.4f),
                    modifier = Modifier.padding(bottom = 50.dp),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }

    if (showCompletionDialog) {
        CompletionDialog(
            currentTask = currentTask,
            report = sessionReport,
            onConfirm = {
                viewModel.completeTask()
            },
            onExtend = { extra ->
                viewModel.extendTask(extra.toLong())
            }
        )
    }
}

/**
 * 카메라 프리뷰. showGuide=true면 알고리즘에 최적인 거치 각도를 유도하는 반투명 사람 실루엣을
 * 오버레이한다(얼굴이 중앙~약간 위, 정면). 사용자가 실루엣에 맞춰 거치하면 검출 안정·각도 일관성↑.
 */
@Composable
fun CameraPreview(
    config: com.study.clock.concentration.config.AnalysisConfig = com.study.clock.concentration.config.AnalysisConfig.DEFAULT,
    isLoggingEnabled: Boolean = false,
    showGuide: Boolean = true,
    onMountGuidance: (String?) -> Unit = {},
    onMountChanged: (String?) -> Unit = {},
    onAutoCalibrated: () -> Unit = {},
    onConcentrationResult: (com.study.clock.ml.ConcentrationOutput) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    val cameraProviderFuture = remember { androidx.camera.lifecycle.ProcessCameraProvider.getInstance(context) }

    // 거치 정렬 안내(실루엣 색 피드백용). null이면 정렬 양호.
    var guidance by remember { mutableStateOf<String?>("얼굴이 보이도록 카메라 앞에 앉아 주세요") }

    // 아이디어 5: 세션 중 거치/자세 변경 감지용 기준값 (양안 거리·얼굴 중심)
    var baselineEyeSpan by remember { mutableStateOf<Float?>(null) }
    var baselineFaceCenter by remember { mutableStateOf<Float?>(null) }
    var mountChangedBanner by remember { mutableStateOf<String?>(null) }
    // 아이디어 3: 정렬+필기 자동 캘리브레이션 배너
    var autoCalibrated by remember { mutableStateOf(false) }

    // 센서 방향 추종으로 실시간 갱신할 use-case 참조 (항목 1) — analyzer 람다가 참조하므로 먼저 선언
    val previewRef = remember { mutableStateOf<androidx.camera.core.Preview?>(null) }
    val analysisRef = remember { mutableStateOf<androidx.camera.core.ImageAnalysis?>(null) }

    val analyzer = remember(config, isLoggingEnabled) {
        com.study.clock.ml.ConcentrationAnalyzer(context, config, isLoggingEnabled) { result ->
            val (g, eyeSpan, centerY) = computeMountGuidanceEx(result.faceResult)
            guidance = g
            onMountGuidance(g)

            // 아이디어 6/5: eyeSpan·중심으로 거치 변경 감지
            if (eyeSpan != null && centerY != null) {
                val span = baselineEyeSpan
                val center = baselineFaceCenter
                if (span == null) {
                    // 정렬 완료 시 기준 확정
                    if (g == null) { baselineEyeSpan = eyeSpan; baselineFaceCenter = centerY }
                } else {
                    val spanDelta = kotlin.math.abs(eyeSpan - span)
                    val posDelta = if (center != null) kotlin.math.abs(centerY - center) else 0f
                    if (com.study.clock.concentration.analyzer.ConcentrationRules.isMountChanged(spanDelta, posDelta)) {
                        // 센서가 튀면(기기 움직임) 거치 변경, 아니면 자세 변경으로 간주
                        if (result.isDeviceMoving) {
                            mountChangedBanner = "거치가 바뀌었어요"
                        } else if (mountChangedBanner == null) {
                            mountChangedBanner = "자세를 바로 해주세요"
                        }
                    } else {
                        mountChangedBanner = null
                    }
                }
            }
            // 원형 프리뷰 안에 그리면 글이 잘리므로, 안내는 콜백으로 부모 카드(전체폭)에서 렌더한다.
            onMountChanged(mountChangedBanner)

            // 아이디어 3: 정렬+필기 → 자동 캘리브레이션 (한 번만)
            if (!autoCalibrated) {
                val isWriting = result.signals?.writingActivity ?: 0f >= 0.5f
                if (com.study.clock.concentration.analyzer.ConcentrationRules
                        .isAutoCalibrationReady(g == null, isWriting)) {
                    autoCalibrated = true
                    onAutoCalibrated()
                }
            }

            // 화면 회전(180° 뒤집힘 포함)은 OrientationEventListener가 단일 소스로 관리한다.
            // (얼굴-어깨 기반 추정 보정은 깊은 필기 자세에서 오작동하고 센서 회전과 충돌해 제거)

            onConcentrationResult(result)
        }
    }

    DisposableEffect(Unit) {
        // 항목 1: 단말의 물리적 방향(가속도)을 추종해 targetRotation 갱신. 거꾸로/옆 거치도 보정 →
        // MediaPipe가 항상 똑바로 된 얼굴을 받아 180° 반전 시 검출 실패(ABSENT)가 사라진다.
        val orientationListener = object : android.view.OrientationEventListener(context) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == android.view.OrientationEventListener.ORIENTATION_UNKNOWN) return
                val rotation = when (orientation) {
                    in 45 until 135 -> android.view.Surface.ROTATION_270
                    in 135 until 225 -> android.view.Surface.ROTATION_180
                    in 225 until 315 -> android.view.Surface.ROTATION_90
                    else -> android.view.Surface.ROTATION_0
                }
                previewRef.value?.targetRotation = rotation
                analysisRef.value?.targetRotation = rotation
            }
        }
        if (orientationListener.canDetectOrientation()) orientationListener.enable()
        onDispose {
            orientationListener.disable()
            analyzer.release()
        }
    }

    val displayRotation = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
        context.display?.rotation ?: android.view.Surface.ROTATION_0
    } else {
        @Suppress("DEPRECATION")
        (context.getSystemService(android.content.Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.rotation
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { ctx ->
                androidx.camera.view.PreviewView(ctx).apply {
                    implementationMode = androidx.camera.view.PreviewView.ImplementationMode.COMPATIBLE
                    val executor = androidx.core.content.ContextCompat.getMainExecutor(ctx)
                    cameraProviderFuture.addListener({
                        val cameraProvider = cameraProviderFuture.get()
                        val preview = androidx.camera.core.Preview.Builder()
                            .setTargetRotation(displayRotation)
                            .build().also { it.setSurfaceProvider(surfaceProvider) }

                        val imageAnalysis = androidx.camera.core.ImageAnalysis.Builder()
                            .setTargetResolution(config.targetResolution)
                            .setTargetRotation(displayRotation)
                            .setBackpressureStrategy(androidx.camera.core.ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                            .also { it.setAnalyzer(executor, analyzer) }

                        previewRef.value = preview
                        analysisRef.value = imageAnalysis

                        try {
                            cameraProvider.unbindAll()
                            cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                androidx.camera.core.CameraSelector.DEFAULT_FRONT_CAMERA,
                                preview,
                                imageAnalysis
                            )
                        } catch (e: Exception) { e.printStackTrace() }
                    }, executor)
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(Color.DarkGray)
        )

        if (showGuide) {
            // 최적 거치 유도용 반투명 사람 실루엣. 정렬되면 초록, 어깋나면 흰색.
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val cx = w / 2f
                val guide = if (guidance == null) Color(0xFF4CAF50) else Color.White.copy(alpha = 0.55f)
                val stroke = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = w * 0.018f, cap = StrokeCap.Round
                )
                // 머리
                drawCircle(
                    color = guide,
                    radius = w * 0.16f,
                    center = Offset(cx, h * 0.40f),
                    style = stroke
                )
                // 어깔 (목→양 어깔 공선)
                val shoulders = Path().apply {
                    moveTo(w * 0.16f, h * 1.02f)
                    quadraticBezierTo(w * 0.30f, h * 0.66f, cx, h * 0.66f)
                    quadraticBezierTo(w * 0.70f, h * 0.66f, w * 0.84f, h * 1.02f)
                }
                drawPath(path = shoulders, color = guide, style = stroke)
            }
        }

        // 거치/자세 변경·자동 캘리브레이션 안내는 부모 카드에서 전체폭으로 렌더(원에 잘리지 않도록).
    }
}


/**
 * 얼굴 랜드마크 bbox + 양안 거리(eyeSpan)로 거치 정렬 안내 메시지를 산애(Triple).
 * 아이디어 6: bbox 폭 대신 양안 거리(landmarks[33]~[263] x 간격)로 가깝게/멀리 안내.
 * 반환: Triple(guidance, eyeSpan, faceCenterY). 정렬 양호면 guidance==null.
 */
private fun computeMountGuidanceEx(
    faceResult: com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult?
): Triple<String?, Float?, Float?> {
    val faces = faceResult?.faceLandmarks()
    if (faces.isNullOrEmpty()) {
        return Triple(
            com.study.clock.concentration.analyzer.ConcentrationRules.mountGuidance(false, 0f, 0f, 0f),
            null, null
        )
    }
    val lm = faces[0]
    var minX = 1f; var maxX = 0f; var minY = 1f; var maxY = 0f
    for (p in lm) {
        minX = minOf(minX, p.x()); maxX = maxOf(maxX, p.x())
        minY = minOf(minY, p.y()); maxY = maxOf(maxY, p.y())
    }
    // 아이디어 6: 양안 거리 = 좌안 외측(33) ~ 우안 외측(263) x 좌표 간격
    val eyeSpan = if (lm.size > 263) kotlin.math.abs(lm[263].x() - lm[33].x()) else null
    val centerY = (minY + maxY) / 2f
    val guidance = com.study.clock.concentration.analyzer.ConcentrationRules.mountGuidance(
        faceFound = true,
        centerX = (minX + maxX) / 2f,
        centerY = centerY,
        widthFrac = maxX - minX,
        eyeSpan = eyeSpan
    )
    return Triple(guidance, eyeSpan, centerY)
}

@Composable
fun TimerTopBar(
    currentTask: HomeworkTask?,
    currentIndex: Int,
    totalTasksCount: Int,
    onBack: () -> Unit,
    hasCameraPermission: Boolean = true,
    concentrationState: String = "CALIBRATING",
    analysisConfig: com.study.clock.concentration.config.AnalysisConfig = com.study.clock.concentration.config.AnalysisConfig.DEFAULT,
    isLoggingEnabled: Boolean = false,
    onConcentrationResult: (com.study.clock.ml.ConcentrationOutput) -> Unit = {}
) {
    val borderColor = when (concentrationState) {
        "FOCUSED", "ACTIVE_NOTE_TAKING" -> FocusGreen
        "THINKING", "BALANCED_ADJUSTING" -> FocusYellow
        "SPACING_OUT" -> FocusYellow
        "DISTRACTED" -> FocusRed
        "DROWSY", "FALLING_ASLEEP" -> FocusRed
        "OUT_OF_FRAME" -> FocusYellow
        "ABSENT" -> FocusGray
        else -> FocusGray
    }

    var mountGuidance by remember { mutableStateOf<String?>(null) }
    var mountNotice by remember { mutableStateOf<String?>(null) }   // 거치/자세 변경 안내
    var calibrated by remember { mutableStateOf(false) }            // 집중 기준 확정 여부

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(32.dp))
            .background(BgCard)
            .border(1.dp, BgCardElevated, RoundedCornerShape(32.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = null, tint = TextPrimary) }
            Spacer(Modifier.width(8.dp))
            Column {
                val title = if (currentTask != null) currentTask.subject else "모든 과제 완료"
                Text(text = title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                if (currentTask != null) {
                    Text(
                        text = "${currentIndex + 1} / $totalTasksCount 번째 과목",
                        color = TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            if (hasCameraPermission) {
                Box(
                    modifier = Modifier
                        .size(108.dp)
                        .clip(CircleShape)
                        .background(borderColor.copy(alpha = 0.15f))
                        .border(2.dp, borderColor, CircleShape)
                        .padding(2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CameraPreview(
                        config = analysisConfig,
                        isLoggingEnabled = isLoggingEnabled,
                        onMountGuidance = { mountGuidance = it },
                        onMountChanged = { mountNotice = it },
                        onAutoCalibrated = { calibrated = true },
                        onConcentrationResult = onConcentrationResult
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(50.dp)
                        .clip(CircleShape)
                        .background(Color.Gray),
                    contentAlignment = Alignment.Center
                ) {
                    Text("카메라", color = Color.White, fontSize = 12.sp)
                }
            }
        }

        // 거치 정렬/자세 변경 안내 배너 — 프리뷰 원에 가리지 않도록 카드 전체폭. 정렬 안내 우선.
        val notice = mountGuidance ?: mountNotice
        if (hasCameraPermission && notice != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(FocusYellow.copy(alpha = 0.35f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("📷", fontSize = 15.sp)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = notice,
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // 집중 기준 확정 확인 배너
        if (hasCameraPermission && calibrated) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(FocusGreen.copy(alpha = 0.35f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "✓ 집중 기준 확정",
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (currentTask != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(borderColor)
                )
                Text(
                    text = "상태: ${concentrationLabel(concentrationState)}",
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
fun CozyTimerDial(
    tasks: List<HomeworkTask>,
    currentIndex: Int,
    currentTaskTimeLeft: Long,
    totalTimeLeft: Long,
    totalSecondsAll: Long,
    dialSize: androidx.compose.ui.unit.Dp = 320.dp
) {
    val currentTask = tasks.getOrNull(currentIndex)
    val subject = currentTask?.subject ?: "대기 중"
    val category = currentTask?.category ?: "기타"
    
    val subjectColors = remember {
        mapOf(
            "수학" to SubjectMath,
            "영어" to SubjectEng,
            "국어" to SubjectKor,
            "과학" to SubjectSci,
            "사회" to SubjectSoc
        ).withDefault { FocusGray }
    }

    val overallProgress = if (totalSecondsAll > 0) (totalSecondsAll - totalTimeLeft).toFloat() / totalSecondsAll else 0f
    
    val isLowTime = currentTaskTimeLeft > 0 && currentTaskTimeLeft < (tasks.getOrNull(currentIndex)?.totalSeconds ?: 0) * 0.1
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(500, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "alpha"
    )
    val timeTextColor by animateColorAsState(
        targetValue = if (isLowTime) FocusRed else TextPrimary,
        animationSpec = tween(300),
        label = "color"
    )

    val isSmallScale = dialSize < 300.dp
    val timeTextSize = if (isSmallScale) 30.sp else 42.sp
    val subjectTextSize = if (isSmallScale) 13.sp else 15.sp
    val categoryTextSize = if (isSmallScale) 10.sp else 12.sp
    val detailTextSize = if (isSmallScale) 10.sp else 11.sp
    val totalProgressTextSize = if (isSmallScale) 9.sp else 10.sp
    
    val strokeWidthDp = if (isSmallScale) 15.dp else 22.dp
    val outerPadding = if (isSmallScale) 8.dp else 12.dp
    val borderStrokeWidth = if (isSmallScale) 1.dp else 1.5.dp
    val dotRadius = if (isSmallScale) 3.5.dp else 5.dp
    val indicatorOuterRadius = if (isSmallScale) 6.dp else 8.dp
    val indicatorInnerRadius = if (isSmallScale) 3.5.dp else 5.dp
    val contentPadding = if (isSmallScale) 12.dp else 24.dp
    val spacerSubjectTime = if (isSmallScale) 4.dp else 12.dp

    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(dialSize)) {
        // 1. 도넛 궤도 세그먼트 드로잉 (Canvas)
        Canvas(modifier = Modifier.fillMaxSize().padding(outerPadding)) {
            val center = Offset(size.width / 2, size.height / 2)
            val strokeWidth = strokeWidthDp.toPx()
            val radius = (size.width - strokeWidth) / 2
            var startAngle = -90f
            
            // 미세 크림 테두리 링
            drawCircle(
                color = BgCardElevated,
                radius = radius + strokeWidth / 2,
                center = center,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = borderStrokeWidth.toPx())
            )

            tasks.forEachIndexed { index, task ->
                val sweepAngle = (task.totalSeconds.toFloat() / totalSecondsAll) * 360f
                val color = subjectColors.getValue(task.subject)
                val displayColor = if (index < currentIndex) color.copy(alpha = 0.15f) else color
                
                // 도넛 세그먼트 아크
                drawArc(
                    color = displayColor, 
                    startAngle = startAngle, 
                    sweepAngle = sweepAngle, 
                    useCenter = false,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )
                
                // 알림 표시 — 링 바깥쪽 tick 선 + 원형 캡
                task.alertSecondsList.forEach { alertSec ->
                    val alertProgressWithinTask = (task.totalSeconds - alertSec).toFloat() / task.totalSeconds
                    val alertAngle = startAngle + (sweepAngle * alertProgressWithinTask)
                    val rad = Math.toRadians(alertAngle.toDouble())
                    val cosA = cos(rad).toFloat()
                    val sinA = sin(rad).toFloat()

                    val isPastAlert = index < currentIndex || (index == currentIndex && alertSec > currentTaskTimeLeft)
                    val tickColor  = if (isPastAlert) AccentPeach else AccentPeach.copy(alpha = 0.5f)
                    val tickLen    = (if (isSmallScale) 14.dp else 18.dp).toPx()
                    val tickWidth  = (if (isSmallScale) 3.dp  else 4.dp).toPx()
                    val capRadius  = (if (isSmallScale) 4.dp  else 5.5.dp).toPx()

                    // tick 시작(링 안쪽 가장자리)과 끝(링 바깥쪽 + 연장)
                    val startR = radius - strokeWidth / 2f
                    val endR   = radius + strokeWidth / 2f + tickLen
                    val sx = center.x + startR * cosA
                    val sy = center.y + startR * sinA
                    val ex = center.x + endR   * cosA
                    val ey = center.y + endR   * sinA

                    // 글로우 후광 (tick 위에 넓게 깔림)
                    drawLine(
                        color = tickColor.copy(alpha = 0.25f),
                        start = Offset(sx, sy),
                        end   = Offset(ex, ey),
                        strokeWidth = tickWidth * 3.5f,
                        cap = StrokeCap.Round
                    )
                    // tick 본체
                    drawLine(
                        color = tickColor,
                        start = Offset(sx, sy),
                        end   = Offset(ex, ey),
                        strokeWidth = tickWidth,
                        cap = StrokeCap.Round
                    )
                    // 바깥 끝 원형 캡 (강조)
                    drawCircle(
                        color = tickColor,
                        radius = capRadius,
                        center = Offset(ex, ey)
                    )
                    // 캡 중심 흰 점
                    drawCircle(
                        color = Color.White.copy(alpha = if (isPastAlert) 0.85f else 0.5f),
                        radius = capRadius * 0.45f,
                        center = Offset(ex, ey)
                    )
                }
                startAngle += sweepAngle
            }
            
            // 세련된 진행 궤도 인디케이터 도트 (시계 바늘을 감각적인 포인트 볼로 변형)
            val handAngle = -90f + (360f * overallProgress)
            val handRad = Math.toRadians(handAngle.toDouble())
            val indicatorX = center.x + radius * cos(handRad).toFloat()
            val indicatorY = center.y + radius * sin(handRad).toFloat()
            drawCircle(
                color = TextPrimary, 
                radius = indicatorOuterRadius.toPx(), 
                center = Offset(indicatorX, indicatorY),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx())
            )
            drawCircle(
                color = BgCard,
                radius = indicatorInnerRadius.toPx(),
                center = Offset(indicatorX, indicatorY)
            )
        }
        
        // 2. 글래스모피즘 코어 카드 (가운데 원형 플레이트)
        val coreSize = dialSize - (if (isSmallScale) 60.dp else 80.dp)
        Box(
            modifier = Modifier
                .size(coreSize)
                .clip(CircleShape)
                .background(BgCard.copy(alpha = 0.85f)) // 반투명 85%
                .border(borderStrokeWidth, BgCardElevated, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            // 현재 과목의 실시간 경과율 아크 드로잉 (사용자가 직관적으로 '흘러간 시간'을 확인할 수 있는 핵심 보조 링!)
            val currentTaskTotal = currentTask?.totalSeconds ?: 0L
            val currentTaskElapsed = if (currentTaskTotal > 0) currentTaskTotal - currentTaskTimeLeft else 0L
            val currentTaskProgress = if (currentTaskTotal > 0) currentTaskElapsed.toFloat() / currentTaskTotal else 0f
            
            if (currentTask != null && currentTaskTotal > 0) {
                Canvas(modifier = Modifier.fillMaxSize().padding(3.dp)) {
                    val strokeW = (if (isSmallScale) 3.dp else 4.dp).toPx()
                    val radiusInner = (size.width - strokeW) / 2
                    val centerInner = Offset(size.width / 2, size.height / 2)
                    
                    // 1) 잔잔하게 뒤에 깔려 있는 기본 크림색 트랙
                    drawCircle(
                        color = TextSecondary.copy(alpha = 0.05f),
                        radius = radiusInner,
                        center = centerInner,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokeW)
                    )
                    
                    // 2) 실시간으로 차오르는 현재 과목 진행 아크
                    drawArc(
                        color = subjectColors.getValue(subject),
                        startAngle = -90f,
                        sweepAngle = currentTaskProgress * 360f,
                        useCenter = false,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokeW, cap = StrokeCap.Round)
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(contentPadding)
            ) {
                // 현재 과목 배지 (오목하게 안착한 파스텔 배경 배지)
                if (currentTask != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(subjectColors.getValue(subject).copy(alpha = 0.1f))
                            .padding(horizontal = (if (isSmallScale) 10.dp else 14.dp), vertical = (if (isSmallScale) 4.dp else 6.dp))
                    ) {
                        Text(
                            text = subject,
                            color = subjectColors.getValue(subject),
                            fontWeight = FontWeight.Bold,
                            fontSize = subjectTextSize,
                            letterSpacing = 0.5.sp
                        )
                    }
                } else {
                    Text(
                        text = "학습 완료",
                        color = AccentGreen,
                        fontWeight = FontWeight.Bold,
                        fontSize = subjectTextSize
                    )
                }

                Spacer(modifier = Modifier.height(spacerSubjectTime))

                // 절대 겹치지 않는 타이머 숫자 텍스트!
                Text(
                    text = formatTime(currentTaskTimeLeft),
                    color = timeTextColor,
                    fontSize = timeTextSize,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.graphicsLayer { alpha = if (isLowTime) pulseAlpha else 1f }
                )

                Spacer(modifier = Modifier.height(if (isSmallScale) 3.dp else 6.dp))

                // 현재 과목의 구체적인 경과 시간 및 백분율 정보
                if (currentTask != null && currentTaskTotal > 0) {
                    val currentPercent = (currentTaskProgress * 100).toInt()
                    Text(
                        text = "진행률: $currentPercent% (${formatTime(currentTaskElapsed)} / ${formatTime(currentTaskTotal)})",
                        color = subjectColors.getValue(subject),
                        fontSize = detailTextSize,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                // 전체 과목 진행 퍼센테이지
                val percent = (overallProgress * 100).toInt()
                Text(
                    text = "전체 진행률: $percent%",
                    color = TextSecondary.copy(alpha = 0.7f),
                    fontSize = totalProgressTextSize,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
fun CompletionDialog(
    currentTask: HomeworkTask?,
    report: SessionReport? = null,
    onConfirm: () -> Unit,
    onExtend: (Int) -> Unit
) {
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    AlertDialog(
        onDismissRequest = { },
        containerColor = BgCard,
        modifier = Modifier.widthIn(max = 480.dp),
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        title = { 
            Text(
                "✨ ${currentTask?.subject} 과제 완료! ✨", 
                color = TextPrimary, 
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp
            ) 
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // 텔레그램으로 가는 것과 같은 그래프를 학생에게도 보여준다.
                // 점수(두 자리 숫자)는 여기에 올리지 않는다 — 계획과 견줄 수 없는 값이라
                // 자기평가로만 흐르기 쉽다. 대신 자리에 있던 시간으로 말한다.
                if (report != null) {
                    if (report.measurementUsable && report.chartData.size >= 2) {
                        SessionChartPanel(
                            subject = currentTask?.subject,
                            chartData = report.chartData,
                            report = report,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (isLandscape) 170.dp else 260.dp)
                        )
                    } else {
                        Text(
                            "카메라로 충분히 확인하지 못해서 이번엔 기록을 남기지 못했어요.",
                            color = TextSecondary,
                            fontSize = 14.sp
                        )
                    }
                }
                Text("과제가 완료되었나요?", color = TextSecondary, fontSize = 16.sp)
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = BgPrimary),
                shape = RoundedCornerShape(32.dp)
            ) { 
                Text("네 (다음 과목 ▶)", fontWeight = FontWeight.Bold) 
            }
        },
        dismissButton = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("시간 연장:", color = TextSecondary, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(5, 10, 15).forEach { extra ->
                        OutlinedButton(
                            onClick = { onExtend(extra) },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                            border = ButtonDefaults.outlinedButtonBorder.copy(brush = androidx.compose.ui.graphics.SolidColor(TextSecondary)),
                            shape = RoundedCornerShape(32.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) { 
                            Text("${extra}분", fontSize = 12.sp) 
                        }
                    }
                }
            }
        }
    )
}

private fun formatTime(seconds: Long): String {
    val m = seconds / 60
    val s = seconds % 60
    return "%02d:%02d".format(m, s)
}

@Composable
fun SessionChartPanel(
    subject: String?,
    chartData: List<Int>,
    report: SessionReport? = null,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(32.dp))
            .background(BgCard)
            .border(1.dp, BgCardElevated, RoundedCornerShape(32.dp))
            .padding(16.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 헤더: 과목 + 이 과제에 쓴 시간
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = subject ?: "학습 완료",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                if (report != null) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = "${report.actualSeconds / 60}",
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 26.sp
                        )
                        Spacer(Modifier.width(3.dp))
                        Text("분", color = TextSecondary, fontSize = 12.sp,
                            modifier = Modifier.padding(bottom = 4.dp))
                    }
                }
            }

            // 자리를 비운 시간과 횟수. 차트의 핑크 밴드가 '언제'를, 이 줄이 '얼마나'를 말한다.
            if (report != null && report.absentSeconds > 0) {
                val absentText = if (report.absentSeconds >= 60) "${report.absentSeconds / 60}분"
                                 else "${report.absentSeconds}초"
                Text(
                    text = if (report.absentEpisodes > 0)
                               "자리 비움 $absentText · ${report.absentEpisodes}번"
                           else "자리 비움 $absentText",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(8.dp))

            if (chartData.size >= 2) {
                Canvas(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    val w = size.width; val h = size.height
                    val n = chartData.size
                    val paddingL = 32f; val paddingB = 24f
                    val chartW = w - paddingL; val chartH = h - paddingB
                    val step = if (n > 1) chartW / (n - 1) else chartW

                    // 격자선
                    listOf(0f to "0", 0.5f to "50", 1f to "100").forEach { (ratio, label) ->
                        val y = chartH * (1f - ratio)
                        drawLine(color = Color(0xFFE2DDD7),
                            start = Offset(paddingL, y), end = Offset(w, y), strokeWidth = 1f)
                        drawContext.canvas.nativeCanvas.drawText(label, paddingL - 6f, y + 8f,
                            android.graphics.Paint().apply {
                                color = android.graphics.Color.parseColor("#7A7067")
                                textSize = 22f
                                textAlign = android.graphics.Paint.Align.RIGHT
                            })
                    }

                    // 좌표 (부재 -1 → null)
                    val coords: List<Offset?> = chartData.mapIndexed { i, s ->
                        if (s < 0) null else Offset(paddingL + i * step, chartH - (s / 100f) * chartH)
                    }

                    // 그라데이션 채움
                    val area = Path(); var aStarted = false; var lastPt: Offset? = null
                    for (ci in 0 until n) {
                        val curr = coords[ci] ?: continue
                        if (!aStarted) { area.moveTo(curr.x, chartH); area.lineTo(curr.x, curr.y); aStarted = true }
                        else { val p = lastPt!!; val cpx = (p.x + curr.x) / 2f; area.cubicTo(cpx, p.y, cpx, curr.y, curr.x, curr.y) }
                        lastPt = curr
                    }
                    if (aStarted && lastPt != null) { area.lineTo(lastPt!!.x, chartH); area.close() }
                    drawPath(area, brush = Brush.verticalGradient(
                        listOf(AccentGreen.copy(alpha = 0.25f), Color.Transparent), startY = 0f, endY = chartH))

                    // 부재 핑크 밴드
                    for (ci in 0 until n) {
                        if (chartData[ci] >= 0) continue
                        val x0 = paddingL + (if (ci == 0) 0f else ci * step - step / 2f)
                        val x1 = paddingL + (if (ci == n - 1) (n - 1) * step else ci * step + step / 2f)
                        drawRect(color = Color(0x37FF7890),
                            topLeft = Offset(x0, 0f), size = androidx.compose.ui.geometry.Size(x1 - x0, chartH))
                    }

                    // 곡선 (부재에서 끊김)
                    val line = Path(); var prevPt: Offset? = null
                    for (ci in 0 until n) {
                        val curr = coords[ci]
                        if (curr == null) { prevPt = null; continue }
                        if (prevPt == null) line.moveTo(curr.x, curr.y)
                        else { val cpx = (prevPt.x + curr.x) / 2f; line.cubicTo(cpx, prevPt.y, cpx, curr.y, curr.x, curr.y) }
                        prevPt = curr
                    }
                    drawPath(line, AccentGreen, style = Stroke(width = 3.5f, cap = StrokeCap.Round))

                    // 포인트 + 값 레이블
                    val showEvery = when { n <= 10 -> 1; n <= 20 -> 2; else -> 3 }
                    val valuePaint = android.graphics.Paint().apply {
                        color = android.graphics.Color.parseColor("#4A405A")
                        textSize = 22f; textAlign = android.graphics.Paint.Align.CENTER
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                    }
                    coords.forEachIndexed { i, pt ->
                        if (pt == null) return@forEachIndexed
                        if (i == 0 || i == n - 1 || i % showEvery == 0) {
                            drawCircle(Color(0xFFA8E6CF), radius = 7f, center = pt)
                            drawContext.canvas.nativeCanvas.drawText(
                                "${chartData[i]}", pt.x, pt.y - 12f, valuePaint)
                        }
                    }

                    // X축 시간 레이블
                    val xLabelPaint = android.graphics.Paint().apply {
                        color = android.graphics.Color.parseColor("#7A7067")
                        textSize = 20f; textAlign = android.graphics.Paint.Align.CENTER
                    }
                    val labelInterval = (n / 4).coerceAtLeast(1)
                    for (ci in chartData.indices) {
                        if (ci != 0 && ci != n - 1 && ci % labelInterval != 0) continue
                        val x = paddingL + ci * step
                        drawContext.canvas.nativeCanvas.drawText(
                            "${(ci * 30) / 60}분", x, h - 4f, xLabelPaint)
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text("공부를 시작하면 차트가 표시됩니다", color = TextSecondary, fontSize = 13.sp)
                }
            }
        }
    }
}

private fun concentrationLabel(state: String): String = when (state) {
    "FOCUSED"            -> "집중 중"
    "ACTIVE_NOTE_TAKING" -> "필기 중"
    "THINKING"           -> "생각 중"
    "BALANCED_ADJUSTING" -> "자세 조정"
    "SPACING_OUT"        -> "멍 때리는 중"
    "DISTRACTED"         -> "주의 분산"
    "DROWSY"             -> "졸음"
    "FALLING_ASLEEP"     -> "수면"
    "OUT_OF_FRAME"       -> "자세 이탈"
    "ABSENT"             -> "자리 비움"
    "CALIBRATING"        -> "보정 중"
    else                 -> state
}
