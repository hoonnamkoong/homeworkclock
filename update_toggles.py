import os

def update_feedback_toggle(filepath):
    with open(filepath, 'r', encoding='utf-8') as f:
        content = f.read()

    # Remove local state
    content = content.replace('var realtimeFeedbackEnabled by remember { mutableStateOf(false) }', '')
    
    # Update switch
    toggle_original = '''                            HcToggleRow(
                                label = "실시간 피드백 (딴짓 알림)",
                                checked = realtimeFeedbackEnabled,
                                onCheckedChange = { realtimeFeedbackEnabled = it }
                            )'''
    toggle_replacement = '''                            HcToggleRow(
                                label = "실시간 피드백 (딴짓 알림)",
                                checked = viewModel.realtimeFeedbackEnabled.value,
                                onCheckedChange = { viewModel.realtimeFeedbackEnabled.value = it }
                            )'''
    content = content.replace(toggle_original, toggle_replacement)
    
    # Also handle SettingsScreen format which has extra indentation
    toggle_orig_settings = '''                                    HcToggleRow(
                                        label = "실시간 피드백 (딴짓 알림)",
                                        checked = realtimeFeedbackEnabled,
                                        onCheckedChange = { realtimeFeedbackEnabled = it }
                                    )'''
    toggle_repl_settings = '''                                    HcToggleRow(
                                        label = "실시간 피드백 (딴짓 알림)",
                                        checked = viewModel.realtimeFeedbackEnabled.value,
                                        onCheckedChange = { viewModel.realtimeFeedbackEnabled.value = it }
                                    )'''
    content = content.replace(toggle_orig_settings, toggle_repl_settings)

    with open(filepath, 'w', encoding='utf-8') as f:
        f.write(content)

update_feedback_toggle('app/src/main/java/com/homework/clock/ui/screens/MainScreen.kt')
update_feedback_toggle('app/src/main/java/com/homework/clock/ui/screens/SettingsScreen.kt')
