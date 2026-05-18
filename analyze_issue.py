import urllib.request
import json
import io
import os

def ask_ollama(model, prompt):
    data = { 'model': model, 'prompt': prompt, 'stream': False }
    req = urllib.request.Request('http://localhost:11434/api/generate', data=json.dumps(data).encode('utf-8'), headers={'Content-Type': 'application/json'})
    try:
        with urllib.request.urlopen(req) as response:
            return json.loads(response.read().decode('utf-8')).get('response', 'No response')
    except Exception as e:
        return f'Error calling {model}: {e}'

with open(r'c:\Users\Hoon_DT\gemini\homework-clock\app\src\main\java\com\homework\clock\ui\screens\SettingsViewModel.kt', 'r', encoding='utf-8') as f:
    vm_code = f.read()
with open(r'c:\Users\Hoon_DT\gemini\homework-clock\app\src\main\java\com\homework\clock\ui\screens\TimerScreen.kt', 'r', encoding='utf-8') as f:
    screen_code = f.read()

prompt_analysis = (
    "당신은 시니어 안드로이드 개발자입니다. 사용자가 다음과 같은 문제를 보고했습니다.\n"
    "\"미리 알림 설정 시 타이머 화면에 노란 점(알림 마크)은 잘 표시되지만, 설정된 시간이 되었을 때 아무런 소리나 진동 알림이 울리지 않습니다.\"\n\n"
    "다음 코드를 분석하여 왜 미리 알림이 작동하지 않는지 원인을 파악하고 해결책을 제시해주세요.\n\n"
    "[SettingsViewModel.kt]\n" + vm_code + "\n\n"
    "[TimerScreen.kt]\n" + screen_code + "\n\n"
    "한국어로 원인 분석과 해결책을 작성해주세요."
)

response = ask_ollama('deepseek-r1:8b', prompt_analysis)
with io.open('analysis_result.txt', 'w', encoding='utf-8') as out:
    out.write(response)
