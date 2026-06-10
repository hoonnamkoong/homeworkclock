# 집중도 점수 정확도 개선 Phase 3 구현 계획

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 고개 숙임 허위 깜빡임, 독서 중 DISTRACTED 오판, 끄덕임 없는 초기 졸음 미감지 세 문제를 수정해 집중도 점수 왜곡을 줄인다.

**Architecture:** ConcentrationRules.kt는 순수 함수 임계값 변경만 담당. GazeAnalyzer.kt에 세 가지 변경을 순서대로 적용한다: (1) blink 감지에 반등확인+pitch게이트+rate캡, (2) yaw DISTRACTED에 2초 지속 게이트, (3) LightDrowsinessTracker 새 내부 클래스.

**Tech Stack:** Kotlin, JUnit4 (단위 테스트), Gradle (`.\gradlew.bat`)

---

## 변경 파일

| 파일 | 역할 |
|------|------|
| `app/src/main/java/com/study/clock/concentration/analyzer/ConcentrationRules.kt` | `DISTRACT_YAW_DEV` 임계값 변경 |
| `app/src/main/java/com/study/clock/concentration/analyzer/GazeAnalyzer.kt` | blink 로직, yaw 지속 게이트, LightDrowsinessTracker 추가 |
| `app/src/test/java/com/study/clock/concentration/analyzer/ConcentrationRulesTest.kt` | 변경된 임계값에 맞춰 테스트 업데이트 |

---

## Task 1: DISTRACT_YAW_DEV 임계값 23° → 28° + 경계 테스트

**Files:**
- Modify: `app/src/main/java/com/study/clock/concentration/analyzer/ConcentrationRules.kt:70`
- Modify: `app/src/test/java/com/study/clock/concentration/analyzer/ConcentrationRulesTest.kt`

- [ ] **Step 1: 경계 동작 확인용 실패 테스트 작성**

`ConcentrationRulesTest.kt`의 기존 테스트 마지막에 추가:

```kotlin
@Test fun yaw_at_25_is_not_distracted_with_new_threshold() {
    // 23° 구 임계에서는 DISTRACTED였으나 28° 신 임계에서는 집중으로 봐야 함
    assertFalse(ConcentrationRules.isYawDistracted(yawDevAbs = 25f))
}

@Test fun yaw_at_30_is_still_distracted() {
    assertTrue(ConcentrationRules.isYawDistracted(yawDevAbs = 30f))
}
```

- [ ] **Step 2: 테스트 실행 — `yaw_at_25_is_not_distracted_with_new_threshold` 실패 확인**

```
.\gradlew.bat testDebugUnitTest --tests "com.study.clock.concentration.analyzer.ConcentrationRulesTest.yaw_at_25_is_not_distracted_with_new_threshold"
```

Expected: FAIL (`25f > 23f` 이므로 현재는 true 반환)

- [ ] **Step 3: ConcentrationRules.kt 임계값 변경**

```kotlin
// 기존 (line 70)
const val DISTRACT_YAW_DEV = 23f

// 변경
const val DISTRACT_YAW_DEV = 28f
```

- [ ] **Step 4: 전체 ConcentrationRules 테스트 통과 확인**

```
.\gradlew.bat testDebugUnitTest --tests "com.study.clock.concentration.analyzer.ConcentrationRulesTest"
```

Expected: ALL PASS (기존 35f 테스트도 28f < 35f이므로 통과)

- [ ] **Step 5: 커밋**

```
git add app/src/main/java/com/study/clock/concentration/analyzer/ConcentrationRules.kt
git add app/src/test/java/com/study/clock/concentration/analyzer/ConcentrationRulesTest.kt
git commit -m "fix(concentration): yaw 딴짓 임계 23°→28° — 독서 중 자연 시선 오판 완화"
```

---

## Task 2: EAR 반등 확인 (wasEyeOpen) + Pitch 게이트

**Files:**
- Modify: `app/src/main/java/com/study/clock/concentration/analyzer/GazeAnalyzer.kt`

- [ ] **Step 1: `wasEyeOpen` 필드 추가 및 blink 감지 로직 교체**

`GazeAnalyzer.kt`의 `// --- EAR / PERCLOS ---` 블록(line 39~44) 아래에 필드 추가:

```kotlin
private var wasEyeOpen = true
```

`companion object`의 상수 블록(line 1083 이하)에 추가:

```kotlin
private const val BLINK_SUPPRESS_PITCH = -20f  // 이 이하(깊은 숙임)에서는 EAR 신뢰 불가
```

기존 깜빡임 감지 블록(line 151-156) 교체:

```kotlin
// 기존
if (isClosed && (now - lastBlinkTimestamp > 200)) {
    blinkCount++
    lastBlinkTimestamp = now
    blinkTimestamps.add(now)
}

// 변경
val headBowed = pitch < BLINK_SUPPRESS_PITCH
if (!isClosed) wasEyeOpen = true
if (isClosed && wasEyeOpen && !headBowed && (now - lastBlinkTimestamp > 200)) {
    blinkCount++
    lastBlinkTimestamp = now
    blinkTimestamps.add(now)
    wasEyeOpen = false
}
```

- [ ] **Step 2: `reset()` 업데이트 (line 544 근처)**

`reset()` 함수 내 `eyeClosedStartTime = 0L` 바로 아래에 추가:

```kotlin
wasEyeOpen = true
```

- [ ] **Step 3: 빌드 확인**

```
.\gradlew.bat assembleDebug
```

Expected: BUILD SUCCESSFUL

- [ ] **Step 4: 커밋**

```
git add app/src/main/java/com/study/clock/concentration/analyzer/GazeAnalyzer.kt
git commit -m "fix(concentration): EAR 반등 확인 + pitch 게이트 — 고개 숙임 허위 깜빡임 차단"
```

---

## Task 3: blinkRate 점수 레벨 캡 (40/min)

**Files:**
- Modify: `app/src/main/java/com/study/clock/concentration/analyzer/GazeAnalyzer.kt`

- [ ] **Step 1: `computeEngagementQuality` 내 blink 계산 수정 (line 799)**

```kotlin
// 기존 (line 799)
val blink = if (blinkRate <= 20f) 1f else (1f - (blinkRate - 20f) / 30f).coerceIn(0.2f, 1f)

// 변경
val cappedBlinkRate = blinkRate.coerceAtMost(40f)
val blink = if (cappedBlinkRate <= 20f) 1f else (1f - (cappedBlinkRate - 20f) / 30f).coerceIn(0.2f, 1f)
```

- [ ] **Step 2: 빌드 확인**

```
.\gradlew.bat assembleDebug
```

Expected: BUILD SUCCESSFUL

- [ ] **Step 3: 커밋**

```
git add app/src/main/java/com/study/clock/concentration/analyzer/GazeAnalyzer.kt
git commit -m "fix(concentration): blinkRate 40/min 캡 — 허위 깜빡임 폭증 시 최대 손실 제한"
```

---

## Task 4: Yaw DISTRACTED 2초 지속 게이트

**Files:**
- Modify: `app/src/main/java/com/study/clock/concentration/analyzer/GazeAnalyzer.kt`

- [ ] **Step 1: 필드 및 상수 추가**

`// --- 일시적 눈 감김(깜빡임) 필터 필드 ---` 블록(line 56~58) 아래에 추가:

```kotlin
private var yawOverThresholdStartMs = 0L
```

`companion object` 상수 블록에 추가:

```kotlin
private const val YAW_SUSTAIN_MS = 2000L  // yaw 초과가 이 이상 연속될 때만 DISTRACTED 발화
```

- [ ] **Step 2: `analyze()` 내 `pitchDevUp`/`yawDevAbs` 계산 블록 수정**

현재 line 250-266 구간에서 `determineState()` 호출 직전에 아래 코드 추가. 기존 `yawDevAbs` 계산 바로 아래:

```kotlin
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
```

- [ ] **Step 3: `determineState()` 시그니처에 `yawDistracted` 파라미터 추가**

`determineState()` 함수 시그니처(line 334) 수정:

```kotlin
// 기존
private fun determineState(
    saccadeRate: Float,
    sigma: Float,
    yaw: Float,
    pitch: Float,
    writingActivity: Float,
    isPitchChangeSudden: Boolean = false,
    isYawChangeSudden: Boolean = false,
    nodCount: Int = 0,
    earOpen: Boolean = false,
    isTalking: Boolean = false,
    pitchDevUp: Float = 0f,
    yawDevAbs: Float = 0f
): String {

// 변경 (isYawChangeSudden 제거, yawDistracted 추가)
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
```

`determineState()` 내부 yaw 딴짓 판정 블록(line 376) 수정:

```kotlin
// 기존
val pitchDistracted = ConcentrationRules.isPitchDistracted(pitchDevUp) && !isPitchChangeSudden
val yawDistracted = ConcentrationRules.isYawDistracted(yawDevAbs) && !isYawChangeSudden
if (pitchDistracted || yawDistracted) {

// 변경 (yawDistracted는 이미 파라미터로 받음)
val pitchDistracted = ConcentrationRules.isPitchDistracted(pitchDevUp) && !isPitchChangeSudden
if (pitchDistracted || yawDistracted) {
```

- [ ] **Step 4: `analyze()` 내 `determineState()` 호출부 수정**

기존 호출(line 253-266)에서 `isYawChangeSudden` 제거하고 `yawDistracted` 추가:

```kotlin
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
    pitchDevUp = pitchDevUp,
    yawDistracted = yawSustainedDistracted
)
```

- [ ] **Step 5: `reset()` 업데이트**

`reset()` 내 `yawOverThresholdStartMs = 0L` 추가 (`eyeClosedStartTime = 0L` 아래):

```kotlin
yawOverThresholdStartMs = 0L
```

- [ ] **Step 6: 빌드 확인**

```
.\gradlew.bat assembleDebug
```

Expected: BUILD SUCCESSFUL

- [ ] **Step 7: 커밋**

```
git add app/src/main/java/com/study/clock/concentration/analyzer/GazeAnalyzer.kt
git commit -m "fix(concentration): yaw DISTRACTED 2초 지속 게이트 — 독서 중 순간 피크 오판 제거"
```

---

## Task 5: LightDrowsinessTracker — 끄덕임 없는 초기 졸음 감지

**Files:**
- Modify: `app/src/main/java/com/study/clock/concentration/analyzer/GazeAnalyzer.kt`

- [ ] **Step 1: `lightDrowsinessTracker` 인스턴스 필드 추가**

기존 `private val drowsinessTracker = DrowsinessTracker()` (line 77) 바로 아래:

```kotlin
private val lightDrowsinessTracker = LightDrowsinessTracker()
```

- [ ] **Step 2: `analyze()` 내 기존 drowsinessTracker 호출 직후에 추가**

현재 line 286-288:
```kotlin
if (drowsinessTracker.update(now, isClosed, stillEnough, awakeSignal)) {
    state = "DROWSY"
}
```

그 바로 아래 추가:
```kotlin
if (lightDrowsinessTracker.update(now, saccadeRate, mar, stillEnough, awakeSignal)) {
    state = "DROWSY"
}
```

- [ ] **Step 3: `reset()` 업데이트**

`drowsinessTracker.reset()` 줄(line 559) 바로 아래:

```kotlin
lightDrowsinessTracker.reset()
```

- [ ] **Step 4: `LightDrowsinessTracker` 내부 클래스 추가**

`DrowsinessTracker` 클래스 닫는 `}` (line 1076) 바로 아래, `companion object` 시작 전에 추가:

```kotlin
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
```

- [ ] **Step 5: 전체 빌드 + 테스트 확인**

```
.\gradlew.bat testDebugUnitTest --tests "com.study.clock.concentration.analyzer.ConcentrationRulesTest"
```

Expected: ALL PASS

```
.\gradlew.bat assembleDebug
```

Expected: BUILD SUCCESSFUL

- [ ] **Step 6: 커밋**

```
git add app/src/main/java/com/study/clock/concentration/analyzer/GazeAnalyzer.kt
git commit -m "feat(concentration): LightDrowsinessTracker — saccade+MAR 90초 지속으로 초기 졸음 감지"
```

---

## Task 6: (Optional) 필기 중 yaw pose 감점 억제

필기 중 고개 기울임(yaw 편위)으로 인한 `engagementQuality` pose 감점을 억제한다.  
750~800 구간처럼 `writingActivity=1.0`인데 고개가 옆을 향해 점수가 깎이는 케이스 해소.

**Files:**
- Modify: `app/src/main/java/com/study/clock/concentration/analyzer/GazeAnalyzer.kt`

- [ ] **Step 1: `computeEngagementQuality` 시그니처에 `writingActivity` 추가**

```kotlin
// 기존
private fun computeEngagementQuality(
    sigma: Float,
    saccadeRate: Float,
    relYaw: Float,
    relPitch: Float,
    writingQuality: Float,
    blinkRate: Float
): Float {

// 변경
private fun computeEngagementQuality(
    sigma: Float,
    saccadeRate: Float,
    relYaw: Float,
    relPitch: Float,
    writingQuality: Float,
    blinkRate: Float,
    writingActivity: Float = 0f
): Float {
```

- [ ] **Step 2: `computeEngagementQuality` 내 poseDev 계산 수정 (line 793)**

```kotlin
// 기존
val poseDev = ((abs(relYaw) / YAW_DISTRACTED_THRESHOLD) +
               (relPitch.coerceAtLeast(0f) / PITCH_LOOKING_PHONE_THRESHOLD)) / 2f

// 변경: 필기 중이면 yaw 패널티 0
val yawPenalty = if (writingActivity >= ConcentrationRules.WRITING_MIN) 0f
                 else abs(relYaw) / YAW_DISTRACTED_THRESHOLD
val poseDev = (yawPenalty + relPitch.coerceAtLeast(0f) / PITCH_LOOKING_PHONE_THRESHOLD) / 2f
```

- [ ] **Step 3: `analyze()` 내 `computeEngagementQuality` 호출부 수정 (line 304-311)**

```kotlin
val engagementQuality = computeEngagementQuality(
    sigma = normalizedSigma,
    saccadeRate = saccadeRate,
    relYaw = relativeYaw,
    relPitch = relativePitch,
    writingQuality = writingQuality,
    blinkRate = blinkRate,
    writingActivity = writingActivity
)
```

- [ ] **Step 4: 빌드 확인**

```
.\gradlew.bat assembleDebug
```

Expected: BUILD SUCCESSFUL

- [ ] **Step 5: 커밋**

```
git add app/src/main/java/com/study/clock/concentration/analyzer/GazeAnalyzer.kt
git commit -m "fix(concentration): 필기 중 yaw pose 감점 억제 — 기울여 쓸 때 점수 하락 완화"
```

---

## 검증

모든 Task 완료 후:

```
.\gradlew.bat testDebugUnitTest
```

Expected: 기존 11개 + 신규 2개 = 총 13개 이상 PASS

```
.\gradlew.bat assembleDebug
```

Expected: BUILD SUCCESSFUL, APK 생성 확인
