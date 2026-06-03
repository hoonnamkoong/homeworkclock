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

    // 1. 전체 평균 집중도 계산
    val averageScore = if (records.isEmpty()) 0 else records.map { it.score }.average().toInt()

    // 2. 오늘의 평균 집중도 계산
    val todayStart = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    val todayRecords = records.filter { it.timestamp >= todayStart }
    val todayAverageScore = if (todayRecords.isEmpty()) 0 else todayRecords.map { it.score }.average().toInt()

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
                    val totalAbsent = dayRecords.sumOf { it.absentSeconds }.toFloat()

                    val labelFormat = SimpleDateFormat("M/d", Locale.getDefault())
                    ChartPoint(labelFormat.format(Date(dayStart)), avgScore, totalAbsent)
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
                    val totalAbsent = monthRecords.sumOf { it.absentSeconds }.toFloat()

                    val labelFormat = SimpleDateFormat("M월", Locale.getDefault())
                    ChartPoint(labelFormat.format(Date(monthStart)), avgScore, totalAbsent)
                }.reversed()
            }
        }
    }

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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(bottom = 30.dp)
        ) {
            // 1. 요약 카드
            item {
                HcCard(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp)
                    ) {
                        // 전체 평균 집중도 Row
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
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .background(indicatorColor, CircleShape)
                            )
                        }

                        Divider(
                            modifier = Modifier.padding(vertical = 16.dp),
                            color = BgCardElevated
                        )

                        // 오늘의 평균 집중도 Row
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
                                    color = TextPrimary,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            if (todayRecords.isNotEmpty()) {
                                val todayIndicatorColor = when {
                                    todayAverageScore >= 80 -> FocusGreen
                                    todayAverageScore >= 60 -> FocusYellow
                                    else -> FocusRed
                                }
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .background(todayIndicatorColor, CircleShape)
                                )
                            }
                        }
                    }
                }
            }

            // 2. 집중도 분석 아코디언 버튼 & 콘텐츠
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(BgCard, RoundedCornerShape(32.dp))
                        .border(1.dp, BgCardElevated, RoundedCornerShape(32.dp))
                ) {
                    // 아코디언 헤더
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { isAnalysisExpanded = !isAnalysisExpanded }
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
                            Text("집중도 분석", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                        Icon(
                            imageVector = if (isAnalysisExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = "Expand",
                            tint = TextSecondary
                        )
                    }

                    // 분석 콘텐츠 (확장형 애니메이션)
                    AnimatedVisibility(
                        visible = isAnalysisExpanded,
                        enter = expandVertically(),
                        exit = shrinkVertically()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp)
                                .padding(bottom = 24.dp)
                        ) {
                            // 필터 컨트롤 1: 전체 vs 과목별
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterTab(
                                    label = "전체",
                                    selected = mainFilter == "ALL",
                                    onClick = { mainFilter = "ALL" }
                                )
                                FilterTab(
                                    label = "과목별",
                                    selected = mainFilter == "SUBJECT",
                                    onClick = { mainFilter = "SUBJECT" }
                                )
                            }

                            // 과목 선택 칩스 (과목별 필터링 때만 노출)
                            if (mainFilter == "SUBJECT" && subjects.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(12.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    subjects.forEach { subject ->
                                        SubjectChip(
                                            name = subject,
                                            selected = selectedSubject == subject,
                                            onClick = { selectedSubject = subject }
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            // 필터 컨트롤 2: 일 vs 주 vs 월
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                PeriodTab(
                                    label = "일",
                                    selected = periodUnit == "DAILY",
                                    onClick = { periodUnit = "DAILY" }
                                )
                                PeriodTab(
                                    label = "주",
                                    selected = periodUnit == "WEEKLY",
                                    onClick = { periodUnit = "WEEKLY" }
                                )
                                PeriodTab(
                                    label = "월",
                                    selected = periodUnit == "MONTHLY",
                                    onClick = { periodUnit = "MONTHLY" }
                                )
                            }

                            Spacer(modifier = Modifier.height(24.dp))

                            // 차트 영역
                            ConcentrationChart(points = chartPoints)
                        }
                    }
                }
            }

            // 3. 오늘의 학습 기록 리스트
            item {
                Text(
                    "오늘의 학습 기록",
                    color = TextSecondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            if (todayRecords.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("오늘 기록된 데이터가 없습니다.", color = TextSecondary, fontSize = 15.sp)
                    }
                }
            } else {
                items(todayRecords) { record ->
                    RecordItem(record)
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
            .border(
                width = 1.dp,
                color = if (selected) AccentGreen else BgCardElevated,
                shape = RoundedCornerShape(32.dp)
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
                shape = RoundedCornerShape(32.dp)
            )
            .border(
                width = 1.dp,
                color = if (selected) AccentBlue else Color.Transparent,
                shape = RoundedCornerShape(32.dp)
            )
            .padding(vertical = 6.dp, horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = name,
            color = if (selected) AccentBlue else TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun PeriodTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clickable(onClick = onClick)
            .background(
                color = if (selected) BgCardElevated else Color.Transparent,
                shape = RoundedCornerShape(16.dp)
            )
            .border(
                width = 1.dp,
                color = if (selected) AccentGreen.copy(alpha = 0.5f) else Color.Transparent,
                shape = RoundedCornerShape(16.dp)
            )
            .padding(vertical = 6.dp, horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) AccentGreen else TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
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
        shape = RoundedCornerShape(32.dp)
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

                    // 부재 시간 막대 그래프 그리기 (하단에 붉은색 막대로 표시)
                    val maxAbsent = points.maxOfOrNull { it.absentTime } ?: 0f
                    if (maxAbsent > 0f) {
                        points.forEachIndexed { index, point ->
                            val x = paddingLeft + (index * stepX)
                            val barHeight = (point.absentTime / maxAbsent) * (chartHeight * 0.3f) * animatedProgress
                            drawLine(
                                color = FocusRed.copy(alpha = 0.5f),
                                start = androidx.compose.ui.geometry.Offset(x, chartHeight),
                                end = androidx.compose.ui.geometry.Offset(x, chartHeight - barHeight),
                                strokeWidth = 20f,
                                cap = StrokeCap.Round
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
        color = BgCardElevated,
        shape = RoundedCornerShape(32.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = chartPoints.isNotEmpty()) { expanded = !expanded }
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(record.subject, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(dateStr, color = TextSecondary, fontSize = 11.sp)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "실제 숙제: ${totalSeconds / 60}분 | 부재: ${record.absentSeconds / 60}분",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${record.score}점", color = scoreColor, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(modifier = Modifier.size(12.dp).background(scoreColor, CircleShape))
                }
            }

            // 축소 미니 차트 (항상 표시)
            if (chartPoints.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                Canvas(modifier = Modifier.fillMaxWidth().height(32.dp)) {
                    val w = size.width
                    val h = size.height
                    val step = w / (chartPoints.size - 1).coerceAtLeast(1)
                    val path = Path()
                    chartPoints.forEachIndexed { i, score ->
                        val x = i * step
                        val y = h - (score / 100f) * h
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, Color(0xFF5B6CF9), style = Stroke(width = 2.5f, cap = StrokeCap.Round))
                }
            }

            // 확장 상세 차트
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(),
                exit = shrinkVertically()
            ) {
                Column {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("세션 집중도 변화", color = TextSecondary, fontSize = 11.sp)
                    Spacer(modifier = Modifier.height(8.dp))

                    // 포인트 수 → 총 공부시간(초) 역산 (30초 간격 샘플)
                    val totalStudySec = chartPoints.size * 30
                    // X축 레이블 간격: 총 시간에 따라 자동 결정 (분 단위)
                    val labelIntervalMin = when {
                        totalStudySec <= 20 * 60  ->  5   // ~20분: 5분 간격
                        totalStudySec <= 45 * 60  -> 10   // ~45분: 10분 간격
                        totalStudySec <= 90 * 60  -> 15   // ~90분: 15분 간격
                        else                      -> 20
                    }
                    val labelIntervalPts = labelIntervalMin * 60 / 30 // 포인트 기준 간격

                    val textPaint = android.graphics.Paint().apply {
                        color = android.graphics.Color.parseColor("#7A7067")
                        textSize = 28f
                        textAlign = android.graphics.Paint.Align.CENTER
                    }

                    Canvas(modifier = Modifier.fillMaxWidth().height(160.dp)) {
                        val w = size.width
                        val h = size.height
                        val paddingL = 52f  // Y축 레이블 공간
                        val paddingB = 30f
                        val chartW = w - paddingL
                        val chartH = h - paddingB
                        val n = chartPoints.size
                        val step = if (n > 1) chartW / (n - 1) else chartW

                        val chartLineColor = Color(0xFF5B6CF9)
                        val yLabelPaint = android.graphics.Paint().apply {
                            color = android.graphics.Color.parseColor("#9E94B0")
                            textSize = 26f
                            textAlign = android.graphics.Paint.Align.RIGHT
                        }

                        // 가이드 라인 + Y축 레이블
                        listOf(0f to "0", 0.5f to "50", 1f to "100").forEach { (ratio, label) ->
                            val y = chartH * (1f - ratio)
                            drawLine(
                                color = Color(0xFFE0DBF0),
                                start = Offset(paddingL, y),
                                end = Offset(w, y),
                                strokeWidth = 1.2f
                            )
                            drawContext.canvas.nativeCanvas.drawText(
                                label, paddingL - 6f, y + 9f, yLabelPaint
                            )
                        }

                        if (n > 0) {
                            val coords = chartPoints.mapIndexed { i, score ->
                                val x = paddingL + i * step
                                val y = chartH - (score / 100f) * chartH
                                Offset(x, y)
                            }

                            // 그라데이션 영역
                            val area = Path().apply {
                                moveTo(coords.first().x, chartH)
                                lineTo(coords.first().x, coords.first().y)
                                for (i in 1 until coords.size) {
                                    val p = coords[i - 1]; val c = coords[i]
                                    val cpx = (p.x + c.x) / 2f
                                    cubicTo(cpx, p.y, cpx, c.y, c.x, c.y)
                                }
                                lineTo(coords.last().x, chartH)
                                close()
                            }
                            drawPath(
                                area,
                                brush = Brush.verticalGradient(
                                    listOf(Color(0xFF5B6CF9).copy(alpha = 0.20f), Color.Transparent),
                                    startY = 0f, endY = chartH
                                )
                            )

                            // 곡선 라인
                            val line = Path().apply {
                                moveTo(coords.first().x, coords.first().y)
                                for (i in 1 until coords.size) {
                                    val p = coords[i - 1]; val c = coords[i]
                                    val cpx = (p.x + c.x) / 2f
                                    cubicTo(cpx, p.y, cpx, c.y, c.x, c.y)
                                }
                            }
                            drawPath(line, chartLineColor, style = Stroke(width = 3.5f, cap = StrokeCap.Round))

                            // 데이터 포인트 원
                            val showEvery = when { n <= 10 -> 1; n <= 20 -> 2; else -> 3 }
                            coords.forEachIndexed { i, pt ->
                                if (i == 0 || i == n - 1 || i % showEvery == 0) {
                                    drawCircle(Color.White, radius = 6f, center = pt)
                                    drawCircle(chartLineColor, radius = 4f, center = pt)
                                }
                            }

                            // X축 시간 레이블
                            chartPoints.indices
                                .filter { it == 0 || it % labelIntervalPts == 0 || it == n - 1 }
                                .forEach { i ->
                                    val elapsedMin = (i * 30) / 60
                                    val x = paddingL + i * step
                                    drawContext.canvas.nativeCanvas.drawText(
                                        "${elapsedMin}분", x, h - 4f, textPaint
                                    )
                                    drawLine(
                                        color = Color(0xFFD0CCC8),
                                        start = Offset(x, chartH),
                                        end = Offset(x, chartH + 5f),
                                        strokeWidth = 1.5f
                                    )
                                }
                        }
                    }
                }
            }
        }
    }
}
