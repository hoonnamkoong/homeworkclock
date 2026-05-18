package com.homework.clock.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.scalars.ScalarsConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.net.URLEncoder

/**
 * Google Apps Script를 경유하여 텔레그램 봇 API와 통신하는 서비스.
 * Retrofit을 사용하여 안정성을 높였습니다.
 */
class TelegramService(private val scriptUrl: String) {

    private val api: TelegramApi by lazy {
        // scriptUrl은 대략 "https://script.google.com/macros/s/.../exec" 형태입니다.
        // Retrofit은 base URL이 "/"로 끝나야 하므로, 쿼리 파라미터를 제외한 기본 URL을 추출합니다.
        val baseUrl = if (scriptUrl.contains("?")) {
            scriptUrl.substringBefore("?")
        } else {
            scriptUrl
        }.let {
            if (it.endsWith("/")) it else "$it/"
        }

        Retrofit.Builder()
            .baseUrl(baseUrl)
            .addConverterFactory(ScalarsConverterFactory.create())
            .build()
            .create(TelegramApi::class.java)
    }

    /**
     * 페어링 코드를 생성합니다.
     */
    suspend fun createPairing(studentId: String): String? = withContext(Dispatchers.IO) {
        try {
            val response = api.createPairing(studentId = studentId)
            if (response.isSuccessful) {
                val body = response.body() ?: return@withContext null
                val json = JSONObject(body)
                if (json.optBoolean("success")) json.getString("pairingCode") else null
            } else null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * 페어링 상태를 확인합니다.
     */
    suspend fun checkPairing(code: String): PairingStatus = withContext(Dispatchers.IO) {
        try {
            val response = api.checkPairing(code = code)
            if (response.isSuccessful) {
                val body = response.body() ?: return@withContext PairingStatus("error", "")
                val json = JSONObject(body)
                if (json.optBoolean("success")) {
                    val status = json.getString("status")
                    val chatId = json.optString("chatId", "")
                    PairingStatus(status = status, chatId = chatId)
                } else {
                    PairingStatus("not_found", "")
                }
            } else {
                PairingStatus("error", "")
            }
        } catch (e: Exception) {
            e.printStackTrace()
            PairingStatus("error", "")
        }
    }

    /**
     * 연결된 모든 대상에게 메시지를 전송합니다.
     */
    suspend fun sendMessage(studentId: String, message: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val response = api.sendMessage(studentId = studentId, message = message)
            if (response.isSuccessful) {
                val body = response.body() ?: return@withContext false
                val json = JSONObject(body)
                json.optBoolean("success")
            } else false
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    /**
     * 연결된 모든 대상에게 일일 집중도 리포트를 전송합니다.
     */
    suspend fun sendReport(studentId: String, subject: String, score: Int, totalMinutes: Int): Boolean = withContext(Dispatchers.IO) {
        try {
            val response = api.sendReport(
                studentId = studentId,
                subject = subject,
                score = score.toString(),
                totalMinutes = totalMinutes.toString()
            )
            if (response.isSuccessful) {
                val body = response.body() ?: return@withContext false
                val json = JSONObject(body)
                json.optBoolean("success")
            } else false
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    /**
     * 연결된 모든 Chat ID 목록을 가져옵니다.
     */
    suspend fun getConnections(studentId: String): List<String> = withContext(Dispatchers.IO) {
        try {
            val response = api.getConnections(studentId = studentId)
            if (response.isSuccessful) {
                val body = response.body() ?: return@withContext emptyList()
                val json = JSONObject(body)
                if (json.optBoolean("success")) {
                    val arr = json.getJSONArray("connections")
                    val list = mutableListOf<String>()
                    for (i in 0 until arr.length()) {
                        list.add(arr.getString(i))
                    }
                    list
                } else {
                    emptyList()
                }
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }
}

interface TelegramApi {
    @GET(".")
    suspend fun createPairing(
        @Query("action") action: String = "createPairing",
        @Query("studentId") studentId: String
    ): Response<String>

    @GET(".")
    suspend fun checkPairing(
        @Query("action") action: String = "checkPairing",
        @Query("code") code: String
    ): Response<String>

    @GET(".")
    suspend fun sendMessage(
        @Query("action") action: String = "sendMessage",
        @Query("studentId") studentId: String,
        @Query("message") message: String
    ): Response<String>

    @GET(".")
    suspend fun sendReport(
        @Query("action") action: String = "sendReport",
        @Query("studentId") studentId: String,
        @Query("subject") subject: String,
        @Query("score") score: String,
        @Query("totalMinutes") totalMinutes: String
    ): Response<String>

    @GET(".")
    suspend fun getConnections(
        @Query("action") action: String = "getConnections",
        @Query("studentId") studentId: String
    ): Response<String>
}

data class PairingStatus(val status: String, val chatId: String)
