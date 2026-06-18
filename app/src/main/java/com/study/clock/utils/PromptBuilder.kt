package com.study.clock.utils

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.study.clock.data.ConcentrationRecord
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

sealed class PromptParts {
    data class Single(val text: String) : PromptParts()
    data class Split(val part1: String, val part2: String) : PromptParts()
}

object PromptBuilder {

    private const val SPLIT_THRESHOLD = 19_000

    fun build(records: List<ConcentrationRecord>, year: Int, month: Int): PromptParts {
        if (records.isEmpty()) {
            val empty = buildInstruction(year, month) +
                "\n\n[요약]\n총 세션 수: 0회\n기록 없음"
            return PromptParts.Single(empty)
        }

        val instruction = buildInstruction(year, month)
        val summary    = buildSummary(records)
        val sessions   = buildSessions(records)
        val subjects   = buildSubjects(records)
        val hourly     = buildHourly(records)
        val weekday    = buildWeekday(records)
        val lowPoints  = buildLowPoints(records)

        val fullText = instruction + "\n\n" +
            summary + "\n\n" +
            sessions + "\n\n" +
            subjects + "\n\n" +
            hourly + "\n\n" +
            weekday + "\n\n" +
            lowPoints

        return if (fullText.length <= SPLIT_THRESHOLD) {
            PromptParts.Single(fullText)
        } else {
            val part1Header = "[1/2] 먼저 이 메시지를 붙여넣고 AI의 응답을 기다린 후, [2/2]를 이어서 붙여넣어 주세요.\n\n"
            val part2Header = "[2/2] 앞서 공유한 학습 데이터의 나머지 부분입니다. 앞 데이터와 합쳐서 분석을 완성해 주세요.\n\n"
            val p1 = part1Header + instruction + "\n\n" + summary + "\n\n" + sessions
            val p2 = part2Header + subjects + "\n\n" + hourly + "\n\n" + weekday + "\n\n" + lowPoints
            PromptParts.Split(p1, p2)
        }
    }

    // ── 지시 블록 ──────────────────────────────────────────────────────
    private fun buildInstruction(year: Int, month: Int): String = """
당신은 학습 습관 전문 코치입니다. 아래는 한 학생의 ${month}월 실제 학습 데이터입니다.
다음 항목을 분석해 주세요:

1. 과목별 집중도 현황 및 취약 과목
2. 공부 시간대 패턴 (오전/오후/저녁/심야별 집중도 차이)
3. 목표 시간 대비 실제 수행 정확도
4. 딴짓·졸음·자리이탈 패턴 (언제, 어느 과목에서 많이 발생하는지)
5. 세션 길이와 집중도의 상관관계
6. 요일별 학습 패턴
7. 이번 달 가장 잘한 점 1가지, 개선이 가장 시급한 점 1가지
8. 다음 달을 위한 구체적 실천 제안 3가지

분석은 데이터에 근거해 구체적으로 작성하고,
항목별로 현황 → 해석 → 제안 순서로 서술해 주세요.

=== ${year}년 ${month}월 학습 데이터 ===
    """.trimIndent()

    // ── 요약 ──────────────────────────────────────────────────────────
    private fun buildSummary(records: List<ConcentrationRecord>): String {
        val totalSec = records.sumOf { it.focusedSeconds + it.distractedSeconds + it.absentSeconds + it.drowsySeconds + it.outOfFrameSeconds }
        val totalMin = totalSec / 60
        val avgScore = records.map { it.score }.average().toInt()
        val hasPlan  = records.any { it.plannedSeconds > 0 }

        val sb = StringBuilder("[요약]\n")
        sb.appendLine("총 세션 수: ${records.size}회")
        sb.appendLine("총 학습시간: ${totalMin / 60}시간 ${totalMin % 60}분")
        sb.appendLine("평균 집중도: ${avgScore}점")
        if (hasPlan) {
            val plannedMin = records.sumOf { it.plannedSeconds } / 60
            val actualMin  = records.sumOf { it.focusedSeconds + it.distractedSeconds + it.absentSeconds + it.drowsySeconds + it.outOfFrameSeconds } / 60
            val pct = if (plannedMin > 0) (actualMin * 100 / plannedMin) else 0
            sb.appendLine("목표 달성률: ${pct}% (계획 ${plannedMin}분 / 실제 ${actualMin}분)")
        }
        return sb.toString().trimEnd()
    }

    // ── 세션별 상세 ───────────────────────────────────────────────────
    private fun buildSessions(records: List<ConcentrationRecord>): String {
        val dateFmt  = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val timeFmt  = SimpleDateFormat("HH:mm",      Locale.getDefault())
        val sb = StringBuilder("[세션별 상세]\n")
        sb.appendLine("날짜       | 시작  | 과목     | 계획(분) | 실제(분) | 집중(분) | 딴짓(분) | 졸음(분) | 이탈(분) | 점수")
        records.sortedBy { it.timestamp }.forEach { r ->
            val cal = Calendar.getInstance().apply { timeInMillis = r.timestamp }
            val date    = dateFmt.format(cal.time)
            val time    = timeFmt.format(cal.time)
            val planned = if (r.plannedSeconds > 0) (r.plannedSeconds / 60).toString() else "-"
            val actual  = (r.focusedSeconds + r.distractedSeconds + r.absentSeconds + r.drowsySeconds + r.outOfFrameSeconds) / 60
            sb.appendLine("$date | $time | ${r.subject.padEnd(8)} | ${planned.padStart(6)} | ${actual.toString().padStart(6)} | ${(r.focusedSeconds/60).toString().padStart(6)} | ${(r.distractedSeconds/60).toString().padStart(6)} | ${(r.drowsySeconds/60).toString().padStart(6)} | ${(r.outOfFrameSeconds/60).toString().padStart(6)} | ${r.score}")
        }
        return sb.toString().trimEnd()
    }

    // ── 과목 집계 ─────────────────────────────────────────────────────
    private fun buildSubjects(records: List<ConcentrationRecord>): String {
        val sb = StringBuilder("[과목 집계]\n")
        records.groupBy { it.subject }.entries.sortedByDescending { it.value.size }.forEach { (subj, list) ->
            val totalMin = list.sumOf { it.focusedSeconds + it.distractedSeconds + it.absentSeconds + it.drowsySeconds + it.outOfFrameSeconds } / 60
            val avg      = list.map { it.score }.average().toInt()
            val dist     = list.sumOf { it.distractedSeconds } / 60
            val drowsy   = list.sumOf { it.drowsySeconds } / 60
            sb.appendLine("$subj: ${list.size}세션, 총 ${totalMin}분, 평균 ${avg}점, 딴짓 ${dist}분, 졸음 ${drowsy}분")
        }
        return sb.toString().trimEnd()
    }

    // ── 시간대별 집계 ─────────────────────────────────────────────────
    private fun buildHourly(records: List<ConcentrationRecord>): String {
        val buckets = mapOf("오전(06-12)" to 6..11, "오후(12-18)" to 12..17, "저녁(18-22)" to 18..21, "심야(22-06)" to -1..-1)
        val sb = StringBuilder("[시간대별 집계]\n")
        records.groupBy { r ->
            val h = Calendar.getInstance().apply { timeInMillis = r.timestamp }.get(Calendar.HOUR_OF_DAY)
            when (h) {
                in 6..11  -> "오전(06-12)"
                in 12..17 -> "오후(12-18)"
                in 18..21 -> "저녁(18-22)"
                else      -> "심야(22-06)"
            }
        }.entries.sortedBy { buckets.keys.indexOf(it.key) }.forEach { (bucket, list) ->
            val avg = list.map { it.score }.average().toInt()
            sb.appendLine("$bucket: ${list.size}세션, 평균 ${avg}점")
        }
        return sb.toString().trimEnd()
    }

    // ── 요일별 집계 ───────────────────────────────────────────────────
    private fun buildWeekday(records: List<ConcentrationRecord>): String {
        val dayNames = arrayOf("일", "월", "화", "수", "목", "금", "토")
        val sb = StringBuilder("[요일별 집계]\n")
        val grouped = records.groupBy { r ->
            Calendar.getInstance().apply { timeInMillis = r.timestamp }.get(Calendar.DAY_OF_WEEK)
        }
        // 월(2)~일(1) 순
        val order = listOf(2, 3, 4, 5, 6, 7, 1)
        val parts = order.mapNotNull { dow ->
            val list = grouped[dow] ?: return@mapNotNull null
            val avg = list.map { it.score }.average().toInt()
            "${dayNames[dow - 1]}: ${list.size}세션, 평균 ${avg}점"
        }
        sb.append(parts.joinToString(" | "))
        return sb.toString()
    }

    // ── 집중도 저점 구간 ──────────────────────────────────────────────
    private fun buildLowPoints(records: List<ConcentrationRecord>): String {
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val gson    = Gson()
        val type    = object : TypeToken<List<Int>>() {}.type
        val sb      = StringBuilder("[집중도 저점 구간 (30초 단위 추정)]\n")
        var hasAny  = false

        records.sortedBy { it.timestamp }.forEach { r ->
            val samples: List<Int> = try {
                gson.fromJson(r.chartData, type) ?: emptyList()
            } catch (_: Exception) { emptyList() }

            val lowSegments = mutableListOf<String>()
            var inLow = false
            var startIdx = 0
            samples.forEachIndexed { i, score ->
                val isLow = score in 0..44  // -1(부재)는 제외, 0~44만 저점으로 간주
                when {
                    isLow && !inLow -> { inLow = true; startIdx = i }
                    !isLow && inLow -> {
                        inLow = false
                        val startMin = startIdx * 30 / 60
                        val endMin   = (i - 1) * 30 / 60
                        val minScore = samples.subList(startIdx, i).filter { it >= 0 }.minOrNull() ?: 0
                        lowSegments += "${startMin}분~${endMin}분 저점(${minScore}점)"
                    }
                }
            }
            if (inLow) {
                val startMin = startIdx * 30 / 60
                val endMin   = (samples.size - 1) * 30 / 60
                val minScore = samples.subList(startIdx, samples.size).filter { it >= 0 }.minOrNull() ?: 0
                lowSegments += "${startMin}분~${endMin}분 저점(${minScore}점)"
            }

            if (lowSegments.isNotEmpty()) {
                hasAny = true
                val date = dateFmt.format(Calendar.getInstance().apply { timeInMillis = r.timestamp }.time)
                sb.appendLine("$date ${r.subject}: ${lowSegments.joinToString(", ")}")
            }
        }
        if (!hasAny) sb.append("(저점 구간 없음)")
        return sb.toString().trimEnd()
    }
}
