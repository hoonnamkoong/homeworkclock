# Monthly Report + Data Cleanup Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** DB 스키마에 상태별 시간 컬럼 3개 추가·1년 보관 한도 적용, ViewModel 상태 추적 버그 수정, 집중도 탭 최하단에 월 리포트 아코디언 카드(통계 미리보기 + AI 분석 프롬프트 복사) 추가

**Architecture:** 데이터 레이어(Task 1-2) → 순수 유틸(Task 3) → UI(Task 4-5) 순서로 진행. PromptBuilder는 Android 의존성 없는 순수 함수로 격리해 단위 테스트 가능하게 함.

**Tech Stack:** Kotlin, Jetpack Compose, Room (SQLite migration), Coroutines/Flow, Gson (기존 사용 중), JUnit4 (기존 테스트 구조)

## Global Constraints

- minSdk 확인 불필요 — `java.time` 대신 `java.util.Calendar` 사용 (기존 코드 패턴 동일)
- Room DB 현재 version=2, `fallbackToDestructiveMigration()` 사용 중 — version=3으로 올리고 수동 Migration 추가해 기존 데이터 보존
- 기존 `distractedSeconds` 컬럼은 이미 DB에 있음 (값만 0으로 버그) — 스키마 추가 불필요, 값만 수정
- 신규 컬럼 3개: `plannedSeconds`, `drowsySeconds`, `outOfFrameSeconds` (모두 `INTEGER NOT NULL DEFAULT 0`)
- 패키지: `com.study.clock.*`, 기존 파일 구조 유지
- 모든 텍스트·라벨은 한국어

---

## 파일 맵

| 역할 | 파일 |
|---|---|
| DB 엔티티 | `app/src/main/java/com/study/clock/data/ConcentrationRecord.kt` |
| DB 버전·마이그레이션 | `app/src/main/java/com/study/clock/data/HomeworkDatabase.kt` |
| DAO | `app/src/main/java/com/study/clock/data/ConcentrationDao.kt` |
| ViewModel 상태 추적 | `app/src/main/java/com/study/clock/ui/screens/SettingsViewModel.kt` |
| 프롬프트 생성 유틸 (신규) | `app/src/main/java/com/study/clock/utils/PromptBuilder.kt` |
| 프롬프트 유틸 테스트 (신규) | `app/src/test/java/com/study/clock/utils/PromptBuilderTest.kt` |
| 월 리포트 카드 (신규) | `app/src/main/java/com/study/clock/ui/screens/MonthlyReportCard.kt` |
| 집중도 탭 진입점 | `app/src/main/java/com/study/clock/ui/screens/MainScreen.kt` |

---

## Task 1: DB 스키마 확장 + DAO 보관 한도 쿼리

**Files:**
- Modify: `app/src/main/java/com/study/clock/data/ConcentrationRecord.kt`
- Modify: `app/src/main/java/com/study/clock/data/HomeworkDatabase.kt`
- Modify: `app/src/main/java/com/study/clock/data/ConcentrationDao.kt`

**Interfaces:**
- Produces: `ConcentrationRecord`에 `plannedSeconds: Long`, `drowsySeconds: Long`, `outOfFrameSeconds: Long` 추가
- Produces: `ConcentrationDao.deleteOlderThan(cutoff: Long)`

- [ ] **Step 1: ConcentrationRecord에 컬럼 3개 추가**

`app/src/main/java/com/study/clock/data/ConcentrationRecord.kt` 전체를 아래로 교체:

```kotlin
package com.study.clock.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "concentration_records",
    indices = [Index(value = ["timestamp"]), Index(value = ["subject"])]
)
data class ConcentrationRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val subject: String,
    val category: String,
    val score: Int,
    val focusedSeconds: Long,
    val distractedSeconds: Long,
    val absentSeconds: Long,
    val chartData: String,
    @ColumnInfo(defaultValue = "0") val plannedSeconds: Long = 0L,
    @ColumnInfo(defaultValue = "0") val drowsySeconds: Long = 0L,
    @ColumnInfo(defaultValue = "0") val outOfFrameSeconds: Long = 0L
)
```

- [ ] **Step 2: HomeworkDatabase를 version 3으로 올리고 수동 Migration 추가**

`app/src/main/java/com/study/clock/data/HomeworkDatabase.kt` 전체를 아래로 교체:

```kotlin
package com.study.clock.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

private val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL(
            "ALTER TABLE concentration_records ADD COLUMN plannedSeconds INTEGER NOT NULL DEFAULT 0"
        )
        database.execSQL(
            "ALTER TABLE concentration_records ADD COLUMN drowsySeconds INTEGER NOT NULL DEFAULT 0"
        )
        database.execSQL(
            "ALTER TABLE concentration_records ADD COLUMN outOfFrameSeconds INTEGER NOT NULL DEFAULT 0"
        )
    }
}

@Database(entities = [ConcentrationRecord::class], version = 3, exportSchema = false)
abstract class HomeworkDatabase : RoomDatabase() {
    abstract fun concentrationDao(): ConcentrationDao

    companion object {
        @Volatile
        private var INSTANCE: HomeworkDatabase? = null

        fun getDatabase(context: Context): HomeworkDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    HomeworkDatabase::class.java,
                    "homework_database"
                )
                    .addMigrations(MIGRATION_2_3)
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
```

- [ ] **Step 3: ConcentrationDao에 deleteOlderThan 추가**

`app/src/main/java/com/study/clock/data/ConcentrationDao.kt` 전체를 아래로 교체:

```kotlin
package com.study.clock.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ConcentrationDao {
    @Insert
    suspend fun insertRecord(record: ConcentrationRecord)

    @Query("SELECT * FROM concentration_records ORDER BY timestamp DESC")
    fun getAllRecords(): Flow<List<ConcentrationRecord>>

    @Query("SELECT * FROM concentration_records WHERE subject = :subject ORDER BY timestamp DESC")
    fun getRecordsBySubject(subject: String): Flow<List<ConcentrationRecord>>

    @Query("SELECT * FROM concentration_records WHERE timestamp BETWEEN :startDate AND :endDate ORDER BY timestamp DESC")
    fun getRecordsByDateRange(startDate: Long, endDate: Long): Flow<List<ConcentrationRecord>>

    @Query("DELETE FROM concentration_records WHERE timestamp < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long)
}
```

- [ ] **Step 4: 커밋**

```bash
git add app/src/main/java/com/study/clock/data/ConcentrationRecord.kt
git add app/src/main/java/com/study/clock/data/HomeworkDatabase.kt
git add app/src/main/java/com/study/clock/data/ConcentrationDao.kt
git commit -m "feat(db): concentration_records 스키마 v3 — plannedSeconds/drowsySeconds/outOfFrameSeconds 추가, 1년 보관 DAO"
```

---

## Task 2: ViewModel 상태 추적 버그 수정 + 1년 보관 실행

**Files:**
- Modify: `app/src/main/java/com/study/clock/ui/screens/SettingsViewModel.kt`

**Interfaces:**
- Consumes: `ConcentrationDao.deleteOlderThan(cutoff: Long)` (Task 1)
- Consumes: `ConcentrationRecord(plannedSeconds, drowsySeconds, outOfFrameSeconds)` (Task 1)

- [ ] **Step 1: 변수 선언부에 카운터 3개 추가**

현재 코드 (line ~89):
```kotlin
var accumulatedAbsentSeconds = 0L
```
아래로 교체:
```kotlin
var accumulatedAbsentSeconds = 0L
var accumulatedDistractedSeconds = 0L
var accumulatedDrowsySeconds = 0L
var accumulatedOutOfFrameSeconds = 0L
```

- [ ] **Step 2: init 블록에 1년 보관 한도 실행 추가**

현재 `init` 블록:
```kotlin
init {
    viewModelScope.launch {
        val auth = com.google.firebase.auth.FirebaseAuth.getInstance()
        val uid = auth.currentUser?.uid
        if (uid != null) {
            repository.saveStudentId(uid)
        }
    }
}
```
아래로 교체:
```kotlin
init {
    viewModelScope.launch {
        val auth = com.google.firebase.auth.FirebaseAuth.getInstance()
        val uid = auth.currentUser?.uid
        if (uid != null) {
            repository.saveStudentId(uid)
        }
    }
    viewModelScope.launch {
        val cutoff = System.currentTimeMillis() - 365L * 24 * 3600 * 1000
        concentrationDao.deleteOlderThan(cutoff)
    }
}
```

- [ ] **Step 3: startTimerLoop의 상태 분기를 5분기로 교체**

현재 코드 (line ~244-250):
```kotlin
// 1초 단위로 착석/부재 판별 (ABSENT = 얼굴+몸통 미감지, 실제 자리 비움)
if (currentConcentrationState.value == "ABSENT") {
    accumulatedAbsentSeconds++
} else {
    accumulatedFocusedSeconds++
}
```
아래로 교체:
```kotlin
// 1초 단위 상태별 집계
when (currentConcentrationState.value) {
    "ABSENT"                      -> accumulatedAbsentSeconds++
    "DISTRACTED"                  -> accumulatedDistractedSeconds++
    "DROWSY", "FALLING_ASLEEP"    -> accumulatedDrowsySeconds++
    "OUT_OF_FRAME"                -> accumulatedOutOfFrameSeconds++
    else                          -> accumulatedFocusedSeconds++
}
```

- [ ] **Step 4: completeTask()의 insertRecord 호출을 신규 필드로 업데이트**

현재 코드 (line ~348-358):
```kotlin
concentrationDao.insertRecord(
    ConcentrationRecord(
        timestamp = now,
        subject = subject,
        category = task?.category ?: "기본",
        score = score,
        focusedSeconds = accumulatedFocusedSeconds,
        distractedSeconds = 0L,
        absentSeconds = accumulatedAbsentSeconds,
        chartData = Gson().toJson(chartSnapshot)
    )
)
```
아래로 교체:
```kotlin
concentrationDao.insertRecord(
    ConcentrationRecord(
        timestamp = now,
        subject = subject,
        category = task?.category ?: "기본",
        score = score,
        focusedSeconds = accumulatedFocusedSeconds,
        distractedSeconds = accumulatedDistractedSeconds,
        absentSeconds = accumulatedAbsentSeconds,
        chartData = Gson().toJson(chartSnapshot),
        plannedSeconds = task?.totalSeconds ?: 0L,
        drowsySeconds = accumulatedDrowsySeconds,
        outOfFrameSeconds = accumulatedOutOfFrameSeconds
    )
)
```

- [ ] **Step 5: resetTimerState()에 새 카운터 초기화 추가**

현재 코드 (line ~413):
```kotlin
accumulatedAbsentSeconds = 0L
sessionChartData.clear()
```
아래로 교체:
```kotlin
accumulatedAbsentSeconds = 0L
accumulatedDistractedSeconds = 0L
accumulatedDrowsySeconds = 0L
accumulatedOutOfFrameSeconds = 0L
sessionChartData.clear()
```

- [ ] **Step 6: 커밋**

```bash
git add app/src/main/java/com/study/clock/ui/screens/SettingsViewModel.kt
git commit -m "fix(vm): 상태별 시간 집계 5분기 수정, plannedSeconds 저장, 1년 보관 한도 init 실행"
```

---

## Task 3: PromptBuilder 유틸리티 (순수 함수 + 단위 테스트)

**Files:**
- Create: `app/src/main/java/com/study/clock/utils/PromptBuilder.kt`
- Create: `app/src/test/java/com/study/clock/utils/PromptBuilderTest.kt`

**Interfaces:**
- Consumes: `ConcentrationRecord` (Task 1)
- Produces:
  - `PromptBuilder.build(records: List<ConcentrationRecord>, year: Int, month: Int): PromptParts`
  - `sealed class PromptParts { data class Single(val text: String); data class Split(val part1: String, val part2: String) }`

- [ ] **Step 1: 테스트 파일 작성 (TDD — 먼저 실패하는 테스트)**

`app/src/test/java/com/study/clock/utils/PromptBuilderTest.kt` 생성:

```kotlin
package com.study.clock.utils

import com.study.clock.data.ConcentrationRecord
import org.junit.Assert.*
import org.junit.Test

class PromptBuilderTest {

    private fun makeRecord(
        timestampMs: Long,
        subject: String = "수학",
        score: Int = 80,
        focusedSeconds: Long = 1200,
        distractedSeconds: Long = 120,
        absentSeconds: Long = 60,
        drowsySeconds: Long = 30,
        outOfFrameSeconds: Long = 10,
        plannedSeconds: Long = 1500,
        chartData: String = "[80,75,82]"
    ) = ConcentrationRecord(
        id = 0,
        timestamp = timestampMs,
        subject = subject,
        category = "집",
        score = score,
        focusedSeconds = focusedSeconds,
        distractedSeconds = distractedSeconds,
        absentSeconds = absentSeconds,
        chartData = chartData,
        plannedSeconds = plannedSeconds,
        drowsySeconds = drowsySeconds,
        outOfFrameSeconds = outOfFrameSeconds
    )

    // 2026-06-01 15:30 KST = 1748760600000L (UTC+9)
    private val juneTimestamp = 1748760600000L

    @Test
    fun `단일 레코드로 Single 반환`() {
        val records = listOf(makeRecord(juneTimestamp))
        val result = PromptBuilder.build(records, 2026, 6)
        assertTrue(result is PromptParts.Single)
        val text = (result as PromptParts.Single).text
        assertTrue(text.contains("2026년 6월"))
        assertTrue(text.contains("수학"))
        assertTrue(text.contains("총 세션 수: 1회"))
    }

    @Test
    fun `빈 레코드 리스트 — Single 반환, 데이터 없음 메시지`() {
        val result = PromptBuilder.build(emptyList(), 2026, 6)
        assertTrue(result is PromptParts.Single)
        val text = (result as PromptParts.Single).text
        assertTrue(text.contains("기록 없음"))
    }

    @Test
    fun `19000자 초과 시 Split 반환`() {
        // 충분히 많은 레코드로 19000자 초과 생성
        val records = (1..200).map { i ->
            makeRecord(
                juneTimestamp + i * 3600_000L,
                chartData = "[" + (1..40).joinToString(",") { "75" } + "]"
            )
        }
        val result = PromptBuilder.build(records, 2026, 6)
        assertTrue(result is PromptParts.Split)
        val split = result as PromptParts.Split
        assertTrue(split.part1.contains("[1/2]"))
        assertTrue(split.part2.contains("[2/2]"))
    }

    @Test
    fun `part1에는 세션별 상세, part2에는 과목 집계 포함`() {
        val records = (1..200).map { i ->
            makeRecord(
                juneTimestamp + i * 3600_000L,
                chartData = "[" + (1..40).joinToString(",") { "75" } + "]"
            )
        }
        val result = PromptBuilder.build(records, 2026, 6) as PromptParts.Split
        assertTrue(result.part1.contains("[세션별 상세]"))
        assertTrue(result.part2.contains("[과목 집계]"))
    }

    @Test
    fun `plannedSeconds=0인 레코드는 목표 달성률 줄 생략`() {
        val records = listOf(makeRecord(juneTimestamp, plannedSeconds = 0L))
        val result = PromptBuilder.build(records, 2026, 6)
        val text = (result as PromptParts.Single).text
        assertFalse(text.contains("목표 달성률"))
    }

    @Test
    fun `집중도 저점 구간 탐지 — score lt 45 연속 구간 포함`() {
        // 30초 샘플: 0~2번 정상(80), 3~5번 저점(35), 6~8번 정상(80)
        val chartJson = "[80,80,80,35,35,35,80,80,80]"
        val records = listOf(makeRecord(juneTimestamp, chartData = chartJson))
        val result = PromptBuilder.build(records, 2026, 6)
        val text = (result as PromptParts.Single).text
        assertTrue(text.contains("[집중도 저점 구간]"))
        // 인덱스 3~5 → 1분30초~2분30초
        assertTrue(text.contains("1분") || text.contains("2분"))
    }
}
```

- [ ] **Step 2: 테스트 실행해서 실패 확인**

```bash
./gradlew :app:testDebugUnitTest --tests "com.study.clock.utils.PromptBuilderTest" --no-daemon
```
Expected: FAILED (PromptBuilder 미존재)

- [ ] **Step 3: PromptBuilder 구현**

`app/src/main/java/com/study/clock/utils/PromptBuilder.kt` 생성:

```kotlin
package com.study.clock.utils

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.study.clock.data.ConcentrationRecord
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

sealed class PromptParts {
    data class Single(val text: String) : PromptParts()
    data class Split(val part1: String, val part2: String) : PromptParts()
}

object PromptBuilder {

    private const val SPLIT_THRESHOLD = 19_000

    fun build(records: List<ConcentrationRecord>, year: Int, month: Int): PromptParts {
        if (records.isEmpty()) {
            val empty = buildInstruction(year, month) +
                "\n\n[요약]\n총 세션 수: 0회\n기록 없음"
            return PromptParts.Single(empty)
        }

        val instruction = buildInstruction(year, month)
        val summary    = buildSummary(records)
        val sessions   = buildSessions(records)
        val subjects   = buildSubjects(records)
        val hourly     = buildHourly(records)
        val weekday    = buildWeekday(records)
        val lowPoints  = buildLowPoints(records)

        val fullText = instruction + "\n\n" +
            summary + "\n\n" +
            sessions + "\n\n" +
            subjects + "\n\n" +
            hourly + "\n\n" +
            weekday + "\n\n" +
            lowPoints

        return if (fullText.length <= SPLIT_THRESHOLD) {
            PromptParts.Single(fullText)
        } else {
            val part1Header = "[1/2] 먼저 이 메시지를 붙여넣고 AI의 응답을 기다린 후, [2/2]를 이어서 붙여넣어 주세요.\n\n"
            val part2Header = "[2/2] 앞서 공유한 학습 데이터의 나머지 부분입니다. 앞 데이터와 합쳐서 분석을 완성해 주세요.\n\n"
            val p1 = part1Header + instruction + "\n\n" + summary + "\n\n" + sessions
            val p2 = part2Header + subjects + "\n\n" + hourly + "\n\n" + weekday + "\n\n" + lowPoints
            PromptParts.Split(p1, p2)
        }
    }

    // ── 지시 블록 ──────────────────────────────────────────────────────
    private fun buildInstruction(year: Int, month: Int): String = """
당신은 학습 습관 전문 코치입니다. 아래는 한 학생의 ${month}월 실제 학습 데이터입니다.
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

=== ${year}년 ${month}월 학습 데이터 ===
    """.trimIndent()

    // ── 요약 ──────────────────────────────────────────────────────────
    private fun buildSummary(records: List<ConcentrationRecord>): String {
        val totalSec = records.sumOf { it.focusedSeconds + it.distractedSeconds + it.absentSeconds + it.drowsySeconds + it.outOfFrameSeconds }
        val totalMin = totalSec / 60
        val avgScore = records.map { it.score }.average().toInt()
        val hasPlan  = records.any { it.plannedSeconds > 0 }

        val sb = StringBuilder("[요약]\n")
        sb.appendLine("총 세션 수: ${records.size}회")
        sb.appendLine("총 학습시간: ${totalMin / 60}시간 ${totalMin % 60}분")
        sb.appendLine("평균 집중도: ${avgScore}점")
        if (hasPlan) {
            val plannedMin = records.sumOf { it.plannedSeconds } / 60
            val actualMin  = records.sumOf { it.focusedSeconds + it.distractedSeconds + it.absentSeconds + it.drowsySeconds + it.outOfFrameSeconds } / 60
            val pct = if (plannedMin > 0) (actualMin * 100 / plannedMin) else 0
            sb.appendLine("목표 달성률: ${pct}% (계획 ${plannedMin}분 / 실제 ${actualMin}분)")
        }
        return sb.toString().trimEnd()
    }

    // ── 세션별 상세 ───────────────────────────────────────────────────
    private fun buildSessions(records: List<ConcentrationRecord>): String {
        val dateFmt  = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val timeFmt  = SimpleDateFormat("HH:mm",      Locale.getDefault())
        val sb = StringBuilder("[세션별 상세]\n")
        sb.appendLine("날짜       | 시작  | 과목     | 계획(분) | 실제(분) | 집중(분) | 딴짓(분) | 졸음(분) | 이탈(분) | 점수")
        records.sortedBy { it.timestamp }.forEach { r ->
            val cal = Calendar.getInstance().apply { timeInMillis = r.timestamp }
            val date    = dateFmt.format(cal.time)
            val time    = timeFmt.format(cal.time)
            val planned = if (r.plannedSeconds > 0) (r.plannedSeconds / 60).toString() else "-"
            val actual  = (r.focusedSeconds + r.distractedSeconds + r.absentSeconds + r.drowsySeconds + r.outOfFrameSeconds) / 60
            sb.appendLine("$date | $time | ${r.subject.padEnd(8)} | ${planned.padStart(6)} | ${actual.toString().padStart(6)} | ${(r.focusedSeconds/60).toString().padStart(6)} | ${(r.distractedSeconds/60).toString().padStart(6)} | ${(r.drowsySeconds/60).toString().padStart(6)} | ${(r.outOfFrameSeconds/60).toString().padStart(6)} | ${r.score}")
        }
        return sb.toString().trimEnd()
    }

    // ── 과목 집계 ─────────────────────────────────────────────────────
    private fun buildSubjects(records: List<ConcentrationRecord>): String {
        val sb = StringBuilder("[과목 집계]\n")
        records.groupBy { it.subject }.entries.sortedByDescending { it.value.size }.forEach { (subj, list) ->
            val totalMin = list.sumOf { it.focusedSeconds + it.distractedSeconds + it.absentSeconds + it.drowsySeconds + it.outOfFrameSeconds } / 60
            val avg      = list.map { it.score }.average().toInt()
            val dist     = list.sumOf { it.distractedSeconds } / 60
            val drowsy   = list.sumOf { it.drowsySeconds } / 60
            sb.appendLine("$subj: ${list.size}세션, 총 ${totalMin}분, 평균 ${avg}점, 딴짓 ${dist}분, 졸음 ${drowsy}분")
        }
        return sb.toString().trimEnd()
    }

    // ── 시간대별 집계 ─────────────────────────────────────────────────
    private fun buildHourly(records: List<ConcentrationRecord>): String {
        val buckets = mapOf("오전(06-12)" to 6..11, "오후(12-18)" to 12..17, "저녁(18-22)" to 18..21, "심야(22-06)" to -1..-1)
        val sb = StringBuilder("[시간대별 집계]\n")
        records.groupBy { r ->
            val h = Calendar.getInstance().apply { timeInMillis = r.timestamp }.get(Calendar.HOUR_OF_DAY)
            when (h) {
                in 6..11  -> "오전(06-12)"
                in 12..17 -> "오후(12-18)"
                in 18..21 -> "저녁(18-22)"
                else      -> "심야(22-06)"
            }
        }.entries.sortedBy { buckets.keys.indexOf(it.key) }.forEach { (bucket, list) ->
            val avg = list.map { it.score }.average().toInt()
            sb.appendLine("$bucket: ${list.size}세션, 평균 ${avg}점")
        }
        return sb.toString().trimEnd()
    }

    // ── 요일별 집계 ───────────────────────────────────────────────────
    private fun buildWeekday(records: List<ConcentrationRecord>): String {
        val dayNames = arrayOf("일", "월", "화", "수", "목", "금", "토")
        val sb = StringBuilder("[요일별 집계]\n")
        val grouped = records.groupBy { r ->
            Calendar.getInstance().apply { timeInMillis = r.timestamp }.get(Calendar.DAY_OF_WEEK)
        }
        // 월(2)~일(1) 순
        val order = listOf(2, 3, 4, 5, 6, 7, 1)
        val parts = order.mapNotNull { dow ->
            val list = grouped[dow] ?: return@mapNotNull null
            val avg = list.map { it.score }.average().toInt()
            "${dayNames[dow - 1]}: ${list.size}세션, 평균 ${avg}점"
        }
        sb.append(parts.joinToString(" | "))
        return sb.toString()
    }

    // ── 집중도 저점 구간 ──────────────────────────────────────────────
    private fun buildLowPoints(records: List<ConcentrationRecord>): String {
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val gson    = Gson()
        val type    = object : TypeToken<List<Int>>() {}.type
        val sb      = StringBuilder("[집중도 저점 구간 (30초 단위 추정)]\n")
        var hasAny  = false

        records.sortedBy { it.timestamp }.forEach { r ->
            val samples: List<Int> = try {
                gson.fromJson(r.chartData, type) ?: emptyList()
            } catch (_: Exception) { emptyList() }

            val lowSegments = mutableListOf<String>()
            var inLow = false
            var startIdx = 0
            samples.forEachIndexed { i, score ->
                val isLow = score in 0..44  // -1(부재)는 제외, 0~44만 저점으로 간주
                when {
                    isLow && !inLow -> { inLow = true; startIdx = i }
                    !isLow && inLow -> {
                        inLow = false
                        val startMin = startIdx * 30 / 60
                        val endMin   = (i - 1) * 30 / 60
                        val minScore = samples.subList(startIdx, i).filter { it >= 0 }.minOrNull() ?: 0
                        lowSegments += "${startMin}분~${endMin}분 저점(${minScore}점)"
                    }
                }
            }
            if (inLow) {
                val startMin = startIdx * 30 / 60
                val endMin   = (samples.size - 1) * 30 / 60
                val minScore = samples.subList(startIdx, samples.size).filter { it >= 0 }.minOrNull() ?: 0
                lowSegments += "${startMin}분~${endMin}분 저점(${minScore}점)"
            }

            if (lowSegments.isNotEmpty()) {
                hasAny = true
                val date = dateFmt.format(Calendar.getInstance().apply { timeInMillis = r.timestamp }.time)
                sb.appendLine("$date ${r.subject}: ${lowSegments.joinToString(", ")}")
            }
        }
        if (!hasAny) sb.append("(저점 구간 없음)")
        return sb.toString().trimEnd()
    }
}
```

- [ ] **Step 4: 테스트 재실행해서 통과 확인**

```bash
./gradlew :app:testDebugUnitTest --tests "com.study.clock.utils.PromptBuilderTest" --no-daemon
```
Expected: 5 tests PASSED

- [ ] **Step 5: 커밋**

```bash
git add app/src/main/java/com/study/clock/utils/PromptBuilder.kt
git add app/src/test/java/com/study/clock/utils/PromptBuilderTest.kt
git commit -m "feat(utils): PromptBuilder — 월 리포트 AI 프롬프트 생성, 19000자 초과 시 2부 분리"
```

---

## Task 4: MonthlyReportCard UI

**Files:**
- Create: `app/src/main/java/com/study/clock/ui/screens/MonthlyReportCard.kt`

**Interfaces:**
- Consumes: `ConcentrationRecord` (Task 1), `PromptBuilder.build(...)` (Task 3)
- Consumes: `List<ConcentrationRecord>` (allRecords — 전체, 월 목록 추출용)
- Produces: `@Composable fun MonthlyReportCard(allRecords: List<ConcentrationRecord>)`

- [ ] **Step 1: MonthlyReportCard.kt 생성**

`app/src/main/java/com/study/clock/ui/screens/MonthlyReportCard.kt` 생성:

```kotlin
package com.study.clock.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.study.clock.data.ConcentrationRecord
import com.study.clock.ui.components.HcCard
import com.study.clock.ui.theme.*
import com.study.clock.utils.PromptBuilder
import com.study.clock.utils.PromptParts
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

// 월 식별자 (java.time 불필요)
private data class MonthKey(val year: Int, val month: Int) {
    fun label(): String = "${year}년 ${month}월"
    fun startMillis(): Long {
        val c = Calendar.getInstance()
        c.set(year, month - 1, 1, 0, 0, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }
    fun endMillis(): Long {
        val c = Calendar.getInstance()
        c.set(year, month - 1, 1, 0, 0, 0)
        c.set(Calendar.MILLISECOND, 0)
        c.add(Calendar.MONTH, 1)
        return c.timeInMillis
    }
    companion object {
        fun now(): MonthKey {
            val c = Calendar.getInstance()
            return MonthKey(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1)
        }
        fun fromTimestamp(ts: Long): MonthKey {
            val c = Calendar.getInstance().apply { timeInMillis = ts }
            return MonthKey(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1)
        }
    }
}

private enum class CopyState { IDLE, COPIED }

@Composable
fun MonthlyReportCard(allRecords: List<ConcentrationRecord>) {
    val availableMonths = remember(allRecords) {
        allRecords.map { MonthKey.fromTimestamp(it.timestamp) }
            .distinct()
            .sortedWith(compareByDescending<MonthKey> { it.year }.thenByDescending { it.month })
            .let { months ->
                val now = MonthKey.now()
                if (months.isEmpty() || months.first() != now) listOf(now) + months else months
            }
    }

    var expanded      by remember { mutableStateOf(false) }
    var selectedMonth by remember { mutableStateOf(MonthKey.now()) }
    var showPicker    by remember { mutableStateOf(false) }
    var copyState     by remember { mutableStateOf(CopyState.IDLE) }
    val scope         = rememberCoroutineScope()
    val clipboard     = LocalClipboardManager.current

    val monthRecords = remember(allRecords, selectedMonth) {
        allRecords.filter {
            it.timestamp >= selectedMonth.startMillis() &&
            it.timestamp < selectedMonth.endMillis()
        }
    }

    // 요약 통계
    val totalMin  = monthRecords.sumOf {
        it.focusedSeconds + it.distractedSeconds + it.absentSeconds + it.drowsySeconds + it.outOfFrameSeconds
    } / 60
    val avgScore  = if (monthRecords.isEmpty()) 0 else monthRecords.map { it.score }.average().toInt()

    HcCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {

            // ── 헤더 행 (항상 표시) ──────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("월 리포트", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 월 드롭다운 버튼
                    Box {
                        OutlinedButton(
                            onClick = { showPicker = true },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(selectedMonth.label(), fontSize = 12.sp, color = TextPrimary)
                            Text(" ▼", fontSize = 10.sp, color = TextSecondary)
                        }
                        DropdownMenu(
                            expanded = showPicker,
                            onDismissRequest = { showPicker = false }
                        ) {
                            availableMonths.forEach { mk ->
                                DropdownMenuItem(
                                    text = { Text(mk.label(), fontSize = 13.sp) },
                                    onClick = { selectedMonth = mk; showPicker = false }
                                )
                            }
                        }
                    }
                    // 펼치기/접기 버튼
                    TextButton(onClick = { expanded = !expanded }) {
                        Text(if (expanded) "∧" else "∨", fontSize = 16.sp, color = TextSecondary)
                    }
                }
            }

            // ── 핵심 수치 (항상 표시) ─────────────────────────────────
            Spacer(Modifier.height(4.dp))
            if (monthRecords.isEmpty()) {
                Text("이 달에 기록된 학습이 없습니다", color = TextSecondary, fontSize = 13.sp)
            } else {
                Text(
                    "총 학습 ${totalMin / 60}시간 ${totalMin % 60}분  ·  평균 집중도 ${avgScore}점",
                    color = TextSecondary, fontSize = 13.sp
                )
            }

            // ── 확장 영역 ──────────────────────────────────────────────
            AnimatedVisibility(
                visible = expanded && monthRecords.isNotEmpty(),
                enter = expandVertically(),
                exit = shrinkVertically()
            ) {
                Column {
                    Spacer(Modifier.height(16.dp))
                    StatGrid(monthRecords)
                    Spacer(Modifier.height(16.dp))
                    CopySection(
                        monthRecords = monthRecords,
                        selectedMonth = selectedMonth,
                        copyState = copyState,
                        onCopy = { text ->
                            clipboard.setText(AnnotatedString(text))
                            copyState = CopyState.COPIED
                            scope.launch {
                                delay(1500)
                                copyState = CopyState.IDLE
                            }
                        }
                    )
                }
            }
        }
    }
}

// ── 통계 2×2 그리드 ────────────────────────────────────────────────────
@Composable
private fun StatGrid(records: List<ConcentrationRecord>) {
    // 과목별
    val subjectLines = records.groupBy { it.subject }
        .entries
        .sortedByDescending { it.value.map { r -> r.score }.average() }
        .take(4)
        .map { (subj, list) ->
            val avg = list.map { it.score }.average().toInt()
            "$subj ${avg}점"
        }

    // 시간대별
    val hourlyLines = records.groupBy { r ->
        val h = Calendar.getInstance().apply { timeInMillis = r.timestamp }.get(Calendar.HOUR_OF_DAY)
        when (h) {
            in 6..11  -> "오전"
            in 12..17 -> "오후"
            in 18..21 -> "저녁"
            else      -> "심야"
        }
    }.entries
        .sortedByDescending { it.value.map { r -> r.score }.average() }
        .map { (bucket, list) ->
            val avg = list.map { it.score }.average().toInt()
            "$bucket ${avg}점 (${list.size}회)"
        }

    // 목표 달성률
    val hasPlan = records.any { it.plannedSeconds > 0 }
    val plannedMin = records.sumOf { it.plannedSeconds } / 60
    val actualMin  = records.sumOf {
        it.focusedSeconds + it.distractedSeconds + it.absentSeconds + it.drowsySeconds + it.outOfFrameSeconds
    } / 60
    val achievePct = if (hasPlan && plannedMin > 0) (actualMin * 100 / plannedMin) else -1

    // 딴짓·졸음
    val distMin  = records.sumOf { it.distractedSeconds } / 60
    val drowsyMin = records.sumOf { it.drowsySeconds } / 60
    val oofMin   = records.sumOf { it.outOfFrameSeconds } / 60

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MiniStatCard(
            title = "과목별",
            lines = subjectLines.ifEmpty { listOf("데이터 없음") },
            modifier = Modifier.weight(1f)
        )
        MiniStatCard(
            title = "시간대별",
            lines = hourlyLines.ifEmpty { listOf("데이터 없음") },
            modifier = Modifier.weight(1f)
        )
    }
    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MiniStatCard(
            title = "목표 달성률",
            lines = if (achievePct >= 0) listOf(
                "${achievePct}%",
                "계획 ${plannedMin}분",
                "실제 ${actualMin}분"
            ) else listOf("이전 버전 데이터"),
            modifier = Modifier.weight(1f)
        )
        MiniStatCard(
            title = "딴짓·졸음",
            lines = listOf("딴짓 ${distMin}분", "졸음 ${drowsyMin}분", "이탈 ${oofMin}분"),
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun MiniStatCard(title: String, lines: List<String>, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(BgCardElevated)
            .padding(12.dp)
    ) {
        Text(title, color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        lines.forEach { line ->
            Text(line, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

// ── 복사 섹션 ──────────────────────────────────────────────────────────
@Composable
private fun CopySection(
    monthRecords: List<ConcentrationRecord>,
    selectedMonth: MonthKey,
    copyState: CopyState,
    onCopy: (String) -> Unit
) {
    val parts = remember(monthRecords, selectedMonth) {
        PromptBuilder.build(monthRecords, selectedMonth.year, selectedMonth.month)
    }

    when (parts) {
        is PromptParts.Single -> {
            Button(
                onClick = { onCopy(parts.text) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (copyState == CopyState.COPIED) AccentGreen else AccentPeach,
                    contentColor = Color.White
                )
            ) {
                Text(
                    if (copyState == CopyState.COPIED) "✓ 복사됨" else "AI에게 분석 의뢰하기 — 클립보드 복사",
                    fontWeight = FontWeight.Bold, fontSize = 14.sp
                )
            }
        }
        is PromptParts.Split -> {
            Text(
                "이 달 데이터가 길어 2회에 나눠 입력해야 합니다.\nAI 채팅창에 아래 순서로 붙여넣기 하세요.",
                color = TextSecondary, fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onCopy(parts.part1) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentPeach, contentColor = Color.White)
                ) { Text("1부 복사하기", fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                Button(
                    onClick = { onCopy(parts.part2) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = Color.White)
                ) { Text("2부 복사하기", fontWeight = FontWeight.Bold, fontSize = 13.sp) }
            }
        }
    }
}
```

- [ ] **Step 2: 커밋**

```bash
git add app/src/main/java/com/study/clock/ui/screens/MonthlyReportCard.kt
git commit -m "feat(ui): MonthlyReportCard — 아코디언, 통계 2x2 그리드, AI 프롬프트 복사"
```

---

## Task 5: ConcentrationTab에 MonthlyReportCard 연결

**Files:**
- Modify: `app/src/main/java/com/study/clock/ui/screens/MainScreen.kt`

**Interfaces:**
- Consumes: `MonthlyReportCard(allRecords: List<ConcentrationRecord>)` (Task 4)

- [ ] **Step 1: MainScreen.kt의 두 LazyColumn 최하단에 item 추가**

`MainScreen.kt`에는 가로/세로 모드 두 곳에 LazyColumn이 있다. 두 곳 모두 `RecordItem` 리스트 다음에 추가.

**세로 모드 (line ~625 부근) — `} else {` 블록 닫기 직전:**

현재:
```kotlin
        } else {
            items(records) { record ->
                RecordItem(record)
            }
        }
    }
    }
}
```
아래로 교체:
```kotlin
        } else {
            items(records) { record ->
                RecordItem(record)
            }
        }
        item {
            MonthlyReportCard(allRecords = records)
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
    }
}
```

**가로 모드 (line ~568 부근) — 동일 패턴 적용:**

현재:
```kotlin
                } else {
                    items(records) { record ->
                        RecordItem(record)
                    }
                }
            }
```
아래로 교체:
```kotlin
                } else {
                    items(records) { record ->
                        RecordItem(record)
                    }
                }
                item {
                    MonthlyReportCard(allRecords = records)
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
```

- [ ] **Step 2: import 확인**

`MainScreen.kt` 상단에 `MonthlyReportCard`는 같은 패키지(`com.study.clock.ui.screens`)이므로 import 불필요.

- [ ] **Step 3: 커밋**

```bash
git add app/src/main/java/com/study/clock/ui/screens/MainScreen.kt
git commit -m "feat(ui): ConcentrationTab 최하단에 MonthlyReportCard 연결"
```

---

## Self-Review

### Spec 커버리지 체크

| 스펙 요구사항 | 구현 태스크 |
|---|---|
| 1년 보관 한도 | Task 1 (DAO), Task 2 (init) ✓ |
| DB 스키마 신규 컬럼 3개 | Task 1 ✓ |
| distractedSeconds 버그 수정 | Task 2 ✓ |
| drowsySeconds, outOfFrameSeconds 추적 | Task 2 ✓ |
| plannedSeconds 저장 | Task 2 ✓ |
| resetTimerState 새 카운터 초기화 | Task 2 ✓ |
| PromptBuilder 순수 함수 | Task 3 ✓ |
| 19,000자 초과 시 2분리 | Task 3 ✓ |
| 1/2 안내 문구 포함 | Task 3 ✓ |
| 집중도 저점 구간 탐지 | Task 3 ✓ |
| plannedSeconds=0 시 목표 달성률 생략 | Task 3, Task 4 ✓ |
| 월 드롭다운 (데이터 있는 달 + 이번달 기본) | Task 4 ✓ |
| 통계 2×2 그리드 | Task 4 ✓ |
| 단일/분리 복사 버튼 | Task 4 ✓ |
| 복사 후 1.5초 피드백 | Task 4 ✓ |
| ConcentrationTab 최하단 배치 | Task 5 ✓ |
| 가로/세로 모드 모두 적용 | Task 5 ✓ |

### 타입 일관성

- `MonthKey` — Task 4 내부 `private data class`, Task 5에서 직접 사용 없음 ✓
- `PromptParts.Single / Split` — Task 3 정의, Task 4 소비 ✓
- `PromptBuilder.build(records, year, month)` — Task 3 정의, Task 4 소비 ✓
- `ConcentrationRecord`의 `drowsySeconds`, `outOfFrameSeconds`, `plannedSeconds` — Task 1 정의, Task 2·3·4 소비 ✓
