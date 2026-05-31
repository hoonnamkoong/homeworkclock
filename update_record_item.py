import os

filepath = 'app/src/main/java/com/homework/clock/ui/screens/HistoryScreen.kt'
with open(filepath, 'r', encoding='utf-8') as f:
    content = f.read()

import re

# We will completely replace RecordItem
record_item_new = '''@Composable
fun RecordItem(record: ConcentrationRecord) {
    val dateFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    val dateStr = dateFormat.format(Date(record.timestamp))
    
    val chartPoints: List<Int> = try {
        val type = object : TypeToken<List<Int>>() {}.type
        Gson().fromJson(record.chartData, type) ?: emptyList()
    } catch(e: Exception) { emptyList() }
    
    val totalSeconds = record.focusedSeconds + record.distractedSeconds + record.absentSeconds
    
    Surface(
        color = BgCardElevated,
        shape = RoundedCornerShape(32.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(record.subject, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .background(BgCard, RoundedCornerShape(12.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(record.category, color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "실제 숙제: \분 | 부재: \분", 
                        color = TextSecondary, 
                        fontSize = 12.sp
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    val scoreColor = when {
                        record.score >= 80 -> FocusGreen
                        record.score >= 60 -> FocusYellow
                        else -> FocusRed
                    }
                    Text("\점", color = scoreColor, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .background(scoreColor, CircleShape)
                    )
                }
            }
            
            // Mini chart
            if (chartPoints.isNotEmpty()) {
                Spacer(modifier = Modifier.height(16.dp))
                Canvas(modifier = Modifier.fillMaxWidth().height(40.dp)) {
                    val w = size.width
                    val h = size.height
                    val step = w / (chartPoints.size - 1).coerceAtLeast(1)
                    val path = Path()
                    chartPoints.forEachIndexed { index, score ->
                        val x = index * step
                        val y = h - ((score / 100f) * h)
                        if (index == 0) path.moveTo(x, y)
                        else path.lineTo(x, y)
                    }
                    drawPath(path, AccentGreen, style = Stroke(width = 3f, cap = StrokeCap.Round))
                }
            }
        }
    }
}
'''
content = re.sub(r'@Composable\nfun RecordItem\(record: ConcentrationRecord\) \{.*?\n\}\n*', record_item_new, content, flags=re.DOTALL)

with open(filepath, 'w', encoding='utf-8') as f:
    f.write(content)
