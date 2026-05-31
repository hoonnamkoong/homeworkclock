import os
import glob

files = glob.glob('app/src/main/java/com/homework/clock/ui/screens/*.kt')
for file in files:
    with open(file, 'r', encoding='utf-8') as f:
        content = f.read()
    
    content = content.replace('RoundedCornerShape(8.dp)', 'RoundedCornerShape(24.dp)')
    content = content.replace('RoundedCornerShape(12.dp)', 'RoundedCornerShape(24.dp)')
    content = content.replace('RoundedCornerShape(14.dp)', 'RoundedCornerShape(32.dp)')
    content = content.replace('RoundedCornerShape(16.dp)', 'RoundedCornerShape(32.dp)')
    content = content.replace('RoundedCornerShape(6.dp)', 'RoundedCornerShape(16.dp)')
    content = content.replace('RoundedCornerShape(24.dp)', 'RoundedCornerShape(32.dp)')
    
    content = content.replace('Color.Red', 'FocusRed')
    content = content.replace('Color(0xFF2E7D32)', 'AccentGreen')

    with open(file, 'w', encoding='utf-8') as f:
        f.write(content)
