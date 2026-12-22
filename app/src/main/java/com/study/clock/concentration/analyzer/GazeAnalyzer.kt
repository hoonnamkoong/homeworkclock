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
    private val blinkTimestamps = mutableListOf<Long>()  // 깜빡임 비율(분당) 계산용 60초 윈도우
    private var wasEyeOpen = true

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
    private val handMovementTracker = HandMovementTracker()
    private val nodDetector = NodDetector()
    private val mouthActivityDetector = MouthActivityDetector()
    private val focusBaseline = FocusBaseline()
    private val drowsinessTracker = DrowsinessTracker()
    private val lightDrowsinessTracker = LightDrowsinessTracker()

    // --- 얼굴 재획득 유예 게이트 ---
    private var consecutiveAbsentFrames = 0
    private var reacquisitionGraceRemaining = 0

    // --- yaw DISTRACTED 2초 지속 게이트 ---
    private var yawOverThresholdStartMs = 0L

    data class GazeData(
        val timestamp: Long,
        val leftIris: PointF,
        val rightIris: PointF,
        val ear: Float,
        val yaw: Float,
        val pitch: Float
    )

    private data class EarSample(val timestamp: Long, val ear: Float, val isClosed: Boolean)
    private data class CalibrationSample(val sigma: Float, val ear: Float, val yaw: Float, val pitch: Float, val velocity: Float = 0f)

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
            consecutiveAbsentFrames++
            reacquisitionGraceRemaining = 0
            // 몸통이 감지되면 자리에는 있으나 얼굴이 프레임을 벗어난 것(자세 이탈) → OUT_OF_FRAME,
            // 몸통도 없으면 부재 → ABSENT
            return gracePeriodBuffer.handleFaceAbsent(now, bodyDetected, writingActivity)
        }

        // 얼굴 재획득 유예: 3프레임+ 부재 후 재검출 시 ~500ms 동안 pitch/yaw 판단 억제
        if (consecutiveAbsentFrames >= 3) {
            reacquisitionGraceRemaining = REACQUISITION_GRACE_FRAMES
        }
        consecutiveAbsentFrames = 0
        // 아래 조기 반환(랜드마크 부족·기기 움직임·비정상 포즈)으로 updateOrResetBuffer를 못 거치는
        // 경우에도 "얼굴은 보였다"는 사실이 유실되지 않도록 여기서 먼저 해제한다.
        gracePeriodBuffer.notePresent(now)
        val inReacquisitionGrace = reacquisitionGraceRemaining > 0
        if (reacquisitionGraceRemaining > 0) reacquisitionGraceRemaining--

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

        // 깜빡임 비율 계산용 60초 윈도우 유지 (size == 분당 깜빡임 횟수)
        // (깜빡임 감지 로직은 Head Pose 계산 후로 이동, pitch 필요)
        blinkTimestamps.removeAll { now - it > earWindowMs }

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

        // 항목 6: degenerate 랜드마크에서 나오는 비정상 각도(|각도|>90°)는 측정 신뢰 불가 →
        // 캘리브레이션/히스토리/끄덕임 오염 전에 차단하고 직전 유효 상태 유지(deviceMoving과 동일).
        if (!ConcentrationRules.isValidHeadPose(yaw, pitch)) {
            return GazeResult(state = lastValidGazeState, saccadeRate = 0f, deviation = 0f, ear = ear, yaw = 0f, pitch = 0f)
        }

        // === 깜빡임 감지 (pitch 기반 게이트 적용) ===
        // EAR이 closed→open→closed 사이클을 완성할 때만 카운트 (wasEyeOpen 플래그)
        // pitch < -20°(깊은 숙임)이면 EAR 신뢰 불가 → 깜빡임 감지 차단
        val headBowed = pitch < BLINK_SUPPRESS_PITCH
        if (!isClosed) wasEyeOpen = true
        if (isClosed && wasEyeOpen && !headBowed && (now - lastBlinkTimestamp > 200)) {
            blinkCount++
            lastBlinkTimestamp = now
            blinkTimestamps.add(now)
            wasEyeOpen = false
        }

        // === [모듈 2] 탈출 트리거 작동 여부 확인 및 버퍼 갱신 ===
        gracePeriodBuffer.updateOrResetBuffer(now, yaw, pitch)

        // === 4. 히스토리에 필터링된 데이터 추가 ===
        history.add(GazeData(now, leftIris, rightIris, ear, yaw, pitch))
        history.removeAll { now - it.timestamp > windowMs }

        // === 5. 백그라운드 캘리브레이션 (사용자 모르게 자연스럽게 수집) ===
        if (isCalibrating) {
            val sigma = calculateCurrentSigma(leftIris)
            // saccade 속도 임계 캘리브레이션용: 현재 프레임 홍채 속도(saccade 루프와 동일 정의)도 수집.
            val vel = currentFrameVelocity()
            adaptiveCalibration.collectSilent(now, CalibrationSample(sigma, ear, yaw, pitch, vel))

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

        // 졸음: EAR/PERCLOS(각도 민감) 대신 고개 끄덕임(느린 하강→급반동) 패턴으로 판별
        nodDetector.update(now, relativePitch)

        // 발화(떠들기): 입 종횡비(MAR) 반복 개방 → DISTRACTED
        val mar = calculateMar(landmarks)
        mouthActivityDetector.update(now, mar)
        val isTalking = mouthActivityDetector.isTalking()

        // 항목 10: 집중 baseline 대비 시선 이탈(위로 뜸 / 좌우로 돌아봄). baseline 준비 전엔 0(딴짓 없음).
        val pitchDevUp = if (focusBaseline.isReady) relativePitch - focusBaseline.pitch else 0f
        val yawDevAbs = if (focusBaseline.isReady) abs(relativeYaw - focusBaseline.yaw) else 0f

        // yaw DISTRACTED 2초 지속 게이트: 순간 피크가 아닌 지속 이탈만 딴짓으로 판정
        val rawYawDistracted = ConcentrationRules.isYawDistracted(yawDevAbs) && !isYawChangeSudden
        if (rawYawDistracted) {
            if (yawOverThresholdStartMs == 0L) yawOverThresholdStartMs = now
        } else {
            yawOverThresholdStartMs = 0L
        }
        val yawSustainedDistracted = rawYawDistracted && (now - yawOverThresholdStartMs >= YAW_SUSTAIN_MS)

        // 재획득 유예 중이면 pitch/yaw 기반 DISTRACTED 입력을 0/false로 오버라이드
        val effectivePitchDevUp = if (inReacquisitionGrace) 0f else pitchDevUp
        val effectiveYawDistracted = if (inReacquisitionGrace) false else yawSustainedDistracted
        if (inReacquisitionGrace) yawOverThresholdStartMs = 0L  // grace 중 타이머 누적 방지 → grace 종료 직후 즉시 발화 차단

        var state = determineState(
            saccadeRate = saccadeRate,
            sigma = normalizedSigma,
            yaw = relativeYaw,
            pitch = relativePitch,
            writingActivity = writingActivity,
            isPitchChangeSudden = isPitchChangeSudden,
            nodCount = nodDetector.count(),
            earOpen = ear >= ConcentrationRules.EAR_OPEN,
            isTalking = isTalking,
            pitchDevUp = effectivePitchDevUp,
            yawDistracted = effectiveYawDistracted
        )

        // === 졸음/수면: 옛날 즉시-nod 방식을 "긴 윈도우 누적 + 정지 게이트"로 교체 ===
        // 졸음은 수 초 단위로 발생하지 않는다는 가정 하에, 정지·무활동 상태의 눈감김이 긴 윈도우(60s)에
        // 지속 누적(PERCLOS)될 때만 DROWSY로 본다. 순간 감김·독서(고개 움직임)에는 발화하지 않는다.
        // (임계는 추후 실제 EAR 로그로 튜닝. 구조상 옛날 방식보다 훨씬 보수적.)
        val closedDuration = if (isClosed && eyeClosedStartTime != 0L) now - eyeClosedStartTime else 0L
        val headStability = headPoseStabilizer.calculateHeadStability(history)
        val stillEnough = headStability < ConcentrationRules.SLEEP_HEAD_STILL_STD
        val awakeSignal = writingActivity >= ConcentrationRules.WRITING_MIN

        // 깜빡임 노이즈 필터: 단기 감김(<1s)은 직전 유효 상태 보존
        if (isClosed && closedDuration in 1L until 1000L) {
            state = lastValidGazeState
        } else if (!isClosed) {
            lastValidGazeState = state
        }

        // 졸음 누적기는 매 프레임 갱신(윈도우 시간 일관성 유지).
        // 수면(엎드려 잠)은 얼굴이 보이는 이 경로가 아니라 얼굴 미검출 경로(GracePeriodBuffer)에서 판정.
        if (drowsinessTracker.update(now, isClosed, stillEnough, awakeSignal)) {
            state = "DROWSY"               // 졸음: 정지·무활동에서 60s 윈도우 PERCLOS 누적
        }

        if (lightDrowsinessTracker.update(now, saccadeRate, mar, stillEnough, awakeSignal)) {
            state = "DROWSY"
        }

        // 항목 10: 필기(확실한 집중) 프레임의 자세만 baseline에 반영 → 딴짓에 절대 안 끌려감.
        if (writingActivity >= ConcentrationRules.WRITING_MIN) {
            focusBaseline.observeWriting(relativePitch, relativeYaw)
        }

        // 다음 유예 버퍼를 위한 상태 캐싱 (보정된 각도인 relativePitch 적용)
        gracePeriodBuffer.cacheValidState(state, relativePitch)

        // === 10. 손 움직임 품질 분석 (방안 C) ===
        val writingQuality = handMovementTracker.getWritingQuality()

        // === 11. 연속 집중도 품질(0~1) 산출 — 이산 상태 점수의 양자화 문제 해결 ===
        // 시선 안정도/자세 정렬/saccade/깜빡임/필기를 가중 합산. 점수 환산은 ConcentrationManager가 담당.
        val blinkRate = blinkTimestamps.size.toFloat()  // 분당 깜빡임 횟수
        val engagementQuality = computeEngagementQuality(
            sigma = normalizedSigma,
            saccadeRate = saccadeRate,
            relYaw = relativeYaw,
            pitchDevUp = effectivePitchDevUp,
            writingQuality = writingQuality,
            blinkRate = blinkRate,
            writingActivity = writingActivity
        )

        return GazeResult(
            state = state,
            saccadeRate = saccadeRate,
            deviation = normalizedSigma,
            ear = ear,
            yaw = relativeYaw,
            pitch = relativePitch,
            writingQuality = writingQuality,
            engagementQuality = engagementQuality,
            blinkRate = blinkRate,
            mar = mar,
            writingActivity = writingActivity,
            handCentroidX = handCentroid?.x ?: -1f,
            handCentroidY = handCentroid?.y ?: -1f,
            baselinePitch = focusBaseline.pitch,
            baselineYaw = focusBaseline.yaw,
            pitchDevUp = pitchDevUp,  // raw 값 유지 — 로그/UI 표시 전용. 임계 비교는 effectivePitchDevUp 사용
            yawDevAbs = yawDevAbs
        )
    }

    private fun determineState(
        saccadeRate: Float,
        sigma: Float,
        yaw: Float,
        pitch: Float,
        writingActivity: Float,
        isPitchChangeSudden: Boolean = false,
        nodCount: Int = 0,
        earOpen: Boolean = false,
        isTalking: Boolean = false,
        pitchDevUp: Float = 0f,
        yawDistracted: Boolean = false
    ): String {
        // 졸음 판정은 여기(매 프레임 즉시)에서 제거하고 analyze()의 긴 윈도우 누적(DrowsinessTracker)으로
        // 이관했다. 끄덕임 단독 판정이 독서 중 고개 까딱임을 졸음으로 오판하던 문제를 해소.

        // 우선순위 1: 발화(떠들기) — 입이 반복적으로 열림. 공부 중 대화는 주의 분산.
        // 깊은 공부 자세(FOCUSED) 판정보다 먼저 검사해야 고개 숙여 필기하며 떠드는 경우도 잡힌다.
        if (isTalking) return "DISTRACTED"

        // 우선순위 2: 필기 우선(항목 3). 펜이 노트에 닿아 필기 중(item 8로 게이트됨)이면
        // 고개 각도·부호와 무관하게 집중으로 본다. relativePitch 부호가 세션마다 뒤집혀
        // 책상 응시를 "위를 봄(딴짓)"으로 오판하던 문제(예: session_175014)를 차단.
        if (writingActivity >= ConcentrationRules.WRITING_MIN) return "FOCUSED"

        val isDeepStudyPose = pitch < -15f

        // === [모듈 3] 고개 깊게 숙임 자세 시, 상황별 가중치 몰입 스코어 판단 ===
        if (isDeepStudyPose && history.size >= 3) {
            val headStability = headPoseStabilizer.calculateHeadStability(history)
            val deepFocused = writingAssessor.assessDeepStudyFocused(headStability, writingActivity)
            if (deepFocused) {
                return "FOCUSED"
            }
        }

        // 우선순위 3: 시선 이탈(항목 10) — baseline 대비 위로 크게 뜨거나(폰/TV) 좌우로 크게 돌면(옆/뒤·대화)
        // 딴짓. 부호 의존 절대임계 대신 baseline 상대 편차 사용(항목 3 부호 문제 해소).
        // 순간 글랜스(목 스트레칭 등)는 축별 sudden 필터로 제외 — pitch는 pitch-sudden, yaw는 yaw-sudden.
        // (한 축의 순간 움직임이 다른 축의 지속 이탈을 가리지 않도록 분리)
        val pitchDistracted = ConcentrationRules.isPitchDistracted(pitchDevUp) && !isPitchChangeSudden
        // yawDistracted는 파라미터로 받음 (2초 지속 게이트 포함)
        if (pitchDistracted || yawDistracted) {
            return "DISTRACTED"
        }

        // 우선순위 3: 시선 기반 판별 (필기량으로 미세 보정)
        // 안정된 시선은 집중 독서/사고로 간주. 기존엔 isSpacingOut(⊂isThinking)이 먼저 걸려
        // 집중 독서가 MAINTAINING(70)으로 강등됐음 → 멍때림 판정은 Phase 3 연속점수에서 재도입
        //
        // [데이터 수정] sigma 단독(시선분산) 딴짓 판정 폐지.
        //  - 이 분기는 위의 pitch/yaw baseline 이탈 검사를 통과한 뒤에야 도달 = 시선이 이미 baseline에
        //    머문 상태. 그 상태의 높은 sigma는 "책상 응시 독서 중 줄 훑기"이지 딴짓이 아님.
        //  - 실측(session_20260607_162539)에서 saccadeRate가 ~15로 포화돼 saccade 게이트가 무력화,
        //    sigma 단일 임계가 독서를 반복적으로 DISTRACTED로 뒤집어 점수 급락을 유발(DISTRACTED의 72%).
        //  - 분산은 engagementQuality의 stability 항으로 이미 연속 감점되므로, 25~40 밴드로의 하드 전환
        //    대신 점수로 완만 반영. 실제 딴짓(폰/TV 위 응시·옆 돌아봄)은 위 pitch/yaw·객체 검출이 담당.
        val isThinking = saccadeRate < 0.5f && sigma < sigmaThinking

        return when {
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

    /** MAR(Mouth Aspect Ratio) = 입 세로 높이 / 입 가로 너비. 발화 시 반복적으로 커짐. */
    private fun calculateMar(
        landmarks: List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>
    ): Float {
        val upper = PointF(landmarks[13].x(), landmarks[13].y())   // 윗입술 중앙
        val lower = PointF(landmarks[14].x(), landmarks[14].y())   // 아랫입술 중앙
        val left = PointF(landmarks[61].x(), landmarks[61].y())    // 왼 입꼬리
        val right = PointF(landmarks[291].x(), landmarks[291].y()) // 오른 입꼬리
        val vertical = distance(upper, lower)
        val horizontal = distance(left, right)
        return if (horizontal > 0) vertical / horizontal else 0f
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

    /** 직전 두 히스토리 프레임의 홍채 속도(정규화/초). saccade 루프와 동일 정의(좌+우 변위 / 홍채간거리 / dt). */
    private fun currentFrameVelocity(): Float {
        if (history.size < 2) return 0f
        val a = history[history.size - 2]
        val b = history[history.size - 1]
        val dt = (b.timestamp - a.timestamp) / 1000f
        if (dt <= 0f) return 0f
        val scale = distance(b.leftIris, b.rightIris).let { if (it > 0f) it else 1f }
        val dist = distance(a.leftIris, b.leftIris) + distance(a.rightIris, b.rightIris)
        return (dist / scale) / dt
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

        // saccade 속도 임계 캘리브레이션 (포화 해소).
        // 기존 고정값 0.1은 홍채 잔떨림/노이즈 바닥보다 낮아 거의 모든 프레임이 "도약"으로 카운트돼
        // saccadeRate가 ~15로 포화, 변별력을 잃었음(실측 session_20260607_162539).
        // 캘리브레이션 구간 홍채 속도의 (median + 1.5×IQR) 이상치 펜스로 임계를 잡아
        // "고정 응시의 미세 움직임 군집 위로 튀는 진짜 도약"만 카운트하도록 한다(robustMean과 동일 철학).
        val vels = calibrationSamples.map { it.velocity }.filter { it > 0f }.sorted()
        if (vels.size >= 10) {
            val q1 = vels[vels.size / 4]
            val q3 = vels[vels.size * 3 / 4]
            val median = vels[vels.size / 2]
            saccadeVelocityThreshold = (median + 1.5f * (q3 - q1)).coerceIn(0.2f, 8f)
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
        nodDetector.reset()
        mouthActivityDetector.reset()
        focusBaseline.reset()
        drowsinessTracker.reset()
        lightDrowsinessTracker.reset()
        yawOverThresholdStartMs = 0L
        consecutiveAbsentFrames = 0
        reacquisitionGraceRemaining = 0
        blinkTimestamps.clear()
        eyeClosedStartTime = 0L
        wasEyeOpen = true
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
        private var firstMissedTime = 0L         // 얼굴 미검출 시작 시각(엎드려 잠 지속시간 측정용)

        fun handleFaceAbsent(now: Long, bodyDetected: Boolean, writingActivity: Float): GazeResult {
            consecutiveMissedFrames++
            if (consecutiveMissedFrames == 1) firstMissedTime = now

            // 항목 7: 손이 노트 위(필기)면 얼굴이 가려져도 부재 아님(HOLD). 배경만 보이고 사람 없음(얼굴+몸통 미감지)이면 ABSENT.
            val isWriting = writingActivity >= ConcentrationRules.WRITING_MIN

            // 수면(엎드려 잠): 얼굴(눈)이 책상에 닿아 미검출이 10초+ 지속 + 몸통 있음 + 무필기.
            // 고개 들어 눈 보이면 얼굴 검출되어 이 경로로 안 옴 → 자동으로 수면 아님.
            if (ConcentrationRules.isFaceDownAsleep(now - firstMissedTime, bodyDetected, isWriting)) {
                return GazeResult(state = "FALLING_ASLEEP", saccadeRate = 0f, deviation = 0f, ear = 0f, yaw = 0f, pitch = 0f)
            }

            val decision = ConcentrationRules.faceAbsentState(consecutiveMissedFrames, isWriting, bodyDetected)
            if (decision != "HOLD") {
                return GazeResult(state = decision, saccadeRate = 0f, deviation = 0f, ear = 0f, yaw = 0f, pitch = 0f)
            }

            // HOLD: 카메라 프레임 드롭 또는 필기 중 가림 → 직전 유효 상태 유지
            return GazeResult(
                state = lastKnownValidState,
                saccadeRate = 0f,
                deviation = 0f,
                ear = 0f,
                yaw = 0f,
                pitch = lastKnownValidPitch
            )
        }

        /**
         * 얼굴이 검출됐다는 사실만 즉시 반영(미감지 카운트·엎드림 타이머 해제).
         * analyze()에는 랜드마크 부족·기기 움직임·비정상 포즈로 조기 반환하는 경로가 있어
         * updateOrResetBuffer까지 못 가는데, 그 사이 카운터가 남아 있으면
         * "얼굴이 보였는데도" ABSENT·엎드려잠으로 누적된다.
         */
        fun notePresent(now: Long) {
            consecutiveMissedFrames = 0
            firstMissedTime = 0L
            lastFaceDetectedTime = now
        }

        fun updateOrResetBuffer(now: Long, yaw: Float, pitch: Float) {
            // 얼굴 감지됨(눈 보임): 연속 미감지 카운트·엎드림 타이머 리셋 → 수면 즉시 해제
            consecutiveMissedFrames = 0
            firstMissedTime = 0L
            lastFaceDetectedTime = now

            // 탈출 트리거: 고개를 들거나 좌우로 크게 회전하면 유예 버퍼 강제 파괴
            val isEscaped = abs(yaw) > YAW_DISTRACTED_THRESHOLD * 1.5f || pitch > -5f
            if (isEscaped) {
                lastFaceDetectedTime = 0L
            }
        }

        fun cacheValidState(state: String, pitch: Float) {
            if (state != "ABSENT" && state != "OUT_OF_FRAME") {
                lastKnownValidState = state
                lastKnownValidPitch = pitch
            }
        }

        fun reset() {
            lastFaceDetectedTime = 0L
            lastKnownValidState = "FOCUSED"
            lastKnownValidPitch = 0f
            consecutiveMissedFrames = 0
            firstMissedTime = 0L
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
     * 연속 집중도 품질(0~1) 산출.
     * 시선 안정도(35%)·자세 정렬(30%)·saccade 적정성(10%)·깜빡임(10%)·필기(15%)의 가중 합.
     * 가중치 초기값은 추정치이며 Phase 5(데이터 튜닝)에서 보정 예정.
     */
    private fun computeEngagementQuality(
        sigma: Float,
        saccadeRate: Float,
        relYaw: Float,
        pitchDevUp: Float,
        writingQuality: Float,
        blinkRate: Float,
        writingActivity: Float = 0f
    ): Float {
        // 시선 안정도: 흔들림(sigma)이 작을수록 높음
        val stability = 1f - (sigma / sigmaDistracted).coerceIn(0f, 1f)
        // 자세 정렬: yaw 좌우 이탈 + pitch 위로 이탈만 패널티. 앞으로 숙임(음수)은 집중 독서 자세이므로 제외.
        val yawPenalty = if (writingActivity >= ConcentrationRules.WRITING_MIN) 0f
                         else abs(relYaw) / YAW_DISTRACTED_THRESHOLD
        val poseDev = (yawPenalty + pitchDevUp.coerceAtLeast(0f) / PITCH_LOOKING_PHONE_THRESHOLD) / 2f
        val pose = 1f - poseDev.coerceIn(0f, 1f)
        // saccade: 독서 수준(~2/s 이하)은 정상, 과도하면 감점
        val saccade = if (saccadeRate <= 2f) 1f else (1f - (saccadeRate - 2f) / 3f).coerceIn(0f, 1f)
        // 깜빡임: 분당 20회 이하 정상, 초과 시 피로로 간주해 감점
        val cappedBlinkRate = blinkRate.coerceAtMost(40f)
        val blink = if (cappedBlinkRate <= 20f) 1f else (1f - (cappedBlinkRate - 20f) / 30f).coerceIn(0.2f, 1f)
        val writing = writingQuality.coerceIn(0f, 1f)

        return (stability * 0.35f + pose * 0.30f + saccade * 0.10f +
                blink * 0.10f + writing * 0.15f).coerceIn(0f, 1f)
    }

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

    /**
     * 모듈 9: 집중 자세 baseline (항목 10).
     * **필기(펜이 노트에 닿아 움직이는) 프레임 = 확실한 집중**의 자세만 모아 median으로 baseline을 잡는다.
     * 필기 프레임만 쓰므로 딴짓(놀이·먹기·옆보기)이 아무리 많아도 baseline이 오염되지 않는다.
     * (시간상 "초기"가 아니라 "필기 여부"로 거르는 게 핵심 — 딴짓이 초기에 와도 안전.)
     * 이 baseline 대비 시선이 위로 뜨거나(폰/TV) 좌우로 크게 돌면(옆/뒤) 딴짓으로 판정.
     */
    private class FocusBaseline {
        private val pitchSamples = ArrayList<Float>()
        private val yawSamples = ArrayList<Float>()
        var pitch = Float.NaN
            private set
        var yaw = Float.NaN
            private set

        val isReady: Boolean get() = pitchSamples.size >= MIN_SAMPLES

        /** 필기로 확인된 집중 프레임에서만 호출. */
        fun observeWriting(relPitch: Float, relYaw: Float) {
            pitchSamples.add(relPitch); yawSamples.add(relYaw)
            if (pitchSamples.size > MAX_SAMPLES) { pitchSamples.removeAt(0); yawSamples.removeAt(0) }
            if (pitchSamples.size >= MIN_SAMPLES) {
                pitch = median(pitchSamples); yaw = median(yawSamples)
            }
        }

        private fun median(v: List<Float>): Float {
            val s = v.sorted(); return s[s.size / 2]
        }

        fun reset() { pitchSamples.clear(); yawSamples.clear(); pitch = Float.NaN; yaw = Float.NaN }

        companion object {
            private const val MIN_SAMPLES = 30   // 이만큼 필기 표본이 모이면 baseline 확정(~2-3초 필기)
            private const val MAX_SAMPLES = 300  // 최근 필기 표본만 유지(자세 변화 추종)
        }
    }

    /**
     * 모듈 8: 고개 끄덕임(졸음) 감지기.
     * EAR/PERCLOS(각도 민감) 대신 pitch 시계열의 "느린 하강 → 빠른 반동" 사이클을 센다.
     * 느린 EMA를 baseline으로 두어 지속적인 공부 자세(고개 숙임)는 제외하고,
     * baseline 대비 일시적 droop 후 빠른 회복(끄덕임)만 카운트. 30초 내 2회 이상이면 졸음.
     */
    private class NodDetector {
        private var emaPitch = Float.NaN
        private var drooping = false
        private var droopStartTime = 0L
        private val nodTimestamps = mutableListOf<Long>()

        fun update(now: Long, pitch: Float) {
            if (emaPitch.isNaN()) { emaPitch = pitch; return }
            val baseline = emaPitch
            emaPitch += EMA_ALPHA * (pitch - emaPitch)  // 느린 baseline 추종

            val droopDelta = baseline - pitch  // 고개가 baseline보다 숙여지면 양수
            if (!drooping) {
                if (droopDelta > NOD_DROOP_DEG) { drooping = true; droopStartTime = now }
            } else {
                if (pitch >= baseline - NOD_DROOP_DEG * 0.4f) {
                    // 회복: droop이 빠르게(졸다 깬 듯) 되돌아옴 → 끄덕임 1회
                    if (now - droopStartTime <= NOD_RECOVER_MS) nodTimestamps.add(now)
                    drooping = false
                } else if (now - droopStartTime > NOD_RECOVER_MS) {
                    // 지속적 droop = 공부 자세, 끄덕임 아님 → 리셋
                    drooping = false
                }
            }
            nodTimestamps.removeAll { now - it > NOD_WINDOW_MS }
        }

        fun count(): Int = nodTimestamps.size

        fun reset() {
            emaPitch = Float.NaN
            drooping = false
            droopStartTime = 0L
            nodTimestamps.clear()
        }

        companion object {
            private const val EMA_ALPHA = 0.005f        // 느린 baseline (1분 단위 적응)
            private const val NOD_DROOP_DEG = 12f       // baseline 대비 숙임 임계
            private const val NOD_RECOVER_MS = 2500L    // 이 시간 내 회복해야 끄덕임으로 인정
            private const val NOD_WINDOW_MS = 30_000L
        }
    }

    /**
     * 모듈 9: 발화(떠들기) 감지기.
     * MAR(입 종횡비)이 2초 윈도우에서 임계값을 반복적으로 넘으면(상향 교차 3회+) 발화로 간주.
     * 하품(지속적 개방)이나 정지 상태는 교차가 적어 제외됨.
     */
    private class MouthActivityDetector {
        private val samples = mutableListOf<Pair<Long, Float>>()

        fun update(now: Long, mar: Float) {
            samples.add(now to mar)
            samples.removeAll { now - it.first > WINDOW_MS }
        }

        fun isTalking(): Boolean {
            if (samples.size < 5) return false
            var crossings = 0
            for (i in 1 until samples.size) {
                if (samples[i - 1].second < MAR_OPEN_THRESHOLD && samples[i].second >= MAR_OPEN_THRESHOLD) {
                    crossings++
                }
            }
            return crossings >= TALK_CROSSINGS
        }

        fun reset() { samples.clear() }

        companion object {
            private const val WINDOW_MS = 2000L
            private const val MAR_OPEN_THRESHOLD = 0.35f  // 입 개방 임계 (튜닝 대상)
            private const val TALK_CROSSINGS = 3          // 2초 내 개방 반복 횟수
        }
    }

    /**
     * 모듈 10: 졸음 누적 판정기 (긴 윈도우 + 정지 게이트).
     * 졸음은 수 초 단위로 발생하지 않는다는 가정 하에, **정지·무활동(고개 멈춤·무필기) 상태의 눈감김**이
     * 긴 윈도우(60s)에 지속적으로 누적될 때만 졸음으로 본다. 진입(80%)/해제(30%) 히스테리시스로 깜빡임을 흡수.
     * - 독서: 고개가 움직여 정지 게이트(still)에서 탈락 → 누적 안 됨.
     * - 필기/시선활발: active veto로 즉시 각성.
     * - 순간 감김: 윈도우 비율이 임계에 못 미쳐 무시.
     * 임계값(WINDOW/ENTER/EXIT 등)은 실제 EAR 로그 확보 후 데이터로 보정 예정.
     */
    private class DrowsinessTracker {
        // (시각, 게이트통과=정지·무활동, 게이트통과하며 눈감김)
        private val window = mutableListOf<Triple<Long, Boolean, Boolean>>()
        private var drowsy = false

        fun update(now: Long, closed: Boolean, still: Boolean, active: Boolean): Boolean {
            val gated = still && !active
            window.add(Triple(now, gated, gated && closed))
            window.removeAll { now - it.first > WINDOW_MS }

            val span = now - window.first().first
            val gatedCount = window.count { it.second }
            val closedGated = window.count { it.third }
            val perclos = if (gatedCount > 0) closedGated.toFloat() / gatedCount else 0f
            val enoughData = span >= MIN_SPAN_MS && gatedCount >= MIN_GATED

            drowsy = when {
                active -> false                                  // 각성 신호(필기/시선활발) 즉시 해제
                !enoughData -> drowsy                            // 관측 부족: 섣불리 발화 않고 직전 유지
                !drowsy && perclos >= ENTER_PERCLOS -> true      // 진입
                drowsy && perclos <= EXIT_PERCLOS -> false       // 해제
                else -> drowsy
            }
            return drowsy
        }

        fun reset() { window.clear(); drowsy = false }

        companion object {
            private const val WINDOW_MS = 60_000L     // 누적 윈도우 60초
            private const val MIN_SPAN_MS = 30_000L   // 최소 30초 관측해야 판정
            private const val MIN_GATED = 150         // 정지·무활동 표본 최소(약 10초@15fps)
            private const val ENTER_PERCLOS = 0.8f    // 진입: 정지·무활동 시간의 80%가 눈감김
            private const val EXIT_PERCLOS = 0.3f     // 해제: 30% 이하로 떨어지면
        }
    }

    /**
     * 모듈 11: 끄덕임 없는 초기 졸음 감지기.
     * 눈이 완전히 감기지 않고 고개도 끄덕이지 않는 "의식 이탈형 졸음"을 잡는다.
     * saccade 소멸(≈0) + MAR 상승(입이 벌어짐) 두 조건이 동시에 90초 연속 지속될 때만 DROWSY 발화.
     * 매우 보수적: 입 벌리고 어려운 내용 집중 독서와 구별하기 위해 임계를 높게 잡았으며,
     * 졸음 데이터가 충분히 모이면 임계 재조정 예정.
     */
    private class LightDrowsinessTracker {
        private var bothActiveStartMs = 0L
        private var drowsy = false

        fun update(now: Long, saccadeRate: Float, mar: Float,
                   stillEnough: Boolean, active: Boolean): Boolean {
            val bothConditions = saccadeRate < LOW_SACCADE_THRESHOLD &&
                                 mar > HIGH_MAR_THRESHOLD &&
                                 stillEnough && !active

            if (bothConditions) {
                if (bothActiveStartMs == 0L) bothActiveStartMs = now
            } else {
                bothActiveStartMs = 0L
            }

            drowsy = when {
                active -> false
                !drowsy && bothActiveStartMs > 0L &&
                    (now - bothActiveStartMs >= BOTH_SUSTAIN_MS) -> true
                drowsy && (active || saccadeRate > LOW_SACCADE_THRESHOLD * 2) -> false
                else -> drowsy
            }
            return drowsy
        }

        fun reset() { bothActiveStartMs = 0L; drowsy = false }

        companion object {
            const val LOW_SACCADE_THRESHOLD = 0.005f   // 실측 졸음 0.009보다 엄격
            const val HIGH_MAR_THRESHOLD = 0.20f        // 집중 0.065 / 졸음 0.241 사이
            const val BOTH_SUSTAIN_MS = 90_000L         // 두 조건 동시 90초 연속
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

        // 깜빡임 감지 게이트
        private const val BLINK_SUPPRESS_PITCH = -20f  // 이 이하(깊은 숙임)에서는 EAR 신뢰 불가

        // yaw DISTRACTED 2초 지속 게이트
        private const val YAW_SUSTAIN_MS = 2000L  // yaw 초과가 이 이상 연속될 때만 DISTRACTED 발화

        // 얼굴 재획득 직후 pitch/yaw 측정 불안정 구간 (~500ms @15fps)
        private const val REACQUISITION_GRACE_FRAMES = 8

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
    val writingQuality: Float = 0f,      // 손 움직임 품질 (0-1)
    val engagementQuality: Float = 0f,   // 연속 집중도 품질 (0-1) — 점수 환산의 입력
    val blinkRate: Float = 0f,           // 분당 깜빡임 횟수
    val mar: Float = 0f,                 // 입 종횡비 (발화 분석/튜닝용)
    // 항목 10 실측 검증용 신호
    val writingActivity: Float = 0f,     // 필기(펜이 노트에 닿음) 1.0/0.0
    val handCentroidX: Float = -1f,      // 손 무게중심 x (없으면 -1)
    val handCentroidY: Float = -1f,      // 손 무게중심 y (없으면 -1)
    val baselinePitch: Float = Float.NaN, // 집중 baseline pitch (필기 자세 median)
    val baselineYaw: Float = Float.NaN,   // 집중 baseline yaw
    val pitchDevUp: Float = 0f,          // baseline 대비 위로 이탈
    val yawDevAbs: Float = 0f            // baseline 대비 좌우 이탈 크기
)
