package com.homework.clock.concentration.engine

import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import com.homework.clock.concentration.analyzer.GazeAnalyzer
import com.homework.clock.concentration.analyzer.GazeResult
import java.util.Collections
import kotlin.math.roundToInt

enum class GazeState {
    FOCUSED, THINKING, DISTRACTED, SPACING_OUT, ABSENT, CALIBRATING
}

class ConcentrationManager {
    private val gazeAnalyzer = GazeAnalyzer()
    // Gemma: 스레드 안전성 확보
    private val scoreHistory = Collections.synchronizedList(mutableListOf<Int>())

    companion object {
        // Gemma: Map을 활용한 점수 매핑
        private val SCORE_MAP = mapOf(
            GazeState.FOCUSED to 100,
            GazeState.THINKING to 75,
            GazeState.DISTRACTED to 40,
            GazeState.SPACING_OUT to 15,
            GazeState.ABSENT to 0,
            GazeState.CALIBRATING to 50
        )
        
        // Qwen: 메모리 관리 (최대 저장 개수 제한)
        private const val MAX_HISTORY_SIZE = 1000
    }

    fun processResult(result: FaceLandmarkerResult?): GazeResult {
        val gazeResult = gazeAnalyzer.analyze(result)
        
        // 문자열 상태를 Enum으로 변환 (안전하게 fallback 처리)
        val stateEnum = try {
            GazeState.valueOf(gazeResult.state)
        } catch (e: IllegalArgumentException) {
            GazeState.CALIBRATING
        }

        val score = SCORE_MAP[stateEnum] ?: 50
        scoreHistory.add(score)
        
        // Qwen: 리스트 크기 제한
        if (scoreHistory.size > MAX_HISTORY_SIZE) {
            scoreHistory.removeAt(0)
        }
        
        return gazeResult
    }

    fun getAverageScore(): Int {
        if (scoreHistory.isEmpty()) return 0
        // Gemma: 반올림 정확도 향상
        return scoreHistory.average().roundToInt()
    }

    fun reset() {
        scoreHistory.clear()
        gazeAnalyzer.reset()
    }
}
