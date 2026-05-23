package com.homework.clock.data

import org.json.JSONObject

data class ConnectionConfig(
    val chatId: String,
    val name: String,
    val timerEnabled: Boolean = true,
    val focusEnabled: Boolean = true,
    val isBlocked: Boolean = false
) {
    fun toJson(): JSONObject {
        return JSONObject().apply {
            put("chatId", chatId)
            put("name", name)
            put("timerEnabled", timerEnabled)
            put("focusEnabled", focusEnabled)
            put("isBlocked", isBlocked)
        }
    }

    companion object {
        fun fromJson(json: JSONObject): ConnectionConfig {
            return ConnectionConfig(
                chatId = json.optString("chatId", ""),
                name = json.optString("name", "이름 없음"),
                timerEnabled = json.optBoolean("timerEnabled", true),
                focusEnabled = json.optBoolean("focusEnabled", true),
                isBlocked = json.optBoolean("isBlocked", false)
            )
        }
    }
}
