package com.study.clock.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 텔레그램 발송 단계별 로그.
 * 발송이 어느 단계(URL 없음 / 대상 없음 / 서버 응답 오류 / 네트워크 예외)에서
 * 실패하는지 추적하기 위한 진단용 로그. 메모리 + 파일에 최근 200건 유지.
 */
object TelegramLogger {
    private const val MAX_ENTRIES = 200
    private const val FILE_NAME = "telegram_send_log.txt"

    val entries = MutableStateFlow<List<String>>(emptyList())
    private var logFile: File? = null
    private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss", Locale.KOREA)

    @Synchronized
    fun init(context: Context) {
        if (logFile != null) return
        val file = File(context.filesDir, FILE_NAME)
        logFile = file
        try {
            if (file.exists()) entries.value = file.readLines().takeLast(MAX_ENTRIES)
        } catch (_: Exception) {}
    }

    @Synchronized
    fun log(message: String) {
        android.util.Log.d("TelegramLog", message)
        val line = "${timeFormat.format(Date())}  $message"
        val updated = (entries.value + line).takeLast(MAX_ENTRIES)
        entries.value = updated
        try {
            logFile?.writeText(updated.joinToString("\n"))
        } catch (_: Exception) {}
    }

    @Synchronized
    fun clear() {
        entries.value = emptyList()
        try { logFile?.delete() } catch (_: Exception) {}
    }
}
