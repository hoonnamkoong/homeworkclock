import os
import re

def process_file(filepath):
    with open(filepath, 'r', encoding='utf-8') as f:
        content = f.read()

    # Remove the recalibrate button blocks
    content = re.sub(r'Button\(\s*onClick\s*=\s*\{\s*viewModel\.recalibrate\(\)\s*\}.*?Text\("👀 눈 운동 다시 하기".*?\}\s*', '', content, flags=re.DOTALL)
    
    with open(filepath, 'w', encoding='utf-8') as f:
        f.write(content)

process_file('app/src/main/java/com/homework/clock/ui/screens/MainScreen.kt')
process_file('app/src/main/java/com/homework/clock/ui/screens/SettingsScreen.kt')
