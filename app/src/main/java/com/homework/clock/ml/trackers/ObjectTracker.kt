package com.homework.clock.ml.trackers

import android.content.Context
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetectorResult

class ObjectTracker(
    private val context: Context,
    private val onResult: (Map<String, Float>) -> Unit
) {
    private var objectDetector: ObjectDetector? = null

    init {
        setup()
    }

    private fun setup() {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath("efficientdet_lite0.tflite")
            .build()

        val options = ObjectDetector.ObjectDetectorOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setScoreThreshold(0.3f) // 신뢰도 임계값 조절
            .setResultListener { result: ObjectDetectorResult, _ ->
                val detectionMap = mutableMapOf<String, Float>()
                for (detection in result.detections()) {
                    val category = detection.categories().firstOrNull()
                    if (category != null) {
                        // 기존 값보다 신뢰도가 높으면 덮어쓰기
                        val currentMax = detectionMap[category.categoryName()] ?: 0f
                        if (category.score() > currentMax) {
                            detectionMap[category.categoryName()] = category.score()
                        }
                    }
                }
                onResult(detectionMap)
            }
            .build()

        try {
            objectDetector = ObjectDetector.createFromOptions(context, options)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun detectAsync(mpImage: MPImage, timestampMs: Long) {
        try {
            objectDetector?.detectAsync(mpImage, timestampMs)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun close() {
        try {
            objectDetector?.close()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        objectDetector = null
    }
}
