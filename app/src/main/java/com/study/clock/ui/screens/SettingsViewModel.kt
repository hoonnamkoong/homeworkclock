package com.study.clock.ui.screens

import androidx.lifecycle.ViewModel
import android.media.RingtoneManager
import com.google.gson.Gson
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.study.clock.data.HomeworkTask
import com.study.clock.data.SettingsRepository
import com.study.clock.data.ConcentrationDao
import com.study.clock.data.ConcentrationRecord
import com.study.clock.data.TelegramService
import com.study.clock.utils.NotificationHelper
import com.study.clock.concentration.config.AnalysisConfig
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.UUID
import kotlin.math.roundToInt

class SettingsViewModel(
    private val repository: SettingsRepository,
    private val concentrationDao: ConcentrationDao,
    val analysisConfig: AnalysisConfig = AnalysisConfig.DEFAULT
) : ViewModel() {
    // --- 설정 화면 관련 상태 ---
    val subjects = MutableStateFlow(listOf("수학", "영어", "국어", "과학", "사회"))
    val categories = MutableStateFlow(listOf("학교", "학원", "집"))
    
    val currentSubject = MutableStateFlow<String?>(null)
    val currentCategory = MutableStateFlow<String?>(null)
    val currentTime = MutableStateFlow(30L) // 기본 30분
    val currentReminders = MutableStateFlow<Set<Long>>(setOf(10L)) // 기본 10분 전
    
    private val editingTask = MutableStateFlow<HomeworkTask?>(null)

    // --- 텔레그램 연동 상태 (TelegramShareManager에 위임) ---
    val shareManager = com.study.clock.data.TelegramShareManager(repository, viewModelScope)
    
    val scriptUrl = shareManager.scriptUrl
    val parentChatId = shareManager.parentChatId
    val pairingCode = shareManager.pairingCode
    val pairingStatus = shareManager.pairingStatus
    val studentId = shareManager.studentId
    val isParentConnected = shareManager.isParentConnected
    val connections = shareManager.connections
    val isLoading = shareManager.isLoading
    val connectionsConfig = shareManager.connectionsConfig
    val pendingTargetName = shareManager.pendingTargetName
    
    val gazeLoggingEnabled = repository.gazeLoggingEnabled.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        false
    )
    val myName = shareManager.myName
    val pendingTimerEnabled = shareManager.pendingTimerEnabled
    val pendingFocusEnabled = shareManager.pendingFocusEnabled

    fun fetchConnections() { shareManager.fetchConnections() }
    fun saveConnectionConfig(config: com.study.clock.data.ConnectionConfig) { shareManager.saveConnectionConfig(config) }
    fun removeConnectionConfig(chatId: String) { shareManager.removeConnectionConfig(chatId) }
    fun cancelPairing() { shareManager.cancelPairing() }
    fun saveMyName(name: String) { shareManager.saveMyName(name) }
    
    fun toggleGazeLogging(enabled: Boolean) {
        viewModelScope.launch {
            repository.saveGazeLoggingEnabled(enabled)
        }
    }

    // --- 화면 네비게이션 탭 상태 ---
    val selectedTab = MutableStateFlow(0)

    // --- 타이머 화면 관련 상태 ---
    private val _confirmedTasks = MutableStateFlow<List<HomeworkTask>>(emptyList())
    val confirmedTasks: StateFlow<List<HomeworkTask>> = _confirmedTasks.asStateFlow()

    val currentIndex = MutableStateFlow(0)
    val currentTaskTimeLeft = MutableStateFlow(0L)
    val isRunning = MutableStateFlow(false)
    val showCompletionDialog = MutableStateFlow(false)
    
    // 집중도 관련 상태 — 분석/점수는 ConcentrationAnalyzer(단일 진실원)가 산출하고 결과만 수신
    val currentConcentrationState = MutableStateFlow("CALIBRATING")
    // 초기값 0: 측정 전에는 "아직 점수 없음". 100으로 두면 카메라가 한 번도 안 돈 세션이 만점으로 보고된다.
    val currentConcentrationScore = MutableStateFlow(0)
    
    // DataStore 영속(기본 켬). 예전엔 mutableStateOf(false)라 앱을 다시 켤 때마다 꺼져 있었다.
    val realtimeFeedbackEnabled = repository.realtimeFeedbackEnabled.stateIn(
        viewModelScope, SharingStarted.Eagerly, true
    )
    val soundAlertEnabled = repository.soundAlertEnabled.stateIn(
        viewModelScope, SharingStarted.Eagerly, true
    )

    fun setRealtimeFeedbackEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.saveRealtimeFeedbackEnabled(enabled) }
    }

    fun setSoundAlertEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.saveSoundAlertEnabled(enabled) }
    }

    // 화면 환기 경고: 화면이 어두워져 있어도 다시 밝히고 번쩍임+경고음으로 알린다.
    private val alertEvaluator = com.study.clock.concentration.engine.AlertEvaluator()

    /** 발생한 경고(1회성). 화면이 처리한 뒤 clearAlert()로 비운다. */
    val activeAlert = MutableStateFlow<com.study.clock.concentration.engine.AlertKind?>(null)
    /** 같은 경고가 오래 지속되는 중인지 — 2차(더 크게) 판단용. */
    val alertEscalated = MutableStateFlow(false)
    var accumulatedAbsentSeconds = 0L
    var accumulatedDistractedSeconds = 0L
    var accumulatedDrowsySeconds = 0L
    var accumulatedOutOfFrameSeconds = 0L
    // 측정 불가(보정 중·분석 오류·카메라 미동작) 시간. 집중 시간과 반드시 분리해 집계한다.
    var accumulatedUnmeasuredSeconds = 0L
    // 현재 과제의 실제 경과 초(벽시계 기준 누적). 연장해도 이어서 증가한다.
    private var taskElapsedSeconds = 0L
    val sessionChartData = mutableListOf<Int>()
    private val _sessionChartFlow = MutableStateFlow<List<Int>>(emptyList())
    val sessionChartFlow: StateFlow<List<Int>> = _sessionChartFlow.asStateFlow()

    /**
     * 완료 시점에 한 번 확정되는 세션 결과. 화면과 텔레그램이 이 하나를 같이 읽으므로
     * 두 곳의 숫자가 어긋날 수 없다.
     */
    val sessionReport = MutableStateFlow<SessionReport?>(null)

    val inactivitySeconds = MutableStateFlow(0)
    val isSleepMode = MutableStateFlow(false)
    val postureNudgeActive = MutableStateFlow(false)  // 자세 이상 넛지: 화면 최대 밝기로 깨움
    private var badPostureSeconds = 0
    private var nudgeJob: Job? = null
    
    // 신규: 집중도 기록 데이터
    val allRecords = concentrationDao.getAllRecords().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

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

    private var timerJob: Job? = null
    private var notificationHelper: NotificationHelper? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    val currentTask = currentIndex.flatMapLatest { index ->
        confirmedTasks.map { tasks ->
            tasks.getOrNull(index)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val totalTimeLeft = combine(currentIndex, currentTaskTimeLeft, confirmedTasks) { index, timeLeft, tasks ->
        val remainingInFuture = tasks.drop(index + 1).sumOf { it.totalSeconds }
        timeLeft + remainingInFuture
    }.stateIn(viewModelScope, SharingStarted.Eagerly, 0L)

    // --- 설정 메서드 ---
    fun addSubject(sub: String) { if (!subjects.value.contains(sub)) subjects.value += sub }
    fun addCategory(cat: String) { if (!categories.value.contains(cat)) categories.value += cat }
    
    fun toggleReminder(min: Long) {
        val current = currentReminders.value
        currentReminders.value = if (current.contains(min)) current - min else current + min
    }

    val isEditing = editingTask.map { it != null }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun editTask(task: HomeworkTask) {
        editingTask.value = task
        currentSubject.value = task.subject
        currentCategory.value = task.category
        currentTime.value = task.totalSeconds / 60
        currentReminders.value = task.alertSecondsList.map { it / 60 }.toSet()
    }

    fun cancelEdit() { resetSelection() }

    fun deleteEditedTask() {
        val taskToDelete = editingTask.value ?: return
        _confirmedTasks.value = _confirmedTasks.value - taskToDelete
        resetSelection()
    }

    fun confirmCurrentTask() {
        val sub = currentSubject.value ?: return
        val cat = currentCategory.value ?: "기타"
        val totalSec = currentTime.value * 60
        val alerts = currentReminders.value.map { it * 60 }.filter { it > 0 && it < totalSec }
        
        val newTask = HomeworkTask(sub, cat, totalSec, alerts)
        
        val currentList = _confirmedTasks.value.toMutableList()
        val editing = editingTask.value
        if (editing != null) {
            val index = currentList.indexOf(editing)
            if (index != -1) currentList[index] = newTask
        } else {
            currentList.add(newTask)
        }
        
        _confirmedTasks.value = currentList
        resetSelection()
    }

    fun resetSelection() {
        currentSubject.value = null
        currentCategory.value = null
        currentTime.value = 25L
        currentReminders.value = setOf(10L)
        editingTask.value = null
    }

    fun resetAllTasks() {
        _confirmedTasks.value = emptyList()
        resetSelection()
    }

    fun saveScriptUrl(url: String) {
        viewModelScope.launch { repository.saveScriptUrl(url) }
    }

    fun startPairing(targetName: String) { shareManager.startPairing(targetName) }
    private var accumulatedFocusedSeconds = 0L

    fun disconnectParent() { shareManager.disconnectParent() }
    fun getPairingDeepLink(): String = shareManager.getPairingDeepLink()

    // --- 타이머 메서드 ---
    fun setNotificationHelper(helper: NotificationHelper) {
        this.notificationHelper = helper
    }

    fun startTimer() {
        val task = currentTask.value ?: return
        if (currentTaskTimeLeft.value <= 0L) {
            currentTaskTimeLeft.value = task.totalSeconds
        }
        // 경과가 0이면 새 과제 시작, 아니면 연장 재개. 재개 때 집계·차트를 지우면 연장 전 기록이 사라진다.
        val isFreshStart = taskElapsedSeconds == 0L
        isRunning.value = true
        inactivitySeconds.value = 0
        isSleepMode.value = false

        if (isFreshStart) {
            accumulatedFocusedSeconds = 0L
            accumulatedAbsentSeconds = 0L
            accumulatedDistractedSeconds = 0L
            accumulatedDrowsySeconds = 0L
            accumulatedOutOfFrameSeconds = 0L
            accumulatedUnmeasuredSeconds = 0L
            resetAlertState()
            // 과제가 바뀌면 차트도 비운다. 안 비우면 다음 과제 리포트에 이전 과제 샘플이 섞인다.
            sessionChartData.clear()
            _sessionChartFlow.value = emptyList()
            sendTelegramMessage("${com.study.clock.data.subjectLabel(task.subject, task.category)} 과제, 예상 ${task.totalSeconds / 60}분을 시작합니다.")

            // 개발자 백데이터 로깅 시작
            if (gazeLoggingEnabled.value) {
                com.study.clock.ml.GazeDataLogger.startSession(repository.context)
            }
        }

        startTimerLoop()
    }

    private fun startTimerLoop() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            var lastUpdateTime = System.currentTimeMillis()
            var timeAccumulator = 0L

            while (isRunning.value && currentTaskTimeLeft.value > 0) {
                delay(100L) 
                
                val now = System.currentTimeMillis()
                val elapsed = now - lastUpdateTime
                lastUpdateTime = now
                
                timeAccumulator += elapsed

                while (timeAccumulator >= 1000L && currentTaskTimeLeft.value > 0) {
                    timeAccumulator -= 1000L

                    currentTaskTimeLeft.value -= 1
                    inactivitySeconds.value += 1
                    taskElapsedSeconds++

                    // 1초 단위 상태별 집계.
                    // CALIBRATING/ERROR는 "측정 못 한 시간"이지 집중이 아니다 — else로 흘리면 집중 시간이 부풀려진다.
                    val state = currentConcentrationState.value
                    when (state) {
                        "ABSENT"                      -> accumulatedAbsentSeconds++
                        "DISTRACTED"                  -> accumulatedDistractedSeconds++
                        "DROWSY", "FALLING_ASLEEP"    -> accumulatedDrowsySeconds++
                        "OUT_OF_FRAME"                -> accumulatedOutOfFrameSeconds++
                        "CALIBRATING", "ERROR"        -> accumulatedUnmeasuredSeconds++
                        else                          -> accumulatedFocusedSeconds++
                    }

                    evaluateAlerts(state, currentConcentrationScore.value)

                    // 30초마다 집중도 점수 샘플링 → 차트 데이터 (-1 = 점수 없는 구간 마커).
                    // 경과는 벽시계 누적이라 연장해도 샘플링이 이어진다(계획시간 기준이면 연장 구간이 통째로 빠진다).
                    if (taskElapsedSeconds % 30L == 0L) {
                        val sample = if (state == "ABSENT" || state == "CALIBRATING" || state == "ERROR") -1
                                     else currentConcentrationScore.value
                        sessionChartData.add(sample)
                        _sessionChartFlow.value = sessionChartData.toList()
                    }
                    
                    currentTask.value?.let { task ->
                        if (task.alertSecondsList.contains(currentTaskTimeLeft.value)) {
                            notificationHelper?.showNotification(
                                "미리 알림",
                                "${task.subject} 종료까지 ${currentTaskTimeLeft.value / 60}분 남았습니다!",
                                isCompletion = false
                            )
                            if (soundAlertEnabled.value) {
                                com.study.clock.utils.SoundAlertHelper.playLow(repository.context)
                            }
                        }
                    }

                    if (inactivitySeconds.value >= 60) isSleepMode.value = true

                    // 자세 넛지: 수면 모드 중 DISTRACTED·OUT_OF_FRAME이 10초 이상 지속 → 화면 최대 밝기로 깨움
                    val badPosture = currentConcentrationState.value in setOf("DISTRACTED", "OUT_OF_FRAME")
                    if (badPosture) badPostureSeconds++ else badPostureSeconds = 0
                    if (isSleepMode.value && !postureNudgeActive.value && badPostureSeconds >= 10) {
                        badPostureSeconds = 0
                        postureNudgeActive.value = true
                        nudgeJob?.cancel()
                        nudgeJob = viewModelScope.launch {
                            delay(7_000L)
                            postureNudgeActive.value = false
                        }
                    }

                    if (currentTaskTimeLeft.value <= 0L) {
                        isRunning.value = false
                        sessionReport.value = buildSessionReport()
                        showCompletionDialog.value = true
                        isSleepMode.value = false
                        com.study.clock.ml.GazeDataLogger.stopSession()
                        currentTask.value?.let { task ->
                            notificationHelper?.showNotification("과제 완료", "${task.subject} 시간이 종료되었습니다!", isCompletion = true)
                            if (soundAlertEnabled.value) {
                                com.study.clock.utils.SoundAlertHelper.playLow(repository.context)
                            }
                        }
                    }
                }
            }
        }
    }

    fun stopTimer() {
        isRunning.value = false
        timerJob?.cancel()
        com.study.clock.ml.GazeDataLogger.stopSession()
    }

    fun finishEarly() {
        isRunning.value = false
        timerJob?.cancel()
        com.study.clock.ml.GazeDataLogger.stopSession()
        sessionReport.value = buildSessionReport()
        showCompletionDialog.value = true
    }

    /**
     * 지금까지 누적된 값으로 과제 결과를 확정한다. 완료 다이얼로그를 띄우는 시점에 호출해
     * 화면과 텔레그램이 같은 스냅샷을 쓰게 한다.
     */
    private fun buildSessionReport(): SessionReport {
        val task = currentTask.value
        val chartSnapshot = sessionChartData.toList()

        // 계획시간이 아니라 실제 경과를 쓴다. 연장하면 계획시간 기준은 실제보다 짧게 보고된다.
        val actualSeconds = taskElapsedSeconds

        // 측정 가용률: 카메라·분석이 실제로 돌아간 시간의 비율.
        // 이게 낮으면 점수는 근거가 없다 — 점수를 만들어 보내지 말고 측정 실패를 알린다.
        val validSamples = chartSnapshot.filter { it >= 0 }
        val measuredSeconds = (actualSeconds - accumulatedUnmeasuredSeconds).coerceAtLeast(0L)
        val coverage = if (actualSeconds > 0) measuredSeconds.toDouble() / actualSeconds else 0.0
        val measurementUsable = validSamples.isNotEmpty() && coverage >= MIN_COVERAGE

        // 총점 = 착석 구간 점수 평균 × 착석률 (부재만 패널티, 딴짓은 착석으로 인정)
        val score = if (measurementUsable) {
            val chartAvg = validSamples.average()
            val seatedSeconds = (actualSeconds - accumulatedAbsentSeconds).coerceAtLeast(0L)
            val presenceRatio = seatedSeconds.toDouble() / actualSeconds.coerceAtLeast(1L)
            (chartAvg * presenceRatio).roundToInt().coerceIn(0, 100)
        } else 0

        // 부재 구간(-1)이 몇 번 끊겼다 이어졌는지 = 자리를 비운 횟수
        var episodes = 0
        var inAbsent = false
        for (sample in chartSnapshot) {
            if (sample < 0) {
                if (!inAbsent) episodes++
                inAbsent = true
            } else inAbsent = false
        }

        return SessionReport(
            subject = task?.subject ?: "기타",
            category = task?.category,
            actualSeconds = actualSeconds,
            absentSeconds = accumulatedAbsentSeconds,
            absentEpisodes = episodes,
            chartData = chartSnapshot,
            measurementUsable = measurementUsable,
            coverage = coverage,
            score = score
        )
    }

    fun completeTask() {
        val now = System.currentTimeMillis()
        val report = sessionReport.value ?: buildSessionReport()

        if (report.measurementUsable) {
            // 완료 텍스트(점수 제외) → 차트 이미지 순으로 순차 전송
            shareManager.sendCompletionAndReport(
                subject = report.subject,
                category = report.category ?: "",
                actualSeconds = report.actualSeconds,
                score = report.score,
                focusedSeconds = accumulatedFocusedSeconds,
                absentSeconds = report.absentSeconds,
                chartData = report.chartData
            )

            // 집중도 기록 저장
            viewModelScope.launch {
                concentrationDao.insertRecord(
                    ConcentrationRecord(
                        timestamp = now,
                        subject = report.subject,
                        category = report.category ?: "기본",
                        score = report.score,
                        focusedSeconds = accumulatedFocusedSeconds,
                        distractedSeconds = accumulatedDistractedSeconds,
                        absentSeconds = report.absentSeconds,
                        chartData = Gson().toJson(report.chartData),
                        plannedSeconds = currentTask.value?.totalSeconds ?: 0L,
                        drowsySeconds = accumulatedDrowsySeconds,
                        outOfFrameSeconds = accumulatedOutOfFrameSeconds
                    )
                )
            }
        } else {
            // 측정 실패 세션은 DB에도 남기지 않는다 — 근거 없는 점수가 통계를 오염시킨다.
            val label = com.study.clock.data.subjectLabel(report.subject, report.category)
            val pct = (report.coverage * 100).roundToInt()
            sendTelegramMessage(
                "⚠️ $label ${report.actualSeconds / 60}분 — 카메라 측정이 충분하지 않아 집중도를 산출하지 못했습니다. (측정 가능 시간 ${pct}%)"
            )
        }

        taskElapsedSeconds = 0L
        sessionReport.value = null

        if (currentIndex.value < _confirmedTasks.value.size - 1) {
            currentIndex.value += 1
            isRunning.value = false
            currentTaskTimeLeft.value = _confirmedTasks.value[currentIndex.value].totalSeconds
            showCompletionDialog.value = false
        } else {
            currentIndex.value = _confirmedTasks.value.size
            showCompletionDialog.value = false
        }
    }

    fun extendTask(minutes: Long) {
        val task = currentTask.value ?: return
        currentTaskTimeLeft.value += minutes * 60
        showCompletionDialog.value = false
        sendTelegramMessage("${com.study.clock.data.subjectLabel(task.subject, task.category)} 과제를 ${minutes}분 연장합니다.")
        startTimer()
    }

    private fun evaluateAlerts(state: String, score: Int) {
        if (!realtimeFeedbackEnabled.value) return
        val decision = alertEvaluator.onSecond(System.currentTimeMillis(), state, score) ?: return
        alertEscalated.value = decision.escalated
        activeAlert.value = decision.kind
    }

    /** 화면이 경고를 처리한 뒤 호출. */
    fun clearAlert() {
        activeAlert.value = null
        alertEscalated.value = false
    }

    private fun resetAlertState() {
        alertEvaluator.reset()
        clearAlert()
    }

    fun resetSleepMode() {
        inactivitySeconds.value = 0
        isSleepMode.value = false
        postureNudgeActive.value = false
        nudgeJob?.cancel()
        badPostureSeconds = 0
    }
    fun resetInactivity() = resetSleepMode()



    fun handleConcentrationResult(output: com.study.clock.ml.ConcentrationOutput) {
        if (!isRunning.value) return
        currentConcentrationState.value = output.state
        currentConcentrationScore.value = output.score

        // 프레임 로그 기록 (튜닝용 중간 신호 포함)
        if (gazeLoggingEnabled.value) {
            com.study.clock.ml.GazeDataLogger.logFrame(
                output.faceResult,
                output.score,
                output.state,
                output.signals
            )
        }
    }

    fun resetTimerState(keepTasks: Boolean = false) {
        isRunning.value = false
        timerJob?.cancel()
        timerJob = null
        com.study.clock.ml.GazeDataLogger.stopSession()
        currentIndex.value = 0
        currentTaskTimeLeft.value = 0L
        showCompletionDialog.value = false
        accumulatedFocusedSeconds = 0L
        accumulatedAbsentSeconds = 0L
        accumulatedDistractedSeconds = 0L
        accumulatedDrowsySeconds = 0L
        accumulatedOutOfFrameSeconds = 0L
        accumulatedUnmeasuredSeconds = 0L
        taskElapsedSeconds = 0L
        resetAlertState()
        sessionChartData.clear()
        _sessionChartFlow.value = emptyList()
        sessionReport.value = null
        if (!keepTasks) {
            _confirmedTasks.value = emptyList()
            resetSelection()
        }
    }

    private fun sendTelegramMessage(message: String) {
        shareManager.sendTimerMessage(message)
    }

    companion object {
        /** 측정 가용률이 이 값 미만이면 점수를 산출·보고하지 않는다. */
        private const val MIN_COVERAGE = 0.5

    }
}

/**
 * 과제 하나의 확정된 결과. 화면 표시와 텔레그램 전송이 모두 이 값을 쓴다.
 * score는 기록·전송용이며 화면에는 띄우지 않는다.
 */
data class SessionReport(
    val subject: String,
    val category: String?,
    val actualSeconds: Long,
    val absentSeconds: Long,
    /** 자리를 비웠다가 돌아온 횟수(차트 샘플 기준, 30초 해상도). */
    val absentEpisodes: Int,
    val chartData: List<Int>,
    val measurementUsable: Boolean,
    val coverage: Double,
    val score: Int
)

class SettingsViewModelFactory(
    private val repository: SettingsRepository,
    private val concentrationDao: ConcentrationDao,
    private val analysisConfig: AnalysisConfig = AnalysisConfig.DEFAULT
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return SettingsViewModel(repository, concentrationDao, analysisConfig) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
