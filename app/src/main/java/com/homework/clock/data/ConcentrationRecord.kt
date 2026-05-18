package com.homework.clock.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "concentration_records",
    indices = [Index(value = ["timestamp"]), Index(value = ["subject"])]
)
data class ConcentrationRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,          // 기록 시간 (Unix timestamp)
    val subject: String,          // 과목명
    val score: Int,               // 집중도 점수 (0~100)
    val focusedSeconds: Long,     // 집중 시간 (초)
    val distractedSeconds: Long   // 멍때린 시간 (초)
)
