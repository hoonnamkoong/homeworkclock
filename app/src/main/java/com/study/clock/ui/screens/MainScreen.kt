package com.study.clock.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.text.style.TextOverflow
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
import com.study.clock.data.HomeworkTask
import com.study.clock.data.ConcentrationRecord
import com.study.clock.data.PairingState
import com.study.clock.ui.components.HcButton
import com.study.clock.ui.components.HcCard
import com.study.clock.ui.components.HcChip
import com.study.clock.ui.components.HcToggleRow
import com.study.clock.ui.theme.*
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: SettingsViewModel,
    onStartTimer: (List<HomeworkTask>) -> Unit
) {
    val selectedTab by viewModel.selectedTab.collectAsState()

    Scaffold(
        containerColor = BgPrimary,
        bottomBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BgCardElevated)
                    .navigationBarsPadding() // 안드로이드 시스템 바와 겹침 원천 차단!
                    .height(40.dp) // 70% 축소 완료 (기존 58.dp -> 40.dp)
                    .border(width = 0.5.dp, color = TextSecondary.copy(alpha = 0.1f))
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val tabs = listOf("타이머", "집중도", "공유")
                    tabs.forEachIndexed { index, title ->
                        val isSelected = selectedTab == index
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable(
                                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                    indication = null
                                ) {
                                    viewModel.selectedTab.value = index
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = title,
                                // 청록색 선이 사라졌으므로 서체 명도 단계와 Bold 여부로 미니멀하고 확실하게 상태를 구분함
                                color = if (isSelected) TextPrimary else TextSecondary.copy(alpha = 0.6f),
                                fontSize = 14.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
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

    val isLandscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE

    if (isLandscape) {
        TimerTabLandscape(
            viewModel = viewModel,
            onStartTimer = onStartTimer,
            subjects = subjects,
            confirmedTasks = confirmedTasks,
            currentSubject = currentSubject,
            currentTime = currentTime,
            currentReminders = currentReminders,
            onAddSubject = { showAddSubjectDialog = true },
            onCustomTime = { showCustomTimeDialog = true }
        )
    } else {
    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("타이머 설정", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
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
                            SettingsSection(title = "예상 시간") {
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
                val isEditing by viewModel.isEditing.collectAsState()
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { if (isEditing) viewModel.cancelEdit() else viewModel.resetSelection() },
                        modifier = Modifier.weight(1f).height(48.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
                        border = ButtonDefaults.outlinedButtonBorder.copy(brush = androidx.compose.ui.graphics.SolidColor(TextSecondary)),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("돌아가기", fontSize = 14.sp, fontWeight = FontWeight.Medium) }

                    if (isEditing) {
                        Button(
                            onClick = { viewModel.deleteEditedTask() },
                            modifier = Modifier.weight(1f).height(48.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = FocusRed, contentColor = TextPrimary),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("삭제", fontSize = 14.sp, fontWeight = FontWeight.Medium) }
                    }

                    Button(
                        onClick = { viewModel.confirmCurrentTask() },
                        modifier = Modifier.weight(1f).height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = TextPrimary),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("확인", fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                }
            }
        } else if (confirmedTasks.isNotEmpty()) {
            Box(modifier = Modifier.align(Alignment.BottomCenter).padding(20.dp)) {
                Button(
                    onClick = { onStartTimer(confirmedTasks) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = TextPrimary),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("시작하기", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
    }

    if (showAddSubjectDialog) InputDialog(title = "과목 추가", onDismiss = { showAddSubjectDialog = false }, onConfirm = { viewModel.addSubject(it) })
    if (showAddCategoryDialog) InputDialog(title = "구분 추가", onDismiss = { showAddCategoryDialog = false }, onConfirm = { viewModel.addCategory(it) })
    if (showCustomTimeDialog) InputDialog(title = "시간 입력(분)", isNumber = true, onDismiss = { showCustomTimeDialog = false }, onConfirm = { viewModel.currentTime.value = it.toLongOrNull() ?: 30L })
}

/** 가로 모드 전용 타이머 설정 2단 레이아웃: 좌측 입력 컨트롤 / 우측 과제 큐 + 시작. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimerTabLandscape(
    viewModel: SettingsViewModel,
    onStartTimer: (List<HomeworkTask>) -> Unit,
    subjects: List<String>,
    confirmedTasks: List<HomeworkTask>,
    currentSubject: String?,
    currentTime: Long,
    currentReminders: Set<Long>,
    onAddSubject: () -> Unit,
    onCustomTime: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("타이머 설정", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            if (confirmedTasks.isNotEmpty() || currentSubject != null) {
                IconButton(onClick = { viewModel.resetAllTasks() }) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = FocusRed)
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f).padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 좌측: 입력 컨트롤 + 편집 액션
            Column(modifier = Modifier.weight(1.1f).fillMaxHeight()) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    SettingsSection(title = "과목 선택") {
                        FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            subjects.forEach { sub ->
                                SelectableButton(text = sub, isSelected = currentSubject == sub, onClick = { viewModel.currentSubject.value = sub })
                            }
                            AddButton(onClick = onAddSubject)
                        }
                    }
                    if (currentSubject != null) {
                        SettingsSection(title = "예상 시간") {
                            FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                (10L..60L step 10L).forEach { time ->
                                    SelectableButton(text = "${time}분", isSelected = currentTime == time, onClick = { viewModel.currentTime.value = time })
                                }
                                SelectableButton(text = "직접 입력", isSelected = currentTime !in (10L..60L step 10L), onClick = onCustomTime)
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

                if (currentSubject != null) {
                    val isEditing by viewModel.isEditing.collectAsState()
                    Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { if (isEditing) viewModel.cancelEdit() else viewModel.resetSelection() },
                            modifier = Modifier.weight(1f).height(48.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
                            border = ButtonDefaults.outlinedButtonBorder.copy(brush = androidx.compose.ui.graphics.SolidColor(TextSecondary)),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("돌아가기", fontSize = 14.sp, fontWeight = FontWeight.Medium) }

                        if (isEditing) {
                            Button(
                                onClick = { viewModel.deleteEditedTask() },
                                modifier = Modifier.weight(1f).height(48.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = FocusRed, contentColor = TextPrimary),
                                shape = RoundedCornerShape(12.dp)
                            ) { Text("삭제", fontSize = 14.sp, fontWeight = FontWeight.Medium) }
                        }

                        Button(
                            onClick = { viewModel.confirmCurrentTask() },
                            modifier = Modifier.weight(1f).height(48.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = TextPrimary),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("확인", fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }

            // 우측: 선택된 과제 큐 + 시작 버튼
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                Text("선택된 과제", color = TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(bottom = 8.dp))
                if (confirmedTasks.isEmpty()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("아직 추가된 과제가 없습니다.", color = TextSecondary, fontSize = 14.sp)
                    }
                } else {
                    Column(
                        modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        confirmedTasks.forEach { task ->
                            SelectedTaskItem(task, onClick = { viewModel.editTask(task) })
                        }
                    }
                }
                if (confirmedTasks.isNotEmpty() && currentSubject == null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = { onStartTimer(confirmedTasks) },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = TextPrimary),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("시작하기", fontSize = 16.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

@Composable
fun ConcentrationTab(viewModel: SettingsViewModel) {
    val records by viewModel.allRecords.collectAsState()
    val gazeLoggingEnabled by viewModel.gazeLoggingEnabled.collectAsState()

    // 1. 전체 데이터 지표 계산
    val averageDepth = if (records.isEmpty()) 0 else records.map { it.score }.average().toInt()
    val averageEndurance = if (records.isEmpty()) 0 else {
        val totalFocused = records.sumOf { it.focusedSeconds }.toFloat()
        val totalTime = totalFocused + records.sumOf { it.distractedSeconds }
        if (totalTime > 0) ((totalFocused / totalTime) * 100).toInt() else 0
    }

    // 2. 오늘의 데이터 지표 계산
    val todayStart = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    val todayRecords = records.filter { it.timestamp >= todayStart }
    val todayDepth = if (todayRecords.isEmpty()) 0 else todayRecords.map { it.score }.average().toInt()
    val todayEndurance = if (todayRecords.isEmpty()) 0 else {
        val todayFocused = todayRecords.sumOf { it.focusedSeconds }.toFloat()
        val todayTotal = todayFocused + todayRecords.sumOf { it.distractedSeconds }
        if (todayTotal > 0) ((todayFocused / todayTotal) * 100).toInt() else 0
    }

    // 3. 집중도 분석 필터 상태
    var isAnalysisExpanded by remember { mutableStateOf(false) }
    var mainFilter by remember { mutableStateOf("ALL") } // "ALL", "SUBJECT"
    val subjects = remember(records) { records.map { it.subject }.distinct() }
    var selectedSubject by remember { mutableStateOf<String?>(null) }
    var periodUnit by remember { mutableStateOf("DAILY") } // "DAILY", "WEEKLY", "MONTHLY"

    // 과목 필터링이 활성화되었을 때, 선택 과목이 비어있다면 첫 과목 기본 설정
    LaunchedEffect(mainFilter, subjects) {
        if (mainFilter == "SUBJECT" && selectedSubject == null && subjects.isNotEmpty()) {
            selectedSubject = subjects.first()
        }
    }

    val filteredRecords = remember(records, mainFilter, selectedSubject) {
        if (mainFilter == "SUBJECT" && selectedSubject != null) {
            records.filter { it.subject == selectedSubject }
        } else {
            records
        }
    }

    // 4. 차트 포인트 계산
    val chartPoints = remember(filteredRecords, periodUnit) {
        when (periodUnit) {
            "DAILY" -> {
                (0..6).map { dayOffset ->
                    val cal = Calendar.getInstance().apply {
                        add(Calendar.DAY_OF_YEAR, -dayOffset)
                        set(Calendar.HOUR_OF_DAY, 0)
                        set(Calendar.MINUTE, 0)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    val dayStart = cal.timeInMillis
                    val dayEnd = cal.apply { add(Calendar.DAY_OF_YEAR, 1) }.timeInMillis

                    val dayRecords = filteredRecords.filter { it.timestamp in dayStart until dayEnd }
                    val avgScore = if (dayRecords.isEmpty()) 0f else dayRecords.map { it.score }.average().toFloat()

                    val labelFormat = SimpleDateFormat("M/d", Locale.getDefault())
                    ChartPoint(labelFormat.format(Date(dayStart)), avgScore)
                }.reversed()
            }
            "WEEKLY" -> {
                (0..3).map { weekOffset ->
                    val calStart = Calendar.getInstance().apply {
                        add(Calendar.WEEK_OF_YEAR, -weekOffset)
                        set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
                        set(Calendar.HOUR_OF_DAY, 0)
                        set(Calendar.MINUTE, 0)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    val weekStart = calStart.timeInMillis
                    val weekEnd = Calendar.getInstance().apply {
                        timeInMillis = weekStart
                        add(Calendar.WEEK_OF_YEAR, 1)
                    }.timeInMillis

                    val weekRecords = filteredRecords.filter { it.timestamp in weekStart until weekEnd }
                    val avgScore = if (weekRecords.isEmpty()) 0f else weekRecords.map { it.score }.average().toFloat()

                    val labelFormat = SimpleDateFormat("M/d", Locale.getDefault())
                    ChartPoint("${labelFormat.format(Date(weekStart))}~", avgScore)
                }.reversed()
            }
            else -> { // "MONTHLY"
                (0..5).map { monthOffset ->
                    val calStart = Calendar.getInstance().apply {
                        add(Calendar.MONTH, -monthOffset)
                        set(Calendar.DAY_OF_MONTH, 1)
                        set(Calendar.HOUR_OF_DAY, 0)
                        set(Calendar.MINUTE, 0)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    val monthStart = calStart.timeInMillis
                    val monthEnd = Calendar.getInstance().apply {
                        timeInMillis = monthStart
                        add(Calendar.MONTH, 1)
                    }.timeInMillis

                    val monthRecords = filteredRecords.filter { it.timestamp in monthStart until monthEnd }
                    val avgScore = if (monthRecords.isEmpty()) 0f else monthRecords.map { it.score }.average().toFloat()

                    val labelFormat = SimpleDateFormat("M월", Locale.getDefault())
                    ChartPoint(labelFormat.format(Date(monthStart)), avgScore)
                }.reversed()
            }
        }
    }

    val isLandscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE

    if (isLandscape) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 좌측: 제목 + 설정 + 컨디션 대시보드
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(vertical = 16.dp)
            ) {
                item {
                    Text("집중도 분석", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                item { ConcentrationSettingsCard(viewModel, gazeLoggingEnabled) }
                item {
                    ConditionDashboardCard(
                        hasToday = todayRecords.isNotEmpty(),
                        hasAny = records.isNotEmpty(),
                        todayEndurance = todayEndurance,
                        averageEndurance = averageEndurance,
                        todayDepth = todayDepth,
                        averageDepth = averageDepth
                    )
                }
            }
            // 우측: 분석 차트 + 학습 기록
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(vertical = 16.dp)
            ) {
                item {
                    AnalysisChartCard(
                        isExpanded = isAnalysisExpanded,
                        onToggleExpanded = { isAnalysisExpanded = !isAnalysisExpanded },
                        mainFilter = mainFilter,
                        onMainFilter = { mainFilter = it },
                        subjects = subjects,
                        selectedSubject = selectedSubject,
                        onSelectSubject = { selectedSubject = it },
                        periodUnit = periodUnit,
                        onPeriodUnit = { periodUnit = it },
                        chartPoints = chartPoints
                    )
                }
                item {
                    Text("오늘의 학습 기록", color = TextSecondary, fontSize = 14.sp)
                }
                if (records.isEmpty()) {
                    item {
                        Box(modifier = Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                            Text("아직 저장된 기록이 없습니다.", color = TextSecondary, fontSize = 16.sp)
                        }
                    }
                } else {
                    items(records) { record ->
                        RecordItem(record)
                    }
                }
                item {
                    MonthlyReportCard(allRecords = records)
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    } else {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(bottom = 30.dp)
    ) {
        item {
            Text("집중도 분석", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 20.dp))
        }

        item { ConcentrationSettingsCard(viewModel, gazeLoggingEnabled) }

        item {
            ConditionDashboardCard(
                hasToday = todayRecords.isNotEmpty(),
                hasAny = records.isNotEmpty(),
                todayEndurance = todayEndurance,
                averageEndurance = averageEndurance,
                todayDepth = todayDepth,
                averageDepth = averageDepth
            )
        }

        item {
            AnalysisChartCard(
                isExpanded = isAnalysisExpanded,
                onToggleExpanded = { isAnalysisExpanded = !isAnalysisExpanded },
                mainFilter = mainFilter,
                onMainFilter = { mainFilter = it },
                subjects = subjects,
                selectedSubject = selectedSubject,
                onSelectSubject = { selectedSubject = it },
                periodUnit = periodUnit,
                onPeriodUnit = { periodUnit = it },
                chartPoints = chartPoints
            )
        }

        item {
            Text("오늘의 학습 기록", color = TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
        }

        if (records.isEmpty()) {
            item {
                Box(modifier = Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                    Text("아직 저장된 기록이 없습니다.", color = TextSecondary, fontSize = 16.sp)
                }
            }
        } else {
            items(records) { record ->
                RecordItem(record)
            }
        }
        item {
            MonthlyReportCard(allRecords = records)
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
    }
}

/** 집중도 탭 - 설정 카드 (가로/세로 공용). */
@Composable
private fun ConcentrationSettingsCard(viewModel: SettingsViewModel, gazeLoggingEnabled: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("설정", color = TextSecondary, fontSize = 14.sp)
        var concentrationEnabled by remember { mutableStateOf(true) }

        HcCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                HcToggleRow(
                    label = "집중도 분석 기능",
                    checked = concentrationEnabled,
                    onCheckedChange = { concentrationEnabled = it }
                )
                if (concentrationEnabled) {
                    HcToggleRow(
                        label = "실시간 피드백 (딴짓 알림)",
                        checked = viewModel.realtimeFeedbackEnabled.value,
                        onCheckedChange = { viewModel.realtimeFeedbackEnabled.value = it }
                    )
                    HcToggleRow(
                        label = "알림 소리 (볼륨 10%)",
                        checked = viewModel.soundAlertEnabled.value,
                        onCheckedChange = { viewModel.soundAlertEnabled.value = it }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    HcToggleRow(
                        label = "[개발용] 로 데이터 & 영상 보존",
                        checked = gazeLoggingEnabled,
                        onCheckedChange = { viewModel.toggleGazeLogging(it) }
                    )
                    if (gazeLoggingEnabled) {
                        val context = androidx.compose.ui.platform.LocalContext.current
                        val sessions = remember {
                            mutableStateOf(com.study.clock.ml.GazeDataLogger.getSavedFiles(context))
                        }
                        var showSessionDialog by remember { mutableStateOf(false) }

                        LaunchedEffect(Unit) {
                            sessions.value = com.study.clock.ml.GazeDataLogger.getSavedFiles(context)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = {
                                sessions.value = com.study.clock.ml.GazeDataLogger.getSavedFiles(context)
                                showSessionDialog = true
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentGreen,
                                contentColor = TextPrimary
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("로그 파일 내보내기 (${sessions.value.size}개)", fontSize = 14.sp)
                            }
                        }

                        if (showSessionDialog) {
                            SessionSelectionDialog(
                                sessions = sessions.value,
                                onShare = { selected ->
                                    if (selected.size == 1) {
                                        com.study.clock.ml.GazeDataLogger.shareFile(context, selected.first())
                                    } else {
                                        com.study.clock.ml.GazeDataLogger.shareMultipleSessions(context, selected)
                                    }
                                    showSessionDialog = false
                                },
                                onDelete = { selected ->
                                    com.study.clock.ml.GazeDataLogger.deleteMultipleSessions(context, selected)
                                    sessions.value = com.study.clock.ml.GazeDataLogger.getSavedFiles(context)
                                    showSessionDialog = false
                                },
                                onDismiss = { showSessionDialog = false }
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 집중도 탭 - 컨디션 대시보드 (착석 지속성 / 인지 몰입도). */
@Composable
private fun ConditionDashboardCard(
    hasToday: Boolean,
    hasAny: Boolean,
    todayEndurance: Int,
    averageEndurance: Int,
    todayDepth: Int,
    averageDepth: Int
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("컨디션 대시보드 (오늘)", color = TextSecondary, fontSize = 14.sp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HcCard(modifier = Modifier.weight(1f)) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("착석 지속성", color = TextSecondary, fontSize = 13.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        if (!hasToday) "-" else "$todayEndurance%",
                        color = TextPrimary,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    val enduranceColor = when {
                        todayEndurance >= 80 -> FocusGreen
                        todayEndurance >= 60 -> FocusYellow
                        else -> FocusRed
                    }
                    Text(
                        text = "전체 평균: ${if (!hasAny) "-" else "$averageEndurance%"}",
                        color = TextSecondary.copy(alpha = 0.7f),
                        fontSize = 11.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(modifier = Modifier.size(12.dp).background(enduranceColor, CircleShape))
                }
            }

            HcCard(modifier = Modifier.weight(1f)) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("인지 몰입도", color = TextSecondary, fontSize = 13.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        if (!hasToday) "-" else "$todayDepth 점",
                        color = TextPrimary,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    val depthColor = when {
                        todayDepth >= 80 -> FocusGreen
                        todayDepth >= 60 -> FocusYellow
                        else -> FocusRed
                    }
                    Text(
                        text = "전체 평균: ${if (!hasAny) "-" else "$averageDepth 점"}",
                        color = TextSecondary.copy(alpha = 0.7f),
                        fontSize = 11.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(modifier = Modifier.size(12.dp).background(depthColor, CircleShape))
                }
            }
        }
    }
}

/** 집중도 탭 - 종합 분석 차트 (아코디언 + 필터). 상태는 호출부에서 호이스팅. */
@Composable
private fun AnalysisChartCard(
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit,
    mainFilter: String,
    onMainFilter: (String) -> Unit,
    subjects: List<String>,
    selectedSubject: String?,
    onSelectSubject: (String) -> Unit,
    periodUnit: String,
    onPeriodUnit: (String) -> Unit,
    chartPoints: List<ChartPoint>
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(BgCard, RoundedCornerShape(24.dp))
            .border(1.dp, BgCardElevated, RoundedCornerShape(24.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggleExpanded() }
                .padding(20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(AccentGreen, CircleShape)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text("종합 집중도 분석 차트", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            Icon(
                imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = "Expand",
                tint = TextSecondary
            )
        }

        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically(),
            exit = shrinkVertically()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterTab(label = "전체", selected = mainFilter == "ALL", onClick = { onMainFilter("ALL") })
                    FilterTab(label = "과목별", selected = mainFilter == "SUBJECT", onClick = { onMainFilter("SUBJECT") })
                }

                if (mainFilter == "SUBJECT" && subjects.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        subjects.forEach { subject ->
                            SubjectChip(name = subject, selected = selectedSubject == subject, onClick = { onSelectSubject(subject) })
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PeriodTab(label = "일", selected = periodUnit == "DAILY", onClick = { onPeriodUnit("DAILY") })
                    PeriodTab(label = "주", selected = periodUnit == "WEEKLY", onClick = { onPeriodUnit("WEEKLY") })
                    PeriodTab(label = "월", selected = periodUnit == "MONTHLY", onClick = { onPeriodUnit("MONTHLY") })
                }

                Spacer(modifier = Modifier.height(24.dp))

                ConcentrationChart(points = chartPoints)
            }
        }
    }
}

@Composable
fun ConnectedTargetsCard(
    isLoading: Boolean,
    connectionsConfig: List<com.study.clock.data.ConnectionConfig>,
    pairingStatus: PairingState,
    pendingTargetName: String,
    pendingTimerEnabled: Boolean,
    pendingFocusEnabled: Boolean,
    onPendingTimerToggle: (Boolean) -> Unit,
    onPendingFocusToggle: (Boolean) -> Unit,
    onSaveConfig: (com.study.clock.data.ConnectionConfig) -> Unit,
    onRemoveConfig: (String) -> Unit
) {
    var editingChatId by remember { mutableStateOf<String?>(null) }
    var newName by remember { mutableStateOf("") }
    val hasPending = pairingStatus == PairingState.PENDING
    val isEmpty = connectionsConfig.isEmpty() && !hasPending

    HcCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("연결된 대상", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)

            when {
                isLoading && isEmpty -> CircularProgressIndicator(color = AccentGreen, modifier = Modifier.size(24.dp))
                isEmpty -> Text("아직 연결된 대상이 없습니다.", color = TextSecondary)
                else -> {
                    if (connectionsConfig.isNotEmpty()) {
                        Text("${connectionsConfig.size}개의 연결이 활성화되어 있습니다.", color = AccentGreen, fontWeight = FontWeight.Bold)
                    }
                    connectionsConfig.forEach { config ->
                        val chatId = config.chatId
                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                if (editingChatId == chatId) {
                                    TextField(value = newName, onValueChange = { newName = it }, modifier = Modifier.weight(1f), singleLine = true)
                                    IconButton(onClick = { onSaveConfig(config.copy(name = newName)); editingChatId = null }) {
                                        Icon(Icons.Default.Check, contentDescription = "저장", tint = AccentGreen)
                                    }
                                } else {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("• ${config.name}", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                        if (config.isBlocked) Text("전송 불가 (상대방이 차단함)", color = FocusRed, fontSize = 12.sp)
                                    }
                                    IconButton(onClick = { editingChatId = chatId; newName = config.name }) {
                                        Icon(Icons.Default.Edit, contentDescription = "수정", tint = TextSecondary, modifier = Modifier.size(16.dp))
                                    }
                                    IconButton(onClick = { onRemoveConfig(chatId) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "삭제", tint = FocusRed, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                            if (editingChatId != chatId && !config.isBlocked) {
                                Row(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Switch(checked = config.timerEnabled, onCheckedChange = { onSaveConfig(config.copy(timerEnabled = it)) }, modifier = Modifier.scale(0.8f))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("타이머 공유", color = TextSecondary, fontSize = 12.sp)
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Switch(checked = config.focusEnabled, onCheckedChange = { onSaveConfig(config.copy(focusEnabled = it)) }, modifier = Modifier.scale(0.8f))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("집중도 공유", color = TextSecondary, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }

                    if (hasPending) {
                        if (connectionsConfig.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(TextSecondary.copy(alpha = 0.15f)))
                            Spacer(modifier = Modifier.height(4.dp))
                        }
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(color = AccentBlue, modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("${pendingTargetName}님 연결 대기중...", color = AccentBlue, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            }
                            Row(modifier = Modifier.fillMaxWidth().padding(start = 22.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Switch(checked = pendingTimerEnabled, onCheckedChange = onPendingTimerToggle, modifier = Modifier.scale(0.8f))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("타이머 공유", color = TextSecondary, fontSize = 12.sp)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Switch(checked = pendingFocusEnabled, onCheckedChange = onPendingFocusToggle, modifier = Modifier.scale(0.8f))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("집중도 공유", color = TextSecondary, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NewShareCard(
    initialMyName: String,
    onMyNameChange: (String) -> Unit,
    onStartPairing: (String) -> Unit
) {
    var myNameLocal by remember { mutableStateOf(initialMyName) }
    var targetName by remember { mutableStateOf("") }
    var myNameError by remember { mutableStateOf(false) }
    var targetNameError by remember { mutableStateOf(false) }

    LaunchedEffect(initialMyName) {
        if (myNameLocal.isEmpty() && initialMyName.isNotEmpty()) myNameLocal = initialMyName
    }

    HcCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("새로운 공유 추가", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    value = myNameLocal,
                    onValueChange = { myNameLocal = it; onMyNameChange(it); if (it.isNotBlank()) myNameError = false },
                    label = { Text("내 이름", color = TextSecondary) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = myNameError,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentGreen, unfocusedBorderColor = BgCardElevated,
                        errorBorderColor = FocusRed, focusedLabelColor = AccentGreen,
                        cursorColor = AccentGreen, focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary
                    )
                )
                if (myNameError) Text("내 이름을 입력하세요", color = FocusRed, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    value = targetName,
                    onValueChange = { targetName = it; if (it.isNotBlank()) targetNameError = false },
                    label = { Text("공유할 대상", color = TextSecondary) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = targetNameError,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentGreen, unfocusedBorderColor = BgCardElevated,
                        errorBorderColor = FocusRed, focusedLabelColor = AccentGreen,
                        cursorColor = AccentGreen, focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary
                    )
                )
                if (targetNameError) Text("공유할 대상을 입력하세요", color = FocusRed, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
            }

            Button(
                onClick = {
                    myNameError = myNameLocal.isBlank()
                    targetNameError = targetName.isBlank()
                    if (!myNameError && !targetNameError) onStartPairing(targetName.trim())
                },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = TextPrimary),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("공유 추가하기", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun LinkSendingDialog(
    isLoading: Boolean,
    onSendLink: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BgPrimary,
        textContentColor = TextPrimary,
        title = { Text("연결 방법", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("아래 링크를 공유할 대상에게 전송해 주세요.", color = TextPrimary, fontSize = 14.sp)
                Text("상대방이 링크를 누르고 [시작]을 터치하면 자동으로 연결됩니다.", color = TextSecondary, fontSize = 13.sp)
                Spacer(modifier = Modifier.height(4.dp))
                if (isLoading) {
                    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = AccentGreen, modifier = Modifier.size(36.dp))
                    }
                } else {
                    Button(
                        onClick = onSendLink,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = TextPrimary),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("링크 보내기", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("닫기", color = TextSecondary) } }
    )
}

// ---- 아래 PendingInstructions 이하는 더 이상 사용되지 않음 (하위 호환 유지를 위해 제거하지 않음) ----
@Composable
fun PendingInstructions(pairingCode: String, pendingTargetName: String, onSendLink: () -> Unit, onCancel: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 이름 표시 추가
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(AccentBlue.copy(alpha = 0.1f), RoundedCornerShape(12.dp))
                .border(1.dp, AccentBlue.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                .padding(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(Icons.Default.Info, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "\"$pendingTargetName\" 님과 연결 대기 중",
                    color = AccentBlue,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
        }

        Text("아래 링크를 알림을 받을 사람에게 전송해 주세요.", color = TextPrimary)
        Text("상대방이 링크를 누르고 [시작]을 터치해 수락하면 자동으로 연결됩니다.", color = TextSecondary, fontSize = 12.sp)
        
        Spacer(modifier = Modifier.height(4.dp))
        
        Text("페어링 코드: $pairingCode", color = AccentBlue, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        
        // 안내 메시지 박스
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(BgCardElevated, RoundedCornerShape(12.dp))
                .border(1.dp, TextSecondary.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
                .padding(12.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    Icons.Default.Info,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier
                        .size(20.dp)
                        .align(Alignment.Top)
                )
                Text(
                    text = "코드(링크) 전송 후에는 알림을 받는 사람이 수락(시작)하면 1분 이내에 연결이 완료됩니다. 현재 수락 대기 중입니다...",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
        
        Button(
            onClick = onSendLink,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = TextPrimary),
            shape = RoundedCornerShape(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("링크 보내기")
            }
        }

        OutlinedButton(
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth().height(44.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
            border = ButtonDefaults.outlinedButtonBorder.copy(brush = androidx.compose.ui.graphics.SolidColor(TextSecondary)),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text("취소하고 새 연결 추가")
        }
    }
}

@Composable
fun ConnectedSuccessfully(onReset: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("새로운 연결이 성공적으로 추가되었습니다!", color = AccentGreen, fontWeight = FontWeight.Bold)
        Button(
            onClick = onReset,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = BgPrimary)
        ) {
            Text("추가 연결 만들기")
        }
    }
}

@Composable
fun ErrorInstructions(onReset: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("연결에 실패했습니다. 다시 시도해주세요.", color = FocusRed, fontWeight = FontWeight.Bold)
        Button(
            onClick = onReset,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = BgPrimary)
        ) {
            Text("다시 시도")
        }
    }
}

@Composable
fun TimeoutInstructions(onReset: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("연결 시간이 초과되었습니다. 다시 시도해주세요.", color = FocusRed, fontWeight = FontWeight.Bold)
        Button(
            onClick = onReset,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = BgPrimary)
        ) {
            Text("다시 시도")
        }
    }
}

@Composable
fun DefaultInstructions(initialMyName: String, onMyNameChange: (String) -> Unit, onStartPairing: (String, Boolean, Boolean) -> Unit) {
    var name by remember { mutableStateOf("") }
    var myName by remember { mutableStateOf(initialMyName) }
    var timerAlarmEnabled by remember { mutableStateOf(true) }
    var focusAlarmEnabled by remember { mutableStateOf(true) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("텔레그램으로 과제 활동 알림을 공유할 수 있습니다.\n\n[연결 방법]\n1. 아래에서 공유받을 사람 이름을 입력\n2. 생성된 6자리 코드를 상대방에게 전달\n3. 상대방이 텔레그램 봇에 코드 입력", color = TextSecondary, fontSize = 13.sp)

        OutlinedTextField(
            value = myName,
            onValueChange = {
                myName = it
                onMyNameChange(it)
            },
            label = { Text("내 이름 (메시지에 표시될 이름)", color = TextSecondary) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = AccentGreen,
                unfocusedBorderColor = BgCardElevated,
                focusedLabelColor = AccentGreen,
                cursorColor = AccentGreen,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary
            )
        )

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("공유받을 사람 이름 (예: 엄마, 친구 이름)", color = TextSecondary) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = AccentGreen,
                unfocusedBorderColor = BgCardElevated,
                focusedLabelColor = AccentGreen,
                cursorColor = AccentGreen,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary
            )
        )

        HcCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HcToggleRow(
                    label = "타이머 알림",
                    checked = timerAlarmEnabled,
                    onCheckedChange = { timerAlarmEnabled = it }
                )
                HcToggleRow(
                    label = "집중도 알림",
                    checked = focusAlarmEnabled,
                    onCheckedChange = { focusAlarmEnabled = it }
                )
            }
        }

        Button(
            onClick = { if (name.isNotBlank()) onStartPairing(name, timerAlarmEnabled, focusAlarmEnabled) },
            enabled = name.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(48.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = AccentGreen,
                contentColor = TextPrimary,
                disabledContainerColor = BgCardElevated,
                disabledContentColor = TextSecondary
            ),
            shape = RoundedCornerShape(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("연결 링크 생성", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun NewConnectionCard(
    isLoading: Boolean,
    pairingStatus: PairingState,
    pairingCode: String,
    pendingTargetName: String,
    myName: String,
    onStartPairing: (String, Boolean, Boolean) -> Unit,
    onSendLink: () -> Unit,
    onCancelPairing: () -> Unit,
    onMyNameChange: (String) -> Unit
) {
    HcCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("새로운 공유 추가", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)

            if (isLoading && pairingStatus == PairingState.PENDING) {
                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AccentGreen, modifier = Modifier.size(36.dp))
                }
            } else {
                when (pairingStatus) {
                    PairingState.PENDING -> PendingInstructions(pairingCode, pendingTargetName, onSendLink, onCancelPairing)
                    PairingState.CONNECTED -> ConnectedSuccessfully(onCancelPairing)
                    PairingState.ERROR -> ErrorInstructions(onCancelPairing)
                    PairingState.TIMEOUT -> TimeoutInstructions(onCancelPairing)
                    else -> DefaultInstructions(myName, onMyNameChange, onStartPairing)
                }
            }
        }
    }
}

@Composable
fun ShareTab(viewModel: SettingsViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val connections by viewModel.connections.collectAsState()
    val pairingStatus by viewModel.pairingStatus.collectAsState()
    val pendingTargetName by viewModel.pendingTargetName.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val connectionsConfig by viewModel.connectionsConfig.collectAsState()
    val myName by viewModel.myName.collectAsState()
    val pendingTimerEnabled by viewModel.pendingTimerEnabled.collectAsState()
    val pendingFocusEnabled by viewModel.pendingFocusEnabled.collectAsState()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()

    var showLinkDialog by remember { mutableStateOf(false) }
    var showSendLogDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.fetchConnections()
    }

    LaunchedEffect(pairingStatus) {
        if (pairingStatus == PairingState.CONNECTED) {
            showLinkDialog = false
            listState.animateScrollToItem(0)
        }
    }

    val displayConfigs = remember(connections, connectionsConfig) {
        connections.map { chatId ->
            connectionsConfig.find { it.chatId == chatId }
                ?: com.study.clock.data.ConnectionConfig(chatId = chatId, name = "이름 없음")
        }
    }

    if (showLinkDialog) {
        LinkSendingDialog(
            isLoading = isLoading,
            onSendLink = {
                val link = viewModel.getPairingDeepLink()
                val shareText = "📚 학습 결과를 공유받으시려면 아래 링크를 눌러주세요!\n$link"
                val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_TEXT, shareText)
                }
                context.startActivity(android.content.Intent.createChooser(intent, "공유하기"))
                showLinkDialog = false
            },
            onDismiss = {
                viewModel.cancelPairing()
                showLinkDialog = false
            }
        )
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(bottom = 40.dp)
    ) {
        item {
            Text("학습 결과 공유", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 12.dp))
        }
        item {
            ConnectedTargetsCard(
                isLoading = isLoading && displayConfigs.isEmpty() && pairingStatus == PairingState.IDLE,
                connectionsConfig = displayConfigs,
                pairingStatus = pairingStatus,
                pendingTargetName = pendingTargetName,
                pendingTimerEnabled = pendingTimerEnabled,
                pendingFocusEnabled = pendingFocusEnabled,
                onPendingTimerToggle = { viewModel.pendingTimerEnabled.value = it },
                onPendingFocusToggle = { viewModel.pendingFocusEnabled.value = it },
                onSaveConfig = { viewModel.saveConnectionConfig(it) },
                onRemoveConfig = { viewModel.removeConnectionConfig(it) }
            )
        }
        item {
            NewShareCard(
                initialMyName = myName,
                onMyNameChange = { viewModel.saveMyName(it) },
                onStartPairing = { targetName ->
                    viewModel.startPairing(targetName)
                    showLinkDialog = true
                }
            )
        }
        item {
            HcCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showSendLogDialog = true }
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("📋 전송 로그 (문제 진단)", color = TextPrimary, fontSize = 16.sp)
                    Text("보기", color = TextSecondary, fontSize = 14.sp)
                }
            }
        }
    }

    if (showSendLogDialog) {
        TelegramSendLogDialog(onDismiss = { showSendLogDialog = false })
    }
}

@Composable
fun TelegramSendLogDialog(onDismiss: () -> Unit) {
    val logEntries by com.study.clock.data.TelegramLogger.entries.collectAsState()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("텔레그램 전송 로그", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            if (logEntries.isEmpty()) {
                Text(
                    "기록된 로그가 없습니다.\n타이머 시작·종료 시 발송 단계가 기록됩니다.",
                    color = TextSecondary, fontSize = 13.sp
                )
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 400.dp)) {
                    items(logEntries.reversed()) { entry ->
                        Text(
                            entry,
                            color = if ("❌" in entry) FocusRed else TextSecondary,
                            fontSize = 11.sp,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { com.study.clock.data.TelegramLogger.clear() }) {
                Text("지우기", color = FocusRed)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("닫기") } }
    )
}


@Composable
private fun FilterTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clickable(onClick = onClick)
            .background(
                color = if (selected) AccentGreen.copy(alpha = 0.15f) else Color.Transparent,
                shape = RoundedCornerShape(12.dp)
            )
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) AccentGreen else BgCardElevated,
                shape = RoundedCornerShape(12.dp)
            )
            .padding(vertical = 8.dp, horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) AccentGreen else TextSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun SubjectChip(name: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clickable(onClick = onClick)
            .background(
                color = if (selected) AccentBlue.copy(alpha = 0.15f) else BgCardElevated,
                shape = RoundedCornerShape(12.dp)
            )
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) AccentBlue else Color.Transparent,
                shape = RoundedCornerShape(12.dp)
            )
            .padding(vertical = 6.dp, horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = name,
            color = if (selected) AccentBlue else TextPrimary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun PeriodTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clickable(onClick = onClick)
            .background(
                color = if (selected) AccentGreen.copy(alpha = 0.15f) else Color.Transparent,
                shape = RoundedCornerShape(12.dp)
            )
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) AccentGreen else BgCardElevated,
                shape = RoundedCornerShape(12.dp)
            )
            .padding(vertical = 6.dp, horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) AccentGreen else TextSecondary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun SessionSelectionDialog(
    sessions: List<java.io.File>,
    onShare: (List<java.io.File>) -> Unit,
    onDelete: (List<java.io.File>) -> Unit,
    onDismiss: () -> Unit
) {
    fun dirSizeMB(dir: java.io.File): Double {
        var total = 0L
        dir.walkTopDown().forEach { if (it.isFile) total += it.length() }
        return total / 1024.0 / 1024.0
    }

    fun parseSessionTime(name: String): String {
        return try {
            val parts = name.removePrefix("session_").split("_")
            val d = parts[0]; val t = parts[1]
            "${d.substring(0,4)}-${d.substring(4,6)}-${d.substring(6,8)} ${t.substring(0,2)}:${t.substring(2,4)}:${t.substring(4,6)}"
        } catch (e: Exception) { name }
    }

    val selected = remember { mutableStateOf(setOf<java.io.File>()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("세션 선택", color = TextPrimary, fontWeight = FontWeight.Bold)
                if (sessions.isNotEmpty()) {
                    TextButton(onClick = {
                        selected.value = if (selected.value.size == sessions.size) emptySet() else sessions.toSet()
                    }) {
                        Text(
                            if (selected.value.size == sessions.size) "전체 해제" else "전체 선택",
                            color = AccentGreen,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        },
        text = {
            if (sessions.isEmpty()) {
                Text("저장된 세션이 없습니다.", color = TextSecondary)
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(sessions) { session ->
                        val isChecked = session in selected.value
                        val sizeMB = dirSizeMB(session)
                        Surface(
                            modifier = Modifier.fillMaxWidth().clickable {
                                selected.value = if (isChecked) selected.value - session else selected.value + session
                            },
                            color = if (isChecked) AccentGreen.copy(alpha = 0.08f) else BgCard,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                width = if (isChecked) 1.5.dp else 1.dp,
                                color = if (isChecked) AccentGreen else BgCardElevated
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = {
                                        selected.value = if (isChecked) selected.value - session else selected.value + session
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = AccentGreen,
                                        uncheckedColor = TextSecondary.copy(alpha = 0.4f)
                                    )
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        parseSessionTime(session.name),
                                        color = TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        String.format("%.1f MB", sizeMB),
                                        color = if (sizeMB > 0.01) AccentGreen else TextSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (selected.value.isNotEmpty()) onShare(selected.value.toList()) },
                enabled = selected.value.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentGreen,
                    contentColor = TextPrimary,
                    disabledContainerColor = BgCardElevated,
                    disabledContentColor = TextSecondary
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    if (selected.value.isEmpty()) "공유" else "공유 (${selected.value.size}개)",
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onDismiss) {
                    Text("닫기", color = TextSecondary)
                }
                if (selected.value.isNotEmpty()) {
                    TextButton(onClick = { onDelete(selected.value.toList()) }) {
                        Text("삭제 (${selected.value.size}개)", color = FocusRed)
                    }
                }
            }
        },
        containerColor = BgPrimary,
        textContentColor = TextPrimary
    )
}

@Composable
private fun ConcentrationChart(points: List<ChartPoint>) {
    val maxScore = 100f
    
    // 차트 애니메이션 효과를 위한 상태
    var isStarted by remember { mutableStateOf(false) }
    LaunchedEffect(points) {
        isStarted = false
        kotlinx.coroutines.delay(100)
        isStarted = true
    }
    val animatedProgress by animateFloatAsState(
        targetValue = if (isStarted) 1f else 0f,
        animationSpec = tween(durationMillis = 800)
    )

    Card(
        colors = CardDefaults.cardColors(containerColor = BgCardElevated),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
            ) {
                val width = size.width
                val height = size.height
                val paddingLeft = 40f
                val paddingBottom = 40f
                val chartWidth = width - paddingLeft
                val chartHeight = height - paddingBottom

                // 격자 가로 가이드라인 그리기 (0점, 50점, 100점)
                val linesY = listOf(0f, 0.5f, 1f)
                linesY.forEach { ratio ->
                    val y = chartHeight * (1f - ratio)
                    // 점선 스타일 격자선 - 라이트 크림 오프화이트 배경에 맞는 부드러운 회색조
                    drawLine(
                        color = Color(0xFFE2DDD7),
                        start = Offset(paddingLeft, y),
                        end = Offset(width, y),
                        strokeWidth = 1f
                    )
                    // Y축 텍스트 출력 - 에스프레소 차콜
                    drawContext.canvas.nativeCanvas.drawText(
                        "${(ratio * maxScore).toInt()}",
                        10f,
                        y + 8f,
                        android.graphics.Paint().apply {
                            color = android.graphics.Color.parseColor("#7A7067")
                            textSize = 24f
                            textAlign = android.graphics.Paint.Align.LEFT
                        }
                    )
                }

                if (points.isNotEmpty()) {
                    val stepX = chartWidth / (points.size - 1).coerceAtLeast(1)
                    val linePath = Path()
                    val areaPath = Path()

                    val coordinates = points.mapIndexed { index, point ->
                        val x = paddingLeft + (index * stepX)
                        val y = chartHeight - ((point.value / maxScore) * chartHeight * animatedProgress)
                        Offset(x, y)
                    }

                    // 첫 좌표 설정
                    linePath.moveTo(coordinates.first().x, coordinates.first().y)
                    areaPath.moveTo(coordinates.first().x, chartHeight)
                    areaPath.lineTo(coordinates.first().x, coordinates.first().y)

                    // 좌표들 곡선 연결
                    for (i in 1 until coordinates.size) {
                        val prev = coordinates[i - 1]
                        val curr = coordinates[i]
                        val cpX1 = prev.x + (curr.x - prev.x) / 2f
                        val cpY1 = prev.y
                        val cpX2 = prev.x + (curr.x - prev.x) / 2f
                        val cpY2 = curr.y

                        linePath.cubicTo(cpX1, cpY1, cpX2, cpY2, curr.x, curr.y)
                        areaPath.cubicTo(cpX1, cpY1, cpX2, cpY2, curr.x, curr.y)
                    }

                    areaPath.lineTo(coordinates.last().x, chartHeight)
                    areaPath.close()

                    // 그라데이션 영역 채우기
                    drawPath(
                        path = areaPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                AccentGreen.copy(alpha = 0.2f * animatedProgress),
                                Color.Transparent
                            )
                        )
                    )

                    // 곡선(라인) 그리기
                    drawPath(
                        path = linePath,
                        color = AccentGreen,
                        style = Stroke(width = 5f, cap = StrokeCap.Round)
                    )

                    // 데이터 포인트 동그라미 서클 그리기
                    coordinates.forEachIndexed { index, offset ->
                        val value = points[index].value
                        if (value > 0f) {
                            // 바깥 네온 서클
                            drawCircle(
                                color = AccentGreen.copy(alpha = 0.25f),
                                radius = 12f,
                                center = offset
                            )
                            // 안쪽 단단한 서클
                            drawCircle(
                                color = AccentGreen,
                                radius = 6f,
                                center = offset
                            )
                            
                            // 값 텍스트 - 화사한 2안에 부합하는 에스프레소 차콜 브라운
                            drawContext.canvas.nativeCanvas.drawText(
                                "${value.toInt()}",
                                offset.x,
                                offset.y - 20f,
                                android.graphics.Paint().apply {
                                    color = android.graphics.Color.parseColor("#2C2520")
                                    textSize = 24f
                                    textAlign = android.graphics.Paint.Align.CENTER
                                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                                }
                            )
                        }
                    }

                    // X축 라벨(날짜/단위) 그리기 - 겹침 원천 방지 로직 적용
                    val labelInterval = (points.size / 5).coerceAtLeast(1)
                    points.forEachIndexed { index, point ->
                        if (index % labelInterval == 0 || index == points.size - 1) {
                            val x = paddingLeft + (index * stepX)
                            drawContext.canvas.nativeCanvas.drawText(
                                point.label,
                                x,
                                height - 10f,
                                android.graphics.Paint().apply {
                                    color = android.graphics.Color.parseColor("#7A7067")
                                    textSize = 24f
                                    textAlign = android.graphics.Paint.Align.CENTER
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
