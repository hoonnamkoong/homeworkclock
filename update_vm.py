import os

filepath = 'app/src/main/java/com/homework/clock/ui/screens/SettingsViewModel.kt'
with open(filepath, 'r', encoding='utf-8') as f:
    content = f.read()

# Add imports for Gson, RingtoneManager
imports = '''import android.media.RingtoneManager
import com.google.gson.Gson
'''
content = content.replace('import androidx.lifecycle.ViewModel\n', 'import androidx.lifecycle.ViewModel\n' + imports)

# Add variables to SettingsViewModel
vars_replacement = '''    val currentConcentrationScore = mutableStateOf(100)
    
    // 새롭게 추가되는 상태 관리
    val realtimeFeedbackEnabled = mutableStateOf(false)
    var accumulatedAbsentSeconds = 0L
    val sessionChartData = mutableListOf<Int>()
'''
content = content.replace('    val currentConcentrationScore = mutableStateOf(100)\n', vars_replacement)

# Update timer loop to track absent seconds and chart data
timer_loop_original = '''                    if (currentConcentrationState.value == "ABSENT") {
                        accumulatedDistractedSeconds += elapsedSeconds
                    } else if (currentConcentrationState.value == "DISTRACTED" || currentConcentrationState.value == "SPACING_OUT" || currentConcentrationState.value == "DROWSY") {
                        accumulatedDistractedSeconds += elapsedSeconds
                    } else {
                        accumulatedFocusedSeconds += elapsedSeconds
                    }'''
timer_loop_replacement = '''                    if (currentConcentrationState.value == "ABSENT") {
                        accumulatedAbsentSeconds += elapsedSeconds
                    } else if (currentConcentrationState.value == "DISTRACTED" || currentConcentrationState.value == "SPACING_OUT" || currentConcentrationState.value == "DROWSY") {
                        accumulatedDistractedSeconds += elapsedSeconds
                    } else {
                        accumulatedFocusedSeconds += elapsedSeconds
                    }
                    
                    // 차트 데이터 (10초에 한번씩 저장, 혹은 timeAccumulator 활용)
                    if (timeAccumulator % 5000L < 100L) { // 대략 5초마다
                        sessionChartData.add(currentConcentrationScore.value)
                    }'''
content = content.replace(timer_loop_original, timer_loop_replacement)

# Reset variables in resetTimerState
reset_original = '''        currentTaskTimeLeft.value = 0L
        showCompletionDialog.value = false'''
reset_replacement = '''        currentTaskTimeLeft.value = 0L
        showCompletionDialog.value = false
        accumulatedAbsentSeconds = 0L
        sessionChartData.clear()'''
content = content.replace(reset_original, reset_replacement)

# Save data in completeTask
save_original = '''                ConcentrationRecord(
                    timestamp = now,
                    subject = subject,
                    score = score, // 몰입도(Depth)
                    focusedSeconds = accumulatedFocusedSeconds, // 착석 시간 (Endurance 판별)
                    distractedSeconds = accumulatedDistractedSeconds // 딴짓 시간
                )'''
save_replacement = '''                ConcentrationRecord(
                    timestamp = now,
                    subject = subject,
                    category = task?.category ?: "기본",
                    score = score,
                    focusedSeconds = accumulatedFocusedSeconds,
                    distractedSeconds = accumulatedDistractedSeconds,
                    absentSeconds = accumulatedAbsentSeconds,
                    chartData = Gson().toJson(sessionChartData)
                )'''
content = content.replace(save_original, save_replacement)

# Check feedback in handleConcentrationResult
# Wait, handleConcentrationResult just sets states. TimerScreen shows the UI feedback.
# But "피드백을 켤 경우에는 메시지와 함께 작은 알람을 울려"
# We can trigger the sound from TimerScreen or from here when state changes.
# Actually, the user says "피드백이 오고있어" which probably means the UI overlay.
# I will expose realtimeFeedbackEnabled.

with open(filepath, 'w', encoding='utf-8') as f:
    f.write(content)
