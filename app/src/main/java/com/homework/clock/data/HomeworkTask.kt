package com.homework.clock.data

data class HomeworkTask(
    val subject: String,
    val category: String,
    val totalSeconds: Long,
    val alertSecondsList: List<Long>,
    val isCompleted: Boolean = false
)
