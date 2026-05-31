import os

filepath = 'app/src/main/java/com/homework/clock/ui/screens/HistoryScreen.kt'
with open(filepath, 'r', encoding='utf-8') as f:
    content = f.read()

# Add absent time bars
chart_orig = '''                    // X축 라벨(날짜/단위) 그리기 - 겹침 원천 방지 로직 적용
                    val labelInterval = (points.size / 5).coerceAtLeast(1)
                    points.forEachIndexed { index, point ->'''
chart_repl = '''                    // 부재 시간 막대 그래프 그리기 (하단에 붉은색 막대로 표시)
                    val maxAbsent = points.maxOfOrNull { it.absentTime } ?: 0f
                    if (maxAbsent > 0f) {
                        points.forEachIndexed { index, point ->
                            val x = paddingLeft + (index * stepX)
                            val barHeight = (point.absentTime / maxAbsent) * (chartHeight * 0.3f) * animatedProgress
                            drawLine(
                                color = FocusRed.copy(alpha = 0.5f),
                                start = androidx.compose.ui.geometry.Offset(x, chartHeight),
                                end = androidx.compose.ui.geometry.Offset(x, chartHeight - barHeight),
                                strokeWidth = 20f,
                                cap = StrokeCap.Round
                            )
                        }
                    }

                    // X축 라벨(날짜/단위) 그리기 - 겹침 원천 방지 로직 적용
                    val labelInterval = (points.size / 5).coerceAtLeast(1)
                    points.forEachIndexed { index, point ->'''
content = content.replace(chart_orig, chart_repl)

with open(filepath, 'w', encoding='utf-8') as f:
    f.write(content)
