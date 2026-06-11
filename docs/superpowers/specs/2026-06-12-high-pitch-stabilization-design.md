# 고pitch 자세 안정화 설계

**날짜:** 2026-06-12  
**브랜치:** feat/concentration-data-tuning  
**상태:** 승인됨

---

## 배경 및 문제

아이마다 공부 자세 편차가 크다. 특히 고개를 많이 숙이는 자세(rpitch ~22°)에서 다음 3가지 오동작이 발생한다:

1. **ABSENT 버스트 반복**: pitch ~22°에서 MediaPipe 얼굴 검출이 불안정 → 3프레임(0.2초) 임계를 너무 쉽게 넘겨 ABSENT 상태로 판정됨
2. **재획득 직후 DISTRACTED 오판**: 얼굴이 다시 검출될 때 pitch 스파이크(최대 36°) 발생 → `pitchDevUp > DISTRACT_PITCH_UP(19f)` 조건 발화
3. **engagementQuality 자세 패널티 오적용**: `relPitch.coerceAtLeast(0f)` 기준이 캘리브레이션이므로, 필기 자세 자체가 양수 relPitch → 집중 상태에서도 점수 깎임

**검증 데이터:** 20260611 세션 — rpitch mean 22.3° vs 어제(20260610) 9.4°, DISTRACTED 비율 12.3%.

---

## 변경 범위

총 2개 파일, 3군데 수정. 각 변경은 독립적이며 개별로 되돌릴 수 있다.

---

## 변경 1: ABSENT 임계 완화

**파일:** `app/src/main/java/com/study/clock/concentration/analyzer/ConcentrationRules.kt`

```kotlin
// Before
const val ABSENT_THRESHOLD_FRAMES = 3

// After
const val ABSENT_THRESHOLD_FRAMES = 8
```

**근거:** 15fps 기준 3프레임 = 0.2초. 고개를 숙여 쓰다가 시선을 잠깐 내리면 얼굴이 0.2초 이하로 사라지는 경우가 흔하다. 8프레임(~0.5초)은 진짜 자리 이탈(몸이 화면에서 완전히 벗어나는 경우)을 충분히 감지하면서 순간 검출 실패를 필터링한다.

**기존 동작 영향:** 낮은 pitch 세션에서도 0.5초 이내 face-loss는 ABSENT로 카운트되지 않음 → 더 관대한 방향이므로 정상 케이스 점수에 긍정적.

---

## 변경 2: 얼굴 재획득 유예 게이트

**파일:** `app/src/main/java/com/study/clock/concentration/analyzer/GazeAnalyzer.kt`

### 추가할 인스턴스 변수
```kotlin
private var consecutiveAbsentFrames = 0
private var reacquisitionGraceRemaining = 0
private val REACQUISITION_GRACE_FRAMES = 8  // ~500ms @15fps
```

### analyze() 진입부 로직 (GracePeriodBuffer 호출 전)
```
facePresent = (ear > 0f)

if (!facePresent):
    consecutiveAbsentFrames++
    reacquisitionGraceRemaining = 0
else:
    if consecutiveAbsentFrames >= 3:
        reacquisitionGraceRemaining = REACQUISITION_GRACE_FRAMES
    consecutiveAbsentFrames = 0

if reacquisitionGraceRemaining > 0:
    reacquisitionGraceRemaining--

inReacquisitionGrace = (reacquisitionGraceRemaining > 0)
```

### determineState() 내 DISTRACTED 판단부
```kotlin
// 유예 기간 중이면 pitch/yaw 기반 DISTRACTED 판단 모두 skip
if (!inReacquisitionGrace) {
    // 기존 pitchDevUp > DISTRACT_PITCH_UP 체크
    // 기존 yaw deviated 체크 (YAW_SUSTAIN_MS 게이트 포함)
}
```

**YAW_SUSTAIN_MS(2000ms) 게이트 처리:** grace 기간 중 yaw 판단을 skip하면 sustain 타이머가 리셋되지 않아 자연스럽게 2초 연속 조건을 충족하지 못한다. 별도 리셋 로직 불필요.

**억제 범위:** pitchDevUp 기반 DISTRACTED, yaw deviated 기반 DISTRACTED 모두. DROWSY, ABSENT 등 다른 상태 판단은 영향받지 않음.

---

## 변경 3: engagementQuality 기준점 교체

**파일:** `app/src/main/java/com/study/clock/concentration/analyzer/GazeAnalyzer.kt`  
**함수:** `computeEngagementQuality()`

```kotlin
// Before: 캘리브레이션 기준 — 고개 숙여 쓰는 자세 자체가 패널티
val poseDev = (yawPenalty + relPitch.coerceAtLeast(0f) / PITCH_LOOKING_PHONE_THRESHOLD) / 2f

// After: 필기 자세 기준 — 필기 자세보다 위를 볼 때만 패널티
val pitchUp = (relPitch - (focusBaseline?.pitch ?: 0f)).coerceAtLeast(0f)
val poseDev = (yawPenalty + pitchUp / PITCH_LOOKING_PHONE_THRESHOLD) / 2f
```

**근거:** `focusBaseline.pitch`는 필기 프레임에서 수집한 pitch 중앙값. 즉 "이 아이의 정상 공부 자세 pitch"이다. `pitchUp`은 그보다 얼마나 위를 보는지를 나타내며, 핸드폰을 보거나 딴 곳을 볼 때만 양수가 된다. 고개를 숙이고 쓰는 자세에서는 `pitchUp ≈ 0` → 패널티 없음.

**focusBaseline이 null인 경우 (세션 초반 필기 데이터 없음):** `focusBaseline?.pitch ?: 0f`로 캘리브레이션 기준으로 폴백. 기존 동작과 동일.

---

## 예상 효과

| 문제 | 변경 | 예상 결과 |
|------|------|----------|
| 빈번한 ABSENT 버스트 | 변경 1 | 3프레임 부재 → ABSENT 카운트 안 됨 |
| 재획득 직후 pitch 스파이크 → DISTRACTED | 변경 2 | 500ms 유예로 미발화 |
| 필기 자세 poseDev 패널티 | 변경 3 | pitchUp 기준으로 소거 |
| 기존 낮은 pitch 세션 | 없음 | ABSENT 임계만 완화, 나머지 동작 동일 |

---

## 검증 계획

1. 20260611 데이터로 DISTRACTED 비율 재측정 → 12.3%에서 유의미하게 감소 확인
2. 20260610 데이터로 회귀 확인 → 기존 평균 점수 유지 확인
3. session_192346 frame 749 구간: 재획득 유예 기간 중 DISTRACTED 미발화 확인
