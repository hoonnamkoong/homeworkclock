package com.study.clock.utils

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import com.study.clock.R

class NotificationHelper(private val context: Context) {
    // 채널 ID를 v3로 변경하여 기존 설정(중요도 등)을 초기화하고 새 설정을 적용함
    private val reminderChannelId = "homework_reminder_v3"
    private val completionChannelId = "homework_completion_v3"

    init {
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            // 1. 미리 알림 채널 (중요도 HIGH로 상향하여 팝업 발생 유도)
            val reminderChannel = NotificationChannel(
                reminderChannelId,
                "Study Timer 미리 알림",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "학습 종료 전 중간 알림입니다."
                enableLights(true)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 300, 200, 300) // 짧은 두 번 진동
            }

            // 2. 과제 완료 채널 (높은 중요도 + 시끄러운 소리/진동)
            val completionChannel = NotificationChannel(
                completionChannelId,
                "Study Timer 완료 알림",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "학습이 종료되었을 때의 알림입니다."
                enableLights(true)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 1000, 500, 1000)
            }

            notificationManager.createNotificationChannel(reminderChannel)
            notificationManager.createNotificationChannel(completionChannel)
        }
    }

    fun showNotification(title: String, message: String, isCompletion: Boolean = false) {
        val channelId = if (isCompletion) completionChannelId else reminderChannelId
        val uniqueId = System.currentTimeMillis().toInt()
        
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(message)
            // 우선순위를 HIGH로 설정하여 Heads-up(상단 팝업)이 뜨도록 함
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(if (isCompletion) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(uniqueId, builder.build())
    }
}
