import os

def clean_file(filepath):
    with open(filepath, 'r', encoding='utf-8') as f:
        lines = f.readlines()
        
    out_lines = []
    skip_mode = False
    
    for line in lines:
        if 'onClick = { viewModel.recalibrate() }' in line:
            # We found the button. We need to pop the previous Button( line
            out_lines.pop()
            skip_mode = True
            continue
            
        if skip_mode:
            # Skip until we pass the Text line
            if '눈 운동 다시 하기' in line:
                pass
            elif '}' in line.strip() and len(line.strip()) == 1:
                # End of button block
                skip_mode = False
            continue
            
        out_lines.append(line)
        
    # Also remove the Spacer right after the button
    # but we can't easily know if the Spacer was specifically for the button.
    # It's fine to leave an extra Spacer.

    with open(filepath, 'w', encoding='utf-8') as f:
        f.writelines(out_lines)

clean_file('app/src/main/java/com/homework/clock/ui/screens/MainScreen.kt')
clean_file('app/src/main/java/com/homework/clock/ui/screens/SettingsScreen.kt')
