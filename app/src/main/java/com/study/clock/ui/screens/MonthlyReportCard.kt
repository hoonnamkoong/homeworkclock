package com.study.clock.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.study.clock.data.ConcentrationRecord
import com.study.clock.ui.components.HcCard
import com.study.clock.ui.theme.*
import com.study.clock.utils.PromptBuilder
import com.study.clock.utils.PromptParts
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

// 월 식별자 (java.time 불필요)
private data class MonthKey(val year: Int, val month: Int) {
    fun label(): String = "${year}년 ${month}월"
    fun startMillis(): Long {
        val c = Calendar.getInstance()
        c.set(year, month - 1, 1, 0, 0, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }
    fun endMillis(): Long {
        val c = Calendar.getInstance()
        c.set(year, month - 1, 1, 0, 0, 0)
        c.set(Calendar.MILLISECOND, 0)
        c.add(Calendar.MONTH, 1)
        return c.timeInMillis
    }
    companion object {
        fun now(): MonthKey {
            val c = Calendar.getInstance()
            return MonthKey(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1)
        }
        fun fromTimestamp(ts: Long): MonthKey {
            val c = Calendar.getInstance().apply { timeInMillis = ts }
            return MonthKey(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1)
        }
    }
}

private enum class CopyState { IDLE, COPIED }

@Composable
fun MonthlyReportCard(allRecords: List<ConcentrationRecord>) {
    val availableMonths = remember(allRecords) {
        allRecords.map { MonthKey.fromTimestamp(it.timestamp) }
            .distinct()
            .sortedWith(compareByDescending<MonthKey> { it.year }.thenByDescending { it.month })
            .let { months ->
                val now = MonthKey.now()
                if (months.isEmpty() || months.first() != now) listOf(now) + months else months
            }
    }

    var expanded      by remember { mutableStateOf(false) }
    var selectedMonth by remember { mutableStateOf(MonthKey.now()) }
    var showPicker    by remember { mutableStateOf(false) }
    var copyState     by remember { mutableStateOf(CopyState.IDLE) }
    val scope         = rememberCoroutineScope()
    val clipboard     = LocalClipboardManager.current

    val monthRecords = remember(allRecords, selectedMonth) {
        allRecords.filter {
            it.timestamp >= selectedMonth.startMillis() &&
            it.timestamp < selectedMonth.endMillis()
        }
    }

    // 요약 통계
    val totalMin  = monthRecords.sumOf {
        it.focusedSeconds + it.distractedSeconds + it.absentSeconds + it.drowsySeconds + it.outOfFrameSeconds
    } / 60
    val avgScore  = if (monthRecords.isEmpty()) 0 else monthRecords.map { it.score }.average().toInt()

    HcCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {

            // ── 헤더 행 (항상 표시) ──────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("월 리포트", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 월 드롭다운 버튼
                    Box {
                        OutlinedButton(
                            onClick = { showPicker = true },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(selectedMonth.label(), fontSize = 12.sp, color = TextPrimary)
                            Text(" ▼", fontSize = 10.sp, color = TextSecondary)
                        }
                        DropdownMenu(
                            expanded = showPicker,
                            onDismissRequest = { showPicker = false }
                        ) {
                            availableMonths.forEach { mk ->
                                DropdownMenuItem(
                                    text = { Text(mk.label(), fontSize = 13.sp) },
                                    onClick = { selectedMonth = mk; showPicker = false }
                                )
                            }
                        }
                    }
                    // 펼치기/접기 버튼
                    TextButton(onClick = { expanded = !expanded }) {
                        Text(if (expanded) "∧" else "∨", fontSize = 16.sp, color = TextSecondary)
                    }
                }
            }

            // ── 핵심 수치 (항상 표시) ─────────────────────────────────
            Spacer(Modifier.height(4.dp))
            if (monthRecords.isEmpty()) {
                Text("이 달에 기록된 학습이 없습니다", color = TextSecondary, fontSize = 13.sp)
            } else {
                Text(
                    "총 학습 ${totalMin / 60}시간 ${totalMin % 60}분  ·  평균 집중도 ${avgScore}점",
                    color = TextSecondary, fontSize = 13.sp
                )
            }

            // ── 확장 영역 ──────────────────────────────────────────────
            AnimatedVisibility(
                visible = expanded && monthRecords.isNotEmpty(),
                enter = expandVertically(),
                exit = shrinkVertically()
            ) {
                Column {
                    Spacer(Modifier.height(16.dp))
                    StatGrid(monthRecords)
                    Spacer(Modifier.height(16.dp))
                    CopySection(
                        monthRecords = monthRecords,
                        selectedMonth = selectedMonth,
                        copyState = copyState,
                        onCopy = { text ->
                            clipboard.setText(AnnotatedString(text))
                            copyState = CopyState.COPIED
                            scope.launch {
                                delay(1500)
                                copyState = CopyState.IDLE
                            }
                        }
                    )
                }
            }
        }
    }
}

// ── 통계 2×2 그리드 ────────────────────────────────────────────────────
@Composable
private fun StatGrid(records: List<ConcentrationRecord>) {
    // 과목별
    val subjectLines = records.groupBy { it.subject }
        .entries
        .sortedByDescending { it.value.map { r -> r.score }.average() }
        .take(4)
        .map { (subj, list) ->
            val avg = list.map { it.score }.average().toInt()
            "$subj ${avg}점"
        }

    // 시간대별
    val hourlyLines = records.groupBy { r ->
        val h = Calendar.getInstance().apply { timeInMillis = r.timestamp }.get(Calendar.HOUR_OF_DAY)
        when (h) {
            in 6..11  -> "오전"
            in 12..17 -> "오후"
            in 18..21 -> "저녁"
            else      -> "심야"
        }
    }.entries
        .sortedByDescending { it.value.map { r -> r.score }.average() }
        .map { (bucket, list) ->
            val avg = list.map { it.score }.average().toInt()
            "$bucket ${avg}점 (${list.size}회)"
        }

    // 목표 달성률
    val hasPlan = records.any { it.plannedSeconds > 0 }
    val plannedMin = records.sumOf { it.plannedSeconds } / 60
    val actualMin  = records.sumOf {
        it.focusedSeconds + it.distractedSeconds + it.absentSeconds + it.drowsySeconds + it.outOfFrameSeconds
    } / 60
    val achievePct = if (hasPlan && plannedMin > 0) (actualMin * 100 / plannedMin) else -1

    // 딴짓·졸음
    val distMin  = records.sumOf { it.distractedSeconds } / 60
    val drowsyMin = records.sumOf { it.drowsySeconds } / 60
    val oofMin   = records.sumOf { it.outOfFrameSeconds } / 60

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MiniStatCard(
            title = "과목별",
            lines = subjectLines.ifEmpty { listOf("데이터 없음") },
            modifier = Modifier.weight(1f)
        )
        MiniStatCard(
            title = "시간대별",
            lines = hourlyLines.ifEmpty { listOf("데이터 없음") },
            modifier = Modifier.weight(1f)
        )
    }
    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MiniStatCard(
            title = "목표 달성률",
            lines = if (achievePct >= 0) listOf(
                "${achievePct}%",
                "계획 ${plannedMin}분",
                "실제 ${actualMin}분"
            ) else listOf("이전 버전 데이터"),
            modifier = Modifier.weight(1f)
        )
        MiniStatCard(
            title = "딴짓·졸음",
            lines = listOf("딴짓 ${distMin}분", "졸음 ${drowsyMin}분", "이탈 ${oofMin}분"),
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun MiniStatCard(title: String, lines: List<String>, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(BgCardElevated)
            .padding(12.dp)
    ) {
        Text(title, color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        lines.forEach { line ->
            Text(line, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

// ── 복사 섹션 ──────────────────────────────────────────────────────────
@Composable
private fun CopySection(
    monthRecords: List<ConcentrationRecord>,
    selectedMonth: MonthKey,
    copyState: CopyState,
    onCopy: (String) -> Unit
) {
    val parts = remember(monthRecords, selectedMonth) {
        PromptBuilder.build(monthRecords, selectedMonth.year, selectedMonth.month)
    }

    when (parts) {
        is PromptParts.Single -> {
            Button(
                onClick = { onCopy(parts.text) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (copyState == CopyState.COPIED) AccentGreen else AccentPeach,
                    contentColor = Color.White
                )
            ) {
                Text(
                    if (copyState == CopyState.COPIED) "✓ 복사됨" else "AI에게 분석 의뢰하기 — 클립보드 복사",
                    fontWeight = FontWeight.Bold, fontSize = 14.sp
                )
            }
        }
        is PromptParts.Split -> {
            Text(
                "이 달 데이터가 길어 2회에 나눠 입력해야 합니다.\nAI 채팅창에 아래 순서로 붙여넣기 하세요.",
                color = TextSecondary, fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onCopy(parts.part1) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentPeach, contentColor = Color.White)
                ) { Text("1부 복사하기", fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                Button(
                    onClick = { onCopy(parts.part2) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = Color.White)
                ) { Text("2부 복사하기", fontWeight = FontWeight.Bold, fontSize = 13.sp) }
            }
        }
    }
}
