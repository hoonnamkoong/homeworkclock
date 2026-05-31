import os

filepath = 'app/src/main/java/com/homework/clock/ui/screens/SettingsViewModel.kt'
with open(filepath, 'r', encoding='utf-8') as f:
    content = f.read()

target1 = '''    fun recalibrate() {
        concentrationManager.reset()
        currentConcentrationState.value = "CALIBRATING"
        currentConcentrationScore.value = 100
    }'''

target2 = '''        if (!keepTasks) {
            _confirmedTasks.value = emptyList()
            resetSelection()
        }
        recalibrate()'''

replacement2 = '''        if (!keepTasks) {
            _confirmedTasks.value = emptyList()
            resetSelection()
        }'''

content = content.replace(target1, '')
content = content.replace(target2, replacement2)

with open(filepath, 'w', encoding='utf-8') as f:
    f.write(content)
