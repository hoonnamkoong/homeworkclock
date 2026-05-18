package com.homework.clock.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.homework.clock.data.HomeworkTask
import com.homework.clock.data.SettingsRepository
import com.homework.clock.data.ConcentrationDao
import com.homework.clock.data.ConcentrationRecord
import com.homework.clock.data.TelegramService
import com.homework.clock.utils.NotificationHelper
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import com.homework.clock.concentration.engine.ConcentrationManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.UUID

enum class PairingState {
    IDLE, PENDING, CONNECTED, ERROR, TIMEOUT
}

class SettingsViewModel(
    private val repository: SettingsRepository,
    private val concentrationDao: ConcentrationDao
) : ViewModel() {
    // --- 설정 화면 관련 상태 ---
    val subjects = MutableStateFlow(listOf("수학", "영어", "국어", "과학", "사회"))
    val categories = MutableStateFlow(listOf("학교", "학원", "집"))
    
    val currentSubject = MutableStateFlow<String?>(null)
    val currentCategory = MutableStateFlow<String?>(null)
    val currentTime = MutableStateFlow(25L) // 기본 25분
    val currentReminders = MutableStateFlow<Set<Long>>(setOf(10L)) // 기본 10분 전
    
    private val editingTask = MutableStateFlow<HomeworkTask?>(null)

    // --- 텔레그램 연동 상태 (Apps Script 경유) ---
    val scriptUrl = repository.scriptUrl.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    val parentChatId = repository.parentChatId.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    val pairingCode = repository.pairingCode.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    val pairingStatus = MutableStateFlow(PairingState.IDLE)
    val studentId = repository.studentId.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    val isParentConnected = parentChatId.map { it.isNotEmpty() }.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    
    val connections = MutableStateFlow<List<String>>(emptyList())
    val isLoading = MutableStateFlow(false)

    private var _telegramService: TelegramService? = null
    private fun getTelegramService(): TelegramService? {
        val url = scriptUrl.value
        if (url.isEmpty()) return null
        if (_telegramService == null) {
            _telegramService = TelegramService(url)
        }
        return _telegramService
    }

    fun fetchConnections() {
        viewModelScope.launch(Dispatchers.IO) {
            isLoading.value = true
            val service = getTelegramService()
            if (service != null) {
                val list = service.getConnections(studentId.value)
                connections.value = list
            }
            isLoading.value = false
        }
    }
    private var pairingJob: Job? = null

    // --- 타이머 화면 관련 상태 ---
    private val _confirmedTasks = MutableStateFlow<List<HomeworkTask>>(emptyList())
    val confirmedTasks: StateFlow<List<HomeworkTask>> = _confirmedTasks.asStateFlow()

    val currentIndex = MutableStateFlow(0)
    val currentTaskTimeLeft = MutableStateFlow(0L)
    val isRunning = MutableStateFlow(false)
    val showCompletionDialog = MutableStateFlow(false)
    
    // 집중도 관련 상태
    private val concentrationManager = ConcentrationManager()
    val currentConcentrationState = MutableStateFlow("CALIBRATING")
    val currentConcentrationScore = MutableStateFlow(100)
    
    val inactivitySeconds = MutableStateFlow(0)
    val isSleepMode = MutableStateFlow(false)
    
    // 신규: 집중도 기록 데이터
    val allRecords = concentrationDao.getAllRecords().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        viewModelScope.launch {
            repository.studentId.take(1).collect { id ->
                if (id.isEmpty()) {
                    val newId = UUID.randomUUID().toString().take(12)
                    repository.saveStudentId(newId)
                }
            }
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

    fun isEditing(): Boolean = editingTask.value != null

    fun editTask(task: HomeworkTask) {
        editingTask.value = task
        currentSubject.value = task.subject
        currentCategory.value = task.category
        currentTime.value = task.totalSeconds / 60
        currentReminders.value = task.alertSecondsList.map { (task.totalSeconds - it) / 60 }.toSet()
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
        val alerts = currentReminders.value.map { (currentTime.value - it) * 60 }.filter { it > 0 }
        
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

    fun startPairing() {
        val service = getTelegramService()
        if (service == null) return
        pairingStatus.value = PairingState.PENDING
        isLoading.value = true
        viewModelScope.launch(Dispatchers.IO) {
            val code = service.createPairing(studentId.value)
            isLoading.value = false
            if (code != null) {
                repository.savePairingCode(code)
                startPairingPolling()
            } else {
                pairingStatus.value = PairingState.ERROR
            }
        }
    }

    private fun startPairingPolling() {
        pairingJob?.cancel()
        pairingJob = viewModelScope.launch(Dispatchers.IO) {
            val service = getTelegramService()
            val code = pairingCode.value
            if (service == null || code.isEmpty()) return@launch
            for (i in 0 until 60) { // 5분간 (5초 x 60회)
                val result = service.checkPairing(code)
                if (result.status == "connected" && result.chatId.isNotEmpty()) {
                    repository.saveParentChatId(result.chatId)
                    pairingStatus.value = PairingState.CONNECTED
                    fetchConnections()
                    break
                }
                delay(5000)
            }
            if (pairingStatus.value == PairingState.PENDING) {
                pairingStatus.value = PairingState.TIMEOUT // 타임아웃
            }
        }
    }

    fun disconnectParent() {
        pairingJob?.cancel()
        viewModelScope.launch {
            repository.clearPairing()
            pairingStatus.value = PairingState.IDLE
        }
    }

    fun getPairingDeepLink(): String {
        val code = pairingCode.value
        return "https://t.me/HomeworkClockBot?start=$code"
    }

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
        sendTelegramMessage("${task.subject} ${task.category} ${task.totalSeconds / 60}분 과제를 시작합니다.")
        startTimerLoop()
    }

    private fun startTimerLoop() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (isRunning.value && currentTaskTimeLeft.value > 0) {
                delay(1000L)
                currentTaskTimeLeft.value -= 1
                inactivitySeconds.value += 1
                
                currentTask.value?.let { task ->
                    if (task.alertSecondsList.contains(currentTaskTimeLeft.value)) {
                        notificationHelper?.showNotification(
                            "미리 알림",
                            "${task.subject} 종료까지 ${currentTaskTimeLeft.value / 60}분 남았습니다!",
                            isCompletion = false
                        )
                    }
                }

                if (inactivitySeconds.value >= 60) isSleepMode.value = true

                if (currentTaskTimeLeft.value <= 0L) {
                    isRunning.value = false
                    showCompletionDialog.value = true
                    isSleepMode.value = false
                    currentTask.value?.let { task ->
                        notificationHelper?.showNotification("과제 완료", "${task.subject} 시간이 종료되었습니다!", isCompletion = true)
                    }
                }
            }
        }
    }

    fun stopTimer() {
        isRunning.value = false
        timerJob?.cancel()
    }

    fun finishEarly() {
        isRunning.value = false
        timerJob?.cancel()
        showCompletionDialog.value = true
    }

    fun completeTask() {
        val task = currentTask.value
        sendTelegramMessage("${task?.subject} ${task?.category} 숙제를 마쳤습니다.")
        
        // 집중도 기록 저장
        val score = currentConcentrationScore.value
        val subject = task?.subject ?: "기타"
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            concentrationDao.insertRecord(
                ConcentrationRecord(
                    timestamp = now,
                    subject = subject,
                    score = score,
                    focusedSeconds = 0L,
                    distractedSeconds = 0L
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

    fun resetSleepMode() { inactivitySeconds.value = 0; isSleepMode.value = false }
    fun resetInactivity() = resetSleepMode()

    fun recalibrate() {
        concentrationManager.reset()
        currentConcentrationState.value = "CALIBRATING"
        currentConcentrationScore.value = 100
    }

    fun handleConcentrationResult(result: FaceLandmarkerResult?) {
        if (!isRunning.value) return
        val gazeResult = concentrationManager.processResult(result)
        currentConcentrationState.value = gazeResult.state
        currentConcentrationScore.value = concentrationManager.getAverageScore()
    }

    private fun sendTelegramMessage(message: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val service = getTelegramService()
            if (service == null) return@launch
            try {
                service.sendMessage(studentId.value, message)
            } catch (e: Exception) { e.printStackTrace() }
        }
    }
}

class SettingsViewModelFactory(
    private val repository: SettingsRepository,
    private val concentrationDao: ConcentrationDao
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return SettingsViewModel(repository, concentrationDao) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
