package com.homework.clock.data

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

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
            val service = getTelegramService()
            if (service != null) {
                val list = service.getConnections(studentId.value)
                connections.value = list
            }
            isLoading.value = false
        }
    }

    fun startPairing() {
        val service = getTelegramService()
        if (service == null) return
        pairingStatus.value = PairingState.PENDING
        isLoading.value = true
        coroutineScope.launch(Dispatchers.IO) {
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
        pairingJob = coroutineScope.launch(Dispatchers.IO) {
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
        coroutineScope.launch {
            repository.clearPairing()
            pairingStatus.value = PairingState.IDLE
        }
    }

    fun sendMessage(message: String) {
        coroutineScope.launch(Dispatchers.IO) {
            val service = getTelegramService()
            if (service == null) return@launch
            try {
                service.sendMessage(studentId.value, message)
            } catch (e: Exception) { e.printStackTrace() }
        }
    }

    fun getPairingDeepLink(): String {
        val code = pairingCode.value
        return "https://t.me/HomeworkClockBot?start=$code"
    }
}
