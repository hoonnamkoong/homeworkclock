# High-Pitch Posture Stabilization Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 고개를 많이 숙이는 자세(rpitch ~22°)에서 발생하는 ABSENT 버스트·DISTRACTED 오판·engagementQuality 잘못된 패널티를 3개의 독립적인 변경으로 수정한다.

**Architecture:** 3개 변경 모두 `GazeAnalyzer.kt`와 `ConcentrationRules.kt`에 집중되며 외부 API 변화 없음. 변경 1은 상수 수정, 변경 2는 GazeAnalyzer에 인스턴스 변수 추가, 변경 3은 함수 시그니처 + 내부 계산식 교체.

**Tech Stack:** Kotlin, Android, offline Python harness (`concentration_replay.py`)

---

## 영향 파일 요약

| 파일 | 변경 내용 |
|------|----------|
| `app/src/main/java/com/study/clock/concentration/analyzer/ConcentrationRules.kt` | `ABSENT_THRESHOLD_FRAMES` 3 → 8 |
| `app/src/main/java/com/study/clock/concentration/analyzer/GazeAnalyzer.kt` | 재획득 유예 게이트 변수 + 로직 추가, `computeEngagementQuality` 파라미터 + 계산식 수정 |

---

## Task 1: ABSENT_THRESHOLD_FRAMES 완화

**Files:**
- Modify: `app/src/main/java/com/study/clock/concentration/analyzer/ConcentrationRules.kt:52`

- [ ] **Step 1: 상수 변경**

  `ConcentrationRules.kt` 52번 줄:
  ```kotlin
  // Before
  const val ABSENT_THRESHOLD_FRAMES = 3  // 비필기 시 이 연속 미감지부터 부재 판정 (~2.3s)

  // After
  const val ABSENT_THRESHOLD_FRAMES = 8  // 비필기 시 이 연속 미감지부터 부재 판정 (~0.5s)
  ```

- [ ] **Step 2: 빌드 확인**

  ```bash
  ./gradlew :app:compileDebugKotlin
  ```
  Expected: BUILD SUCCESSFUL, 컴파일 에러 없음.

- [ ] **Step 3: 커밋**

  ```bash
  git add app/src/main/java/com/study/clock/concentration/analyzer/ConcentrationRules.kt
  git commit -m "fix(concentration): ABSENT_THRESHOLD_FRAMES 3→8 — 고pitch 순간 미감지 ABSENT 억제"
  ```

---

## Task 2: 얼굴 재획득 유예 게이트

얼굴이 3프레임+ 사라진 후 재검출될 때 ~500ms(8프레임) 동안 pitch/yaw 기반 DISTRACTED 판단을 억제한다. 재검출 직후 pitch 측정값이 순간적으로 불안정하기 때문이다(관측: 36° 스파이크).

**Files:**
- Modify: `app/src/main/java/com/study/clock/concentration/analyzer/GazeAnalyzer.kt`

- [ ] **Step 1: 인스턴스 변수 추가**

  `GazeAnalyzer.kt` 81번 줄 `// --- yaw DISTRACTED 2초 지속 게이트 ---` 블록 바로 위에 추가:
  ```kotlin
  // --- 얼굴 재획득 유예 게이트 ---
  private var consecutiveAbsentFrames = 0
  private var reacquisitionGraceRemaining = 0
  ```

  그리고 companion object 안에 (1170번 줄 `YAW_SUSTAIN_MS` 상수 근처) 추가:
  ```kotlin
  // 얼굴 재획득 직후 pitch/yaw 측정 불안정 구간 (~500ms @15fps)
  private const val REACQUISITION_GRACE_FRAMES = 8
  ```

- [ ] **Step 2: analyze()의 얼굴-부재 분기에 카운터 추가**

  `analyze()` 116번 줄:
  ```kotlin
  // Before
  if (result == null || result.faceLandmarks().isEmpty()) {
      return gracePeriodBuffer.handleFaceAbsent(now, bodyDetected, writingActivity)
  }

  // After
  if (result == null || result.faceLandmarks().isEmpty()) {
      consecutiveAbsentFrames++
      reacquisitionGraceRemaining = 0
      return gracePeriodBuffer.handleFaceAbsent(now, bodyDetected, writingActivity)
  }
  ```

- [ ] **Step 3: analyze()의 얼굴-감지 분기에 유예 로직 추가**

  `analyze()` 122번 줄 `val landmarks = result.faceLandmarks()[0]` 바로 위에 추가:
  ```kotlin
  // 얼굴 재획득 유예: 3프레임+ 부재 후 재검출 시 ~500ms 동안 pitch/yaw 판단 억제
  if (consecutiveAbsentFrames >= 3) {
      reacquisitionGraceRemaining = REACQUISITION_GRACE_FRAMES
  }
  consecutiveAbsentFrames = 0
  if (reacquisitionGraceRemaining > 0) reacquisitionGraceRemaining--
  val inReacquisitionGrace = reacquisitionGraceRemaining > 0
  ```

- [ ] **Step 4: determineState() 호출 전 유효 입력값 게이팅**

  `GazeAnalyzer.kt` 274번 줄 `var state = determineState(` 바로 위에 추가:
  ```kotlin
  // 재획득 유예 중이면 pitch/yaw 기반 DISTRACTED 입력을 0/false로 오버라이드
  val effectivePitchDevUp = if (inReacquisitionGrace) 0f else pitchDevUp
  val effectiveYawDistracted = if (inReacquisitionGrace) false else yawSustainedDistracted
  ```

  그리고 `determineState()` 호출 파라미터 교체:
  ```kotlin
  // Before
  var state = determineState(
      ...
      pitchDevUp = pitchDevUp,
      yawDistracted = yawSustainedDistracted
  )

  // After
  var state = determineState(
      ...
      pitchDevUp = effectivePitchDevUp,
      yawDistracted = effectiveYawDistracted
  )
  ```

- [ ] **Step 5: reset()에 신규 변수 초기화 추가**

  `reset()` 함수 (568번 줄) 내 `yawOverThresholdStartMs = 0L` 줄 뒤에 추가:
  ```kotlin
  consecutiveAbsentFrames = 0
  reacquisitionGraceRemaining = 0
  ```

- [ ] **Step 6: 빌드 확인**

  ```bash
  ./gradlew :app:compileDebugKotlin
  ```
  Expected: BUILD SUCCESSFUL.

- [ ] **Step 7: 커밋**

  ```bash
  git add app/src/main/java/com/study/clock/concentration/analyzer/GazeAnalyzer.kt
  git commit -m "fix(concentration): 얼굴 재획득 유예 게이트 — 재검출 직후 500ms pitch/yaw DISTRACTED 억제"
  ```

---

## Task 3: engagementQuality 자세 패널티 기준점 교체

필기 자세 baseline(`focusBaseline.pitch`) 대비 위를 볼 때만 pitch 패널티를 부과하도록 변경한다. 기존 캘리브레이션 기준(`relPitch > 0`)은 고개 숙여 쓰는 아이의 정상 자세도 패널티를 줬다.

**Files:**
- Modify: `app/src/main/java/com/study/clock/concentration/analyzer/GazeAnalyzer.kt`

- [ ] **Step 1: `computeEngagementQuality` 시그니처에 `pitchDevUp` 파라미터 추가**

  809번 줄 함수 시그니처:
  ```kotlin
  // Before
  private fun computeEngagementQuality(
      sigma: Float,
      saccadeRate: Float,
      relYaw: Float,
      relPitch: Float,
      writingQuality: Float,
      blinkRate: Float,
      writingActivity: Float = 0f
  ): Float {

  // After
  private fun computeEngagementQuality(
      sigma: Float,
      saccadeRate: Float,
      relYaw: Float,
      relPitch: Float,
      pitchDevUp: Float,
      writingQuality: Float,
      blinkRate: Float,
      writingActivity: Float = 0f
  ): Float {
  ```

- [ ] **Step 2: 함수 내부 `poseDev` 계산식 교체**

  823번 줄:
  ```kotlin
  // Before
  val poseDev = (yawPenalty + relPitch.coerceAtLeast(0f) / PITCH_LOOKING_PHONE_THRESHOLD) / 2f

  // After
  val poseDev = (yawPenalty + pitchDevUp.coerceAtLeast(0f) / PITCH_LOOKING_PHONE_THRESHOLD) / 2f
  ```

- [ ] **Step 3: 호출부에 `pitchDevUp` 인수 추가**

  328번 줄 `computeEngagementQuality` 호출:
  ```kotlin
  // Before
  val engagementQuality = computeEngagementQuality(
      sigma = normalizedSigma,
      saccadeRate = saccadeRate,
      relYaw = relativeYaw,
      relPitch = relativePitch,
      writingQuality = writingQuality,
      blinkRate = blinkRate,
      writingActivity = writingActivity
  )

  // After
  val engagementQuality = computeEngagementQuality(
      sigma = normalizedSigma,
      saccadeRate = saccadeRate,
      relYaw = relativeYaw,
      relPitch = relativePitch,
      pitchDevUp = effectivePitchDevUp,
      writingQuality = writingQuality,
      blinkRate = blinkRate,
      writingActivity = writingActivity
  )
  ```

  > **Note:** `effectivePitchDevUp`은 Task 2에서 정의한 유예-게이팅된 값. 재획득 직후 pitch 스파이크가 engagementQuality에도 패널티를 주지 않도록 보호. baseline 미준비 시 0f 폴백 — 기존 동작과 동일.

- [ ] **Step 4: 빌드 확인**

  ```bash
  ./gradlew :app:compileDebugKotlin
  ```
  Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: 커밋**

  ```bash
  git add app/src/main/java/com/study/clock/concentration/analyzer/GazeAnalyzer.kt
  git commit -m "fix(concentration): engagementQuality pitch 패널티를 focusBaseline 기준으로 교체"
  ```

---

## Task 4: 오프라인 검증

- [ ] **Step 1: 오늘(20260611) 데이터 재실행**

  ```bash
  python concentration_replay.py --folder "C:/Users/Hoon_DT/Downloads/gaze_selected_1781185176901/20260611"
  ```
  Expected: 전체 DISTRACTED 비율 12.3% → 유의미하게 감소 (목표 < 8%), ABSENT 비율 감소.

- [ ] **Step 2: 어제(20260610) 데이터 회귀 확인**

  ```bash
  python concentration_replay.py --folder "C:/Users/Hoon_DT/Downloads/20260610"
  ```
  Expected: 평균 점수 ±3점 이내 유지. DISTRACTED 비율 증가 없음.

- [ ] **Step 3: session_192346 frame 749 구간 확인**

  `_analyze_frames.py` 재실행:
  ```bash
  python _analyze_frames.py
  ```
  Expected: frame 749 주변 DISTRACTED 프레임 감소. 동일 구간 ABSENT 버스트 축소.
