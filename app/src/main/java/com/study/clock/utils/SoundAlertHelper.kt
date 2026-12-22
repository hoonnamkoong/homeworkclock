package com.study.clock.utils

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager

/**
 * 경고음 재생.
 *
 * 볼륨은 절대 크기가 아니라 배율이다 — 실제 소리 = 기기 스트림 볼륨 × 여기의 배율.
 * USE_ALARM_STREAM=true면 알람 스트림을 써서 무음·진동 모드에서도 소리가 난다
 * (단 방해금지에서 알람을 막아 뒀으면 안 남). false면 기존처럼 알림 스트림.
 */
object SoundAlertHelper {

    /** 무음 모드를 뚫을지. 알람 스트림은 무음·진동에서도 재생된다. */
    private const val USE_ALARM_STREAM = true

    private const val VOLUME_NORMAL = 0.4f
    private const val VOLUME_ESCALATED = 0.8f

    /** 미리 알림 등 부드러운 알림음(기존 동작 유지). */
    fun playLow(context: Context) = play(context, VOLUME_NORMAL * 0.25f, useAlarm = false)

    /** 환기 경고음. escalated면 더 크게. 소리를 낼 수 없으면 진동으로 대체한다. */
    fun playAlert(context: Context, escalated: Boolean = false) {
        val volume = if (escalated) VOLUME_ESCALATED else VOLUME_NORMAL
        if (USE_ALARM_STREAM && alarmVolumeIsZero(context)) {
            vibrate(context, escalated)
            return
        }
        play(context, volume, useAlarm = USE_ALARM_STREAM)
    }

    private fun play(context: Context, volume: Float, useAlarm: Boolean) {
        try {
            val type = if (useAlarm) RingtoneManager.TYPE_ALARM else RingtoneManager.TYPE_NOTIFICATION
            val uri = RingtoneManager.getDefaultUri(type)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: return
            val usage = if (useAlarm) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(usage)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(context, uri)
                setVolume(volume, volume)
                setOnCompletionListener { it.release() }
                setOnErrorListener { p, _, _ -> p.release(); true }
                // prepare()는 호출 스레드를 막는다. 타이머 루프(메인)에서 불리므로 비동기로.
                setOnPreparedListener { it.start() }
                prepareAsync()
            }
            // 알람음이 길 수 있어 2초 뒤 정지 — 경고는 짧게 환기만 한다.
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                try { if (mp.isPlaying) mp.stop(); mp.release() } catch (_: Exception) { }
            }, 2000L)
        } catch (_: Exception) { }
    }

    private fun alarmVolumeIsZero(context: Context): Boolean = try {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.getStreamVolume(AudioManager.STREAM_ALARM) == 0
    } catch (_: Exception) { false }

    private fun vibrate(context: Context, escalated: Boolean) {
        try {
            val vibrator = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE)
                        as android.os.VibratorManager
                manager.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as android.os.Vibrator
            }
            val pattern = if (escalated) longArrayOf(0, 400, 200, 400) else longArrayOf(0, 300)
            vibrator.vibrate(android.os.VibrationEffect.createWaveform(pattern, -1))
        } catch (_: Exception) { }
    }
}
