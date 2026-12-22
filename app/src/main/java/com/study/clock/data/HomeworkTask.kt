package com.study.clock.data

data class HomeworkTask(
    val subject: String,
    val category: String,
    val totalSeconds: Long,
    val alertSecondsList: List<Long>,
    val isCompleted: Boolean = false
)

/**
 * 텔레그램 메시지·차트 표기용 "과목(구분)" 라벨.
 * 구분이 비었거나 기본값("기타"/"기본")이면 과목만 쓴다.
 * DB에 저장되는 subject는 통계 집계 기준이므로 이 라벨로 대체하지 않는다.
 */
fun subjectLabel(subject: String, category: String?): String =
    if (category.isNullOrBlank() || category == "기타" || category == "기본") subject
    else "$subject($category)"
