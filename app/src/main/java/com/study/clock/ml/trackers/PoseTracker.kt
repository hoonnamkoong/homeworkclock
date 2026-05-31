package com.study.clock.ml.trackers

import android.content.Context
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult

class PoseTracker(
    private val context: Context,
    private val onResult: (hasPose: Boolean) -> Unit
) {
    private var poseLandmarker: PoseLandmarker? = null

    init {
        setup()
    }

    private fun setup() {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath("pose_landmarker_lite.task")
            .build()

        val options = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setMinPoseDetectionConfidence(0.5f)
            .setMinPosePresenceConfidence(0.5f)
            .setMinTrackingConfidence(0.5f)
            .setResultListener { result, _ ->
                // 몸통 감지: 결과가 있고 랜드마크가 있으면 감지됨
                val hasPose = result != null && result.landmarks().isNotEmpty()
                onResult(hasPose)
            }
            .setNumPoses(1)
            .build()

        try {
            poseLandmarker = PoseLandmarker.createFromOptions(context, options)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun detectAsync(mpImage: MPImage, timestampMs: Long) {
        poseLandmarker?.detectAsync(mpImage, timestampMs)
    }

    fun close() {
        poseLandmarker?.close()
        poseLandmarker = null
    }
}
