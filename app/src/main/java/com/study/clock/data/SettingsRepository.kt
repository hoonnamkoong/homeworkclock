package com.study.clock.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsRepository(val context: Context) {
    private val SCRIPT_URL_KEY = stringPreferencesKey("script_url")
    private val PARENT_CHAT_ID = stringPreferencesKey("parent_chat_id")
    private val PAIRING_CODE = stringPreferencesKey("pairing_code")
    private val STUDENT_ID = stringPreferencesKey("student_id")
    private val CONNECTIONS_CONFIG = stringPreferencesKey("connections_config")
    private val GAZE_LOGGING_ENABLED = androidx.datastore.preferences.core.booleanPreferencesKey("gaze_logging_enabled")
    private val MY_NAME_KEY = stringPreferencesKey("my_name")
    private val REALTIME_FEEDBACK_ENABLED = androidx.datastore.preferences.core.booleanPreferencesKey("realtime_feedback_enabled")
    private val SOUND_ALERT_ENABLED = androidx.datastore.preferences.core.booleanPreferencesKey("sound_alert_enabled")

    val gazeLoggingEnabled: Flow<Boolean> = context.dataStore.data.map {
        it[GAZE_LOGGING_ENABLED] ?: false
    }

    // 실시간 경고(화면 환기)·경고음. 기본 켬 — 꺼져 있으면 학생에게 피드백이 전혀 닿지 않는다.
    val realtimeFeedbackEnabled: Flow<Boolean> = context.dataStore.data.map {
        it[REALTIME_FEEDBACK_ENABLED] ?: true
    }

    val soundAlertEnabled: Flow<Boolean> = context.dataStore.data.map {
        it[SOUND_ALERT_ENABLED] ?: true
    }

    suspend fun saveRealtimeFeedbackEnabled(enabled: Boolean) {
        context.dataStore.edit { it[REALTIME_FEEDBACK_ENABLED] = enabled }
    }

    suspend fun saveSoundAlertEnabled(enabled: Boolean) {
        context.dataStore.edit { it[SOUND_ALERT_ENABLED] = enabled }
    }

    // 학생 고유 ID (기기 식별용)
    val studentId: Flow<String> = context.dataStore.data.map {
        it[STUDENT_ID] ?: ""
    }

    // Google Apps Script 배포 URL
    val scriptUrl: Flow<String> = context.dataStore.data.map {
        it[SCRIPT_URL_KEY] ?: "https://script.google.com/macros/s/AKfycbx5V7YKvE7yW2C4UjoUJDJ8jllIpIyLW3nuvmVyAVpQXNRvN2unvBPgZ_8m3G0jqSgg/exec"
    }

    // 연결된 부모님의 Chat ID
    val parentChatId: Flow<String> = context.dataStore.data.map {
        it[PARENT_CHAT_ID] ?: ""
    }

    // 현재 진행 중인 페어링 코드
    val pairingCode: Flow<String> = context.dataStore.data.map {
        it[PAIRING_CODE] ?: ""
    }

    // 대상별 연결 설정 (JSON 포맷)
    val connectionsConfig: Flow<List<ConnectionConfig>> = context.dataStore.data.map { preferences ->
        val raw = preferences[CONNECTIONS_CONFIG] ?: "[]"
        try {
            val array = org.json.JSONArray(raw)
            List(array.length()) { i -> ConnectionConfig.fromJson(array.getJSONObject(i)) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    suspend fun saveScriptUrl(url: String) {
        context.dataStore.edit { it[SCRIPT_URL_KEY] = url }
    }

    suspend fun saveParentChatId(chatId: String) {
        context.dataStore.edit { it[PARENT_CHAT_ID] = chatId }
    }

    suspend fun savePairingCode(code: String) {
        context.dataStore.edit { it[PAIRING_CODE] = code }
    }

    suspend fun saveStudentId(id: String) {
        context.dataStore.edit { it[STUDENT_ID] = id }
    }

    suspend fun saveConnectionConfig(config: ConnectionConfig) {
        context.dataStore.edit { preferences ->
            val raw = preferences[CONNECTIONS_CONFIG] ?: "[]"
            val array = try { org.json.JSONArray(raw) } catch (e: Exception) { org.json.JSONArray() }
            val list = MutableList(array.length()) { i -> ConnectionConfig.fromJson(array.getJSONObject(i)) }
            
            val index = list.indexOfFirst { it.chatId == config.chatId }
            if (index >= 0) {
                list[index] = config
            } else {
                list.add(config)
            }
            
            val newArray = org.json.JSONArray()
            list.forEach { newArray.put(it.toJson()) }
            preferences[CONNECTIONS_CONFIG] = newArray.toString()
        }
    }

    suspend fun removeConnectionConfig(chatId: String) {
        context.dataStore.edit { preferences ->
            val raw = preferences[CONNECTIONS_CONFIG] ?: "[]"
            val array = try { org.json.JSONArray(raw) } catch (e: Exception) { org.json.JSONArray() }
            val list = MutableList(array.length()) { i -> ConnectionConfig.fromJson(array.getJSONObject(i)) }.filter { it.chatId != chatId }
            
            val newArray = org.json.JSONArray()
            list.forEach { newArray.put(it.toJson()) }
            preferences[CONNECTIONS_CONFIG] = newArray.toString()
        }
    }

    suspend fun clearPairing() {
        context.dataStore.edit {
            it.remove(PARENT_CHAT_ID)
            it.remove(PAIRING_CODE)
        }
    }

    suspend fun saveGazeLoggingEnabled(enabled: Boolean) {
        context.dataStore.edit {
            it[GAZE_LOGGING_ENABLED] = enabled
        }
    }

    val myName: Flow<String> = context.dataStore.data.map {
        it[MY_NAME_KEY] ?: ""
    }

    suspend fun saveMyName(name: String) {
        context.dataStore.edit { it[MY_NAME_KEY] = name }
    }

    suspend fun clearPairingCode() {
        context.dataStore.edit { it.remove(PAIRING_CODE) }
    }
}
