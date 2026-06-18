# 월 리포트 + 데이터 정비 설계

**날짜:** 2026-06-18  
**상태:** 승인됨

---

## 개요

두 가지 독립적인 작업을 포함한다.

1. **데이터 정비** — DB 스키마 확장, 상태별 시간 집계 버그 수정, 1년 보관 한도 적용
2. **월 리포트 UI** — 집중도 탭 최하단 아코디언 카드. 월별 통계 미리보기 + AI 분석 프롬프트 복사 기능

---

## 1. 데이터 레이어 변경

### 1-1. ConcentrationRecord 스키마 확장

```kotlin
// 신규 컬럼 4개 추가 (기존 컬럼 유지)
val plannedSeconds: Long = 0L,      // 계획 시간 (task.totalSeconds)
val distractedSeconds: Long = 0L,   // 딴짓(DISTRACTED) 누적 초 — 기존 버그 수정
val drowsySeconds: Long = 0L,       // 졸음(DROWSY/FALLING_ASLEEP) 누적 초
val outOfFrameSeconds: Long = 0L,   // 자세이탈(OUT_OF_FRAME) 누적 초
```

- Room AutoMigration 사용: `@Database(autoMigrations = [AutoMigration(from=1, to=2)])`
- 신규 컬럼 모두 `DEFAULT 0` — 기존 데이터는 0으로 채워지며 "이전 버전 데이터" 표시로 처리

### 1-2. ViewModel 상태 추적 수정 (startTimerLoop)

기존 ABSENT/비ABSENT 2분기 → 5분기로 확장:

```
ABSENT                        → accumulatedAbsentSeconds++
DISTRACTED                    → accumulatedDistractedSeconds++
DROWSY, FALLING_ASLEEP        → accumulatedDrowsySeconds++
OUT_OF_FRAME                  → accumulatedOutOfFrameSeconds++
나머지 (FOCUSED 등)            → accumulatedFocusedSeconds++
```

`completeTask()` 에서 `plannedSeconds = task?.totalSeconds ?: 0L` 추가 저장.

### 1-3. 1년 보관 한도

```kotlin
// ConcentrationDao 추가
@Query("DELETE FROM concentration_records WHERE timestamp < :cutoff")
suspend fun deleteOlderThan(cutoff: Long)
```

- SettingsViewModel `init {}` 블록에서 1회 호출:
  ```kotlin
  viewModelScope.launch {
      val cutoff = System.currentTimeMillis() - 365L * 24 * 3600 * 1000
      concentrationDao.deleteOlderThan(cutoff)
  }
  ```

---

## 2. 월 리포트 UI

### 위치

`ConcentrationTab` LazyColumn의 마지막 `item {}` 으로 추가.  
기존 `RecordItem` 리스트 이후에 배치.

### 컴포저블 구조

```
ConcentrationTab (LazyColumn)
  ├── ConcentrationSettingsCard
  ├── ConditionDashboardCard
  ├── AnalysisChartCard
  ├── items { RecordItem... }
  └── MonthlyReportCard   ← 신규
```

### MonthlyReportCard 상태

```kotlin
// 호이스팅 위치: ConcentrationTab 내부
var isMonthlyExpanded by remember { mutableStateOf(false) }
var selectedMonth by remember { mutableStateOf(YearMonth.now()) }  // 기본: 이번달
var copyState by remember { mutableStateOf(CopyState.IDLE) }       // IDLE / COPIED
```

### 접힌 상태 (항상 노출)

```
┌──────────────────────────────────────────┐
│ 월 리포트        [2026년 6월 ▼]     [∨] │
│ 총 학습 12시간 42분 · 평균 집중도 78점    │
└──────────────────────────────────────────┘
```

- 월 드롭다운: 데이터 있는 달만 표시 (records에서 distinct YearMonth 추출), 최신순 정렬
- 해당 월 레코드 0건이면 핵심 수치 대신 "이 달에 기록된 학습이 없습니다" 표시

### 펼친 상태

**통계 카드 2×2 그리드:**

| 카드 | 표시 내용 |
|---|---|
| 과목별 | 과목명 + 평균 점수, 최고/최저 과목 강조 |
| 시간대별 | 오전/오후/저녁/심야 평균 점수, 최고 시간대 강조 |
| 목표 달성률 | 계획 총합 vs 실제 총합, 달성률 % — `plannedSeconds=0`이면 "이전 버전 데이터" |
| 딴짓·졸음 | 딴짓 N분, 졸음 N분, 자리이탈 N분 |

**복사 버튼:**

```
[ AI에게 분석 의뢰하기 — 클립보드 복사 ]
```

- 복사 완료 후 1.5초간 "✓ 복사됨"으로 변경
- 분리 필요 시: 아래 참고

---

## 3. 프롬프트 생성 로직

### 3-1. 텍스트 조립 순서

```
[지시 블록] + "\n\n" + [데이터 블록]
```

전체 `fullText = instructionBlock + dataBlock`

### 3-2. 지시 블록 (고정)

```
당신은 학습 습관 전문 코치입니다. 아래는 한 학생의 [N]월 실제 학습 데이터입니다.
다음 항목을 분석해 주세요:

1. 과목별 집중도 현황 및 취약 과목
2. 공부 시간대 패턴 (오전/오후/저녁/심야별 집중도 차이)
3. 목표 시간 대비 실제 수행 정확도
4. 딴짓·졸음·자리이탈 패턴 (언제, 어느 과목에서 많이 발생하는지)
5. 세션 길이와 집중도의 상관관계
6. 요일별 학습 패턴
7. 이번 달 가장 잘한 점 1가지, 개선이 가장 시급한 점 1가지
8. 다음 달을 위한 구체적 실천 제안 3가지

분석은 데이터에 근거해 구체적으로 작성하고,
항목별로 현황 → 해석 → 제안 순서로 서술해 주세요.

=== [N]년 [M]월 학습 데이터 ===
```

### 3-3. 데이터 블록 구성

```
[요약]
총 세션 수: N회
총 학습시간: H시간 M분
평균 집중도: N점
목표 달성률: N% (계획 N분 / 실제 N분)  ← plannedSeconds=0이면 이 줄 생략

[세션별 상세]
날짜       | 시작  | 과목 | 계획(분) | 실제(분) | 집중(분) | 딴짓(분) | 졸음(분) | 이탈(분) | 점수
2026-06-01 | 15:30 | 수학 |   30   |   29   |   22  |    4  |    2  |    1  |  74
...

[과목 집계]
수학: N세션, 총N분, 평균N점, 딴짓N분, 졸음N분

[시간대별 집계]
오전(06-12): N세션, 평균N점
오후(12-18): N세션, 평균N점
저녁(18-22): N세션, 평균N점
심야(22-06): N세션, 평균N점

[요일별 집계]
월: N세션, 평균N점 | 화: ... | ...

[집중도 저점 구간 (30초 단위 추정)]
날짜 과목 세션에서: N분~N분 구간 저점(N점), ...
```

**집중도 저점 구간 탐지 로직:**  
`chartData` JSON 파싱 → 연속 `score < 45`(또는 `-1` 제외) 구간을 시작/끝 분으로 묶어 표현.  
구간이 없으면 해당 세션은 "[집중도 저점 구간]" 항목에서 생략.

### 3-4. 분리 기준 및 안내

```kotlin
const val SPLIT_THRESHOLD = 19_000  // 자

if (fullText.length <= SPLIT_THRESHOLD) {
    // 단일 복사
} else {
    // 2개로 분리: part1 = 지시 블록 + 요약 + 세션별 상세
    //             part2 = 과목 집계 + 시간대 + 요일 + 저점 구간
}
```

**분리 시 버튼 UI:**

```
이 달 데이터가 길어 2회에 나눠 입력해야 합니다.
AI 채팅창에 아래 순서로 붙여넣기 하세요.

[ 1부 복사하기 ]   [ 2부 복사하기 ]
```

1부 텍스트 앞에 `"[1/2] 먼저 이 메시지를 붙여넣고 분석을 기다린 후, [2/2]를 이어서 붙여넣어 주세요."` 안내 문구 포함.  
2부 텍스트 앞에 `"[2/2] 앞서 공유한 학습 데이터의 나머지 부분입니다. 앞 데이터와 합쳐서 분석을 완성해 주세요."` 포함.

---

## 4. 데이터 흐름 요약

```
ConcentrationDao.getRecordsByDateRange(monthStart, monthEnd)
    → monthRecords: List<ConcentrationRecord>
    → MonthlyReportViewModel (or inline in ConcentrationTab)
        ├── summaryStats: 총시간, 평균점수, 달성률
        ├── subjectStats: Map<subject, SubjectStat>
        ├── hourlyStats:  Map<hourBucket, HourlyStat>
        ├── weekdayStats: Map<dayOfWeek, WeekdayStat>
        └── buildPromptText(): String  →  splitIfNeeded()
```

월 변경 시 `getRecordsByDateRange` 재호출 (remember(selectedMonth) 블록).

---

## 5. 구현 범위 외 (의도적 제외)

- 앱 내 AI 직접 호출 — 사용자가 선호 AI에 직접 붙여넣기
- chartData 원본 전체 포함 — 저점 구간 요약만 포함 (길이 관리)
- 푸시 알림 리마인더 — 이번 작업 범위 아님

---

## 6. 파일 변경 목록 (예상)

| 파일 | 변경 내용 |
|---|---|
| `ConcentrationRecord.kt` | 컬럼 4개 추가 |
| `HomeworkDatabase.kt` | version 2, AutoMigration 추가 |
| `ConcentrationDao.kt` | deleteOlderThan, getRecordsByDateRange 확인 |
| `SettingsViewModel.kt` | init에서 보관 한도 실행, 상태별 카운터 4개, completeTask에 신규 필드 |
| `MainScreen.kt` | MonthlyReportCard 추가, ConcentrationTab에 item 추가 |
| `MonthlyReportCard.kt` | 신규 파일 — 아코디언 UI + 통계 카드 + 복사 버튼 |
| `PromptBuilder.kt` | 신규 파일 — buildPromptText(), splitIfNeeded() 순수 함수 |
