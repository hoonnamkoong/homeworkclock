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
    val currentConcentrationScore = MutableStateFlow(100)
    
    val realtimeFeedbackEnabled = androidx.compose.runtime.mutableStateOf(false)
    val soundAlertEnabled = androidx.compose.runtime.mutableStateOf(false)
    var accumulatedAbsentSeconds = 0L
    var accumulatedDistractedSeconds = 0L
    var accumulatedDrowsySeconds = 0L
    var accumulatedOutOfFrameSeconds = 0L
    val sessionChartData = mutableListOf<Int>()
    private val _sessionChartFlow = MutableStateFlow<List<Int>>(emptyList())
    val sessionChartFlow: StateFlow<List<Int>> = _sessionChartFlow.asStateFlow()
    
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
        isRunning.value = true
        inactivitySeconds.value = 0
        isSleepMode.value = false
        accumulatedFocusedSeconds = 0L
        accumulatedAbsentSeconds = 0L
        accumulatedDistractedSeconds = 0L
        accumulatedDrowsySeconds = 0L
        accumulatedOutOfFrameSeconds = 0L
        sendTelegramMessage("${task.subject} ${task.category} ${task.totalSeconds / 60}분 과제를 시작합니다.")
        
        // 개발자 백데이터 로깅 시작
        if (gazeLoggingEnabled.value) {
            com.study.clock.ml.GazeDataLogger.startSession(repository.context)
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

                    // 1초 단위 상태별 집계
                    when (currentConcentrationState.value) {
                        "ABSENT"                      -> accumulatedAbsentSeconds++
                        "DISTRACTED"                  -> accumulatedDistractedSeconds++
                        "DROWSY", "FALLING_ASLEEP"    -> accumulatedDrowsySeconds++
                        "OUT_OF_FRAME"                -> accumulatedOutOfFrameSeconds++
                        else                          -> accumulatedFocusedSeconds++
                    }

                    // 30초마다 집중도 점수 샘플링 → 차트 데이터 (-1 = 부재 구간 마커)
                    val elapsed = currentTask.value?.totalSeconds?.minus(currentTaskTimeLeft.value) ?: 0L
                    if (elapsed > 0 && elapsed % 30L == 0L) {
                        val sample = if (currentConcentrationState.value == "ABSENT") -1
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
        showCompletionDialog.value = true
    }

    fun completeTask() {
        val task = currentTask.value
        val subject = task?.subject ?: "기타"
        val totalSec = task?.totalSeconds ?: 0L
        val now = System.currentTimeMillis()
        val chartSnapshot = sessionChartData.toList()

        val actualSeconds = totalSec - currentTaskTimeLeft.value

        // 총점 = 착석 구간 평균 × 착석률 (부재 시간 패널티 반영)
        val score = if (chartSnapshot.isEmpty()) {
            currentConcentrationScore.value
        } else {
            val presenceRatio = accumulatedFocusedSeconds.toDouble() / actualSeconds.coerceAtLeast(1L)
            (chartSnapshot.average() * presenceRatio).roundToInt().coerceIn(0, 100)
        }

        // 완료 텍스트(점수 제외) → 차트 이미지 순으로 순차 전송
        shareManager.sendCompletionAndReport(
            subject = subject,
            actualSeconds = actualSeconds,
            score = score,
            focusedSeconds = accumulatedFocusedSeconds,
            absentSeconds = accumulatedAbsentSeconds,
            chartData = chartSnapshot
        )

        // 집중도 기록 저장
        viewModelScope.launch {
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
        }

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
        sendTelegramMessage("${task.subject} 과제를 ${minutes}분 연장합니다.")
        startTimer()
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
        sessionChartData.clear()
        _sessionChartFlow.value = emptyList()
        if (!keepTasks) {
            _confirmedTasks.value = emptyList()
            resetSelection()
        }
    }

    private fun sendTelegramMessage(message: String) {
        shareManager.sendTimerMessage(message)
    }
}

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
