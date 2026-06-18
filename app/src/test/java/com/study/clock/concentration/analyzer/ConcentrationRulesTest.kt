package com.study.clock.concentration.analyzer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 1 보수화 규칙 단위 테스트.
 * 정책: 졸음·수면은 매우 보수적, 긍정/딴짓 신호가 있으면 졸음·수면을 배제.
 */
class ConcentrationRulesTest {

    // ── 졸음(DROWSY) ───────────────────────────────────────────────
    @Test fun drowsy_fires_only_with_enough_nods_and_no_positive_signal() {
        // 끄덕임 3회 + 눈 비활발 + 안열림 + 무필기 → 졸음
        assertTrue(ConcentrationRules.isDrowsy(nodCount = 3, saccadeRate = 1f, earOpen = false, writingActivity = 0f))
    }

    @Test fun drowsy_suppressed_when_nods_below_threshold() {
        assertFalse(ConcentrationRules.isDrowsy(nodCount = 2, saccadeRate = 1f, earOpen = false, writingActivity = 0f))
    }

    @Test fun drowsy_suppressed_when_eyes_active() {
        // 눈이 활발하게 움직이면(높은 saccade) 졸음 아님
        assertFalse(ConcentrationRules.isDrowsy(nodCount = 5, saccadeRate = 10f, earOpen = false, writingActivity = 0f))
    }

    @Test fun drowsy_suppressed_when_eyes_clearly_open() {
        assertFalse(ConcentrationRules.isDrowsy(nodCount = 5, saccadeRate = 1f, earOpen = true, writingActivity = 0f))
    }

    @Test fun drowsy_suppressed_when_writing() {
        assertFalse(ConcentrationRules.isDrowsy(nodCount = 5, saccadeRate = 1f, earOpen = false, writingActivity = 1f))
    }

    // ── 수면: 엎드려 잠(얼굴 미검출) ───────────────────────────────
    @Test fun face_down_asleep_when_face_long_gone_with_body() {
        // 얼굴(눈) 10초+ 미검출 + 몸통 있음 + 무필기 = 엎드려 잠
        assertTrue(ConcentrationRules.isFaceDownAsleep(faceMissingMs = 10_000, bodyDetected = true, isWriting = false))
    }

    @Test fun face_down_not_asleep_when_brief() {
        assertFalse(ConcentrationRules.isFaceDownAsleep(faceMissingMs = 5_000, bodyDetected = true, isWriting = false))
    }

    @Test fun face_down_not_asleep_when_no_body() {
        // 몸통 없음 = 자리 비움(부재)이지 수면 아님
        assertFalse(ConcentrationRules.isFaceDownAsleep(faceMissingMs = 20_000, bodyDetected = false, isWriting = false))
    }

    @Test fun face_down_not_asleep_when_writing() {
        // 필기 중 엎드려 얼굴 가림은 수면 아님
        assertFalse(ConcentrationRules.isFaceDownAsleep(faceMissingMs = 20_000, bodyDetected = true, isWriting = true))
    }

    // ── 포즈 유효성 (항목 6) ───────────────────────────────────────
    @Test fun valid_pose_for_normal_angles() {
        assertTrue(ConcentrationRules.isValidHeadPose(yaw = 10f, pitch = -20f))
        assertTrue(ConcentrationRules.isValidHeadPose(yaw = -45f, pitch = 30f))
    }

    @Test fun invalid_pose_for_impossible_angles() {
        // 로그에서 관측된 garbage: ryaw≈357, rpitch≈-240
        assertFalse(ConcentrationRules.isValidHeadPose(yaw = 357f, pitch = 3f))
        assertFalse(ConcentrationRules.isValidHeadPose(yaw = 5f, pitch = -240f))
    }

    // ── 필기 영역 (항목 8: 공중 펜 배제) ──────────────────────────
    @Test fun pen_on_notebook_when_hand_in_lower_frame() {
        assertTrue(ConcentrationRules.isPenOnNotebook(0.7f))   // 화면 하단=책상
    }

    @Test fun pen_not_on_notebook_when_hand_in_air() {
        assertFalse(ConcentrationRules.isPenOnNotebook(0.3f))  // 공중에서 휘두름
    }

    // ── 얼굴 미감지 처리 (항목 7: 필기 중 가림 ≠ 부재) ────────────
    @Test fun absent_held_when_writing_even_if_face_long_gone() {
        // 손이 노트 위에 있으면(필기) 얼굴이 오래 가려져도 부재 아님 → 직전 상태 유지
        assertEquals("HOLD", ConcentrationRules.faceAbsentState(missedFrames = 100, isWriting = true, bodyDetected = false))
    }

    @Test fun absent_held_for_brief_drop() {
        assertEquals("HOLD", ConcentrationRules.faceAbsentState(missedFrames = 2, isWriting = false, bodyDetected = false))
    }

    @Test fun absent_fires_when_no_face_no_hand_no_body() {
        // 배경만 보이고 사람 없음(얼굴+몸통 미감지) 지속 → 부재 (ABSENT_THRESHOLD_FRAMES=8 이상)
        assertEquals("ABSENT", ConcentrationRules.faceAbsentState(missedFrames = 9, isWriting = false, bodyDetected = false))
    }

    @Test fun out_of_frame_when_body_present_but_face_gone() {
        assertEquals("OUT_OF_FRAME", ConcentrationRules.faceAbsentState(missedFrames = 9, isWriting = false, bodyDetected = true))
    }

    // ── 시선 이탈 딴짓 (항목 10, 축별) ────────────────────────────
    @Test fun focus_when_gaze_near_baseline() {
        // 책을 보는 자세 근처 — 작은 X 이동(책 읽기)도 통과
        assertFalse(ConcentrationRules.isPitchDistracted(pitchDevUp = 2f))
        assertFalse(ConcentrationRules.isYawDistracted(yawDevAbs = 8f))
    }

    @Test fun distracted_when_gaze_lifts_up() {
        // 시선이 위로 크게 뜸(폰/TV)
        assertTrue(ConcentrationRules.isPitchDistracted(pitchDevUp = 30f))
    }

    @Test fun distracted_when_head_turns_aside() {
        // 좌우로 크게 돌아봄(옆/뒤·대화)
        assertTrue(ConcentrationRules.isYawDistracted(yawDevAbs = 35f))
    }

    @Test fun focus_when_gaze_lowers_below_baseline() {
        // 아래로의 이탈(책에 더 가까이)은 딴짓 아님 — pitchDevUp 음수
        assertFalse(ConcentrationRules.isPitchDistracted(pitchDevUp = -25f))
    }

    // ── 거치 정렬 안내 ────────────────────────────────────────────
    @Test fun guidance_null_when_well_aligned() {
        assertEquals(null, ConcentrationRules.mountGuidance(true, centerX = 0.5f, centerY = 0.42f, widthFrac = 0.33f))
    }

    @Test fun guidance_asks_closer_when_face_small() {
        assertEquals("가이드라인에 맞게 조금 더 가깝게 위치해 주세요",
            ConcentrationRules.mountGuidance(true, 0.5f, 0.42f, widthFrac = 0.1f))
    }

    @Test fun guidance_asks_farther_when_face_large() {
        assertEquals("가이드라인에 맞게 조금 더 멀리 위치해 주세요",
            ConcentrationRules.mountGuidance(true, 0.5f, 0.42f, widthFrac = 0.7f))
    }

    @Test fun guidance_asks_recenter_when_off_center() {
        assertEquals("가이드라인에 맞춰 위치를 조정해 주세요",
            ConcentrationRules.mountGuidance(true, centerX = 0.85f, centerY = 0.42f, widthFrac = 0.33f))
    }

    @Test fun guidance_when_no_face() {
        assertEquals("얼굴이 보이도록 카메라 앞에 앉아 주세요",
            ConcentrationRules.mountGuidance(false, 0f, 0f, 0f))
    }

    // 아이디어 6: 양안 거리(eyeSpan) 기반 가깝게/멀리 안내
    @Test fun guidance_uses_eyespan_for_distance_when_provided() {
        // eyeSpan이 작으면(멀리 있음) → 가깝게
        assertEquals("가이드라인에 맞게 조금 더 가깝게 위치해 주세요",
            ConcentrationRules.mountGuidance(true, 0.5f, 0.42f, widthFrac = 0.33f, eyeSpan = 0.05f))
    }

    @Test fun guidance_eyespan_overrides_widthfrac_for_close() {
        // widthFrac은 적정(0.33)이지만 eyeSpan이 크면(너무 가까움) → 멀리
        assertEquals("가이드라인에 맞게 조금 더 멀리 위치해 주세요",
            ConcentrationRules.mountGuidance(true, 0.5f, 0.42f, widthFrac = 0.33f, eyeSpan = 0.8f))
    }

    // 아이디어 5: 세션 중 거치 변경 감지
    @Test fun mount_change_detected_on_large_span_delta() {
        assertTrue(ConcentrationRules.isMountChanged(eyeSpanDelta = 0.15f, posDelta = 0f))
    }

    @Test fun mount_change_detected_on_large_pos_delta() {
        assertTrue(ConcentrationRules.isMountChanged(eyeSpanDelta = 0f, posDelta = 0.25f))
    }

    @Test fun mount_change_not_detected_on_small_delta() {
        assertFalse(ConcentrationRules.isMountChanged(eyeSpanDelta = 0.05f, posDelta = 0.10f))
    }

    // 아이디어 3: 정렬+필기 자동 캘리브레이션 트리거
    @Test fun auto_calib_ready_when_aligned_and_writing() {
        assertTrue(ConcentrationRules.isAutoCalibrationReady(isAligned = true, isWriting = true))
    }

    @Test fun auto_calib_not_ready_when_not_aligned() {
        assertFalse(ConcentrationRules.isAutoCalibrationReady(isAligned = false, isWriting = true))
    }

    @Test fun auto_calib_not_ready_when_not_writing() {
        assertFalse(ConcentrationRules.isAutoCalibrationReady(isAligned = true, isWriting = false))
    }

    // ── yaw 임계값 28° 변경 (Task 1) ────────────────────────────────
    @Test fun yaw_at_25_is_not_distracted_with_new_threshold() {
        // 23° 구 임계에서는 DISTRACTED였으나 28° 신 임계에서는 집중으로 봐야 함
        assertFalse(ConcentrationRules.isYawDistracted(yawDevAbs = 25f))
    }

    @Test fun yaw_at_30_is_still_distracted() {
        assertTrue(ConcentrationRules.isYawDistracted(yawDevAbs = 30f))
    }
}
