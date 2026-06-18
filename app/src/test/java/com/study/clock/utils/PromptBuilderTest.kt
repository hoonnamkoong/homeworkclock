package com.study.clock.utils

import com.study.clock.data.ConcentrationRecord
import org.junit.Assert.*
import org.junit.Test

class PromptBuilderTest {

    private fun makeRecord(
        timestampMs: Long,
        subject: String = "수학",
        score: Int = 80,
        focusedSeconds: Long = 1200,
        distractedSeconds: Long = 120,
        absentSeconds: Long = 60,
        drowsySeconds: Long = 30,
        outOfFrameSeconds: Long = 10,
        plannedSeconds: Long = 1500,
        chartData: String = "[80,75,82]"
    ) = ConcentrationRecord(
        id = 0,
        timestamp = timestampMs,
        subject = subject,
        category = "집",
        score = score,
        focusedSeconds = focusedSeconds,
        distractedSeconds = distractedSeconds,
        absentSeconds = absentSeconds,
        chartData = chartData,
        plannedSeconds = plannedSeconds,
        drowsySeconds = drowsySeconds,
        outOfFrameSeconds = outOfFrameSeconds
    )

    // 2026-06-01 15:30 KST = 1748760600000L (UTC+9)
    private val juneTimestamp = 1748760600000L

    @Test
    fun `단일 레코드로 Single 반환`() {
        val records = listOf(makeRecord(juneTimestamp))
        val result = PromptBuilder.build(records, 2026, 6)
        assertTrue(result is PromptParts.Single)
        val text = (result as PromptParts.Single).text
        assertTrue(text.contains("2026년 6월"))
        assertTrue(text.contains("수학"))
        assertTrue(text.contains("총 세션 수: 1회"))
    }

    @Test
    fun `빈 레코드 리스트 — Single 반환, 데이터 없음 메시지`() {
        val result = PromptBuilder.build(emptyList(), 2026, 6)
        assertTrue(result is PromptParts.Single)
        val text = (result as PromptParts.Single).text
        assertTrue(text.contains("기록 없음"))
    }

    @Test
    fun `19000자 초과 시 Split 반환`() {
        // 충분히 많은 레코드로 19000자 초과 생성
        val records = (1..200).map { i ->
            makeRecord(
                juneTimestamp + i * 3600_000L,
                chartData = "[" + (1..40).joinToString(",") { "75" } + "]"
            )
        }
        val result = PromptBuilder.build(records, 2026, 6)
        assertTrue(result is PromptParts.Split)
        val split = result as PromptParts.Split
        assertTrue(split.part1.contains("[1/2]"))
        assertTrue(split.part2.contains("[2/2]"))
    }

    @Test
    fun `part1에는 세션별 상세, part2에는 과목 집계 포함`() {
        val records = (1..200).map { i ->
            makeRecord(
                juneTimestamp + i * 3600_000L,
                chartData = "[" + (1..40).joinToString(",") { "75" } + "]"
            )
        }
        val result = PromptBuilder.build(records, 2026, 6) as PromptParts.Split
        assertTrue(result.part1.contains("[세션별 상세]"))
        assertTrue(result.part2.contains("[과목 집계]"))
    }

    @Test
    fun `plannedSeconds=0인 레코드는 목표 달성률 줄 생략`() {
        val records = listOf(makeRecord(juneTimestamp, plannedSeconds = 0L))
        val result = PromptBuilder.build(records, 2026, 6)
        val text = (result as PromptParts.Single).text
        assertFalse(text.contains("목표 달성률"))
    }

    @Test
    fun `집중도 저점 구간 탐지 — score lt 45 연속 구간 포함`() {
        // 30초 샘플: 0~2번 정상(80), 3~5번 저점(35), 6~8번 정상(80)
        val chartJson = "[80,80,80,35,35,35,80,80,80]"
        val records = listOf(makeRecord(juneTimestamp, chartData = chartJson))
        val result = PromptBuilder.build(records, 2026, 6)
        val text = (result as PromptParts.Single).text
        assertTrue(text.contains("[집중도 저점 구간]"))
        // 인덱스 3~5 → 1분30초~2분30초
        assertTrue(text.contains("1분") || text.contains("2분"))
    }
}
