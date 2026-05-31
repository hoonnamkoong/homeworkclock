import os

filepath = 'app/src/main/java/com/homework/clock/data/ConcentrationRecord.kt'
with open(filepath, 'r', encoding='utf-8') as f:
    content = f.read()

replacement = '''data class ConcentrationRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,          // 기록 시간 (Unix timestamp)
    val subject: String,          // 과목명
    val category: String,         // 구분 (예: 학교, 학원)
    val score: Int,               // 집중도 점수 (0~100)
    val focusedSeconds: Long,     // 집중 시간 (초)
    val distractedSeconds: Long,  // 멍때린 시간 (초)
    val absentSeconds: Long,      // 부재 시간 (초)
    val chartData: String         // 집중도 차트 데이터 (JSON 배열 문자열 등)
)'''

import re
content = re.sub(r'data class ConcentrationRecord\(.*?\)', replacement, content, flags=re.DOTALL)

with open(filepath, 'w', encoding='utf-8') as f:
    f.write(content)
