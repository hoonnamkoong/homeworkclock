# 집중도 점수 정확도 개선 — Phase 3 설계 스펙

**날짜:** 2026-06-10  
**브랜치:** feat/concentration-data-tuning  
**관련 문서:** docs/fixme_list.md

---

## 배경

2026-06-10 두 세션(session_152654, session_162327)의 프레임별 신호 데이터를 분석한 결과, 정성 평가와 알고리즘 점수가 다음 세 가지 원인으로 불일치한다:

1. **EAR 왜곡 → 허위 깜빡임 폭증** — 고개 숙임 시 MediaPipe 랜드마크 왜곡으로 blinkRate 118/min 발생, engagement 점수 지속 감점
2. **독서 중 DISTRACTED 오판** — 자연스러운 좌우 독서 시선(yaw std=14.1°)이 DISTRACT_YAW_DEV(23°) 초과 → DISTRACTED 64/201 프레임
3. **끄덕임 없는 초기 졸음 미감지** — saccade 소멸(0.241→0.009) + MAR 4배 상승(0.065→0.241)인데도 THINKING으로 분류, DROWSY 미발화

문제 3(FocusBaseline 초기 공백)은 세션 초반 수십 프레임에만 영향이 한정되어 현행 유지.

---

## 문제 1: EAR 왜곡 → 허위 깜빡임

### 근본 원인

고개를 깊이 숙이면 카메라가 아래에서 위로 올려보는 각도가 되어 MediaPipe가 눈꺼풀 랜드마크를 왜곡 추적한다. EAR이 실제로 눈이 열려 있음에도 0.089까지 내려가고, earBlinkThreshold 근처에서 노이즈로 요동치며 200ms마다 "깜빡임"으로 카운트된다. 결과적으로 blinkRate가 생리적 불가능 수준(118/min)에 달해 `computeEngagementQuality`의 blink 컴포넌트가 최소값(0.2)에 고착된다.

### 설계

**변경 파일:** `GazeAnalyzer.kt`

#### B — EAR 반등 확인 (핵심)

눈이 다시 열릴 때만 깜빡임으로 인정. EAR이 낮게 고착된 경우(두위 왜곡) 처음 한 번 이후 재카운트 없음.

```kotlin
// 새 필드
private var wasEyeOpen = true

// 기존 깜빡임 감지 대체
if (!isClosed) wasEyeOpen = true
if (isClosed && wasEyeOpen && (now - lastBlinkTimestamp > 200)) {
    blinkCount++
    lastBlinkTimestamp = now
    blinkTimestamps.add(now)
    wasEyeOpen = false
}
```

#### A — Pitch 게이트 (추가 레이어)

`-20°` 이하(깊은 숙임, EAR 신뢰 불가) 구간에서는 아예 깜빡임 감지 중단.

```kotlin
val headBowed = pitch < BLINK_SUPPRESS_PITCH  // -20f

if (!isClosed) wasEyeOpen = true
if (isClosed && wasEyeOpen && !headBowed && (now - lastBlinkTimestamp > 200)) { ... }
```

#### C — 점수 레벨 캡 (안전망)

`computeEngagementQuality` 내 blinkRate 입력을 생리적 최대치로 클램프.

```kotlin
val cappedBlinkRate = blinkRate.coerceAtMost(40f)
val blink = if (cappedBlinkRate <= 20f) 1f
            else (1f - (cappedBlinkRate - 20f) / 30f).coerceIn(0.2f, 1f)
```

**상수 추가 (GazeAnalyzer companion object):**
```kotlin
private const val BLINK_SUPPRESS_PITCH = -20f
```

`reset()`에 `wasEyeOpen = true` 추가.  
`blinkRate` 캡(C)은 `computeEngagementQuality` 내부에 적용하며, `cappedBlinkRate`는 blink 컴포넌트 계산에만 사용(다른 로직에는 원본 blinkRate 유지).

---

## 문제 2: 독서 중 DISTRACTED 오판

### 근본 원인

현재 `DISTRACT_YAW_DEV = 23°` 임계값이 자연스러운 독서 시선 범위(yaw std=14.1°)에 비해 너무 좁다. 교재를 좌우로 읽을 때 머리가 천천히 25~30°로 돌아가면 `isYawChangeSudden`(500ms 내 3°+ 급변 검사)에 잡히지 않고 그대로 DISTRACTED로 처리된다.

### 설계

**변경 파일:** `ConcentrationRules.kt`, `GazeAnalyzer.kt`

#### A — 임계값 상향

```kotlin
// ConcentrationRules.kt
const val DISTRACT_YAW_DEV = 28f  // 기존 23f
```

#### B — Yaw 지속 시간 게이트

yaw가 임계를 초과해도 2초 이상 지속될 때만 DISTRACTED 발화. 독서 중 순간 피크와 실제 옆보기를 구분.

```kotlin
// GazeAnalyzer.kt — 새 필드
private var yawOverThresholdStartMs = 0L

// analyze() 내 determineState() 호출 직전
val rawYawDistracted = ConcentrationRules.isYawDistracted(yawDevAbs) && !isYawChangeSudden
if (rawYawDistracted) {
    if (yawOverThresholdStartMs == 0L) yawOverThresholdStartMs = now
} else {
    yawOverThresholdStartMs = 0L
}
val yawSustainedDistracted = rawYawDistracted &&
    (now - yawOverThresholdStartMs >= YAW_SUSTAIN_MS)

// determineState()에 yawDistracted 파라미터로 yawSustainedDistracted 주입
// (함수 시그니처에 yawDistracted: Boolean 추가, 내부 계산 제거)
```

**상수 추가:**
```kotlin
private const val YAW_SUSTAIN_MS = 2000L
```

`reset()`에 `yawOverThresholdStartMs = 0L` 추가.

#### 부가 — 필기 중 yaw pose 감점 억제 (optional)

`computeEngagementQuality`에 `writingActivity` 파라미터 추가:

```kotlin
val yawPenalty = if (writingActivity >= ConcentrationRules.WRITING_MIN) 0f
                 else abs(relYaw) / YAW_DISTRACTED_THRESHOLD
val poseDev = (yawPenalty + relPitch.coerceAtLeast(0f) / PITCH_LOOKING_PHONE_THRESHOLD) / 2f
```

750~800 구간처럼 필기 중 고개가 기울어서 발생하는 pose 감점 해소.

---

## 문제 4: 끄덕임 없는 초기 졸음 미감지

### 근본 원인

현재 DROWSY 감지는 두 경로뿐이다: (1) NodDetector — 끄덕임 3회+ 필요, (2) DrowsinessTracker — PERCLOS ≥ 80%(60초) + 머리 정지. 관찰된 졸음 패턴은 끄덕임 없고(경로 1 미발화), EAR = 0.346으로 눈이 열려 있어 PERCLOS 미달(경로 2 미발화)이다. 대신 saccade가 0.241 → 0.009로 사실상 소멸하고 MAR이 4배 상승했는데, 현재 알고리즘은 이를 THINKING으로 처리한다.

### 설계

**변경 파일:** `GazeAnalyzer.kt`

새 내부 클래스 `LightDrowsinessTracker` 추가:

```kotlin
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
        const val HIGH_MAR_THRESHOLD = 0.20f        // 실측 집중 0.065 / 졸음 0.241 사이
        const val BOTH_SUSTAIN_MS = 90_000L         // 두 조건 동시 90초 연속
    }
}
```

`analyze()` 내 기존 DrowsinessTracker 호출 직후:

```kotlin
private val lightDrowsinessTracker = LightDrowsinessTracker()

// analyze() 내:
if (drowsinessTracker.update(now, isClosed, stillEnough, awakeSignal)) state = "DROWSY"
if (lightDrowsinessTracker.update(now, saccadeRate, mar, stillEnough, awakeSignal)) state = "DROWSY"
```

`reset()`에 `lightDrowsinessTracker.reset()` 추가.

**동작:** 두 조건(saccade 소멸 + MAR 상승)이 90초 연속 동시 충족될 때만 THINKING → DROWSY 재분류. 필기 시작 시 즉시 해제. 한쪽 조건이라도 끊기면 타이머 리셋.

**알려진 부작용:** 입 벌리고 어려운 내용을 한 곳 응시하며 읽는 집중 독서를 DROWSY로 오판 가능. 보수적 임계값(saccade < 0.005, 90초)으로 최소화했으나, 졸음 세션 데이터가 현재 1개이므로 실기기 검증 후 임계 재조정 예정.

---

## 변경 파일 요약

| 파일 | 변경 내용 |
|------|---------|
| `ConcentrationRules.kt` | `DISTRACT_YAW_DEV` 23f → 28f |
| `GazeAnalyzer.kt` | `wasEyeOpen`, `yawOverThresholdStartMs`, `BLINK_SUPPRESS_PITCH`, `YAW_SUSTAIN_MS` 추가; `LightDrowsinessTracker` 내부 클래스 추가; `determineState()` 시그니처 수정; `computeEngagementQuality()` blinkRate 캡 + (optional) writingActivity 파라미터 추가; `reset()` 업데이트 |

---

## 검증 기준

| 항목 | 기준 |
|------|------|
| 고개 숙임 필기 구간 blinkRate | 40/min 이하로 수렴 |
| 독서 중 자연스러운 좌우 시선(yaw 14°) | DISTRACTED 비율 < 10% |
| 실제 딴짓(yaw 30°+ 3초 지속) | DISTRACTED 정상 감지 |
| 졸음 의심 구간(saccade≈0, MAR↑, 90초+) | DROWSY 발화 확인 |
| 집중 독서 중 DROWSY 오탐 | 기존 대비 증가 없음 |

---

## 현행 유지 항목

- **문제 3 (FocusBaseline 초기 공백)**: 영향 범위가 세션 시작 후 수십 프레임에 한정, 현행 보수적 접근 유지
- **끄덕임 없는 졸음 임계**: 데이터 1개 세션 기준이므로 실기기 검증 후 재조정
