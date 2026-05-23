package com.homework.clock.data

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.flow.first

enum class PairingState {
    IDLE, PENDING, CONNECTED, ERROR, TIMEOUT
}

/**
 * 텔레그램 공유 관련 비즈니스 로직을 담당하는 매니저 클래스.
 * SettingsViewModel이 너무 비대해지는 것을 방지하기 위해 분리되었습니다.
 */
class TelegramShareManager(
    private val repository: SettingsRepository,
    private val coroutineScope: CoroutineScope
) {
    val scriptUrl = repository.scriptUrl.stateIn(coroutineScope, SharingStarted.Eagerly, "")
    val parentChatId = repository.parentChatId.stateIn(coroutineScope, SharingStarted.Eagerly, "")
    val pairingCode = repository.pairingCode.stateIn(coroutineScope, SharingStarted.Eagerly, "")
    val pairingStatus = MutableStateFlow(PairingState.IDLE)
    val studentId = repository.studentId.stateIn(coroutineScope, SharingStarted.Eagerly, "")
    val isParentConnected = parentChatId.map { it.isNotEmpty() }.stateIn(coroutineScope, SharingStarted.Eagerly, false)
    val connectionsConfig = repository.connectionsConfig.stateIn(coroutineScope, SharingStarted.Eagerly, emptyList())
    
    val pendingTargetName = MutableStateFlow("이름 없음")
    val connections = MutableStateFlow<List<String>>(emptyList())
    val isLoading = MutableStateFlow(false)
 
    private var _telegramService: TelegramService? = null
    private var pairingJob: Job? = null

    private fun getTelegramService(): TelegramService? {
        val url = scriptUrl.value
        if (url.isEmpty()) return null
        if (_telegramService == null) {
            _telegramService = TelegramService(url)
        }
        return _telegramService
    }

    fun fetchConnections() {
        coroutineScope.launch(Dispatchers.IO) {
            isLoading.value = true
            val sId = if (studentId.value.isEmpty()) {
                repository.studentId.first { it.isNotEmpty() }
            } else {
                studentId.value
            }
            val url = if (scriptUrl.value.isEmpty()) {
                repository.scriptUrl.first { it.isNotEmpty() }
            } else {
                scriptUrl.value
            }
            val service = TelegramService(url)
            val list = service.getConnections(sId)
            connections.value = list
            
            // 서버에서 가져온 실제 연결들을 로컬 Preference DB와 즉시 자동 동기화하여 이식
            val currentConfigs = connectionsConfig.value
            list.forEach { chatId ->
                val exists = currentConfigs.any { it.chatId == chatId }
                if (!exists) {
                    val autoConfig = ConnectionConfig(
                        chatId = chatId,
                        name = "부모님",
                        timerEnabled = true,
                        focusEnabled = true,
                        isBlocked = false
                    )
                    repository.saveConnectionConfig(autoConfig)
                }
            }
            
            isLoading.value = false
        }
    }
 
    fun startPairing(targetName: String) {
        pendingTargetName.value = targetName.trim().ifEmpty { "이름 없음" }
        pairingStatus.value = PairingState.PENDING
        isLoading.value = true
        coroutineScope.launch(Dispatchers.IO) {
            val sId = if (studentId.value.isEmpty()) {
                repository.studentId.first { it.isNotEmpty() }
            } else {
                studentId.value
            }
            val url = if (scriptUrl.value.isEmpty()) {
                repository.scriptUrl.first { it.isNotEmpty() }
            } else {
                scriptUrl.value
            }
            val service = TelegramService(url)
            val code = service.createPairing(sId)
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
        pairingJob = coroutineScope.launch(Dispatchers.IO) {
            val url = if (scriptUrl.value.isEmpty()) {
                repository.scriptUrl.first { it.isNotEmpty() }
            } else {
                scriptUrl.value
            }
            val code = if (pairingCode.value.isEmpty()) {
                repository.pairingCode.first { it.isNotEmpty() }
            } else {
                pairingCode.value
            }
            val service = TelegramService(url)
            for (i in 0 until 60) { // 5분간 (5초 x 60회)
                val result = service.checkPairing(code)
                if (result.status == "connected" && result.chatId.isNotEmpty()) {
                    repository.saveParentChatId(result.chatId)
                    
                    // 신규 연결된 대상을 입력했던 이름과 함께 로컬 설정에 매핑해서 저장
                    val newConfig = ConnectionConfig(
                        chatId = result.chatId,
                        name = pendingTargetName.value,
                        timerEnabled = true,
                        focusEnabled = true,
                        isBlocked = false
                    )
                    repository.saveConnectionConfig(newConfig)
                    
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
        coroutineScope.launch {
            repository.clearPairing()
            pairingStatus.value = PairingState.IDLE
        }
    }

    fun sendTimerMessage(message: String) {
        coroutineScope.launch(Dispatchers.IO) {
            val service = getTelegramService()
            if (service == null) return@launch
            
            connectionsConfig.value.forEach { config ->
                if (!config.isBlocked && config.timerEnabled) {
                    try {
                        val response = service.sendMessageToTarget(studentId.value, config.chatId, message)
                        if (!response.success && response.error == "blocked_by_user") {
                            saveConnectionConfig(config.copy(isBlocked = true))
                        }
                    } catch (e: Exception) { e.printStackTrace() }
                }
            }
        }
    }

    fun sendFocusReport(subject: String, score: Int, totalMinutes: Int) {
        coroutineScope.launch(Dispatchers.IO) {
            val service = getTelegramService()
            if (service == null) return@launch
            
            connectionsConfig.value.forEach { config ->
                if (!config.isBlocked && config.focusEnabled) {
                    try {
                        val response = service.sendReportToTarget(studentId.value, config.chatId, subject, score, totalMinutes)
                        if (!response.success && response.error == "blocked_by_user") {
                            saveConnectionConfig(config.copy(isBlocked = true))
                        }
                    } catch (e: Exception) { e.printStackTrace() }
                }
            }
        }
    }

    fun getPairingDeepLink(): String {
        val code = pairingCode.value
        return "https://t.me/homeworkclock_telegrambot?start=$code"
    }

    fun saveConnectionConfig(config: ConnectionConfig) {
        coroutineScope.launch {
            repository.saveConnectionConfig(config)
        }
    }

    fun removeConnectionConfig(chatId: String) {
        coroutineScope.launch {
            repository.removeConnectionConfig(chatId)
            withContext(Dispatchers.IO) {
                try {
                    getTelegramService()?.removeConnection(studentId.value, chatId)
                } catch (e: Exception) {}
            }
        }
    }
}
