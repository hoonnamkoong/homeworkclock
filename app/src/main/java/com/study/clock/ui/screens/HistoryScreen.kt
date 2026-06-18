package com.study.clock.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.study.clock.data.ConcentrationRecord
import com.study.clock.ui.components.HcCard
import com.study.clock.ui.theme.*
import java.text.SimpleDateFormat
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.*

data class ChartPoint(val label: String, val value: Float, val absentTime: Float = 0f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val records by viewModel.allRecords.collectAsState()

    val averageScore = if (records.isEmpty()) 0 else records.map { it.score }.average().toInt()

    val todayStart = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    val todayRecords = records.filter { it.timestamp >= todayStart }
    val todayAverageScore = if (todayRecords.isEmpty()) 0 else todayRecords.map { it.score }.average().toInt()

    var isAnalysisExpanded by remember { mutableStateOf(false) }
    var mainFilter by remember { mutableStateOf("ALL") }
    val subjects = remember(records) { records.map { it.subject }.distinct() }
    var selectedSubject by remember { mutableStateOf<String?>(null) }
    var periodUnit by remember { mutableStateOf("DAILY") }

    LaunchedEffect(mainFilter, subjects) {
        if (mainFilter == "SUBJECT" && selectedSubject == null && subjects.isNotEmpty()) {
            selectedSubject = subjects.first()
        }
    }

    val filteredRecords = remember(records, mainFilter, selectedSubject) {
        if (mainFilter == "SUBJECT" && selectedSubject != null) records.filter { it.subject == selectedSubject }
        else records
    }

    val chartPoints = remember(filteredRecords, periodUnit) {
        when (periodUnit) {
            "DAILY" -> (0..6).map { dayOffset ->
                val cal = Calendar.getInstance().apply {
                    add(Calendar.DAY_OF_YEAR, -dayOffset)
                    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                }
                val dayStart = cal.timeInMillis
                val dayEnd = cal.apply { add(Calendar.DAY_OF_YEAR, 1) }.timeInMillis
                val dayRecords = filteredRecords.filter { it.timestamp in dayStart until dayEnd }
                val avgScore = if (dayRecords.isEmpty()) 0f else dayRecords.map { it.score }.average().toFloat()
                val totalAbsent = dayRecords.sumOf { it.absentSeconds }.toFloat()
                ChartPoint(SimpleDateFormat("M/d", Locale.getDefault()).format(Date(dayStart)), avgScore, totalAbsent)
            }.reversed()
            "WEEKLY" -> (0..3).map { weekOffset ->
                val calStart = Calendar.getInstance().apply {
                    add(Calendar.WEEK_OF_YEAR, -weekOffset)
                    set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
                    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                }
                val weekStart = calStart.timeInMillis
                val weekEnd = Calendar.getInstance().apply { timeInMillis = weekStart; add(Calendar.WEEK_OF_YEAR, 1) }.timeInMillis
                val weekRecords = filteredRecords.filter { it.timestamp in weekStart until weekEnd }
                val avgScore = if (weekRecords.isEmpty()) 0f else weekRecords.map { it.score }.average().toFloat()
                ChartPoint("${SimpleDateFormat("M/d", Locale.getDefault()).format(Date(weekStart))}~", avgScore)
            }.reversed()
            else -> (0..5).map { monthOffset ->
                val calStart = Calendar.getInstance().apply {
                    add(Calendar.MONTH, -monthOffset)
                    set(Calendar.DAY_OF_MONTH, 1)
                    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                }
                val monthStart = calStart.timeInMillis
                val monthEnd = Calendar.getInstance().apply { timeInMillis = monthStart; add(Calendar.MONTH, 1) }.timeInMillis
                val monthRecords = filteredRecords.filter { it.timestamp in monthStart until monthEnd }
                val avgScore = if (monthRecords.isEmpty()) 0f else monthRecords.map { it.score }.average().toFloat()
                val totalAbsent = monthRecords.sumOf { it.absentSeconds }.toFloat()
                ChartPoint(SimpleDateFormat("M월", Locale.getDefault()).format(Date(monthStart)), avgScore, totalAbsent)
            }.reversed()
        }
    }

    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    Scaffold(
        containerColor = BgPrimary,
        topBar = {
            TopAppBar(
                title = { Text("집중도 기록", color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BgPrimary)
            )
        }
    ) { padding ->
        if (isLandscape) {
            // ── 가로 레이아웃: 좌측(통계+차트) / 우측(기록 리스트) ──────────────
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 좌측: 요약 통계 + 필터 + 차트 (스크롤 가능)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 요약 카드 (가로 압축형 2열)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .background(BgCard)
                            .border(1.dp, BgCardElevated, RoundedCornerShape(24.dp))
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("전체 평균", color = TextSecondary, fontSize = 11.sp)
                            Text("$averageScore 점", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        }
                        Box(modifier = Modifier.width(1.dp).height(36.dp).background(BgCardElevated))
                        Column(horizontalAlignment = Alignment.End) {
                            Text("오늘 평균", color = TextSecondary, fontSize = 11.sp)
                            Text(
                                if (todayRecords.isEmpty()) "기록 없음" else "$todayAverageScore 점",
                                color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // 필터 + 차트 (가로에서는 항상 펼쳐진 상태)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .background(BgCard)
                            .border(1.dp, BgCardElevated, RoundedCornerShape(24.dp))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("집중도 분석", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterTab("전체", mainFilter == "ALL") { mainFilter = "ALL" }
                            FilterTab("과목별", mainFilter == "SUBJECT") { mainFilter = "SUBJECT" }
                        }

                        if (mainFilter == "SUBJECT" && subjects.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                subjects.forEach { subject ->
                                    SubjectChip(subject, selectedSubject == subject) { selectedSubject = subject }
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PeriodTab("일", periodUnit == "DAILY") { periodUnit = "DAILY" }
                            PeriodTab("주", periodUnit == "WEEKLY") { periodUnit = "WEEKLY" }
                            PeriodTab("월", periodUnit == "MONTHLY") { periodUnit = "MONTHLY" }
                        }

                        ConcentrationChart(points = chartPoints)
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }

                // 우측: 오늘의 학습 기록 리스트
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    Text(
                        "오늘의 학습 기록",
                        color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    if (todayRecords.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("오늘 기록된 데이터가 없습니다.", color = TextSecondary, fontSize = 14.sp)
                        }
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 16.dp)
                        ) {
                            items(todayRecords) { record -> RecordItem(record) }
                        }
                    }
                }
            }
        } else {
            // ── 세로 레이아웃: 기존 단일 컬럼 ────────────────────────────────────
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(bottom = 30.dp)
            ) {
                item {
                    HcCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("전체 평균 집중도", color = TextSecondary, fontSize = 13.sp)
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text("$averageScore 점", color = TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                                }
                                val indicatorColor = when {
                                    averageScore >= 80 -> FocusGreen
                                    averageScore >= 60 -> FocusYellow
                                    else -> FocusRed
                                }
                                Box(modifier = Modifier.size(20.dp).background(indicatorColor, CircleShape))
                            }

                            Divider(modifier = Modifier.padding(vertical = 16.dp), color = BgCardElevated)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("오늘의 평균 집중도", color = TextSecondary, fontSize = 13.sp)
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        if (todayRecords.isEmpty()) "기록 없음" else "$todayAverageScore 점",
                                        color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold
                                    )
                                }
                                if (todayRecords.isNotEmpty()) {
                                    val c = when {
                                        todayAverageScore >= 80 -> FocusGreen
                                        todayAverageScore >= 60 -> FocusYellow
                                        else -> FocusRed
                                    }
                                    Box(modifier = Modifier.size(16.dp).background(c, CircleShape))
                                }
                            }
                        }
                    }
                }

                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(BgCard, RoundedCornerShape(32.dp))
                            .border(1.dp, BgCardElevated, RoundedCornerShape(32.dp))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { isAnalysisExpanded = !isAnalysisExpanded }
                                .padding(20.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(modifier = Modifier.size(8.dp).background(AccentGreen, CircleShape))
                                Spacer(modifier = Modifier.width(10.dp))
                                Text("집중도 분석", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                            Icon(
                                imageVector = if (isAnalysisExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = null, tint = TextSecondary
                            )
                        }

                        AnimatedVisibility(visible = isAnalysisExpanded, enter = expandVertically(), exit = shrinkVertically()) {
                            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterTab("전체", mainFilter == "ALL") { mainFilter = "ALL" }
                                    FilterTab("과목별", mainFilter == "SUBJECT") { mainFilter = "SUBJECT" }
                                }
                                if (mainFilter == "SUBJECT" && subjects.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        subjects.forEach { subject ->
                                            SubjectChip(subject, selectedSubject == subject) { selectedSubject = subject }
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(16.dp))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PeriodTab("일", periodUnit == "DAILY") { periodUnit = "DAILY" }
                                    PeriodTab("주", periodUnit == "WEEKLY") { periodUnit = "WEEKLY" }
                                    PeriodTab("월", periodUnit == "MONTHLY") { periodUnit = "MONTHLY" }
                                }
                                Spacer(modifier = Modifier.height(24.dp))
                                ConcentrationChart(points = chartPoints)
                            }
                        }
                    }
                }

                item {
                    Text(
                        "오늘의 학습 기록", color = TextSecondary, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }

                if (todayRecords.isEmpty()) {
                    item {
                        Box(modifier = Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                            Text("오늘 기록된 데이터가 없습니다.", color = TextSecondary, fontSize = 15.sp)
                        }
                    }
                } else {
                    items(todayRecords) { record -> RecordItem(record) }
                }
            }
        }
    }
}

@Composable
private fun FilterTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clickable(onClick = onClick)
            .background(
                color = if (selected) AccentGreen.copy(alpha = 0.15f) else Color.Transparent,
                shape = RoundedCornerShape(32.dp)
            )
            .border(1.dp, if (selected) AccentGreen else BgCardElevated, RoundedCornerShape(32.dp))
            .padding(vertical = 8.dp, horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (selected) AccentGreen else TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SubjectChip(name: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clickable(onClick = onClick)
            .background(
                color = if (selected) AccentBlue.copy(alpha = 0.15f) else BgCardElevated,
                shape = RoundedCornerShape(32.dp)
            )
            .border(1.dp, if (selected) AccentBlue else Color.Transparent, RoundedCornerShape(32.dp))
            .padding(vertical = 6.dp, horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(name, color = if (selected) AccentBlue else TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun PeriodTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clickable(onClick = onClick)
            .background(if (selected) BgCardElevated else Color.Transparent, RoundedCornerShape(16.dp))
            .border(1.dp, if (selected) AccentGreen.copy(alpha = 0.5f) else Color.Transparent, RoundedCornerShape(16.dp))
            .padding(vertical = 6.dp, horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (selected) AccentGreen else TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ConcentrationChart(points: List<ChartPoint>) {
    val maxScore = 100f
    var isStarted by remember { mutableStateOf(false) }
    LaunchedEffect(points) { isStarted = false; kotlinx.coroutines.delay(100); isStarted = true }
    val animatedProgress by animateFloatAsState(
        targetValue = if (isStarted) 1f else 0f,
        animationSpec = tween(durationMillis = 800)
    )

    Card(colors = CardDefaults.cardColors(containerColor = BgCardElevated), shape = RoundedCornerShape(32.dp)) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Canvas(modifier = Modifier.fillMaxWidth().height(180.dp)) {
                val width = size.width; val height = size.height
                val paddingLeft = 40f; val paddingBottom = 40f
                val chartWidth = width - paddingLeft; val chartHeight = height - paddingBottom

                listOf(0f, 0.5f, 1f).forEach { ratio ->
                    val y = chartHeight * (1f - ratio)
                    drawLine(color = Color(0xFFE2DDD7), start = Offset(paddingLeft, y), end = Offset(width, y), strokeWidth = 1f)
                    drawContext.canvas.nativeCanvas.drawText(
                        "${(ratio * maxScore).toInt()}", 10f, y + 8f,
                        android.graphics.Paint().apply {
                            color = android.graphics.Color.parseColor("#7A7067")
                            textSize = 24f; textAlign = android.graphics.Paint.Align.LEFT
                        }
                    )
                }

                if (points.isNotEmpty()) {
                    val stepX = chartWidth / (points.size - 1).coerceAtLeast(1)
                    val linePath = Path(); val areaPath = Path()
                    val coordinates = points.mapIndexed { index, point ->
                        val x = paddingLeft + (index * stepX)
                        val y = chartHeight - ((point.value / maxScore) * chartHeight * animatedProgress)
                        Offset(x, y)
                    }
                    linePath.moveTo(coordinates.first().x, coordinates.first().y)
                    areaPath.moveTo(coordinates.first().x, chartHeight)
                    areaPath.lineTo(coordinates.first().x, coordinates.first().y)
                    for (i in 1 until coordinates.size) {
                        val prev = coordinates[i - 1]; val curr = coordinates[i]
                        val cpX = prev.x + (curr.x - prev.x) / 2f
                        linePath.cubicTo(cpX, prev.y, cpX, curr.y, curr.x, curr.y)
                        areaPath.cubicTo(cpX, prev.y, cpX, curr.y, curr.x, curr.y)
                    }
                    areaPath.lineTo(coordinates.last().x, chartHeight); areaPath.close()
                    drawPath(areaPath, brush = Brush.verticalGradient(listOf(AccentGreen.copy(alpha = 0.2f * animatedProgress), Color.Transparent)))
                    drawPath(linePath, color = AccentGreen, style = Stroke(width = 5f, cap = StrokeCap.Round))
                    coordinates.forEachIndexed { index, offset ->
                        if (points[index].value > 0f) {
                            drawCircle(AccentGreen.copy(alpha = 0.25f), radius = 12f, center = offset)
                            drawCircle(AccentGreen, radius = 6f, center = offset)
                            drawContext.canvas.nativeCanvas.drawText(
                                "${points[index].value.toInt()}", offset.x, offset.y - 20f,
                                android.graphics.Paint().apply {
                                    color = android.graphics.Color.parseColor("#2C2520")
                                    textSize = 24f; textAlign = android.graphics.Paint.Align.CENTER
                                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                                }
                            )
                        }
                    }
                    val maxAbsent = points.maxOfOrNull { it.absentTime } ?: 0f
                    if (maxAbsent > 0f) {
                        points.forEachIndexed { index, point ->
                            val x = paddingLeft + (index * stepX)
                            val barHeight = (point.absentTime / maxAbsent) * (chartHeight * 0.3f) * animatedProgress
                            drawLine(color = FocusRed.copy(alpha = 0.5f), start = Offset(x, chartHeight), end = Offset(x, chartHeight - barHeight), strokeWidth = 20f, cap = StrokeCap.Round)
                        }
                    }
                    val labelInterval = (points.size / 5).coerceAtLeast(1)
                    points.forEachIndexed { index, point ->
                        if (index % labelInterval == 0 || index == points.size - 1) {
                            val x = paddingLeft + (index * stepX)
                            drawContext.canvas.nativeCanvas.drawText(
                                point.label, x, height - 10f,
                                android.graphics.Paint().apply {
                                    color = android.graphics.Color.parseColor("#7A7067")
                                    textSize = 24f; textAlign = android.graphics.Paint.Align.CENTER
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RecordItem(record: ConcentrationRecord) {
    val dateFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    val dateStr = dateFormat.format(Date(record.timestamp))

    val chartPoints: List<Int> = remember(record.chartData) {
        try {
            val type = object : TypeToken<List<Int>>() {}.type
            Gson().fromJson(record.chartData, type) ?: emptyList()
        } catch (e: Exception) { emptyList() }
    }

    val totalSeconds = record.focusedSeconds + record.distractedSeconds + record.absentSeconds
    var expanded by remember { mutableStateOf(false) }

    val scoreColor = when {
        record.score >= 80 -> FocusGreen
        record.score >= 60 -> FocusYellow
        else -> FocusRed
    }

    Surface(
        color = BgCardElevated, shape = RoundedCornerShape(32.dp),
        modifier = Modifier.fillMaxWidth().clickable(enabled = chartPoints.isNotEmpty()) { expanded = !expanded }
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(record.subject, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(dateStr, color = TextSecondary, fontSize = 11.sp)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("실제 숙제: ${totalSeconds / 60}분 | 부재: ${record.absentSeconds / 60}분", color = TextSecondary, fontSize = 12.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${record.score}점", color = scoreColor, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(modifier = Modifier.size(12.dp).background(scoreColor, CircleShape))
                }
            }

            if (chartPoints.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                Canvas(modifier = Modifier.fillMaxWidth().height(32.dp)) {
                    val w = size.width; val h = size.height
                    val n = chartPoints.size
                    val step = w / (n - 1).coerceAtLeast(1)
                    // 부재(-1) 구간 핑크 밴드
                    chartPoints.forEachIndexed { i, score ->
                        if (score < 0) {
                            val x0 = (if (i == 0) 0f else i * step - step / 2f)
                            val x1 = (if (i == n - 1) w else i * step + step / 2f)
                            drawRect(color = Color(0x37FF7890), topLeft = androidx.compose.ui.geometry.Offset(x0, 0f), size = androidx.compose.ui.geometry.Size(x1 - x0, h))
                        }
                    }
                    // 선 (부재 구간에서 끊김)
                    val path = Path()
                    var prevX = -1f; var prevY = -1f
                    chartPoints.forEachIndexed { i, score ->
                        if (score < 0) { prevX = -1f; prevY = -1f; return@forEachIndexed }
                        val x = i * step; val y = h - (score / 100f) * h
                        if (prevX < 0f) path.moveTo(x, y) else path.lineTo(x, y)
                        prevX = x; prevY = y
                    }
                    drawPath(path, Color(0xFF5B6CF9), style = Stroke(width = 2.5f, cap = StrokeCap.Round))
                }
            }

            AnimatedVisibility(visible = expanded, enter = expandVertically(), exit = shrinkVertically()) {
                Column {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("세션 집중도 변화", color = TextSecondary, fontSize = 11.sp)
                    Spacer(modifier = Modifier.height(8.dp))

                    val totalStudySec = chartPoints.size * 30
                    val labelIntervalMin = when {
                        totalStudySec <= 20 * 60 -> 5
                        totalStudySec <= 45 * 60 -> 10
                        totalStudySec <= 90 * 60 -> 15
                        else -> 20
                    }
                    val labelIntervalPts = labelIntervalMin * 60 / 30
                    val textPaint = android.graphics.Paint().apply {
                        color = android.graphics.Color.parseColor("#7A7067")
                        textSize = 28f; textAlign = android.graphics.Paint.Align.CENTER
                    }

                    Canvas(modifier = Modifier.fillMaxWidth().height(160.dp)) {
                        val w = size.width; val h = size.height
                        val paddingL = 52f; val paddingB = 30f
                        val chartW = w - paddingL; val chartH = h - paddingB
                        val n = chartPoints.size
                        val step = if (n > 1) chartW / (n - 1) else chartW
                        val chartLineColor = Color(0xFF5B6CF9)
                        val yLabelPaint = android.graphics.Paint().apply {
                            color = android.graphics.Color.parseColor("#9E94B0")
                            textSize = 26f; textAlign = android.graphics.Paint.Align.RIGHT
                        }
                        listOf(0f to "0", 0.5f to "50", 1f to "100").forEach { (ratio, label) ->
                            val y = chartH * (1f - ratio)
                            drawLine(color = Color(0xFFE0DBF0), start = Offset(paddingL, y), end = Offset(w, y), strokeWidth = 1.2f)
                            drawContext.canvas.nativeCanvas.drawText(label, paddingL - 6f, y + 9f, yLabelPaint)
                        }
                        if (n > 0) {
                            // coords: 부재(-1)는 null
                            val coords: List<Offset?> = chartPoints.mapIndexed { i, score ->
                                if (score < 0) null
                                else Offset(paddingL + i * step, chartH - (score / 100f) * chartH)
                            }

                            // 그라데이션 채움 (부재 구간 브리지)
                            val area = Path()
                            var areaStarted = false; var lastPt: Offset? = null
                            for (ci in 0 until n) {
                                val curr = coords[ci] ?: continue
                                if (!areaStarted) {
                                    area.moveTo(curr.x, chartH); area.lineTo(curr.x, curr.y); areaStarted = true
                                } else {
                                    val p = lastPt!!; val cpx = (p.x + curr.x) / 2f
                                    area.cubicTo(cpx, p.y, cpx, curr.y, curr.x, curr.y)
                                }
                                lastPt = curr
                            }
                            if (areaStarted && lastPt != null) { area.lineTo(lastPt!!.x, chartH); area.close() }
                            drawPath(area, brush = Brush.verticalGradient(listOf(Color(0xFF5B6CF9).copy(alpha = 0.20f), Color.Transparent), startY = 0f, endY = chartH))

                            // 부재 구간 핑크 밴드
                            for (ci in 0 until n) {
                                if (chartPoints[ci] >= 0) continue
                                val x0 = paddingL + (if (ci == 0) 0f else ci * step - step / 2f)
                                val x1 = paddingL + (if (ci == n - 1) (n - 1) * step else ci * step + step / 2f)
                                drawRect(color = Color(0x37FF7890), topLeft = Offset(x0, 0f), size = androidx.compose.ui.geometry.Size(x1 - x0, chartH))
                            }

                            // 곡선 본체 (부재에서 끊김)
                            val line = Path(); var prevPt: Offset? = null
                            for (ci in 0 until n) {
                                val curr = coords[ci]
                                if (curr == null) { prevPt = null; continue }
                                if (prevPt == null) line.moveTo(curr.x, curr.y)
                                else { val cpx = (prevPt.x + curr.x) / 2f; line.cubicTo(cpx, prevPt.y, cpx, curr.y, curr.x, curr.y) }
                                prevPt = curr
                            }
                            drawPath(line, chartLineColor, style = Stroke(width = 3.5f, cap = StrokeCap.Round))

                            // 데이터 포인트 (부재 건너뜀)
                            val showEvery = when { n <= 10 -> 1; n <= 20 -> 2; else -> 3 }
                            coords.forEachIndexed { i, pt ->
                                if (pt == null) return@forEachIndexed
                                if (i == 0 || i == n - 1 || i % showEvery == 0) {
                                    drawCircle(Color.White, radius = 6f, center = pt)
                                    drawCircle(chartLineColor, radius = 4f, center = pt)
                                }
                            }
                            chartPoints.indices.filter { it == 0 || it % labelIntervalPts == 0 || it == n - 1 }.forEach { i ->
                                val elapsedMin = (i * 30) / 60
                                val x = paddingL + i * step
                                drawContext.canvas.nativeCanvas.drawText("${elapsedMin}분", x, h - 4f, textPaint)
                                drawLine(color = Color(0xFFD0CCC8), start = Offset(x, chartH), end = Offset(x, chartH + 5f), strokeWidth = 1.5f)
                            }
                        }
                    }
                }
            }
        }
    }
}
