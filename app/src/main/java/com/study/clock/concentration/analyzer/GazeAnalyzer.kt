package com.study.clock.concentration.analyzer

import android.graphics.PointF
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import com.study.clock.concentration.config.AnalysisConfig
import com.study.clock.concentration.engine.GazeState
import com.study.clock.concentration.filter.OneEuroFilter
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 시선 추적 기반 집중도 분석기 (v3).
 *
 * 적용된 개선안:
 * - One Euro Filter (CHI 2012) — 좌표 노이즈 제거
 * - EAR + PERCLOS (Soukupová & Čech 2016) — 졸음/피로 감지
 * - Head Pose Estimation — 고개 방향 기반 딴짓 감지
 * - I-VT 알고리즘 (Salvucci & Goldberg 2000) — 속도 기반 Saccade 판별
 * - Dynamic Baseline Calibration — 개인별 동적 임계값
 * -상황별 자율 스위칭 가중치 모델 (얼굴 80:20 및 40:60 기여 분산)
 * - 2차원 다축 Euclidean 표준편차 머리 안정도 필터 (Yaw/Pitch)
 * - 탈출 트리거 및 상태 오염 전이 방지를 결합한 스마트 프레임 유예 버퍼
 */
class GazeAnalyzer(config: AnalysisConfig = AnalysisConfig.DEFAULT) {

    // --- 히스토리 ---
    private val history = mutableListOf<GazeData>()
    private val windowMs = 5000L

    // --- One Euro Filter (좌/우 홍채 x,y = 4채널) ---
    private val filterLeftX = OneEuroFilter(minCutoff = config.filterFcMin)
    private val filterLeftY = OneEuroFilter(minCutoff = config.filterFcMin)
    private val filterRightX = OneEuroFilter(minCutoff = config.filterFcMin)
    private val filterRightY = OneEuroFilter(minCutoff = config.filterFcMin)

    // --- EAR / PERCLOS ---
    private val earHistory = mutableListOf<EarSample>()
    private val earWindowMs = 60_000L // 1분 윈도우
    private var blinkCount = 0
    private var lastBlinkTimestamp = 0L

    // --- Dynamic Baseline ---
    private var isCalibrating = true
    private var calibrationSamples = mutableListOf<CalibrationSample>()
    private val calibrationDurationMs = 5000L // 5초
    private var calibrationStartTime = 0L
    private var baselineSigma = 0f
    private var baselineEar = 0f
    private var baselineYaw = 0f
    private var baselinePitch = 0f

    // --- 일시적 눈 감김(깜빡임) 필터 필드 ---
    private var eyeClosedStartTime = 0L
    private var lastValidGazeState = "FOCUSED"

    // --- 동적 임계값 (Baseline 기반으로 조정됨) ---
    private var saccadeVelocityThreshold = DEFAULT_VELOCITY_THRESHOLD
    private var sigmaSpacingOut = DEFAULT_SIGMA_SPACING_OUT
    private var sigmaThinking = DEFAULT_SIGMA_THINKING
    private var sigmaDistracted = DEFAULT_SIGMA_DISTRACTED
    private var earBlinkThreshold = DEFAULT_EAR_BLINK

    // --- 리팩토링 모듈형 컴포넌트 인스턴스 ---
    private val gracePeriodBuffer = GracePeriodBuffer()
    private val headPoseStabilizer = HeadPoseStabilizer()
    private val writingAssessor = WritingAssessor()
    private val pitchYawChangeFilter = PitchYawChangeFilter()
    private val adaptiveCalibration = AdaptiveCalibration()
    private val concentrationTrendAnalyzer = ConcentrationTrendAnalyzer()
    private val handMovementTracker = HandMovementTracker()

    data class GazeData(
        val timestamp: Long,
        val leftIris: PointF,
        val rightIris: PointF,
        val ear: Float,
        val yaw: Float,
        val pitch: Float
    )

    private data class EarSample(val timestamp: Long, val ear: Float, val isClosed: Boolean)
    private data class CalibrationSample(val sigma: Float, val ear: Float, val yaw: Float, val pitch: Float)

    /**
     * 필기 활동량(writingActivity) 보조 지표를 수용하도록 analyze 확장
     * 개선: 몸통 감지 여부를 고려하여 ABSENT 판정 정확도 향상
     * 개선: 손 무게중심으로 필기 속도/떨림 추적
     */
    fun analyze(
        result: FaceLandmarkerResult?,
        writingActivity: Float = 0f,
        bodyDetected: Boolean = false,
        handCentroid: PointF? = null,
        deviceMoving: Boolean = false
    ): GazeResult {
        val now = System.currentTimeMillis()

        // 손 움직임 추적 (펜의 움직임 속도, 떨림)
        if (handCentroid != null && writingActivity > 0.5f) {
            handMovementTracker.updatePosition(now, handCentroid)
        }

        // === [모듈 1] 얼굴 미감지 시 스마트 프레임 유예 버퍼 처리 ===
        if (result == null || result.faceLandmarks().isEmpty()) {
            // 몸통이 감지되면 사용자가 여전히 앉아있다는 뜻 → ABSENT 판정 지연
            val writingActivityAdjusted = if (bodyDetected) writingActivity + 0.5f else writingActivity
            val bufferedResult = gracePeriodBuffer.handleFaceAbsent(now, writingActivityAdjusted)
            if (bufferedResult != null) {
                return bufferedResult
            }
            return GazeResult(state = "ABSENT", saccadeRate = 0f, deviation = 0f, ear = 0f, yaw = 0f, pitch = 0f)
        }

        val landmarks = result.faceLandmarks()[0]
        if (landmarks.size < 478) {
            return GazeResult(state = "ERROR", saccadeRate = 0f, deviation = 0f, ear = 0f, yaw = 0f, pitch = 0f)
        }

        // 기기가 움직이는 중(거치 조정 등)에는 자세 추정이 신뢰 불가 →
        // 직전 유효 상태 유지하고 노이즈가 히스토리/캘리브레이션에 섞이지 않게 조기 반환
        if (deviceMoving) {
            return GazeResult(state = lastValidGazeState, saccadeRate = 0f, deviation = 0f, ear = 0f, yaw = 0f, pitch = 0f)
        }

        // === 1. One Euro Filter 적용 후 홍채 좌표 ===
        val rawLeftIris = PointF(landmarks[468].x(), landmarks[468].y())
        val rawRightIris = PointF(landmarks[473].x(), landmarks[473].y())

        val leftIris = PointF(
            filterLeftX.filter(rawLeftIris.x, now),
            filterLeftY.filter(rawLeftIris.y, now)
        )
        val rightIris = PointF(
            filterRightX.filter(rawRightIris.x, now),
            filterRightY.filter(rawRightIris.y, now)
        )

        // === 2. EAR (Eye Aspect Ratio) 계산 ===
        val leftEar = calculateEar(landmarks, LEFT_EYE_INDICES)
        val rightEar = calculateEar(landmarks, RIGHT_EYE_INDICES)
        val ear = (leftEar + rightEar) / 2f

        // EAR 히스토리 관리
        val isClosed = ear < earBlinkThreshold
        earHistory.add(EarSample(now, ear, isClosed))
        earHistory.removeAll { now - it.timestamp > earWindowMs }

        // 깜빡임 감지 (EAR이 임계값 아래로 떨어졌다 올라올 때)
        if (isClosed && (now - lastBlinkTimestamp > 200)) {
            blinkCount++
            lastBlinkTimestamp = now
        }

        // 일시적인 깜빡임 감지용 감김 시작 시간 측정
        if (isClosed) {
            if (eyeClosedStartTime == 0L) {
                eyeClosedStartTime = now
            }
        } else {
            eyeClosedStartTime = 0L
        }

        // === 3. Head Pose (간이 Yaw/Pitch 추정) ===
        // 거치 각도(폰을 삐딱하게 둠)로 인한 면내 회전(in-plane roll)을 양안 라인 각도로
        // 직접 측정해 yaw/pitch 축 혼선을 제거. landmark 공간에서 측정하므로 가속도계 축 의존성 없음.
        val rawYaw = estimateYaw(landmarks)
        val rawPitch = estimatePitch(landmarks)
        val (yaw, pitch) = decoupleRoll(landmarks, rawYaw, rawPitch)

        // === [모듈 2] 탈출 트리거 작동 여부 확인 및 버퍼 갱신 ===
        gracePeriodBuffer.updateOrResetBuffer(now, yaw, pitch)

        // === 4. 히스토리에 필터링된 데이터 추가 ===
        history.add(GazeData(now, leftIris, rightIris, ear, yaw, pitch))
        history.removeAll { now - it.timestamp > windowMs }

        // === 5. 백그라운드 캘리브레이션 (사용자 모르게 자연스럽게 수집) ===
        if (isCalibrating) {
            val sigma = calculateCurrentSigma(leftIris)
            adaptiveCalibration.collectSilent(now, CalibrationSample(sigma, ear, yaw, pitch))

            if (adaptiveCalibration.isComplete()) {
                // 수집된 샘플을 calibrationSamples에 복사
                calibrationSamples.addAll(adaptiveCalibration.getSamples())
                finalizeCalibration()
                isCalibrating = false
                // 이후로는 CALIBRATING 상태 없이 일반 분석 진행
            }
        }

        // 최초 캘리브레이션 중에만 CALIBRATING 노출. 캘 완료 후 얼굴 일시 유실로
        // history가 비어도 CALIBRATING이 재발하지 않도록 isCalibrating 조건으로 한정
        if (isCalibrating && history.size < 3) {
            return GazeResult(state = "CALIBRATING", saccadeRate = 0f, deviation = 0f, ear = ear, yaw = yaw, pitch = pitch)
        }

        // === 6. PERCLOS 계산 (1분간 눈감김 비율) ===
        val perclos = if (earHistory.isNotEmpty()) {
            earHistory.count { it.isClosed }.toFloat() / earHistory.size
        } else 0f

        // === 7. I-VT 속도 기반 Saccade Rate ===
        val eyeDistance = distance(leftIris, rightIris)
        val scale = if (eyeDistance > 0) eyeDistance else 1.0f

        var saccadeCount = 0
        for (i in 1 until history.size) {
            val prev = history[i - 1]
            val curr = history[i]
            val dist = distance(prev.leftIris, curr.leftIris) + distance(prev.rightIris, curr.rightIris)
            val dt = (curr.timestamp - prev.timestamp) / 1000f
            if (dt > 0) {
                val velocity = (dist / scale) / dt
                if (velocity > saccadeVelocityThreshold) saccadeCount++
            }
        }
        val saccadeRate = saccadeCount.toFloat() / (windowMs / 1000)

        // === 8. 표준편차 (필터링된 좌표 기반) ===
        val normalizedSigma = calculateCurrentSigma(leftIris) / scale

        // === 9. 상태 판별 (다중 지표 복합 판단 - 휴대폰 거치각을 반영한 상대 Yaw/Pitch 편차 적용) ===
        val relativeYaw = yaw - baselineYaw
        val relativePitch = pitch - baselinePitch

        // Pitch/Yaw 급격한 변화 필터 (일시적 변화 500ms 이내 무시)
        pitchYawChangeFilter.updatePitch(now, relativePitch)
        pitchYawChangeFilter.updateYaw(now, relativeYaw)
        val isPitchChangeSudden = pitchYawChangeFilter.isPitchChangeSudden(now)
        val isYawChangeSudden = pitchYawChangeFilter.isYawChangeSudden(now)

        var state = determineState(
            saccadeRate = saccadeRate,
            sigma = normalizedSigma,
            ear = ear,
            perclos = perclos,
            yaw = relativeYaw,
            pitch = relativePitch,
            writingActivity = writingActivity,
            isPitchChangeSudden = isPitchChangeSudden,
            isYawChangeSudden = isYawChangeSudden
        )

        // 일시적인 깜빡임/감김(1000ms 미만)에 대한 노이즈 필터 적용
        // 정상적인 눈 깜빡임 구간 동안은 몰입 스코어(lastValidGazeState)를 보존하여 오판율 제로화
        if (isClosed && eyeClosedStartTime != 0L) {
            val closedDuration = now - eyeClosedStartTime
            if (closedDuration >= 3000L) {
                // 3초 이상 눈 감고 있으면 즉시 수면 판정
                state = "FALLING_ASLEEP"
            } else if (closedDuration < 1000L) {
                state = lastValidGazeState
            }
        } else if (!isClosed) {
            lastValidGazeState = state
        }

        // 다음 유예 버퍼를 위한 상태 캐싱 (보정된 각도인 relativePitch 적용)
        gracePeriodBuffer.cacheValidState(state, relativePitch)

        // === 10. 시간 축 트렌드 분석 (방안 A) ===
        val stateScore = GazeState.valueOf(state).score
        val trendAnalysis = concentrationTrendAnalyzer.analyzeScore(stateScore.toFloat(), now)

        // === 11. 손 움직임 품질 분석 (방안 C) ===
        val writingQuality = handMovementTracker.getWritingQuality()

        return GazeResult(
            state = state,
            saccadeRate = saccadeRate,
            deviation = normalizedSigma,
            ear = ear,
            yaw = relativeYaw,
            pitch = relativePitch,
            trendDirection = trendAnalysis.trendDirection,
            finalScore = trendAnalysis.finalScore,
            writingQuality = writingQuality
        )
    }

    private fun determineState(
        saccadeRate: Float,
        sigma: Float,
        ear: Float,
        perclos: Float,
        yaw: Float,
        pitch: Float,
        writingActivity: Float,
        isPitchChangeSudden: Boolean = false,
        isYawChangeSudden: Boolean = false
    ): String {
        val isDeepStudyPose = pitch < -15f

        // === [모듈 3] 고개 깊게 숙임 자세 시, 상황별 가중치 몰입 스코어 판단 ===
        if (isDeepStudyPose && history.size >= 3) {
            val headStability = headPoseStabilizer.calculateHeadStability(history)
            val deepFocused = writingAssessor.assessDeepStudyFocused(headStability, writingActivity)
            if (deepFocused) {
                return "FOCUSED"
            }
        }

        // 우선순위 1: 졸음 (PERCLOS > 20% 또는 EAR 장시간 저하)
        if (perclos > PERCLOS_DROWSY_THRESHOLD) return "DROWSY"

        // 우선순위 2: 고개 방향 이탈 — 지속적일 때만 페널티, 순간적 움직임(글랜스/목 스트레칭)은 무시
        // (기존 if/else 양쪽이 동일한 죽은 코드였음. sudden=일시적이므로 페널티 제외하도록 의도 복원)
        val isPitchedUp = pitch > PITCH_LOOKING_PHONE_THRESHOLD   // 위쪽(폰/딴 곳) 응시
        val isYawTurned = abs(yaw) > YAW_DISTRACTED_THRESHOLD     // 좌우 고개 돌림

        if (isPitchedUp && !isPitchChangeSudden) {
            // 지속적으로 위를 응시 = 딴짓
            return "DISTRACTED"
        }
        if (isYawTurned && !isYawChangeSudden) {
            // 지속적인 고개 돌림 = 주의 분산
            return "BALANCED_ADJUSTING"
        }

        // 우선순위 3: 시선 기반 판별 (필기량으로 미세 보정)
        // 안정된 시선은 집중 독서/사고로 간주. 기존엔 isSpacingOut(⊂isThinking)이 먼저 걸려
        // 집중 독서가 MAINTAINING(70)으로 강등됐음 → 멍때림 판정은 Phase 3 연속점수에서 재도입
        val isThinking = saccadeRate < 0.5f && sigma < sigmaThinking
        val isGazeDistracted = saccadeRate >= 1.0f && sigma > sigmaDistracted

        return when {
            isGazeDistracted && writingActivity < 0.3f -> "DISTRACTED"
            isThinking -> "THINKING"
            else -> "FOCUSED"
        }
    }

    /** EAR 수식: (|p2-p6| + |p3-p5|) / (2 * |p1-p4|) */
    private fun calculateEar(
        landmarks: List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>,
        indices: IntArray
    ): Float {
        val p1 = PointF(landmarks[indices[0]].x(), landmarks[indices[0]].y())
        val p2 = PointF(landmarks[indices[1]].x(), landmarks[indices[1]].y())
        val p3 = PointF(landmarks[indices[2]].x(), landmarks[indices[2]].y())
        val p4 = PointF(landmarks[indices[3]].x(), landmarks[indices[3]].y())
        val p5 = PointF(landmarks[indices[4]].x(), landmarks[indices[4]].y())
        val p6 = PointF(landmarks[indices[5]].x(), landmarks[indices[5]].y())

        val vertical1 = distance(p2, p6)
        val vertical2 = distance(p3, p5)
        val horizontal = distance(p1, p4)
        return if (horizontal > 0) (vertical1 + vertical2) / (2f * horizontal) else 0f
    }

    /** 간이 Yaw 추정: 코 끝과 양쪽 눈 중점의 수평 편차 비율 */
    private fun estimateYaw(landmarks: List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>): Float {
        val noseTip = landmarks[1].x()
        val leftEyeOuter = landmarks[33].x()
        val rightEyeOuter = landmarks[263].x()
        val eyeMidX = (leftEyeOuter + rightEyeOuter) / 2f
        val eyeWidth = abs(rightEyeOuter - leftEyeOuter)
        return if (eyeWidth > 0) ((noseTip - eyeMidX) / eyeWidth) * 90f else 0f
    }

    /** 간이 Pitch 추정: 코 끝과 눈-턱 수직 비율 */
    private fun estimatePitch(landmarks: List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>): Float {
        val noseTipY = landmarks[1].y()
        val eyeMidY = (landmarks[33].y() + landmarks[263].y()) / 2f
        val chinY = landmarks[152].y()
        val faceHeight = chinY - eyeMidY
        return if (faceHeight > 0) {
            val noseRatio = (noseTipY - eyeMidY) / faceHeight
            (noseRatio - 0.55f) * 180f // 정면 기준 대비 편차를 각도로 변환
        } else 0f
    }

    /**
     * 면내 회전(roll) 보정: 양안 외측 라인의 이미지 내 기울기로 면내 회전을 측정해
     * (yaw, pitch) 측정값을 얼굴 자체 좌표계로 역회전시킨다. 폰을 삐딱하게 거치하거나
     * 고개를 기울였을 때 yaw↔pitch 축이 섞여 오판하는 것을 방지한다.
     */
    private fun decoupleRoll(
        landmarks: List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>,
        yaw: Float,
        pitch: Float
    ): Pair<Float, Float> {
        val dx = landmarks[263].x() - landmarks[33].x()  // 좌안 외측 - 우안 외측
        val dy = landmarks[263].y() - landmarks[33].y()
        if (abs(dx) < 1e-5f && abs(dy) < 1e-5f) return yaw to pitch

        val roll = atan2(dy, dx)  // 라디안. 정면 수평이면 ~0
        // 과도 보정 방지: ±35°로 클램프
        val maxRoll = Math.toRadians(35.0).toFloat()
        val clamped = roll.coerceIn(-maxRoll, maxRoll)

        val cosR = cos(-clamped)
        val sinR = sin(-clamped)
        val deYaw = yaw * cosR - pitch * sinR
        val dePitch = yaw * sinR + pitch * cosR
        return deYaw to dePitch
    }

    private fun calculateCurrentSigma(leftIris: PointF): Float {
        if (history.size < 2) return 0f
        val meanX = history.map { it.leftIris.x }.average()
        val meanY = history.map { it.leftIris.y }.average()
        val variance = history.map {
            val dx = it.leftIris.x - meanX
            val dy = it.leftIris.y - meanY
            dx * dx + dy * dy
        }.average()
        return sqrt(variance).toFloat()
    }

    private fun finalizeCalibration() {
        isCalibrating = false
        if (calibrationSamples.isEmpty()) return

        // 단순 평균은 캘리브레이션 5초 중 한 번의 시선 이탈에도 baseline이 통째로 오염됨.
        // median + IQR(1.5×) 펜스로 이상치를 제거한 robust 평균 사용 → 삐딱한 거치에서도 안정.
        baselineSigma = robustMean(calibrationSamples.map { it.sigma })
        baselineEar = robustMean(calibrationSamples.map { it.ear })
        baselineYaw = robustMean(calibrationSamples.map { it.yaw })
        baselinePitch = robustMean(calibrationSamples.map { it.pitch })

        // Baseline 기반 동적 임계값 설정
        if (baselineSigma > 0.001f) {
            sigmaSpacingOut = baselineSigma * 1.5f
            sigmaThinking = baselineSigma * 4.0f
            sigmaDistracted = baselineSigma * 6.0f
        }
        if (baselineEar > 0.1f) {
            earBlinkThreshold = baselineEar * 0.7f
        }
    }

    /**
     * 세션 중 전환(과목 변경 등)용 소프트 리셋.
     * 일시 상태(히스토리/필터/버퍼)만 초기화하고, 학습된 캘리브레이션 baseline과
     * 동적 임계값은 보존하여 평가 도중 CALIBRATING이 재발하지 않도록 한다.
     * (기존엔 isCalibrating=true + baseline 초기화로 과목 전환 시마다 재캘리브레이션됐음)
     */
    fun reset() {
        history.clear()
        earHistory.clear()
        blinkCount = 0
        lastBlinkTimestamp = 0L
        filterLeftX.reset()
        filterLeftY.reset()
        filterRightX.reset()
        filterRightY.reset()
        gracePeriodBuffer.reset()
        pitchYawChangeFilter.reset()
        handMovementTracker.reset()
        concentrationTrendAnalyzer.reset()
        eyeClosedStartTime = 0L
        lastValidGazeState = "FOCUSED"
    }

    private fun distance(p1: PointF, p2: PointF): Float {
        val dx = p1.x - p2.x
        val dy = p1.y - p2.y
        return sqrt(dx * dx + dy * dy)
    }

    /** median + IQR(1.5×) 펜스로 이상치를 제거한 robust 평균. 표본이 적으면 단순 평균. */
    private fun robustMean(values: List<Float>): Float {
        if (values.isEmpty()) return 0f
        if (values.size < 4) return values.average().toFloat()

        val sorted = values.sorted()
        val q1 = sorted[sorted.size / 4]
        val q3 = sorted[sorted.size * 3 / 4]
        val iqr = q3 - q1
        val lo = q1 - 1.5f * iqr
        val hi = q3 + 1.5f * iqr

        val filtered = sorted.filter { it in lo..hi }
        return if (filtered.isEmpty()) sorted[sorted.size / 2]  // fallback: median
               else filtered.average().toFloat()
    }

    // ==========================================
    // 리팩토링 모듈형 도메인 컴포넌트 정의
    // ==========================================

    /**
     * 모듈 1: 스마트 프레임 유예 버퍼 (Grace Period Buffer)
     * 얼굴 유실이나 일시적 가림 시, 가중치가 검증된 직전 상태 캐싱 및 유예 제어
     * 개선: ABSENT는 "연속 30프레임 이상 얼굴 미감지"일 때만 판정 (일시적 인식 실패 무시)
     */
    private class GracePeriodBuffer {
        private var lastFaceDetectedTime = 0L
        private var lastKnownValidState = "FOCUSED"
        private var lastKnownValidPitch = 0f
        private var consecutiveMissedFrames = 0  // 연속 미감지 프레임 카운트
        private val ABSENT_THRESHOLD_FRAMES = 3  // 일시적 카메라 프레임 드롭(~100-300ms)만 보호

        fun handleFaceAbsent(now: Long, writingActivity: Float): GazeResult? {
            consecutiveMissedFrames++

            // 3프레임 이상 연속 미감지 = 즉시 부재 판정
            // (기존엔 30프레임 동안 직전 상태(FOCUSED)를 반환해 까만 화면에서 점수가 상승하는 버그가 있었음)
            if (consecutiveMissedFrames >= ABSENT_THRESHOLD_FRAMES) {
                return GazeResult(
                    state = "ABSENT",
                    saccadeRate = 0f,
                    deviation = 0f,
                    ear = 0f,
                    yaw = 0f,
                    pitch = 0f
                )
            }

            // 3프레임 미만: 카메라 프레임 드롭으로 간주하여 직전 상태 유지
            return GazeResult(
                state = lastKnownValidState,
                saccadeRate = 0f,
                deviation = 0f,
                ear = 0f,
                yaw = 0f,
                pitch = lastKnownValidPitch
            )
        }

        fun updateOrResetBuffer(now: Long, yaw: Float, pitch: Float) {
            // 얼굴 감지됨: 연속 미감지 카운트 리셋
            consecutiveMissedFrames = 0
            lastFaceDetectedTime = now

            // 탈출 트리거: 고개를 들거나 좌우로 크게 회전하면 유예 버퍼 강제 파괴
            val isEscaped = abs(yaw) > YAW_DISTRACTED_THRESHOLD * 1.5f || pitch > -5f
            if (isEscaped) {
                lastFaceDetectedTime = 0L
            }
        }

        fun cacheValidState(state: String, pitch: Float) {
            if (state != "ABSENT") {
                lastKnownValidState = state
                lastKnownValidPitch = pitch
            }
        }

        fun reset() {
            lastFaceDetectedTime = 0L
            lastKnownValidState = "FOCUSED"
            lastKnownValidPitch = 0f
            consecutiveMissedFrames = 0
        }
    }

    /**
     * 모듈 2: 머리 자세 안정도 측정기 (Head Pose Stabilizer)
     * Yaw와 Pitch 두 개 축의 분산의 제곱합을 구하여 2차원 Euclidean 다축 표준편차 산출
     */
    private class HeadPoseStabilizer {
        fun calculateHeadStability(historyList: List<GazeData>): Float {
            if (historyList.isEmpty()) return 99f
            val meanYaw = historyList.map { it.yaw }.average()
            val meanPitch = historyList.map { it.pitch }.average()

            val varianceSum = historyList.map {
                val dyaw = it.yaw - meanYaw
                val dpitch = it.pitch - meanPitch
                dyaw * dyaw + dpitch * dpitch
            }.average()

            return sqrt(varianceSum).toFloat()
        }
    }

    /**
     * 모듈 3: 필기 동작 상황별 가중치 평가기 (Writing Assessor)
     * 머리 안정도(40% 기여)와 필기 활동량(60% 기여)을 동적으로 결합하여 최종 몰입 여부 판단
     */
    private class WritingAssessor {
        fun assessDeepStudyFocused(headStability: Float, writingActivity: Float): Boolean {
            // 머리 안정도 점수 정규화 (1.0도 이하면 최댓값 1.0f 기여, 10.0도 이상이면 최솟값 0.0f 기여)
            val poseScore = (1.0f - ((headStability - 1.0f) / 9.0f).coerceIn(0.0f, 1.0f))

            // 가중치 합성 점수 = (머리 안정성 * 40%) + (필기 활동량 * 60%)
            val compositeScore = (poseScore * WEIGHT_DEEP_POSE) + (writingActivity * WEIGHT_DEEP_PEN)

            // 합성 몰입 임계값 돌파 시 FOCUSED (사색형 고요 몰입은 펜이 0f여도 poseScore가 1f이므로 0.4를 턱걸이 충족하여 구제됨)
            return compositeScore >= 0.4f
        }
    }

    /**
     * 모듈 4: Pitch/Yaw 급격한 변화 필터
     * 500ms 이내 반복되는 변화는 일시적(깜빡임, 목 스트레칭 등)으로 간주하여 무시
     */
    private class PitchYawChangeFilter {
        private val pitchHistory = mutableListOf<Pair<Long, Float>>()
        private val yawHistory = mutableListOf<Pair<Long, Float>>()
        private val CHANGE_WINDOW_MS = 500L

        fun updatePitch(timestamp: Long, pitch: Float) {
            pitchHistory.add(timestamp to pitch)
            pitchHistory.removeAll { timestamp - it.first > 2000L }
        }

        fun updateYaw(timestamp: Long, yaw: Float) {
            yawHistory.add(timestamp to yaw)
            yawHistory.removeAll { timestamp - it.first > 2000L }
        }

        fun isPitchChangeSudden(timestamp: Long): Boolean {
            if (pitchHistory.size < 2) return false

            val recent = pitchHistory.filter { timestamp - it.first <= CHANGE_WINDOW_MS }
            if (recent.isEmpty()) return false

            // 최근 500ms 내에 2도 이상 변화 (급격한 상승)
            val pitchChange = recent.maxOf { it.second } - recent.minOf { it.second }
            return pitchChange > 2.0f
        }

        fun isYawChangeSudden(timestamp: Long): Boolean {
            if (yawHistory.size < 2) return false

            val recent = yawHistory.filter { timestamp - it.first <= CHANGE_WINDOW_MS }
            if (recent.isEmpty()) return false

            // 최근 500ms 내에 3도 이상 변화 (급격한 회전)
            val yawChange = recent.maxOf { it.second } - recent.minOf { it.second }
            return kotlin.math.abs(yawChange) > 3.0f
        }

        fun reset() {
            pitchHistory.clear()
            yawHistory.clear()
        }
    }

    /**
     * 모듈 5: 적응형 백그라운드 캘리브레이션
     * 사용자가 모르게 자연스럽게 기저선 수집 (5초 강제 제거)
     * 목표: 100프레임 동안 자연스럽게 수집
     */
    private class AdaptiveCalibration {
        private var silentSamples = 0
        private val collectedSamples = mutableListOf<CalibrationSample>()
        private val SILENT_COLLECTION_THRESHOLD = 100  // 약 3-5초 자연스러운 사용

        fun collectSilent(timestamp: Long, sample: CalibrationSample) {
            if (silentSamples < SILENT_COLLECTION_THRESHOLD) {
                collectedSamples.add(sample)
                silentSamples++
            }
        }

        fun getSamples(): List<CalibrationSample> {
            return collectedSamples
        }

        fun isComplete(): Boolean {
            return silentSamples >= SILENT_COLLECTION_THRESHOLD
        }

        fun reset() {
            silentSamples = 0
            collectedSamples.clear()
        }
    }

    /**
     * 모듈 6: 집중도 시간 축 트렌드 분석기 (방안 A)
     * 최근 60초 이동평균 vs 5초 순간 점수 비교
     * 추세: 상승(회복) / 평탄(유지) / 하강(피로)
     */
    private class ConcentrationTrendAnalyzer {
        private val scoreHistory = mutableListOf<Pair<Long, Float>>()
        private val TREND_WINDOW_MS = 60_000L  // 60초

        fun analyzeScore(currentScore: Float, timestamp: Long): TrendAnalysis {
            scoreHistory.add(timestamp to currentScore)
            scoreHistory.removeAll { timestamp - it.first > TREND_WINDOW_MS }

            // 최근 60초 이동평균
            val trend60s = if (scoreHistory.isNotEmpty()) {
                scoreHistory.map { it.second }.average().toFloat()
            } else {
                currentScore
            }

            // 최근 5초 순간 점수
            val recentScores = scoreHistory.filter { timestamp - it.first <= 5000L }
            val trend5s = if (recentScores.isNotEmpty()) {
                recentScores.map { it.second }.average().toFloat()
            } else {
                currentScore
            }

            // 추세 판정: 기울기 계산
            val trendSlope = if (scoreHistory.size >= 2) {
                val oldest = scoreHistory.first()
                val newest = scoreHistory.last()
                val timeDiffMs = newest.first - oldest.first
                if (timeDiffMs > 0) {
                    (newest.second - oldest.second) / (timeDiffMs / 1000f)
                } else 0f
            } else 0f

            val trendDirection = when {
                trendSlope > 0.5f -> "RECOVERING"  // 상승 (회복 중)
                trendSlope > -0.5f -> "STABLE"     // 평탄 (정상)
                else -> "FATIGUING"                // 하강 (피로)
            }

            // 추세 계수 적용
            val trendCoefficient = when {
                trendSlope > 0.5f -> 0.1f   // 상승 추세: +10%
                trendSlope > -0.5f -> 0f    // 평탄: ±0%
                else -> -0.15f               // 하강 추세: -15%
            }

            val finalScore = (currentScore * (1.0f + trendCoefficient)).coerceIn(0f, 100f)

            return TrendAnalysis(currentScore, trend5s, trend60s, trendDirection, finalScore)
        }

        fun reset() {
            scoreHistory.clear()
        }
    }

    data class TrendAnalysis(
        val instantScore: Float,
        val trend5s: Float,
        val trend60s: Float,
        val trendDirection: String,
        val finalScore: Float
    )

    /**
     * 모듈 7: 손 움직임 추적기 (방안 C, 펜 중심)
     * 손/펜의 무게중심 추적
     * - 필기 속도: 손 이동 거리 / 시간
     * - 손 떨림: 2-5Hz 진전 감지
     * - 움직임 안정도: 속도의 일관성
     */
    private class HandMovementTracker {
        private val recentPositions = mutableListOf<Pair<Long, PointF>>()
        private val HISTORY_WINDOW_MS = 1000L  // 최근 1초

        fun updatePosition(timestamp: Long, handCenter: PointF) {
            recentPositions.add(timestamp to handCenter)
            recentPositions.removeAll { timestamp - it.first > HISTORY_WINDOW_MS }
        }

        fun getWritingQuality(): Float {
            if (recentPositions.size < 2) return 0f

            // 1. 필기 속도 (정규화: 0-1)
            val writingSpeed = calculateWritingSpeed()
            val speedScore = (writingSpeed * 2.0f).coerceIn(0f, 1f)  // 0.5 이상이면 1.0

            // 2. 손 떨림 (정규화: 0-1, 높을수록 안정적)
            val handTremor = calculateHandTremor()
            val tremorScore = 1.0f - handTremor.coerceIn(0f, 1f)

            // 3. 움직임 안정도 (속도 일관성, 정규화: 0-1)
            val stabilityScore = calculateMovementStability()

            // 가중치 조합
            return (speedScore * 0.5f) + (tremorScore * 0.3f) + (stabilityScore * 0.2f)
        }

        private fun calculateWritingSpeed(): Float {
            if (recentPositions.size < 2) return 0f

            var totalDistance = 0f
            for (i in 1 until recentPositions.size) {
                val prev = recentPositions[i - 1]
                val curr = recentPositions[i]
                val dx = curr.second.x - prev.second.x
                val dy = curr.second.y - prev.second.y
                val distance = sqrt(dx * dx + dy * dy)
                totalDistance += distance
            }

            val timeMs = recentPositions.last().first - recentPositions.first().first
            return if (timeMs > 0) {
                ((totalDistance / (timeMs.toFloat() / 1000f)) * 0.01f).toFloat()  // 정규화
            } else 0f
        }

        private fun calculateHandTremor(): Float {
            if (recentPositions.size < 3) return 0f

            // 연속된 프레임 간 거리 변화의 표준편차 (떨림 지표)
            val distances = mutableListOf<Float>()
            for (i in 1 until recentPositions.size) {
                val prev = recentPositions[i - 1]
                val curr = recentPositions[i]
                val dx = curr.second.x - prev.second.x
                val dy = curr.second.y - prev.second.y
                val distance = sqrt(dx * dx + dy * dy)
                distances.add(distance)
            }

            return if (distances.isNotEmpty()) {
                val mean = distances.average().toFloat()
                val variance = distances.map { (it - mean) * (it - mean) }.average().toFloat()
                (sqrt(variance) * 0.1f).toFloat()  // 정규화
            } else 0f
        }

        private fun calculateMovementStability(): Float {
            if (recentPositions.size < 3) return 1f

            // 속도의 일관성: 속도 변화가 작을수록 안정적
            val speeds = mutableListOf<Float>()
            for (i in 1 until recentPositions.size) {
                val prev = recentPositions[i - 1]
                val curr = recentPositions[i]
                val dx = curr.second.x - prev.second.x
                val dy = curr.second.y - prev.second.y
                val distance = sqrt(dx * dx + dy * dy)
                val timeMs = (curr.first - prev.first).toFloat()
                if (timeMs > 0) {
                    speeds.add(distance / (timeMs / 1000f))
                }
            }

            return if (speeds.size >= 2) {
                val mean = speeds.average().toFloat()
                val variance = speeds.map { (it - mean) * (it - mean) }.average().toFloat()
                val stdDev = sqrt(variance)
                // 표준편차가 작을수록 안정적 (1 - 정규화)
                (1.0f - (stdDev * 0.01f).coerceIn(0f, 1f))
            } else 1f
        }

        fun reset() {
            recentPositions.clear()
        }
    }

    companion object {
        // EAR 랜드마크 인덱스 (MediaPipe 478-point)
        private val LEFT_EYE_INDICES = intArrayOf(33, 159, 158, 133, 153, 145)
        private val RIGHT_EYE_INDICES = intArrayOf(362, 386, 385, 263, 380, 374)

        // 기본 임계값 (캘리브레이션 전 초기값)
        private const val DEFAULT_VELOCITY_THRESHOLD = 0.1f  // 정규화 속도/초
        private const val DEFAULT_SIGMA_SPACING_OUT = 0.05f
        private const val DEFAULT_SIGMA_THINKING = 0.15f
        private const val DEFAULT_SIGMA_DISTRACTED = 0.2f
        private const val DEFAULT_EAR_BLINK = 0.2f

        // Head Pose 임계값 (역발상 로직 적용)
        private const val YAW_DISTRACTED_THRESHOLD = 15f    // 좌우 15도
        private const val PITCH_LOOKING_PHONE_THRESHOLD = 20f  // 고개를 크게 들어 위(폰/딴 곳)를 볼 때만 페널티 (음수=책상 응시=공부)

        // PERCLOS 임계값
        private const val PERCLOS_DROWSY_THRESHOLD = 0.3f   // 1분 내 30% 이상 눈감김

        // 상황별 기여도 가중치 상수
        private const val WEIGHT_DEEP_POSE = 0.4f           // 숙임 시 머리 안정도 비중 (40%)
        private const val WEIGHT_DEEP_PEN = 0.6f            // 숙임 시 필기 활동량 비중 (60%)
    }
}

data class GazeResult(
    var state: String,
    val saccadeRate: Float,
    val deviation: Float,
    val ear: Float = 0f,
    val yaw: Float = 0f,
    val pitch: Float = 0f,
    val trendDirection: String? = null,  // 상승/평탄/하강
    val finalScore: Float? = null,       // 추세 반영 최종 점수
    val writingQuality: Float = 0f       // 손 움직임 품질 (0-1)
)
