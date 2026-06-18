package com.study.clock.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "concentration_records",
    indices = [Index(value = ["timestamp"]), Index(value = ["subject"])]
)
data class ConcentrationRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val subject: String,
    val category: String,
    val score: Int,
    val focusedSeconds: Long,
    val distractedSeconds: Long,
    val absentSeconds: Long,
    val chartData: String,
    @ColumnInfo(defaultValue = "0") val plannedSeconds: Long = 0L,
    @ColumnInfo(defaultValue = "0") val drowsySeconds: Long = 0L,
    @ColumnInfo(defaultValue = "0") val outOfFrameSeconds: Long = 0L
)
