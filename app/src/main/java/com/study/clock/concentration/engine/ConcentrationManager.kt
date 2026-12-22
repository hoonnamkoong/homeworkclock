package com.study.clock.concentration.engine

import android.graphics.PointF
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import com.study.clock.concentration.analyzer.GazeAnalyzer
import com.study.clock.concentration.analyzer.GazeResult
import com.study.clock.concentration.config.AnalysisConfig
import kotlin.math.roundToInt
import java.util.ArrayDeque

enum class GazeState(val score: Int) {
    FOCUSED(100),
    ACTIVE_NOTE_TAKING(100),
    THINKING(100),
    BALANCED_ADJUSTING(85),
    MAINTAINING(70),
    CALIBRATING(70),
    ERROR(70),
    OUT_OF_FRAME(45),
    DISTRACTED(30),
    DROWSY(20),
    FALLING_ASLEEP(10),
    ABSENT(0)
}

/** 한 프레임 분석의 최종 산출물: 히스테리시스 적용 상태 + 이동평균 점수. */
data class ConcentrationFrame(val state: String, val score: Int)

class ConcentrationManager(config: AnalysisConfig = AnalysisConfig.DEFAULT) {
    private val gazeAnalyzer = GazeAnalyzer(config)

    // O(1) 처리 ArrayDeque + 동시성 보호 Lock
    private val scoreHistory = ArrayDeque<Int>()
    private val lock = Any()

    // 상태 전이 히스테리시스 (dwell-time)
    private var committedState = "CALIBRATING"
    private var candidateState = ""
    private var candidateCount = 0

    companion object {
        // 약 6초 윈도우(15fps 기준). 기존 300(20초)은 회복 체감이 느렸음.
        private const val MAX_HISTORY_SIZE = 90
        private const val DWELL_FRAMES = 3  // 상태 변경 확정에 필요한 연속 프레임 수
    }

    /** 얼굴 결과를 분석만 한다(점수 누적 없음). 오버라이드는 호출 측에서 적용 후 recordAndAverage. */
    fun processResult(
        result: FaceLandmarkerResult?,
        writingActivity: Float = 0f,
        bodyDetected: Boolean = false,
        handCentroid: PointF? = null,
        deviceMoving: Boolean = false
    ): GazeResult {
        return gazeAnalyzer.analyze(result, writingActivity, bodyDetected, handCentroid, deviceMoving)
    }

    /**
     * (오버라이드까지 반영된) 최종 상태와 신호로 연속 점수를 산출해 이동평균에 누적.
     * 히스테리시스로 단일 프레임 깜빡임을 억제하고, 안정화된 상태와 평균 점수를 돌려준다.
     */
    fun recordAndAverage(
        rawState: String,
        gazeResult: GazeResult,
        accumulate: Boolean = true
    ): ConcentrationFrame {
        val state = smoothState(rawState)

        // ABSENT만 점수 누적 정지 — 자리에 없으면 측정 대상 자체가 없다.
        // OUT_OF_FRAME은 자리엔 있으나 얼굴이 이탈한 상태 → 누적을 멈춰 평균을 동결하면
        // 몸만 틀고 있는 동안 점수가 전혀 안 떨어진다. 45점 밴드로 완만히 감점한다.
        // accumulate=false는 기기 조정 중 등 측정 신뢰 불가 구간.
        if (accumulate && state != "ABSENT") {
            val score = scoreForState(state, gazeResult.engagementQuality)
            synchronized(lock) {
                scoreHistory.addLast(score.roundToInt())
                while (scoreHistory.size > MAX_HISTORY_SIZE) scoreHistory.removeFirst()
            }
        }
        return ConcentrationFrame(state, getAverageScore())
    }

    /**
     * 상태별 점수 밴드 + 연속 품질(0~1)로 0~100 점수 산출.
     * 이산 enum 고정 점수(100/70/30) 대신 밴드 내에서 연속적으로 변동시켜 양자화 해소.
     */
    private fun scoreForState(state: String, quality: Float): Float {
        val q = quality.coerceIn(0f, 1f)
        return when (state) {
            "ABSENT" -> 0f
            "FALLING_ASLEEP" -> 10f
            "DROWSY" -> 18f + q * 7f                 // 18~25
            "DISTRACTED" -> 25f + q * 15f            // 25~40
            "BALANCED_ADJUSTING" -> 55f + q * 20f    // 55~75
            "MAINTAINING" -> 60f + q * 15f           // 60~75
            "OUT_OF_FRAME" -> 45f                    // 자리엔 있으나 얼굴 이탈 — 0점 아닌 완만 감점
            "CALIBRATING", "ERROR" -> 70f            // 중립
            "THINKING", "FOCUSED", "ACTIVE_NOTE_TAKING" -> 60f + q * 40f  // 60~100
            else -> 60f + q * 40f
        }
    }

    /** dwell-time 히스테리시스: 새 상태가 DWELL_FRAMES 연속 관측돼야 확정. ABSENT 진입은 즉시(상위에서 이미 디바운스됨). */
    private fun smoothState(raw: String): String {
        if (raw == committedState) {
            candidateState = ""
            candidateCount = 0
            return committedState
        }
        if (raw == candidateState) candidateCount++ else { candidateState = raw; candidateCount = 1 }

        // ABSENT/OUT_OF_FRAME은 상위(GracePeriodBuffer)에서 이미 디바운스되므로 즉시 확정
        val needed = if (raw == "ABSENT" || raw == "OUT_OF_FRAME") 1 else DWELL_FRAMES
        if (candidateCount >= needed) {
            committedState = raw
            candidateState = ""
            candidateCount = 0
        }
        return committedState
    }

    fun getAverageScore(): Int {
        synchronized(lock) {
            if (scoreHistory.isEmpty()) return 0
            return scoreHistory.average().roundToInt()
        }
    }

    fun reset() {
        synchronized(lock) {
            scoreHistory.clear()
        }
        committedState = "CALIBRATING"
        candidateState = ""
        candidateCount = 0
        gazeAnalyzer.reset()
    }
}
