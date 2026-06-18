package com.study.clock.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import okhttp3.MediaType
import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.scalars.ScalarsConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query
import retrofit2.http.Url

/**
 * Google Apps Script를 경유하여 텔레그램 봇 API와 통신하는 서비스.
 * Retrofit을 사용하여 안정성을 높였습니다.
 */
class TelegramService(private val scriptUrl: String) {

    private val api: TelegramApi by lazy {
        val okHttpClient = okhttp3.OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor { chain ->
                val request = chain.request()
                var response = chain.proceed(request)
                var redirectCount = 0
                while (response.isRedirect && redirectCount < 5) {
                    val location = response.header("Location") ?: break
                    response.close()
                    // GAS는 doPost 처리 후 302로 결과(googleusercontent)로 리다이렉트한다.
                    // 표준 302 동작대로 GET으로 따라가야 한다. POST 메서드/본문을 유지하면
                    // 결과 서버가 거부해 사진(POST) 전송만 실패한다(메시지 GET은 영향 없음).
                    response = chain.proceed(
                        request.newBuilder().url(location).get().build()
                    )
                    redirectCount++
                }
                response
            }
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .build()

        Retrofit.Builder()
            .baseUrl("https://script.google.com/")
            .client(okHttpClient)
            .addConverterFactory(ScalarsConverterFactory.create())
            .build()
            .create(TelegramApi::class.java)
    }

    /**
     * 페어링 코드를 생성합니다.
     */
    suspend fun createPairing(studentId: String): String? = withContext(Dispatchers.IO) {
        try {
            val response = api.createPairing(url = scriptUrl, studentId = studentId)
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
            val response = api.checkPairing(url = scriptUrl, code = code)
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
     * GAS 응답 본문을 ApiResponse로 파싱하고 단계별 진단 로그를 남깁니다.
     * 배포본이 예외를 던지면 GAS가 JSON 대신 HTML 오류 페이지를 반환하므로 이를 구분해 기록합니다.
     */
    private fun parseAndLog(tag: String, body: String?): ApiResponse {
        if (body == null) {
            TelegramLogger.log("[$tag] ❌ 서버 응답 본문 없음")
            return ApiResponse(false, "empty_body")
        }
        val trimmed = body.trim()
        if (!trimmed.startsWith("{")) {
            // HTML 태그를 걷어내고 GAS 예외 메시지만 추출
            val text = trimmed.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim()
            TelegramLogger.log("[$tag] ❌ JSON 아닌 응답(GAS 스크립트 예외 — 배포 버전 확인 필요): ${text.take(200)}")
            return ApiResponse(false, "gas_exception")
        }
        return try {
            val json = JSONObject(trimmed)
            val result = ApiResponse(json.optBoolean("success"), if (json.has("error")) json.getString("error") else null)
            if (result.success) {
                TelegramLogger.log("[$tag] ✅ 전송 성공")
            } else {
                TelegramLogger.log("[$tag] ❌ 서버가 실패 응답: ${result.error}")
            }
            result
        } catch (e: Exception) {
            TelegramLogger.log("[$tag] ❌ 응답 파싱 실패: ${trimmed.take(120)}")
            ApiResponse(false, "parse_error")
        }
    }

    /**
     * 특정 대상에게 메시지를 전송합니다.
     */
    suspend fun sendMessageToTarget(studentId: String, chatId: String, message: String): ApiResponse = withContext(Dispatchers.IO) {
        try {
            val response = api.sendMessageToTarget(url = scriptUrl, studentId = studentId, chatId = chatId, message = message)
            if (response.isSuccessful) {
                parseAndLog("메시지→$chatId", response.body())
            } else {
                TelegramLogger.log("[메시지→$chatId] ❌ HTTP ${response.code()}")
                ApiResponse(false, "http_error_${response.code()}")
            }
        } catch (e: Exception) {
            e.printStackTrace()
            TelegramLogger.log("[메시지→$chatId] ❌ 네트워크 예외: ${e.message}")
            ApiResponse(false, "network_error")
        }
    }

    /**
     * 특정 대상에게 일일 집중도 리포트를 전송합니다.
     */
    suspend fun sendReportToTarget(studentId: String, chatId: String, subject: String, score: Int, totalMinutes: Int): ApiResponse = withContext(Dispatchers.IO) {
        try {
            val response = api.sendReportToTarget(
                url = scriptUrl,
                studentId = studentId,
                chatId = chatId,
                subject = subject,
                score = score.toString(),
                totalMinutes = totalMinutes.toString()
            )
            if (response.isSuccessful) {
                parseAndLog("리포트→$chatId", response.body())
            } else {
                TelegramLogger.log("[리포트→$chatId] ❌ HTTP ${response.code()}")
                ApiResponse(false, "http_error_${response.code()}")
            }
        } catch (e: Exception) {
            e.printStackTrace()
            TelegramLogger.log("[리포트→$chatId] ❌ 네트워크 예외: ${e.message}")
            ApiResponse(false, "network_error")
        }
    }

    /**
     * 차트 이미지를 base64로 인코딩하여 GAS doPost로 전송합니다.
     */
    suspend fun sendPhotoToTarget(chatId: String, caption: String, jpegBytes: ByteArray): ApiResponse = withContext(Dispatchers.IO) {
        try {
            val base64 = android.util.Base64.encodeToString(jpegBytes, android.util.Base64.NO_WRAP)
            android.util.Log.d("TelegramService", "sendPhoto: chatId=$chatId, imageSize=${jpegBytes.size}B, base64Len=${base64.length}")
            val json = org.json.JSONObject().apply {
                put("action", "sendPhoto")
                put("chatId", chatId)
                put("caption", caption)
                put("imageData", base64)
            }
            val mediaType = MediaType.parse("application/json")
            val body = RequestBody.create(mediaType, json.toString())
            val response = api.sendPhotoToTarget(url = scriptUrl, body = body)
            android.util.Log.d("TelegramService", "sendPhoto HTTP ${response.code()}: isSuccessful=${response.isSuccessful}")
            if (response.isSuccessful) {
                parseAndLog("차트→$chatId", response.body())
            } else {
                android.util.Log.e("TelegramService", "sendPhoto 실패: HTTP ${response.code()}, body=${response.errorBody()?.string()}")
                TelegramLogger.log("[차트→$chatId] ❌ HTTP ${response.code()}")
                ApiResponse(false, "http_error_${response.code()}")
            }
        } catch (e: Exception) {
            android.util.Log.e("TelegramService", "sendPhoto 예외", e)
            TelegramLogger.log("[차트→$chatId] ❌ 네트워크 예외: ${e.message}")
            ApiResponse(false, "network_error")
        }
    }

    /**
     * 특정 대상과의 연결을 해제(삭제)합니다.
     */
    suspend fun removeConnection(studentId: String, chatId: String): ApiResponse = withContext(Dispatchers.IO) {
        try {
            val response = api.removeConnection(url = scriptUrl, studentId = studentId, chatId = chatId)
            if (response.isSuccessful) {
                val body = response.body() ?: return@withContext ApiResponse(false, "empty_body")
                val json = JSONObject(body)
                ApiResponse(json.optBoolean("success"), if (json.has("error")) json.getString("error") else null)
            } else ApiResponse(false, "http_error_${response.code()}")
        } catch (e: Exception) {
            e.printStackTrace()
            ApiResponse(false, "network_error")
        }
    }

    /**
     * 연결된 모든 Chat ID 목록을 가져옵니다.
     */
    suspend fun getConnections(studentId: String): List<String> = withContext(Dispatchers.IO) {
        try {
            val response = api.getConnections(url = scriptUrl, studentId = studentId)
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
    @GET
    suspend fun createPairing(
        @Url url: String,
        @Query("action") action: String = "createPairing",
        @Query("studentId") studentId: String
    ): Response<String>

    @GET
    suspend fun checkPairing(
        @Url url: String,
        @Query("action") action: String = "checkPairing",
        @Query("code") code: String
    ): Response<String>

    @GET
    suspend fun sendMessageToTarget(
        @Url url: String,
        @Query("action") action: String = "sendMessage",
        @Query("studentId") studentId: String,
        @Query("chatId") chatId: String,
        @Query("message") message: String
    ): Response<String>

    @GET
    suspend fun sendReportToTarget(
        @Url url: String,
        @Query("action") action: String = "sendReport",
        @Query("studentId") studentId: String,
        @Query("chatId") chatId: String,
        @Query("subject") subject: String,
        @Query("score") score: String,
        @Query("totalMinutes") totalMinutes: String
    ): Response<String>

    @GET
    suspend fun removeConnection(
        @Url url: String,
        @Query("action") action: String = "removeConnection",
        @Query("studentId") studentId: String,
        @Query("chatId") chatId: String
    ): Response<String>

    @GET
    suspend fun getConnections(
        @Url url: String,
        @Query("action") action: String = "getConnections",
        @Query("studentId") studentId: String
    ): Response<String>

    @POST
    suspend fun sendPhotoToTarget(
        @Url url: String,
        @Body body: okhttp3.RequestBody
    ): Response<String>
}

data class PairingStatus(val status: String, val chatId: String)
data class ApiResponse(val success: Boolean, val error: String? = null)
