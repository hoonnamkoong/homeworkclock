package com.study.clock.concentration.analyzer

/**
 * Phase 1 — 졸음/수면 보수화 + 긍정 신호 우선 판정 규칙 (순수 함수).
 *
 * 정책(docs/fixme_list.md 항목 0): "집중은 너그럽게, 졸음·수면은 매우매우 보수적으로."
 * 오프라인 하니스(concentration_replay.py)로 5개 세션에 검증된 임계를 코드화.
 */
object ConcentrationRules {
    // 졸음
    const val NOD_MIN_COUNT = 3            // 끄덕임 최소 횟수 (구 2 → 3)
    const val DROWSY_SACCADE_ACTIVE = 4f   // 이 이상이면 눈 활발 → 졸음 배제
    const val EAR_OPEN = 0.25f             // 또렷이 열림 기준
    const val WRITING_MIN = 0.5f           // 필기 활동 인정 임계

    // 수면
    const val SLEEP_MIN_MS = 6000L         // 연속 눈감김 최소 (구 3000 → 6000)
    const val SLEEP_SACCADE_MAX = 1f       // 눈 거의 정지
    const val SLEEP_HEAD_STILL_STD = 2f    // 머리 정지(yaw/pitch std, deg)

    // 포즈 유효성 (항목 6: degenerate geometry로 인한 비정상 각도 거부)
    const val MAX_PLAUSIBLE_POSE = 90f     // |yaw|/|pitch|가 이를 넘으면 측정 신뢰 불가

    /**
     * 물리적으로 가능한 머리 각도인지. degenerate한 랜드마크(눈 너비/얼굴 높이 붕괴)에서
     * 나오는 |각도|>90° 같은 garbage를 걸러 캘리브레이션·상태·점수 오염을 막는다.
     */
    fun isValidHeadPose(yaw: Float, pitch: Float): Boolean =
        kotlin.math.abs(yaw) <= MAX_PLAUSIBLE_POSE &&
        kotlin.math.abs(pitch) <= MAX_PLAUSIBLE_POSE

    // 필기 영역 (항목 8: 공중 펜 배제)
    const val NOTEBOOK_ROI_Y = 0.5f  // 손/펜 무게중심 y가 이 이상(화면 하단=책상)일 때만 필기

    /**
     * 펜이 노트(책상)에 붙어 있는지. handCentroid는 정규화 좌표(y=0 상단, y=1 하단)이므로
     * 화면 하단(높은 y)에 있어야 필기로 인정. 공중(낮은 y)에서 펜을 휘두르는 건 필기 아님.
     * (mount 각도 의존 — 추후 캘리브레이션으로 노트 ROI 학습 가능)
     */
    fun isPenOnNotebook(handCentroidY: Float): Boolean = handCentroidY >= NOTEBOOK_ROI_Y

    // 얼굴 미감지 처리 (항목 7)
    const val ABSENT_THRESHOLD_FRAMES = 3  // 비필기 시 이 연속 미감지부터 부재 판정

    /**
     * 얼굴 미감지 시 상태 결정: "HOLD"(직전 상태 유지) | "ABSENT" | "OUT_OF_FRAME".
     * - 손이 노트 위(필기 중)면 얼굴이 오래 가려져도 사용자는 present → HOLD. (필기 자세로 엎드려
     *   얼굴이 팔/각도에 가리는 경우를 부재로 오판하지 않음)
     * - 비필기 + 짧은 드롭(<임계)도 HOLD(카메라 프레임 드롭 보호).
     * - 비필기 + 지속 미감지: 몸통 있으면 OUT_OF_FRAME, 없으면(검은 화면) ABSENT.
     */
    fun faceAbsentState(missedFrames: Int, isWriting: Boolean, bodyDetected: Boolean): String {
        if (isWriting) return "HOLD"
        if (missedFrames < ABSENT_THRESHOLD_FRAMES) return "HOLD"
        return if (bodyDetected) "OUT_OF_FRAME" else "ABSENT"
    }

    // 딴짓: 집중 baseline 대비 시선 이탈 (항목 10). 오프라인 하니스로 검증(집중98%/딴짓94%).
    const val DISTRACT_PITCH_UP = 19f   // baseline보다 시선이 위로 이만큼(°) 뜨면 딴짓(폰/TV/위 응시)
    const val DISTRACT_YAW_DEV = 23f    // baseline 대비 좌우로 이만큼(°) 돌면 딴짓(옆/뒤 돌아봄)

    /**
     * 집중 자세(baseline) 대비 시선이 위로 크게 떴는지(폰/TV/위 응시).
     * pitchDevUp = 현재 pitch − baseline, 양수=위로 이탈. 아래로의 이탈(책에 더 가까이)은 딴짓 아님.
     * 순간 글랜스 제외는 호출부에서 축별 sudden 플래그로 게이팅한다.
     */
    fun isPitchDistracted(pitchDevUp: Float): Boolean = pitchDevUp > DISTRACT_PITCH_UP

    /**
     * 집중 자세(baseline) 대비 좌우로 크게 돌았는지(옆/뒤 돌아봄·대화).
     * yawDevAbs = |현재 yaw − baseline|. 작은 X 이동(책 읽기)은 통과.
     */
    fun isYawDistracted(yawDevAbs: Float): Boolean = yawDevAbs > DISTRACT_YAW_DEV

    // 거치 정렬 안내 (실루엣 가이드와 얼굴 위치/크기 비교)
    const val GUIDE_TARGET_Y = 0.42f     // 실루엣 머리 중심(세로)
    const val GUIDE_FACE_MIN = 0.18f     // 얼굴 폭이 이보다 작으면 너무 멂
    const val GUIDE_FACE_MAX = 0.52f     // 이보다 크면 너무 가까움
    const val GUIDE_OFFSET_MAX = 0.22f   // 중심 이탈 허용치

    /**
     * 얼굴이 실루엣 가이드에 잘 맞는지 평가해 안내 메시지를 반환(맞으면 null).
     * 아이디어 6: bbox 폭 대신 양안 거리(eyeSpan)로 "가깝게/멀리" 안내 — bbox는 고개 기울임에 민감하나
     * 양안 거리는 고개를 얼마나 숙여도 상대적으로 안정적.
     * eyeSpan=null이면 bbox 폭(widthFrac) fallback.
     * 좌우 미러링과 무관하도록 |centerX-0.5|(대칭)·세로·폭만 사용.
     */
    fun mountGuidance(
        faceFound: Boolean,
        centerX: Float,
        centerY: Float,
        widthFrac: Float,
        eyeSpan: Float? = null
    ): String? {
        if (!faceFound) return "얼굴이 보이도록 카메라 앞에 앉아 주세요"
        val distMetric = eyeSpan ?: widthFrac
        if (distMetric < GUIDE_FACE_MIN) return "가이드라인에 맞게 조금 더 가깝게 위치해 주세요"
        if (distMetric > GUIDE_FACE_MAX) return "가이드라인에 맞게 조금 더 멀리 위치해 주세요"
        if (kotlin.math.abs(centerX - 0.5f) > GUIDE_OFFSET_MAX ||
            kotlin.math.abs(centerY - GUIDE_TARGET_Y) > GUIDE_OFFSET_MAX) {
            return "가이드라인에 맞춰 위치를 조정해 주세요"
        }
        return null
    }

    /**
     * 아이디어 5: 세션 중 거치 변경 감지.
     * 얼굴 크기(eyeSpan)·중심 위치가 직전 안정 기준 대비 급변하면 "거치가 바뀌었어요" 경고.
     * eyeSpanDelta: |현재 eyeSpan − 기준 eyeSpan|, posDelta: |현재 center − 기준 center|
     */
    const val MOUNT_CHANGE_SPAN_DELTA = 0.10f  // 양안 거리가 이만큼 급변하면 거치 변경 의심
    const val MOUNT_CHANGE_POS_DELTA = 0.20f   // 얼굴 중심이 이만큼 급변하면 거치 변경 의심

    fun isMountChanged(eyeSpanDelta: Float, posDelta: Float): Boolean =
        eyeSpanDelta > MOUNT_CHANGE_SPAN_DELTA || posDelta > MOUNT_CHANGE_POS_DELTA

    /**
     * 아이디어 3: 정렬+필기 시 자동 캘리브레이션 트리거.
     * 실루엣 정렬(guidance==null) + 필기 중이면 집중 baseline 자동 확정 시점으로 알린다.
     * GazeAnalyzer.FocusBaseline이 이미 필기 프레임을 수집하므로, 여기선 "지금이 최적 시점" 여부만 판별.
     */
    fun isAutoCalibrationReady(isAligned: Boolean, isWriting: Boolean): Boolean =
        isAligned && isWriting

    /**
     * 졸음: 명백한 끄덕임이 충분(>=3회)하고, 눈이 활발하지 않으며, 또렷이 열려있지 않고,
     * 필기 중이 아닐 때만. 긍정 신호(눈 활발/열림/필기) 하나라도 있으면 졸음 아님.
     */
    fun isDrowsy(
        nodCount: Int,
        saccadeRate: Float,
        earOpen: Boolean,
        writingActivity: Float
    ): Boolean =
        nodCount >= NOD_MIN_COUNT &&
        saccadeRate < DROWSY_SACCADE_ACTIVE &&
        !earOpen &&
        writingActivity < WRITING_MIN

    /**
     * 수면: 복합조건을 모두 만족할 때만. 장시간 눈감김 + 눈 거의 정지 + 무필기 +
     * 머리 정지 + (고개 숙여 책상 보는 필기 자세가 아님). 하나라도 어긋나면 수면 아님.
     */
    fun isFallingAsleep(
        closedDurationMs: Long,
        saccadeRate: Float,
        writingActivity: Float,
        headStabilityStd: Float,
        isDeepStudyPose: Boolean
    ): Boolean =
        closedDurationMs >= SLEEP_MIN_MS &&
        saccadeRate < SLEEP_SACCADE_MAX &&
        writingActivity < WRITING_MIN &&
        headStabilityStd < SLEEP_HEAD_STILL_STD &&
        !isDeepStudyPose
}
