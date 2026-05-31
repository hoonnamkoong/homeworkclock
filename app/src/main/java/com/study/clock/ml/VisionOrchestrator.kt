package com.study.clock.ml

import android.content.Context
import android.graphics.PointF
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import com.study.clock.concentration.config.AnalysisConfig
import com.study.clock.ml.trackers.FaceTracker
import com.study.clock.ml.trackers.HandTracker
import com.study.clock.ml.trackers.ObjectTracker
import com.study.clock.ml.trackers.PoseTracker

sealed class VisionResult {
    data class Success(
        val timestampMs: Long,
        val faceResult: FaceLandmarkerResult?,
        val hasHand: Boolean,
        val handCentroid: PointF? = null,  // 손/펜 무게중심 (손목 기준)
        val hasPose: Boolean,
        val objects: Map<String, Float>
    ) : VisionResult()

    data class Error(val message: String) : VisionResult()
}

class VisionOrchestrator(
    private val context: Context,
    private val config: AnalysisConfig,
    private val onResult: (VisionResult) -> Unit
) {
    // LLM 합의안: 지연 초기화(lazy) 적용으로 OOM 방지 및 메모리 최적화
    // 초기 콜백을 내부 변수로 감싸 단일 Result 로 방출합니다.
    @Volatile private var latestHandResult = false
    @Volatile private var latestHandCentroid: PointF? = null
    @Volatile private var latestPoseResult = false
    @Volatile private var latestObjectResult = emptyMap<String, Float>()

    private val faceTracker by lazy {
        FaceTracker(context, config) { faceResult ->
            // FaceTracker 가 메인 루프를 담당하므로, 결과 수합 시점은 Face 기준
            onResult(VisionResult.Success(
                timestampMs = System.currentTimeMillis(),
                faceResult = faceResult,
                hasHand = latestHandResult,
                handCentroid = latestHandCentroid,
                hasPose = latestPoseResult,
                objects = latestObjectResult
            ))
        }
    }

    private val handTracker by lazy {
        HandTracker(context) { result ->
            latestHandResult = result.hasHand
            latestHandCentroid = result.handCentroid
        }
    }

    private val poseTracker by lazy {
        PoseTracker(context) { hasPose -> latestPoseResult = hasPose }
    }

    private val objectTracker by lazy {
        ObjectTracker(context) { objects -> latestObjectResult = objects }
    }

    private var lastYoloTimestamp = 0L
    private val YOLO_INTERVAL_MS = 333L // 약 3 FPS

    fun processFrameAsync(mpImage: MPImage, timestampMs: Long) {
        try {
            // 1. 얼굴 인식 (메인 루프)
            faceTracker.detectAsync(mpImage, timestampMs)

            // 2. 손 인식
            handTracker.detectAsync(mpImage, timestampMs)

            // 3. 몸통 인식 (ABSENT 판정 개선용)
            poseTracker.detectAsync(mpImage, timestampMs)

            // 4. 사물 인식 (정책 기반 스로틀링)
            if (timestampMs - lastYoloTimestamp >= YOLO_INTERVAL_MS) {
                lastYoloTimestamp = timestampMs
                objectTracker.detectAsync(mpImage, timestampMs)
            }
        } catch (e: Exception) {
            // LLM 합의안: 예외 발생 시 크래시 방지 및 Error 상태 전달
            onResult(VisionResult.Error(e.message ?: "Unknown Vision Error"))
        }
    }

    fun release() {
        try {
            faceTracker.close()
            handTracker.close()
            poseTracker.close()
            objectTracker.close()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
