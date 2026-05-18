package com.homework.clock.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.homework.clock.data.HomeworkTask
import com.homework.clock.data.ConcentrationRecord
import com.homework.clock.ui.components.HcButton
import com.homework.clock.ui.components.HcCard
import com.homework.clock.ui.components.HcChip
import com.homework.clock.ui.components.HcToggleRow
import com.homework.clock.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: SettingsViewModel,
    onStartTimer: (List<HomeworkTask>) -> Unit
) {
    var selectedTab by remember { mutableStateOf(0) }

    Scaffold(
        containerColor = BgPrimary,
        bottomBar = {
            NavigationBar(
                containerColor = BgCardElevated,
                contentColor = TextPrimary
            ) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Box(Modifier.size(0.dp)) },
                    label = { Text("숙제 타이머") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = AccentGreen,
                        selectedTextColor = AccentGreen,
                        unselectedIconColor = TextSecondary,
                        unselectedTextColor = TextSecondary,
                        indicatorColor = BgCardElevated
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Box(Modifier.size(0.dp)) },
                    label = { Text("집중도") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = AccentGreen,
                        selectedTextColor = AccentGreen,
                        unselectedIconColor = TextSecondary,
                        unselectedTextColor = TextSecondary,
                        indicatorColor = BgCardElevated
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Box(Modifier.size(0.dp)) },
                    label = { Text("공유") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = AccentGreen,
                        selectedTextColor = AccentGreen,
                        unselectedIconColor = TextSecondary,
                        unselectedTextColor = TextSecondary,
                        indicatorColor = BgCardElevated
                    )
                )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding)) {
            when (selectedTab) {
                0 -> TimerTab(viewModel, onStartTimer)
                1 -> ConcentrationTab(viewModel)
                2 -> ShareTab(viewModel)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimerTab(
    viewModel: SettingsViewModel,
    onStartTimer: (List<HomeworkTask>) -> Unit
) {
    val subjects by viewModel.subjects.collectAsState()
    val categories by viewModel.categories.collectAsState()
    val confirmedTasks by viewModel.confirmedTasks.collectAsState()
    
    val currentSubject by viewModel.currentSubject.collectAsState()
    val currentCategory by viewModel.currentCategory.collectAsState()
    val currentTime by viewModel.currentTime.collectAsState()
    val currentReminders by viewModel.currentReminders.collectAsState()

    var showAddSubjectDialog by remember { mutableStateOf(false) }
    var showAddCategoryDialog by remember { mutableStateOf(false) }
    var showCustomTimeDialog by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("숙제 설정", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                if (confirmedTasks.isNotEmpty() || currentSubject != null) {
                    IconButton(onClick = { viewModel.resetAllTasks() }) { 
                        Icon(Icons.Default.Refresh, contentDescription = null, tint = FocusRed) 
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

        // Action Buttons at the bottom of the tab
        if (currentSubject != null) {
            Surface(color = BgPrimary, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(20.dp)) {
                val isEditing = viewModel.isEditing()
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
            Box(modifier = Modifier.align(Alignment.BottomCenter).padding(20.dp)) {
                HcButton(
                    text = "시작하기",
                    onClick = { onStartTimer(confirmedTasks) }
                )
            }
        }
    }

    if (showAddSubjectDialog) InputDialog(title = "과목 추가", onDismiss = { showAddSubjectDialog = false }, onConfirm = { viewModel.addSubject(it) })
    if (showAddCategoryDialog) InputDialog(title = "구분 추가", onDismiss = { showAddCategoryDialog = false }, onConfirm = { viewModel.addCategory(it) })
    if (showCustomTimeDialog) InputDialog(title = "시간 입력(분)", isNumber = true, onDismiss = { showCustomTimeDialog = false }, onConfirm = { viewModel.currentTime.value = it.toLongOrNull() ?: 25L })
}

@Composable
fun ConcentrationTab(viewModel: SettingsViewModel) {
    val records by viewModel.allRecords.collectAsState()
    val averageScore = if (records.isEmpty()) 0 else records.map { it.score }.average().toInt()

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Text("집중도 분석", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 20.dp))

        // 설정 섹션 (SettingsScreen에서 이동)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("설정", color = TextSecondary, fontSize = 14.sp)
            var concentrationEnabled by remember { mutableStateOf(true) }
            var realtimeFeedbackEnabled by remember { mutableStateOf(false) }
            
            HcCard(modifier = Modifier.fillMaxWidth()) {
                Column {
                    HcToggleRow(
                        label = "집중도 분석 기능",
                        checked = concentrationEnabled,
                        onCheckedChange = { concentrationEnabled = it }
                    )
                    if (concentrationEnabled) {
                        HcToggleRow(
                            label = "실시간 피드백",
                            checked = realtimeFeedbackEnabled,
                            onCheckedChange = { realtimeFeedbackEnabled = it }
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = { viewModel.recalibrate() },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = BgCardElevated, contentColor = TextPrimary),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("👀 눈 운동 다시 하기", fontSize = 14.sp)
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // 요약 카드 (HistoryScreen에서 이동)
        Text("요약", color = TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(bottom = 12.dp))
        HcCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("전체 평균 집중도", color = TextSecondary, fontSize = 14.sp)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("$averageScore 점", color = TextPrimary, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                }
                val indicatorColor = when {
                    averageScore >= 80 -> FocusGreen
                    averageScore >= 60 -> FocusYellow
                    else -> FocusRed
                }
                Box(
                    modifier = Modifier.size(24.dp).background(indicatorColor, RoundedCornerShape(12.dp))
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text("상세 기록", color = TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(bottom = 12.dp))

        if (records.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text("아직 저장된 기록이 없습니다.", color = TextSecondary, fontSize = 16.sp)
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 20.dp)
            ) {
                items(records) { record ->
                    RecordItem(record)
                }
            }
        }
    }
}

@Composable
fun ShareTab(viewModel: SettingsViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scriptUrl by viewModel.scriptUrl.collectAsState()
    val connections by viewModel.connections.collectAsState()
    val pairingStatus by viewModel.pairingStatus.collectAsState()
    val pairingCode by viewModel.pairingCode.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.fetchConnections()
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Text("학습 결과 공유", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 20.dp))

        // 1. 연결된 대상 목록 카드
        HcCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("연결된 대상", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                
                if (isLoading) {
                    CircularProgressIndicator(color = AccentGreen, modifier = Modifier.size(24.dp))
                } else if (connections.isEmpty()) {
                    Text("아직 연결된 대상이 없습니다.", color = TextSecondary)
                } else {
                    Text("${connections.size}개의 연결이 활성화되어 있습니다.", color = AccentGreen, fontWeight = FontWeight.Bold)
                    connections.forEach { chatId ->
                        Text("• 수신 대상 (ID: ${chatId.take(4)}***)", color = TextPrimary, fontSize = 14.sp)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // 2. 새로운 연결 추가 카드
        HcCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("새로운 공유 추가", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                
                if (isLoading && pairingStatus == PairingState.PENDING) {
                    CircularProgressIndicator(color = AccentGreen, modifier = Modifier.size(24.dp))
                } else {
                    when (pairingStatus) {
                        PairingState.PENDING -> {
                            Text("아래 링크를 공유할 사람에게 보내주세요.", color = TextPrimary)
                            Text("상대방이 링크를 누르고 [시작]을 터치하면 자동으로 연결됩니다.", color = TextSecondary, fontSize = 12.sp)
                            
                            Spacer(modifier = Modifier.height(8.dp))
                            
                            Text("페어링 코드: $pairingCode", color = AccentBlue, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            
                            Spacer(modifier = Modifier.height(8.dp))
                            
                            Button(
                                onClick = {
                                    val link = viewModel.getPairingDeepLink()
                                    val shareText = "📚 숙제시계 학습 결과를 공유받으시려면 아래 링크를 눌러주세요!\n$link"
                                    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(android.content.Intent.EXTRA_TEXT, shareText)
                                    }
                                    context.startActivity(android.content.Intent.createChooser(intent, "공유하기"))
                                },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = BgPrimary)
                            ) {
                                Text("📲 링크 보내기")
                            }
                        }
                        PairingState.CONNECTED -> {
                            Text("새로운 연결이 성공적으로 추가되었습니다!", color = AccentGreen)
                            Button(
                                onClick = { viewModel.startPairing() },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = BgPrimary)
                            ) {
                                Text("추가 연결 만들기")
                            }
                        }
                        PairingState.ERROR -> {
                            Text("연결에 실패했습니다. 다시 시도해주세요.", color = FocusRed)
                            Button(
                                onClick = { viewModel.startPairing() },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = BgPrimary)
                            ) {
                                Text("다시 시도")
                            }
                        }
                        PairingState.TIMEOUT -> {
                            Text("연결 시간이 초과되었습니다. 다시 시도해주세요.", color = FocusRed)
                            Button(
                                onClick = { viewModel.startPairing() },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = BgPrimary)
                            ) {
                                Text("다시 시도")
                            }
                        }
                        else -> {
                            Text("텔레그램으로 과제 활동 알림을 공유할 수 있습니다.", color = TextSecondary)
                            
                            Button(
                                onClick = { viewModel.startPairing() },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = BgPrimary)
                            ) {
                                Text("연결 링크 생성")
                            }
                        }
                    }
                }
            }
        }
    }
}
