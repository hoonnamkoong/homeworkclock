package com.homework.clock.ml.trackers

import android.content.Context
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import com.homework.clock.concentration.config.AnalysisConfig

class FaceTracker(
    private val context: Context,
    private val config: AnalysisConfig,
    private val onResult: (FaceLandmarkerResult?) -> Unit
) {
    private var faceLandmarker: FaceLandmarker? = null

    init {
        setup()
    }

    private fun setup() {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath("face_landmarker.task")
            .build()

        val options = FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setMinFaceDetectionConfidence(config.minTrackingConfidence)
            .setMinFacePresenceConfidence(config.minTrackingConfidence)
            .setMinTrackingConfidence(config.minTrackingConfidence)
            .setResultListener { result, _ ->
                onResult(result)
            }
            .setNumFaces(1)
            .build()

        try {
            faceLandmarker = FaceLandmarker.createFromOptions(context, options)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun detectAsync(mpImage: MPImage, timestampMs: Long) {
        faceLandmarker?.detectAsync(mpImage, timestampMs)
    }

    fun close() {
        try {
            faceLandmarker?.close()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        faceLandmarker = null
    }
}
