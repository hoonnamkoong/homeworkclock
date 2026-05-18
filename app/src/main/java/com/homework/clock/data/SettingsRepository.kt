package com.homework.clock.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {
    private val SCRIPT_URL_KEY = stringPreferencesKey("script_url")
    private val PARENT_CHAT_ID = stringPreferencesKey("parent_chat_id")
    private val PAIRING_CODE = stringPreferencesKey("pairing_code")
    private val STUDENT_ID = stringPreferencesKey("student_id")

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

    suspend fun clearPairing() {
        context.dataStore.edit {
            it.remove(PARENT_CHAT_ID)
            it.remove(PAIRING_CODE)
        }
    }
}
