package com.study.clock.concentration.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlertEvaluatorTest {

    /** 1초씩 흘려보내며 마지막 결정을 돌려준다. */
    private fun feed(
        evaluator: AlertEvaluator,
        state: String,
        score: Int,
        seconds: Int,
        startMs: Long = 0L
    ): List<Pair<Long, AlertDecision>> {
        val fired = mutableListOf<Pair<Long, AlertDecision>>()
        for (i in 1..seconds) {
            val now = startMs + i * 1000L
            evaluator.onSecond(now, state, score)?.let { fired += now to it }
        }
        return fired
    }

    @Test
    fun `부재가 5초 지속되면 경고`() {
        val e = AlertEvaluator()
        val fired = feed(e, "ABSENT", 0, seconds = 5)
        assertEquals(1, fired.size)
        assertEquals(AlertKind.ABSENT, fired[0].second.kind)
        assertEquals(5000L, fired[0].first)
    }

    @Test
    fun `부재가 4초면 경고 없음`() {
        val e = AlertEvaluator()
        assertEquals(0, feed(e, "ABSENT", 0, seconds = 4).size)
    }

    @Test
    fun `중간에 복귀하면 지속시간이 리셋된다`() {
        val e = AlertEvaluator()
        feed(e, "ABSENT", 0, seconds = 4)
        // 1초 복귀
        assertNull(e.onSecond(5000L, "FOCUSED", 90))
        // 다시 부재 4초 — 누적되지 않으므로 아직 경고 없음
        assertEquals(0, feed(e, "ABSENT", 0, seconds = 4, startMs = 5000L).size)
    }

    @Test
    fun `쿨다운 동안은 다시 울리지 않고 지나면 반복 환기한다`() {
        val e = AlertEvaluator()
        val fired = feed(e, "ABSENT", 0, seconds = 130)
        // 5초에 1회, 쿨다운 60초 뒤 65초·125초에 각각 1회
        assertEquals(3, fired.size)
        assertEquals(listOf(5000L, 65000L, 125000L), fired.map { it.first })
    }

    @Test
    fun `오래 지속되면 escalated로 올라간다`() {
        val e = AlertEvaluator()
        val fired = feed(e, "ABSENT", 0, seconds = 70)
        assertEquals(false, fired[0].second.escalated)  // 5초 = 임계 1배
        assertEquals(true, fired[1].second.escalated)   // 65초 = 임계 3배 초과
    }

    @Test
    fun `점수가 65 미만으로 10초 지속되면 경고`() {
        val e = AlertEvaluator()
        val fired = feed(e, "FOCUSED", 64, seconds = 10)
        assertEquals(1, fired.size)
        assertEquals(AlertKind.LOW_SCORE, fired[0].second.kind)
    }

    @Test
    fun `점수 65는 경고 대상이 아니다`() {
        val e = AlertEvaluator()
        assertEquals(0, feed(e, "FOCUSED", 65, seconds = 30).size)
    }

    @Test
    fun `측정 전 점수 0은 저점수 경고를 내지 않는다`() {
        val e = AlertEvaluator()
        assertEquals(0, feed(e, "CALIBRATING", 0, seconds = 30).size)
    }

    @Test
    fun `측정 불가 상태는 저점수 경고에서 제외된다`() {
        val e = AlertEvaluator()
        assertEquals(0, feed(e, "ERROR", 10, seconds = 30).size)
    }

    @Test
    fun `딴짓 경고는 세션당 3회로 제한된다`() {
        val e = AlertEvaluator()
        // 10분 내내 딴짓이어도 3회까지만
        val fired = feed(e, "DISTRACTED", 80, seconds = 600)
        assertEquals(3, fired.count { it.second.kind == AlertKind.DISTRACTED })
    }

    @Test
    fun `부재가 딴짓보다 우선한다`() {
        val e = AlertEvaluator()
        // 딴짓 9초 뒤 부재로 전환 — 부재 5초가 먼저 임계를 넘는다
        feed(e, "DISTRACTED", 80, seconds = 9)
        val fired = feed(e, "ABSENT", 0, seconds = 5, startMs = 9000L)
        assertEquals(1, fired.size)
        assertEquals(AlertKind.ABSENT, fired[0].second.kind)
    }

    @Test
    fun `reset하면 지속시간과 횟수 제한이 초기화된다`() {
        val e = AlertEvaluator()
        feed(e, "DISTRACTED", 80, seconds = 600)
        e.reset()
        val fired = feed(e, "DISTRACTED", 80, seconds = 10, startMs = 600_000L)
        assertEquals(1, fired.size)
    }

    @Test
    fun `딴짓이면서 점수도 낮으면 저점수 경고가 우선한다`() {
        val e = AlertEvaluator()
        val fired = feed(e, "DISTRACTED", 50, seconds = 10)
        assertEquals(1, fired.size)
        assertEquals(AlertKind.LOW_SCORE, fired[0].second.kind)
    }
}
