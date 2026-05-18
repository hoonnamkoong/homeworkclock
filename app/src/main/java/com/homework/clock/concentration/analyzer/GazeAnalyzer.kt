package com.homework.clock.concentration.analyzer

import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import android.graphics.PointF
import kotlin.math.sqrt

class GazeAnalyzer {
    private val history = mutableListOf<GazeData>()
    private val windowMs = 5000L // 5 seconds

    data class GazeData(val timestamp: Long, val leftIris: PointF, val rightIris: PointF)

    fun analyze(result: FaceLandmarkerResult?): GazeResult {
        if (result == null || result.faceLandmarks().isEmpty()) {
            return GazeResult(state = "ABSENT", saccadeRate = 0f, deviation = 0f)
        }

        val landmarks = result.faceLandmarks()[0]
        if (landmarks.size < 478) {
            return GazeResult(state = "ERROR", saccadeRate = 0f, deviation = 0f)
        }

        // MediaPipe Face Mesh indices for iris centers
        val leftIris = PointF(landmarks[468].x(), landmarks[468].y())
        val rightIris = PointF(landmarks[473].x(), landmarks[473].y())

        val now = System.currentTimeMillis()
        history.add(GazeData(now, leftIris, rightIris))
        history.removeAll { now - it.timestamp > windowMs }

        if (history.size < 2) {
            return GazeResult(state = "CALIBRATING", saccadeRate = 0f, deviation = 0f)
        }

        // Calculate current eye distance for normalization (scale-invariant)
        val eyeDistance = distance(leftIris, rightIris)
        val scale = if (eyeDistance > 0) eyeDistance else 1.0f

        // Calculate Saccade Rate (rapid movements)
        var saccadeCount = 0
        for (i in 1 until history.size) {
            val prev = history[i-1]
            val curr = history[i]
            val dist = distance(prev.leftIris, curr.leftIris) + distance(prev.rightIris, curr.rightIris)
            // Normalize distance by eye distance
            if ((dist / scale) > SACCADE_THRESHOLD) {
                saccadeCount++
            }
        }

        // Calculate Standard Deviation (σ) for left eye as representative
        val meanLeftX = history.map { it.leftIris.x }.average()
        val meanLeftY = history.map { it.leftIris.y }.average()
        val varianceLeft = history.map { 
            val dx = it.leftIris.x - meanLeftX
            val dy = it.leftIris.y - meanLeftY
            dx*dx + dy*dy
        }.average()
        val sigma = sqrt(varianceLeft).toFloat()
        val normalizedSigma = sigma / scale

        val saccadeRate = saccadeCount.toFloat() / (windowMs / 1000)

        // State determination based on plan with normalized metrics
        val state = when {
            saccadeRate < 0.5f && normalizedSigma < SIGMA_SPACING_OUT -> "SPACING_OUT"
            saccadeRate < 0.5f && normalizedSigma < SIGMA_THINKING -> "THINKING"
            saccadeRate >= 1.0f && normalizedSigma > SIGMA_DISTRACTED -> "DISTRACTED"
            else -> "FOCUSED"
        }

        return GazeResult(state = state, saccadeRate = saccadeRate, deviation = normalizedSigma)
    }

    fun reset() {
        history.clear()
    }

    private fun distance(p1: PointF, p2: PointF): Float {
        val dx = p1.x - p2.x
        val dy = p1.y - p2.y
        return sqrt(dx*dx + dy*dy)
    }

    companion object {
        // Thresholds normalized by eye distance
        const val SACCADE_THRESHOLD = 0.5f
        const val SIGMA_SPACING_OUT = 0.05f
        const val SIGMA_THINKING = 0.15f
        const val SIGMA_DISTRACTED = 0.2f
    }
}

data class GazeResult(val state: String, val saccadeRate: Float, val deviation: Float)
