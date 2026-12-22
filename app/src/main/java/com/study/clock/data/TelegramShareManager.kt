package com.study.clock.data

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
    val pendingTimerEnabled = MutableStateFlow(true)
    val pendingFocusEnabled = MutableStateFlow(true)
    val connections = MutableStateFlow<List<String>>(emptyList())
    val isLoading = MutableStateFlow(false)
    val myName = repository.myName.stateIn(coroutineScope, SharingStarted.Eagerly, "")

    private var _telegramService: TelegramService? = null
    private var pairingJob: Job? = null

    init {
        TelegramLogger.init(repository.context)
        coroutineScope.launch {
            // 저장된 pairingCode가 있으면 앱 재시작 시 자동으로 폴링 재개
            val code = repository.pairingCode.first()
            if (code.isNotEmpty()) {
                pairingStatus.value = PairingState.PENDING
                startPairingPolling()
            }
            // 마이그레이션: parentChatId는 있지만 connectionsConfig에 없으면 자동 추가
            val chatId = repository.parentChatId.first()
            if (chatId.isNotEmpty()) {
                val configs = repository.connectionsConfig.first()
                if (configs.none { it.chatId == chatId }) {
                    repository.saveConnectionConfig(
                        ConnectionConfig(chatId = chatId, name = "부모님", timerEnabled = true, focusEnabled = true, isBlocked = false)
                    )
                }
            }
        }
    }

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
                        name = pendingTargetName.value.ifEmpty { "알 수 없음" },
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
            val sId = if (studentId.value.isEmpty()) {
                repository.studentId.first { it.isNotEmpty() }
            } else {
                studentId.value
            }
            val service = TelegramService(url)
            // 폴링 시작 시점의 서버 연결 목록 스냅샷 (새 연결 감지용)
            // 로컬 config가 아닌 서버 기준으로 비교해야 fresh install 시 오래된 연결을 오탐하지 않음
            val initialChatIds = service.getConnections(sId).toSet()

            for (i in 0 until 60) { // 5분간 (5초 x 60회)
                // 방법 1: checkPairing API로 확인
                val result = service.checkPairing(code)
                if (result.status == "connected" && result.chatId.isNotEmpty()) {
                    onConnectionEstablished(result.chatId)
                    break
                }
                // 방법 2 (폴백): getConnections로 새 chatId 직접 감지
                val currentChatIds = service.getConnections(sId).toSet()
                val newChatId = (currentChatIds - initialChatIds).firstOrNull()
                if (newChatId != null) {
                    onConnectionEstablished(newChatId)
                    break
                }
                delay(5000)
            }
            if (pairingStatus.value == PairingState.PENDING) {
                pairingStatus.value = PairingState.TIMEOUT
            }
        }
    }

    private suspend fun onConnectionEstablished(chatId: String) {
        repository.saveParentChatId(chatId)
        repository.clearPairingCode()
        val newConfig = ConnectionConfig(
            chatId = chatId,
            name = pendingTargetName.value,
            timerEnabled = pendingTimerEnabled.value,
            focusEnabled = pendingFocusEnabled.value,
            isBlocked = false
        )
        repository.saveConnectionConfig(newConfig)
        pairingStatus.value = PairingState.CONNECTED
        fetchConnections()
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
            TelegramLogger.log("[타이머] 발송 시작: \"$message\"")
            val service = getTelegramService()
            if (service == null) {
                TelegramLogger.log("[타이머] ❌ 중단: 스크립트 URL이 비어 있음")
                return@launch
            }
            val name = myName.value
            val finalMessage = if (name.isNotEmpty()) "${name}님이 $message" else message

            val configs = connectionsConfig.value
            if (configs.isEmpty()) {
                TelegramLogger.log("[타이머] ❌ 중단: 연결된 대상 없음 (로컬 설정 0개)")
                return@launch
            }
            configs.forEach { config ->
                if (!config.isBlocked && config.timerEnabled) {
                    try {
                        val response = service.sendMessageToTarget(studentId.value, config.chatId, finalMessage)
                        if (!response.success && response.error == "blocked_by_user") {
                            saveConnectionConfig(config.copy(isBlocked = true))
                        }
                    } catch (e: Exception) { e.printStackTrace() }
                } else {
                    val reason = if (config.isBlocked) "차단 상태(isBlocked)" else "타이머 공유 꺼짐"
                    TelegramLogger.log("[타이머] 건너뜀(${config.name}/${config.chatId}): $reason")
                }
            }
        }
    }

    fun sendStudyReport(
        subject: String,
        score: Int,
        totalSeconds: Long,
        focusedSeconds: Long,
        absentSeconds: Long,
        chartData: List<Int>
    ) {
        coroutineScope.launch(Dispatchers.IO) {
            val service = getTelegramService() ?: return@launch

            val totalMin = totalSeconds / 60
            val absentMin = absentSeconds / 60
            val endurancePct = if (totalSeconds > 0)
                ((focusedSeconds.toFloat() / totalSeconds) * 100).toInt() else 0
            val scoreEmoji = when {
                score >= 80 -> "🟢"; score >= 60 -> "🟡"; else -> "🔴"
            }
            val caption = "$scoreEmoji $subject ${totalMin}분  |  몰입도 ${score}점  |  착석 ${endurancePct}%  |  부재 ${absentMin}분"

            val jpegBytes = com.study.clock.utils.ChartImageRenderer.render(
                chartData = chartData,
                subject = subject,
                score = score,
                totalSeconds = totalSeconds,
                focusedSeconds = focusedSeconds,
                absentSeconds = absentSeconds
            )

            connectionsConfig.value.forEach { config ->
                if (!config.isBlocked && config.timerEnabled && config.focusEnabled) {
                    try {
                        val response = service.sendPhotoToTarget(config.chatId, caption, jpegBytes)
                        if (!response.success && response.error == "blocked_by_user") {
                            saveConnectionConfig(config.copy(isBlocked = true))
                        }
                    } catch (e: Exception) { e.printStackTrace() }
                }
            }
        }
    }

    fun sendCompletionAndReport(
        subject: String,
        category: String = "",
        actualSeconds: Long,
        score: Int,
        focusedSeconds: Long,
        absentSeconds: Long,
        chartData: List<Int>
    ) {
        coroutineScope.launch(Dispatchers.IO) {
            // 메시지·차트에는 "과목(구분)"으로 표기 (DB 집계용 subject는 그대로 둔다)
            val label = subjectLabel(subject, category)
            TelegramLogger.log("[완료리포트] 발송 시작: $label")
            val service = getTelegramService()
            if (service == null) {
                TelegramLogger.log("[완료리포트] ❌ 중단: 스크립트 URL이 비어 있음")
                return@launch
            }

            val actualMin = actualSeconds / 60
            val absentMin = absentSeconds / 60

            val scoreEmoji = when {
                score >= 80 -> "🟢"; score >= 60 -> "🟡"; else -> "🔴"
            }
            val caption = "$scoreEmoji $label ${actualMin}분 | 몰입도 ${score}점 | 부재 ${absentMin}분"

            val jpegBytes = try {
                com.study.clock.utils.ChartImageRenderer.render(
                    chartData = chartData,
                    subject = label,
                    score = score,
                    totalSeconds = actualSeconds,
                    focusedSeconds = focusedSeconds,
                    absentSeconds = absentSeconds
                )
            } catch (e: Exception) {
                android.util.Log.e("TelegramShare", "차트 렌더링 실패", e)
                TelegramLogger.log("[완료리포트] ⚠️ 차트 렌더링 실패 — 텍스트로 폴백: ${e.message}")
                null
            }

            val configs = connectionsConfig.value
            if (configs.isEmpty()) {
                TelegramLogger.log("[완료리포트] ❌ 중단: 연결된 대상 없음 (로컬 설정 0개)")
                return@launch
            }
            configs.forEach { config ->
                if (config.isBlocked) {
                    TelegramLogger.log("[완료리포트] 건너뜀(${config.name}/${config.chatId}): 차단 상태(isBlocked)")
                    return@forEach
                }
                try {
                    if (jpegBytes != null && config.focusEnabled) {
                        // 차트 이미지 + 캡션으로 한 번에 전송
                        val resp = service.sendPhotoToTarget(config.chatId, caption, jpegBytes)
                        android.util.Log.d("TelegramShare", "sendPhoto(${config.chatId}): success=${resp.success}, error=${resp.error}")
                        if (!resp.success) {
                            if (resp.error == "blocked_by_user") {
                                saveConnectionConfig(config.copy(isBlocked = true))
                                return@forEach
                            }
                            // 사진 전송 실패 시 텍스트로 폴백 (timerEnabled인 경우)
                            if (config.timerEnabled) {
                                val reportText = "📚 $label\n⏱ 총 학습시간: ${actualMin}분\n🚶 부재 시간: ${absentMin}분\n🎯 평균 집중도: ${score}점"
                                service.sendMessageToTarget(studentId.value, config.chatId, reportText)
                            }
                        }
                    } else if (config.timerEnabled) {
                        // focusEnabled 꺼져 있거나 렌더 실패 시 텍스트만 전송
                        val reportText = "📚 $label\n⏱ 총 학습시간: ${actualMin}분\n🚶 부재 시간: ${absentMin}분\n🎯 평균 집중도: ${score}점"
                        val resp = service.sendMessageToTarget(studentId.value, config.chatId, reportText)
                        if (!resp.success && resp.error == "blocked_by_user") {
                            saveConnectionConfig(config.copy(isBlocked = true))
                        }
                    } else {
                        TelegramLogger.log("[완료리포트] 건너뜀(${config.name}/${config.chatId}): 타이머·집중도 공유 모두 꺼짐")
                    }
                } catch (e: Exception) {
                    android.util.Log.e("TelegramShare", "전송 실패(${config.chatId})", e)
                    TelegramLogger.log("[완료리포트] ❌ 전송 중 예외(${config.chatId}): ${e.message}")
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
        // startgroup: 부모가 링크를 누르면 봇을 그룹에 추가하고, 추가 즉시
        // 해당 그룹에 /start <code>가 자동 전송되어 그룹 chat_id로 페어링된다.
        return "https://t.me/Studytimer_Telegrambot?startgroup=$code"
    }

    fun cancelPairing() {
        pairingJob?.cancel()
        pairingJob = null
        coroutineScope.launch { repository.clearPairingCode() }
        pairingStatus.value = PairingState.IDLE
    }

    fun saveMyName(name: String) {
        coroutineScope.launch { repository.saveMyName(name) }
    }

    fun saveConnectionConfig(config: ConnectionConfig) {
        coroutineScope.launch {
            repository.saveConnectionConfig(config)
        }
    }

    fun removeConnectionConfig(chatId: String) {
        coroutineScope.launch {
            repository.removeConnectionConfig(chatId)
            connections.value = connections.value.filter { it != chatId }
            withContext(Dispatchers.IO) {
                try {
                    getTelegramService()?.removeConnection(studentId.value, chatId)
                } catch (e: Exception) {}
            }
        }
    }
}
