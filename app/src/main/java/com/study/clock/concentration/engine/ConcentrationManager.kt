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
    DISTRACTED(30),
    DROWSY(20),
    FALLING_ASLEEP(10),
    ABSENT(0)
}

class ConcentrationManager(config: AnalysisConfig = AnalysisConfig.DEFAULT) {
    private val gazeAnalyzer = GazeAnalyzer(config)

    // LLM 토론 합의: O(1) 처리 속도를 보장하는 ArrayDeque 사용 및 동시성 보호를 위한 Lock
    private val scoreHistory = ArrayDeque<Int>()
    private val lock = Any()

    companion object {
        private const val MAX_HISTORY_SIZE = 300
    }

    fun processResult(
        result: FaceLandmarkerResult?,
        writingActivity: Float = 0f,
        bodyDetected: Boolean = false,
        handCentroid: PointF? = null,
        deviceMoving: Boolean = false
    ): GazeResult {
        val gazeResult = gazeAnalyzer.analyze(result, writingActivity, bodyDetected, handCentroid, deviceMoving)
        
        val stateEnum = try {
            GazeState.valueOf(gazeResult.state)
        } catch (e: IllegalArgumentException) {
            GazeState.CALIBRATING
        }

        // 동기화된 안전한 업데이트
        synchronized(lock) {
            // ABSENT 상태(부재 중)일 때는 점수 누적을 정지시킴 (타이머 홀드 효과)
            if (stateEnum != GazeState.ABSENT) {
                scoreHistory.addLast(stateEnum.score)
            }
            
            while (scoreHistory.size > MAX_HISTORY_SIZE) {
                scoreHistory.removeFirst()
            }
        }
        
        return gazeResult
    }

    fun getAverageScore(): Int {
        // 안전한 읽기 처리
        synchronized(lock) {
            if (scoreHistory.isEmpty()) return 0
            return scoreHistory.average().roundToInt()
        }
    }

    fun reset() {
        synchronized(lock) {
            scoreHistory.clear()
        }
        gazeAnalyzer.reset()
    }
}
