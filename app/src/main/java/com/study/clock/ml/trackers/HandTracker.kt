package com.study.clock.ml.trackers

import android.content.Context
import android.graphics.PointF
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult

data class HandDetectionResult(
    val hasHand: Boolean,
    val handCentroid: PointF? = null  // 손목 기준 무게중심
)

class HandTracker(
    private val context: Context,
    private val onResult: (HandDetectionResult) -> Unit
) {
    private var handLandmarker: HandLandmarker? = null

    init {
        setup()
    }

    private fun setup() {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath("hand_landmarker.task")
            .build()

        val options = HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setMinHandDetectionConfidence(0.5f)
            .setMinHandPresenceConfidence(0.5f)
            .setMinTrackingConfidence(0.5f)
            .setResultListener { result: HandLandmarkerResult, _ ->
                val hasHand = result.landmarks().isNotEmpty()
                val handCentroid = if (hasHand && result.landmarks().isNotEmpty()) {
                    // 손목(landmark[0])과 손의 중앙(landmark[5-9] 평균)의 무게중심
                    val primaryHand = result.landmarks()[0]
                    if (primaryHand.isNotEmpty()) {
                        val wrist = primaryHand[0]  // 손목
                        val palmCenter = if (primaryHand.size > 9) {
                            // 손의 중앙 포인트들 평균 (landmark[5-9])
                            val centerPoints = primaryHand.slice(5..9)
                            val avgX = centerPoints.map { it.x() }.average().toFloat()
                            val avgY = centerPoints.map { it.y() }.average().toFloat()
                            PointF(avgX, avgY)
                        } else {
                            PointF(wrist.x(), wrist.y())
                        }

                        // 손목과 손 중앙의 무게중심 (손목 60%, 중앙 40%)
                        PointF(
                            wrist.x() * 0.6f + palmCenter.x * 0.4f,
                            wrist.y() * 0.6f + palmCenter.y * 0.4f
                        )
                    } else {
                        null
                    }
                } else {
                    null
                }

                onResult(HandDetectionResult(hasHand, handCentroid))
            }
            .setNumHands(2)
            .build()

        try {
            handLandmarker = HandLandmarker.createFromOptions(context, options)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun detectAsync(mpImage: MPImage, timestampMs: Long) {
        try {
            handLandmarker?.detectAsync(mpImage, timestampMs)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun close() {
        try {
            handLandmarker?.close()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        handLandmarker = null
    }
}
