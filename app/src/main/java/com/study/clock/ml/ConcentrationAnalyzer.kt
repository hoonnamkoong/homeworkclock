package com.study.clock.ml

import android.content.Context
import android.graphics.Bitmap
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import com.study.clock.concentration.config.AnalysisConfig
import com.study.clock.concentration.engine.ConcentrationManager
import com.study.clock.concentration.engine.GazeState
import com.study.clock.concentration.engine.ImuSensorTracker
import com.study.clock.ml.VisionOrchestrator
import com.study.clock.ml.VisionResult

/** ConcentrationAnalyzer가 단일 진실원으로 산출하는 프레임 결과 (상태 + 이동평균 점수 + 로깅용 얼굴 결과 + 튜닝용 중간 신호). */
data class ConcentrationOutput(
    val state: String,
    val score: Int,
    val faceResult: FaceLandmarkerResult?,
    val signals: com.study.clock.concentration.analyzer.GazeResult? = null,
    val isDeviceMoving: Boolean = false  // 기기가 실제로 움직이는지(IMU 기반) 여부
)

class ConcentrationAnalyzer(
    private val context: Context,
    private val config: AnalysisConfig = AnalysisConfig.DEFAULT,
    private val isLoggingEnabled: Boolean = false,
    private val onResult: (ConcentrationOutput) -> Unit
) : ImageAnalysis.Analyzer {

    private val concentrationManager = ConcentrationManager(config)
    private var distractionStartTime = 0L

    // 기기 기울기/움직임 추적 (거치 각도 보정용). 기존엔 구현돼 있으나 미연결 상태였음.
    private val imuTracker = ImuSensorTracker(context).also { it.start() }

    // 최신 Hand, Body 및 Object 상태 (스레드 안전성 고려)
    @Volatile var isHandDetected: Boolean = false
        private set
    @Volatile var isBodyDetected: Boolean = false
        private set
    @Volatile var latestObjects: Map<String, Float> = emptyMap()
        private set

    // 비전 추적 오케스트레이터 (합의안 리팩토링 적용: 단일 VisionResult 래퍼 사용)
    private val visionOrchestrator = VisionOrchestrator(
        context,
        config
    ) { result ->
        when (result) {
            is VisionResult.Success -> {
                // 백그라운드 스레드에서 수집된 정보들을 상태에 업데이트
                isHandDetected = result.hasHand
                isBodyDetected = result.hasPose
                latestObjects = result.objects

                // 항목 8: 손이 노트(화면 하단)에 있을 때만 필기로 인정. 공중에서 펜을 휘두르는 건 필기 아님.
                val penOnNotebook = result.handCentroid?.let {
                    com.study.clock.concentration.analyzer.ConcentrationRules.isPenOnNotebook(it.y)
                } ?: false
                val writingActivity = if (isHandDetected && penOnNotebook) 1.0f else 0.0f

                // 집중도 엔진 처리 (몸통 감지 정보, 손 무게중심 정보도 전달)
                val gazeResult = concentrationManager.processResult(
                    result.faceResult,
                    writingActivity,
                    result.hasPose,
                    result.handCentroid,
                    imuTracker.isMoving
                )
                
                // 역발상 페널티 및 긍정적 보상 (2초 유예 적용)
                val nowTime = System.currentTimeMillis()
                val hasDistractingObject = latestObjects.containsKey("cell phone") || latestObjects.containsKey("laptop")
                
                if (isHandDetected || hasDistractingObject) {
                    if (distractionStartTime == 0L) distractionStartTime = nowTime
                    
                    // 2초(2000ms) 유예 버퍼: 짧은 손/사물 등장은 무시
                    if (nowTime - distractionStartTime > 2000L) {
                        if (hasDistractingObject) {
                            // 폰이나 노트북을 2초 이상 사용 시 확실한 딴짓
                            gazeResult.state = GazeState.DISTRACTED.name
                        } else if (isHandDetected && penOnNotebook) {
                            if (gazeResult.state == GazeState.FOCUSED.name || gazeResult.state == GazeState.BALANCED_ADJUSTING.name) {
                                // 집중 상태에서 손이 노트 위에 2초 이상 인식되면 필기 중으로 간주하여 보상
                                gazeResult.state = GazeState.ACTIVE_NOTE_TAKING.name
                            } else if (gazeResult.state == GazeState.MAINTAINING.name || gazeResult.state == GazeState.DISTRACTED.name) {
                                // 딴짓 중 손이 올라오면 (예: 턱 괴기) 강등
                                gazeResult.state = GazeState.DISTRACTED.name
                            }
                        }
                    }
                } else {
                    // 손이나 사물이 사라지면 타이머 초기화
                    distractionStartTime = 0L
                }

                // 오버라이드까지 반영된 최종 상태로 연속 점수 누적 후 단일 결과로 전달.
                // 기기 조정 중(isMoving)에는 점수 누적을 생략해 평균이 끌려내려가지 않게 함.
                val frame = concentrationManager.recordAndAverage(
                    gazeResult.state,
                    gazeResult,
                    accumulate = !imuTracker.isMoving
                )
                onResult(ConcentrationOutput(frame.state, frame.score, result.faceResult, gazeResult, imuTracker.isMoving))
            }
            is VisionResult.Error -> {
                // 비전 엔진 오류 무시 또는 처리
            }
        }
    }
    private var lastAnalyzedTimestamp = 0L
    private var lastLoggedTimestamp = 0L
    private val logIntervalMs = 200L // 5 fps for video frame logging

    @ExperimentalGetImage
    override fun analyze(imageProxy: ImageProxy) {
        val now = System.currentTimeMillis()
        if (now - lastAnalyzedTimestamp < config.minIntervalMs) {
            imageProxy.close()
            return
        }
        lastAnalyzedTimestamp = now

        val mediaImage = imageProxy.image
        if (mediaImage != null) {
            try {
                val rotationDegrees = imageProxy.imageInfo.rotationDegrees
                val rawBitmap = imageProxy.toBitmap()

                val bitmap = if (rotationDegrees != 0) {
                    val matrix = android.graphics.Matrix().apply {
                        postRotate(rotationDegrees.toFloat())
                    }
                    val rotated = Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
                    if (rotated != rawBitmap) {
                        rawBitmap.recycle()
                    }
                    rotated
                } else {
                    rawBitmap
                }

                if (isLoggingEnabled && now - lastLoggedTimestamp >= logIntervalMs) {
                    GazeDataLogger.logVideoFrame(bitmap)
                    lastLoggedTimestamp = now
                }
                
                val mpImage = BitmapImageBuilder(bitmap).build()
                visionOrchestrator.processFrameAsync(mpImage, now)
                
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        imageProxy.close()
    }

    fun release() {
        imuTracker.stop()
        visionOrchestrator.release()
    }
}
