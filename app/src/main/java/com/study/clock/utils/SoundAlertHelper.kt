package com.study.clock.utils

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager

/** 볼륨 최대의 10% 크기로 알림음을 한 번 재생한다. */
object SoundAlertHelper {

    fun playLow(context: Context) {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(context, uri)
                setVolume(0.1f, 0.1f)
                prepare()
            }
            mp.start()
            mp.setOnCompletionListener { it.release() }
        } catch (_: Exception) { }
    }
}
