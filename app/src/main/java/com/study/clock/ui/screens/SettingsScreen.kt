package com.study.clock.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.study.clock.data.HomeworkTask
import com.study.clock.data.PairingState
import com.study.clock.ui.components.HcButton
import com.study.clock.ui.components.HcCard
import com.study.clock.ui.components.HcChip
import com.study.clock.ui.components.HcToggleRow
import com.study.clock.ui.theme.*

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onStartTimer: (List<HomeworkTask>) -> Unit,
    onNavigateToHistory: () -> Unit
) {
    val subjects by viewModel.subjects.collectAsState()
    val categories by viewModel.categories.collectAsState()
    val confirmedTasks by viewModel.confirmedTasks.collectAsState()
    
    val currentSubject by viewModel.currentSubject.collectAsState()
    val currentCategory by viewModel.currentCategory.collectAsState()
    val currentTime by viewModel.currentTime.collectAsState()
    val currentReminders by viewModel.currentReminders.collectAsState()

    val isParentConnected by viewModel.isParentConnected.collectAsState()
    val pairingStatus by viewModel.pairingStatus.collectAsState()

    var showAddSubjectDialog by remember { mutableStateOf(false) }
    var showAddCategoryDialog by remember { mutableStateOf(false) }
    var showCustomTimeDialog by remember { mutableStateOf(false) }
    var showParentConnectDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = BgPrimary,
        bottomBar = {
            if (currentSubject != null) {
                Surface(color = BgPrimary, modifier = Modifier.fillMaxWidth().padding(20.dp)) {
                    val isEditing by viewModel.isEditing.collectAsState()
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { if (isEditing) viewModel.cancelEdit() else viewModel.resetSelection() },
                            modifier = Modifier.weight(1f).height(56.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                            border = ButtonDefaults.outlinedButtonBorder.copy(brush = androidx.compose.ui.graphics.SolidColor(TextSecondary))
                        ) { Text("돌아가기", fontSize = 14.sp) }
                        
                        if (isEditing) {
                            Button(
                                onClick = { viewModel.deleteEditedTask() },
                                modifier = Modifier.weight(1f).height(56.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = FocusRed)
                            ) { Text("삭제", fontSize = 14.sp) }
                        }
                        
                        Button(
                            onClick = { viewModel.confirmCurrentTask() },
                            modifier = Modifier.weight(1f).height(56.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = BgPrimary)
                        ) { Text("확인", fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            } else if (confirmedTasks.isNotEmpty()) {
                Box(modifier = Modifier.padding(20.dp)) {
                    HcButton(
                        text = "시작하기",
                        onClick = { onStartTimer(confirmedTasks) }
                    )
                }
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp)) {
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("숙제 설정", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Row {
                    IconButton(onClick = onNavigateToHistory) { 
                        Icon(Icons.Default.List, contentDescription = "History", tint = TextPrimary) 
                    }
                    IconButton(onClick = { showParentConnectDialog = true }) { 
                        Icon(Icons.Default.Notifications, contentDescription = null, tint = if (isParentConnected) AccentGreen else TextSecondary) 
                    }
                    if (confirmedTasks.isNotEmpty() || currentSubject != null) {
                        IconButton(onClick = { viewModel.resetAllTasks() }) { 
                            Icon(Icons.Default.Refresh, contentDescription = null, tint = FocusRed) 
                        }
                    }
                }
            }

            LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(24.dp), contentPadding = PaddingValues(bottom = 100.dp)) {
                item {
                    SettingsSection(title = "과목 선택") {
                        FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            subjects.forEach { sub -> 
                                SelectableButton(text = sub, isSelected = currentSubject == sub, onClick = { viewModel.currentSubject.value = sub }) 
                            }
                            AddButton(onClick = { showAddSubjectDialog = true })
                        }
                    }
                }

                if (currentSubject != null) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                            SettingsSection(title = "구분 선택") {
                                FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    categories.forEach { cat -> 
                                        SelectableButton(text = cat, isSelected = currentCategory == cat, onClick = { viewModel.currentCategory.value = cat }) 
                                    }
                                    AddButton(onClick = { showAddCategoryDialog = true })
                                }
                            }
                            SettingsSection(title = "숙제 시간") {
                                FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    (10L..60L step 10L).forEach { time -> 
                                        SelectableButton(text = "${time}분", isSelected = currentTime == time, onClick = { viewModel.currentTime.value = time }) 
                                    }
                                    SelectableButton(text = "직접 입력", isSelected = currentTime !in (10L..60L step 10L), onClick = { showCustomTimeDialog = true })
                                }
                            }
                            SettingsSection(title = "미리 알림") {
                                FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SelectableButton(text = "없음", isSelected = currentReminders.isEmpty(), onClick = { viewModel.currentReminders.value = emptySet() })
                                    (5L..30L step 5L).forEach { min -> 
                                        SelectableButton(text = "${min}분 전", isSelected = currentReminders.contains(min), onClick = { viewModel.toggleReminder(min) }) 
                                    }
                                }
                            }
                        }
                        val logCtx = androidx.compose.ui.platform.LocalContext.current
                        OutlinedButton(
                            onClick = { com.study.clock.ml.GazeDataLogger.deleteAllLogs(logCtx) },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = FocusRed),
                            border = ButtonDefaults.outlinedButtonBorder.copy(brush = androidx.compose.ui.graphics.SolidColor(FocusRed)),
                            shape = RoundedCornerShape(32.dp),
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(vertical = 10.dp)
                        ) {
                            Text("로그 파일 전체 삭제", fontSize = 13.sp, color = FocusRed)
                        }
                    }
                }

                // 신규: 집중도 분석 섹션
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("집중도 분석", color = TextSecondary, fontSize = 14.sp)
                        var concentrationEnabled by remember { mutableStateOf(true) }
                        
                        val gazeLoggingEnabled by viewModel.gazeLoggingEnabled.collectAsState()
                        
                        HcCard(modifier = Modifier.fillMaxWidth()) {
                            Column {
                                HcToggleRow(
                                    label = "집중도 분석 기능",
                                    checked = concentrationEnabled,
                                    onCheckedChange = { concentrationEnabled = it }
                                )
                                if (concentrationEnabled) {
                                    val feedbackOn by viewModel.realtimeFeedbackEnabled.collectAsState()
                                    val soundOn by viewModel.soundAlertEnabled.collectAsState()
                                    HcToggleRow(
                                        label = "실시간 경고 (부재·집중 저하 환기)",
                                        checked = feedbackOn,
                                        onCheckedChange = { viewModel.setRealtimeFeedbackEnabled(it) }
                                    )
                                    HcToggleRow(
                                        label = "경고음",
                                        checked = soundOn,
                                        onCheckedChange = { viewModel.setSoundAlertEnabled(it) }
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))

                                    Spacer(modifier = Modifier.height(8.dp))
                                    HcToggleRow(
                                        label = "🛠️ [개발용] 로 데이터 & 영상 보존",
                                        checked = gazeLoggingEnabled,
                                        onCheckedChange = { viewModel.toggleGazeLogging(it) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 신규: 보호자 알림 설정 섹션
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("알림 설정", color = TextSecondary, fontSize = 14.sp)
                        HcCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showParentConnectDialog = true }
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("부모님 텔레그램 연결", color = TextPrimary, fontSize = 16.sp)
                                Text(
                                    text = if (isParentConnected) "연결됨 ✅" else "미연결",
                                    color = if (isParentConnected) AccentGreen else TextSecondary,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                }

                if (confirmedTasks.isNotEmpty() && currentSubject == null) {
                    item {
                        SettingsSection(title = "현재 선택된 과제 (클릭하여 수정)") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                confirmedTasks.forEach { task -> 
                                    SelectedTaskItem(task, onClick = { viewModel.editTask(task) }) 
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddSubjectDialog) InputDialog(title = "과목 추가", onDismiss = { showAddSubjectDialog = false }, onConfirm = { viewModel.addSubject(it) })
    if (showAddCategoryDialog) InputDialog(title = "구분 추가", onDismiss = { showAddCategoryDialog = false }, onConfirm = { viewModel.addCategory(it) })
    if (showCustomTimeDialog) InputDialog(title = "시간 입력(분)", isNumber = true, onDismiss = { showCustomTimeDialog = false }, onConfirm = { viewModel.currentTime.value = it.toLongOrNull() ?: 25L })
    
    if (showParentConnectDialog) {
        ParentConnectDialog(
            viewModel = viewModel,
            isConnected = isParentConnected,
            pairingStatus = pairingStatus,
            onDismiss = { showParentConnectDialog = false }
        )
    }
}

@Composable
fun ParentConnectDialog(
    viewModel: SettingsViewModel,
    isConnected: Boolean,
    pairingStatus: PairingState,
    onDismiss: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scriptUrl by viewModel.scriptUrl.collectAsState()
    var showScriptUrlInput by remember { mutableStateOf(scriptUrl.isEmpty()) }
    var urlInput by remember { mutableStateOf(scriptUrl) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isConnected) "부모님 연결됨 ✅" else "부모님 알림 연결") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (isConnected) {
                    Text("부모님 텔레그램에 알림이 전송됩니다.", color = TextPrimary)
                } else if (showScriptUrlInput) {
                    Text("서버 URL을 입력하세요 (최초 1회)", color = TextSecondary, fontSize = 12.sp)
                    TextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("Apps Script URL") },
                        singleLine = true
                    )
                } else {
                    when (pairingStatus) {
                        PairingState.PENDING -> {
                            Text("아래 링크를 부모님께 보내주세요.", color = TextPrimary)
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("부모님이 링크를 누르고 [시작]을 터치하면\n자동으로 연결됩니다.", color = TextSecondary, fontSize = 12.sp)
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("⏳ 연결 대기 중...", color = AccentBlue, fontWeight = FontWeight.Bold)
                        }
                        PairingState.ERROR -> {
                            Text("연결에 실패했습니다. 다시 시도해주세요.", color = FocusRed)
                        }
                        PairingState.TIMEOUT -> {
                            Text("연결 시간이 초과되었습니다. 다시 시도해주세요.", color = FocusRed)
                        }
                        else -> {
                            Text("부모님의 텔레그램으로\n과제 활동 알림을 보내드립니다.", color = TextPrimary)
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (isConnected) {
                TextButton(onClick = { viewModel.disconnectParent(); onDismiss() }) {
                    Text("연결 해제", color = FocusRed)
                }
            } else if (showScriptUrlInput) {
                TextButton(
                    onClick = {
                        if (urlInput.isNotEmpty()) {
                            viewModel.saveScriptUrl(urlInput)
                            showScriptUrlInput = false
                        }
                    },
                    enabled = urlInput.isNotEmpty()
                ) { Text("저장") }
            } else if (pairingStatus == PairingState.PENDING) {
                TextButton(onClick = {
                    val link = viewModel.getPairingDeepLink()
                    val shareText = "\uD83D\uDCDA Study Timer 알림을 받으시려면 아래 링크를 눌러주세요!\n$link"
                    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_TEXT, shareText)
                    }
                    context.startActivity(android.content.Intent.createChooser(intent, "부모님께 보내기"))
                }) { Text("📲 링크 보내기") }
            } else {
                TextButton(onClick = { viewModel.startPairing("부모님") }) {
                    Text("연결 시작")
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("닫기") } }
    )
}

@Composable
fun SelectedTaskItem(task: HomeworkTask, onClick: () -> Unit) {
    Surface(color = BgCardElevated, shape = RoundedCornerShape(32.dp), modifier = Modifier.fillMaxWidth().clickable { onClick() }) {
        Row(modifier = Modifier.padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column { 
                Text(task.subject, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(task.category, color = TextSecondary, fontSize = 12.sp) 
            }
            Text("${task.totalSeconds / 60}분", color = AccentGreen, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
    }
}

@Composable
fun SettingsSection(title: String, content: @Composable () -> Unit) {
    Column { 
        Text(title, color = TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(bottom = 12.dp))
        HcCard(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
fun SelectableButton(text: String, isSelected: Boolean, onClick: () -> Unit) {
    HcChip(text = text, selected = isSelected, onClick = onClick)
}

@Composable
fun AddButton(onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .background(BgCardElevated, RoundedCornerShape(12.dp))
            .size(40.dp)
    ) {
        Icon(Icons.Default.Add, contentDescription = "Add", tint = TextPrimary)
    }
}

@Composable
fun InputDialog(title: String, isNumber: Boolean = false, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val isError = isNumber && text.isNotEmpty() && text.toLongOrNull() == null
    
    AlertDialog(
        onDismissRequest = onDismiss, 
        title = { Text(title) }, 
        text = { 
            Column {
                TextField(
                    value = text, 
                    onValueChange = { text = it }, 
                    singleLine = true,
                    isError = isError,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = if (isNumber) androidx.compose.ui.text.input.KeyboardType.Number else androidx.compose.ui.text.input.KeyboardType.Text
                    )
                )
                if (isError) {
                    Text("숫자만 입력 가능합니다", color = FocusRed, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp, top = 4.dp))
                }
            }
        }, 
        confirmButton = { 
            TextButton(
                onClick = { if (text.isNotEmpty() && !isError) onConfirm(text); onDismiss() },
                enabled = text.isNotEmpty() && !isError
            ) { Text("확인") } 
        }, 
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } }
    )
}

infix fun LongRange.step(step: Long): LongProgression { return LongProgression.fromClosedRange(this.start, this.endInclusive, step) }
