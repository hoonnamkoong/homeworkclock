package com.study.clock.concentration.engine

/** 학생을 환기시킬 경고의 종류. */
enum class AlertKind { ABSENT, LOW_SCORE, DISTRACTED }

/** 경고 발생 결정. escalated면 더 오래 지속된 상황이라 더 강하게 알린다. */
data class AlertDecision(val kind: AlertKind, val escalated: Boolean)

/**
 * 1초마다 상태·점수를 받아 환기 경고를 낼지 판정하는 순수 로직.
 *
 * 설계 원칙
 * - 지속시간 조건으로 순간 깜빡임(상태 플리커)을 거른다.
 * - 종류별 쿨다운을 둬서 같은 경고가 연달아 터지지 않게 한다. 부재처럼 계속되는 상황은
 *   쿨다운 간격으로 반복 환기한다.
 * - 딴짓은 오탐이 많으므로(검출률이 낮게 측정됨) 세션당 횟수를 제한한다.
 * - CALIBRATING/ERROR는 "측정 못 한 구간"이므로 저점수 경고 대상에서 제외한다.
 */
class AlertEvaluator(
    private val absentSeconds: Int = 5,
    private val lowScoreSeconds: Int = 10,
    private val distractedSeconds: Int = 10,
    private val lowScoreThreshold: Int = 65,
    private val cooldownMs: Long = 60_000L,
    private val maxDistractedAlerts: Int = 3
) {
    private var absentStreak = 0
    private var lowScoreStreak = 0
    private var distractedStreak = 0
    private val lastAlertAt = mutableMapOf<AlertKind, Long>()
    private var distractedAlertCount = 0

    fun onSecond(nowMs: Long, state: String, score: Int): AlertDecision? {
        val measured = state != "CALIBRATING" && state != "ERROR"

        absentStreak = if (state == "ABSENT") absentStreak + 1 else 0
        distractedStreak = if (state == "DISTRACTED") distractedStreak + 1 else 0
        // score 0은 "아직 측정 전"이라 저점수가 아니다.
        lowScoreStreak = if (measured && state != "ABSENT" && score in 1 until lowScoreThreshold) {
            lowScoreStreak + 1
        } else 0

        return when {
            absentStreak >= absentSeconds ->
                decide(AlertKind.ABSENT, nowMs, absentStreak, absentSeconds)
            lowScoreStreak >= lowScoreSeconds ->
                decide(AlertKind.LOW_SCORE, nowMs, lowScoreStreak, lowScoreSeconds)
            distractedStreak >= distractedSeconds ->
                decide(AlertKind.DISTRACTED, nowMs, distractedStreak, distractedSeconds)
            else -> null
        }
    }

    private fun decide(kind: AlertKind, nowMs: Long, streak: Int, threshold: Int): AlertDecision? {
        // 센티넬 값으로 빼면 오버플로가 나므로 "이전 발생 없음"은 null로 구분한다.
        val last = lastAlertAt[kind]
        if (last != null && nowMs - last < cooldownMs) return null
        if (kind == AlertKind.DISTRACTED && distractedAlertCount >= maxDistractedAlerts) return null

        lastAlertAt[kind] = nowMs
        if (kind == AlertKind.DISTRACTED) distractedAlertCount++
        return AlertDecision(kind, escalated = streak >= threshold * 3)
    }

    fun reset() {
        absentStreak = 0
        lowScoreStreak = 0
        distractedStreak = 0
        distractedAlertCount = 0
        lastAlertAt.clear()
    }
}
