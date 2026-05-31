import os

filepath = 'app/src/main/java/com/homework/clock/ui/screens/TimerScreen.kt'
with open(filepath, 'r', encoding='utf-8') as f:
    content = f.read()

# Fix layout for header text
header_original = '''                                    val title = if (task != null) " ()" else "모든 과제 종료"
                                    Text(text = title, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                    if (task != null) {
                                        Row('''
header_replacement = '''                                    val title = if (task != null) " ()" else "모든 과제 종료"
                                    Text(
                                        text = title, 
                                        color = TextPrimary, 
                                        fontSize = 15.sp, 
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                    if (task != null) {
                                        Row('''
content = content.replace(header_original, header_replacement)

# Fix status text layout
status_original = '''                                            Text(
                                                text = "상태: ",
                                                color = borderColor,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )'''
status_replacement = '''                                            Text(
                                                text = "상태: ",
                                                color = borderColor,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )'''
content = content.replace(status_original, status_replacement)

# Fix feedback overlay condition and add sound alarm
feedback_original = '''        // 딴짓 경고 오버레이
        val isDistracted = concentrationState == "SPACING_OUT" || concentrationState == "DISTRACTED"
        
        androidx.compose.animation.AnimatedVisibility(
            visible = isRunning && isDistracted,
            enter = fadeIn(animationSpec = tween(300)),
            exit = fadeOut(animationSpec = tween(500)),'''
feedback_replacement = '''        // 딴짓 경고 오버레이
        val isDistracted = concentrationState == "SPACING_OUT" || concentrationState == "DISTRACTED"
        val feedbackEnabled = viewModel.realtimeFeedbackEnabled.value
        
        LaunchedEffect(isDistracted, isRunning, feedbackEnabled) {
            if (isRunning && isDistracted && feedbackEnabled) {
                try {
                    val notification = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
                    val r = android.media.RingtoneManager.getRingtone(context, notification)
                    r.play()
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
        
        androidx.compose.animation.AnimatedVisibility(
            visible = isRunning && isDistracted && feedbackEnabled,
            enter = fadeIn(animationSpec = tween(300)),
            exit = fadeOut(animationSpec = tween(500)),'''
content = content.replace(feedback_original, feedback_replacement)

with open(filepath, 'w', encoding='utf-8') as f:
    f.write(content)
