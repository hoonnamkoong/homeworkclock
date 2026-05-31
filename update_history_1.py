import os

filepath = 'app/src/main/java/com/homework/clock/ui/screens/HistoryScreen.kt'
with open(filepath, 'r', encoding='utf-8') as f:
    content = f.read()

# Import Gson
content = content.replace('import java.text.SimpleDateFormat', 'import java.text.SimpleDateFormat\nimport com.google.gson.Gson\nimport com.google.gson.reflect.TypeToken')

# Modify ChartPoint to include absentTime
point_orig = 'data class ChartPoint(val label: String, val value: Float)'
point_repl = 'data class ChartPoint(val label: String, val value: Float, val absentTime: Float = 0f)'
content = content.replace(point_orig, point_repl)

# Update chart calculation to include absentTime
calc_orig1 = '''                    val dayRecords = filteredRecords.filter { it.timestamp in dayStart until dayEnd }
                    val avgScore = if (dayRecords.isEmpty()) 0f else dayRecords.map { it.score }.average().toFloat()

                    val labelFormat = SimpleDateFormat("M/d", Locale.getDefault())
                    ChartPoint(labelFormat.format(Date(dayStart)), avgScore)'''
calc_repl1 = '''                    val dayRecords = filteredRecords.filter { it.timestamp in dayStart until dayEnd }
                    val avgScore = if (dayRecords.isEmpty()) 0f else dayRecords.map { it.score }.average().toFloat()
                    val totalAbsent = dayRecords.sumOf { it.absentSeconds }.toFloat()

                    val labelFormat = SimpleDateFormat("M/d", Locale.getDefault())
                    ChartPoint(labelFormat.format(Date(dayStart)), avgScore, totalAbsent)'''
content = content.replace(calc_orig1, calc_repl1)

calc_orig2 = '''                    val weekRecords = filteredRecords.filter { it.timestamp in weekStart until weekEnd }
                    val avgScore = if (weekRecords.isEmpty()) 0f else weekRecords.map { it.score }.average().toFloat()

                    val labelFormat = SimpleDateFormat("M/d", Locale.getDefault())
                    ChartPoint("~", avgScore)'''
calc_repl2 = '''                    val weekRecords = filteredRecords.filter { it.timestamp in weekStart until weekEnd }
                    val avgScore = if (weekRecords.isEmpty()) 0f else weekRecords.map { it.score }.average().toFloat()
                    val totalAbsent = weekRecords.sumOf { it.absentSeconds }.toFloat()

                    val labelFormat = SimpleDateFormat("M/d", Locale.getDefault())
                    ChartPoint("~", avgScore, totalAbsent)'''
content = content.replace(calc_orig2, calc_repl2)

calc_orig3 = '''                    val monthRecords = filteredRecords.filter { it.timestamp in monthStart until monthEnd }
                    val avgScore = if (monthRecords.isEmpty()) 0f else monthRecords.map { it.score }.average().toFloat()

                    val labelFormat = SimpleDateFormat("M월", Locale.getDefault())
                    ChartPoint(labelFormat.format(Date(monthStart)), avgScore)'''
calc_repl3 = '''                    val monthRecords = filteredRecords.filter { it.timestamp in monthStart until monthEnd }
                    val avgScore = if (monthRecords.isEmpty()) 0f else monthRecords.map { it.score }.average().toFloat()
                    val totalAbsent = monthRecords.sumOf { it.absentSeconds }.toFloat()

                    val labelFormat = SimpleDateFormat("M월", Locale.getDefault())
                    ChartPoint(labelFormat.format(Date(monthStart)), avgScore, totalAbsent)'''
content = content.replace(calc_orig3, calc_repl3)

# Filter detailed records to only today
records_orig = '''            if (records.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("아직 저장된 기록이 없습니다.", color = TextSecondary, fontSize = 15.sp)
                    }
                }
            } else {
                items(records) { record ->
                    RecordItem(record)
                }
            }'''
records_repl = '''            if (todayRecords.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("오늘 기록된 데이터가 없습니다.", color = TextSecondary, fontSize = 15.sp)
                    }
                }
            } else {
                items(todayRecords) { record ->
                    RecordItem(record)
                }
            }'''
content = content.replace(records_orig, records_repl)

with open(filepath, 'w', encoding='utf-8') as f:
    f.write(content)
