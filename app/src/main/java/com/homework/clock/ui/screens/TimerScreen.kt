package com.homework.clock.ui.screens

import android.app.Activity
import android.view.WindowManager
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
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
import com.homework.clock.data.HomeworkTask
import com.homework.clock.ui.theme.*
import com.homework.clock.utils.NotificationHelper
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
    val showCompletionDialog by viewModel.showCompletionDialog.collectAsState()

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

    LaunchedEffect(isSleepMode) {
        activity?.window?.let { window ->
            val layoutParams = window.attributes
            layoutParams.screenBrightness = if (isSleepMode) 0.01f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = layoutParams
        }
    }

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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val concentrationState by viewModel.currentConcentrationState.collectAsState()
                TimerTopBar(
                    currentTask = currentTask,
                    currentIndex = currentIndex,
                    totalTasksCount = tasks.size,
                    onBack = onBack,
                    hasCameraPermission = hasCameraPermission,
                    concentrationState = concentrationState,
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
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        // 시작/종료 버튼
                        Box(modifier = Modifier.height(80.dp), contentAlignment = Alignment.Center) {
                            if (!isRunning && !showCompletionDialog && currentIndex < tasks.size) {
                                Button(
                                    onClick = { viewModel.startTimer() },
                                    colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = BgPrimary),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text("과제 시작하기", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                }
                            } else if (isRunning && !showCompletionDialog) {
                                Button(
                                    onClick = { viewModel.finishEarly() },
                                    colors = ButtonDefaults.buttonColors(containerColor = FocusRed, contentColor = TextPrimary),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text("먼저 끝내기", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                }
                            }
                        }

                        HomeworkClockCanvas(
                            tasks = tasks,
                            currentIndex = currentIndex,
                            currentTaskTimeLeft = currentTaskTimeLeft,
                            totalTimeLeft = totalTimeLeft,
                            totalSecondsAll = totalSecondsAll
                        )
                    }
                }
                
                Spacer(modifier = Modifier.weight(1f))
            }
        }

        // 절전 모드 오버레이
        if (isSleepMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { viewModel.resetSleepMode() },
                contentAlignment = Alignment.BottomCenter
            ) {
                Text(
                    "화면을 터치하면 깨어납니다",
                    color = TextSecondary.copy(alpha = 0.5f),
                    modifier = Modifier.padding(bottom = 40.dp),
                    fontSize = 14.sp
                )
            }
        }
    }

    if (showCompletionDialog) {
        val concentrationScore by viewModel.currentConcentrationScore.collectAsState()
        CompletionDialog(
            currentTask = currentTask,
            concentrationScore = concentrationScore,
            onConfirm = {
                viewModel.completeTask()
            },
            onExtend = { extra ->
                viewModel.extendTask(extra.toLong())
            }
        )
    }
}

@Composable
fun CameraPreview(
    onConcentrationResult: (com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult?) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    val cameraProviderFuture = remember { androidx.camera.lifecycle.ProcessCameraProvider.getInstance(context) }
    
    val analyzer = remember { 
        com.homework.clock.ml.ConcentrationAnalyzer(context) { result ->
            onConcentrationResult(result)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            analyzer.release()
        }
    }

    AndroidView(
        factory = { ctx ->
            val previewView = androidx.camera.view.PreviewView(ctx)
            val executor = androidx.core.content.ContextCompat.getMainExecutor(ctx)
            cameraProviderFuture.addListener({
                val cameraProvider = cameraProviderFuture.get()
                val preview = androidx.camera.core.Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }

                val imageAnalysis = androidx.camera.core.ImageAnalysis.Builder()
                    .setBackpressureStrategy(androidx.camera.core.ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also {
                        it.setAnalyzer(executor, analyzer)
                    }

                val cameraSelector = androidx.camera.core.CameraSelector.DEFAULT_FRONT_CAMERA

                try {
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        cameraSelector,
                        preview,
                        imageAnalysis
                    )
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }, executor)
            previewView
        },
        modifier = Modifier
            .size(50.dp)
            .clip(CircleShape)
            .background(Color.DarkGray)
    )
}

@Composable
fun TimerTopBar(
    currentTask: HomeworkTask?,
    currentIndex: Int,
    totalTasksCount: Int,
    onBack: () -> Unit,
    hasCameraPermission: Boolean = true,
    concentrationState: String = "CALIBRATING",
    onConcentrationResult: (com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult?) -> Unit = {}
) {
    val borderColor = when (concentrationState) {
        "FOCUSED" -> FocusGreen
        "THINKING" -> FocusYellow
        "SPACING_OUT" -> FocusYellow
        "DISTRACTED" -> FocusRed
        "ABSENT" -> FocusGray
        else -> FocusGray
    }

    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = null, tint = TextPrimary) }
        Spacer(Modifier.width(8.dp))
        Column {
            val title = if (currentTask != null) "${currentTask.subject} (${currentTask.category})" else "모든 과제 완료"
            Text(text = title, color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            if (currentTask != null) {
                Text(
                    text = "${currentIndex + 1} / $totalTasksCount 번째 과제 진행 중",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                Text(
                    text = "상태: $concentrationState",
                    color = borderColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        
        Spacer(modifier = Modifier.weight(1f))
        
        if (hasCameraPermission) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(borderColor)
                    .padding(2.dp),
                contentAlignment = Alignment.Center
            ) {
                CameraPreview(onConcentrationResult = onConcentrationResult)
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
}

@Composable
fun HomeworkClockCanvas(
    tasks: List<HomeworkTask>,
    currentIndex: Int,
    currentTaskTimeLeft: Long,
    totalTimeLeft: Long,
    totalSecondsAll: Long
) {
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

    val density = androidx.compose.ui.platform.LocalDensity.current
    val textPaint = remember(density) {
        android.graphics.Paint().apply {
            textSize = with(density) { 36.sp.toPx() }
            textAlign = android.graphics.Paint.Align.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
    }

    Box(contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(320.dp)) {
            val center = Offset(size.width / 2, size.height / 2)
            val radius = size.width / 2
            var startAngle = -90f
            
            tasks.forEachIndexed { index, task ->
                val sweepAngle = (task.totalSeconds.toFloat() / totalSecondsAll) * 360f
                val color = subjectColors.getValue(task.subject)
                val displayColor = if (index < currentIndex) color.copy(alpha = 0.2f) else color
                
                drawArc(color = displayColor, startAngle = startAngle, sweepAngle = sweepAngle, useCenter = true)
                
                // 과목명 텍스트
                val textAngle = startAngle + sweepAngle / 2
                val textRad = Math.toRadians(textAngle.toDouble())
                val textRadius = radius * 0.6f
                val x = center.x + textRadius * cos(textRad).toFloat()
                val y = center.y + textRadius * sin(textRad).toFloat()
                textPaint.color = android.graphics.Color.WHITE
                textPaint.alpha = if (index < currentIndex) 100 else 255
                drawContext.canvas.nativeCanvas.drawText(task.subject, x, y, textPaint)
                
                // 알림 점
                task.alertSecondsList.forEach { alertSec ->
                    val alertProgressWithinTask = (task.totalSeconds - alertSec).toFloat() / task.totalSeconds
                    val alertAngle = startAngle + (sweepAngle * alertProgressWithinTask)
                    val rad = Math.toRadians(alertAngle.toDouble())
                    val dotX = center.x + (radius - 12.dp.toPx()) * cos(rad).toFloat()
                    val dotY = center.y + (radius - 12.dp.toPx()) * sin(rad).toFloat()
                    val dotColor = if (index < currentIndex || (index == currentIndex && alertSec > currentTaskTimeLeft)) FocusYellow else FocusYellow.copy(alpha = 0.3f)
                    drawCircle(color = dotColor, radius = 5.dp.toPx(), center = Offset(dotX, dotY))
                }
                startAngle += sweepAngle
            }
            
            // 시계 바늘
            val handAngle = -90f + (360f * overallProgress)
            val handRad = Math.toRadians(handAngle.toDouble())
            val handEnd = Offset(center.x + (radius - 10.dp.toPx()) * cos(handRad).toFloat(), center.y + (radius - 10.dp.toPx()) * sin(handRad).toFloat())
            drawLine(color = TextPrimary, start = center, end = handEnd, strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(color = TextPrimary, radius = 8.dp.toPx(), center = center)
        }
        
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.offset(y = 100.dp)) {
            Text(
                text = formatTime(currentTaskTimeLeft),
                color = timeTextColor,
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.graphicsLayer { alpha = if (isLowTime) pulseAlpha else 1f }
            )
        }
    }
}

@Composable
fun CompletionDialog(
    currentTask: HomeworkTask?,
    concentrationScore: Int? = null,
    onConfirm: () -> Unit,
    onExtend: (Int) -> Unit
) {
    AlertDialog(
        onDismissRequest = { },
        containerColor = BgCard,
        title = { 
            Text(
                "✨ ${currentTask?.subject} 과제 완료! ✨", 
                color = TextPrimary, 
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp
            ) 
        },
        text = { 
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("과제가 완료되었나요?", color = TextSecondary, fontSize = 16.sp)
                val scoreText = if (concentrationScore != null) concentrationScore.toString() + "점" else "--점 (측정 중)"
                Text("집중도: $scoreText", color = AccentGreen, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = BgPrimary),
                shape = RoundedCornerShape(8.dp)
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
                            shape = RoundedCornerShape(8.dp),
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
