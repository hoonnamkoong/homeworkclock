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
    "당신은 시니어 안드로이드 개발자입니다. 사용자가 다음과 같은 구체적인 문제를 보고했습니다.\n"
    "\"미리 알림(중간 알림) 설정 시, 타이머 화면의 시계에 노란 점(알림 마크)은 잘 표시되고,\n"
    "설정된 시간이 되었을 때 '상단 알림 창(Notification)'은 뜨지만, 소리나 진동이 전혀 울리지 않습니다.\"\n\n"
    "특히 다음 로직을 중점적으로 봐주세요:\n"
    "1. TimerScreen.kt의 LaunchedEffect(currentTaskTimeLeft) 내부의 알림 로직\n"
    "2. RingtoneManager를 사용한 소리 재생 방식의 문제점 (Coroutine 취소와 관련이 있는지?)\n"
    "3. NotificationChannel의 중요도(Importance) 설정 문제\n\n"
    "원인 분석과 확실한 해결책을 한국어로 작성해주세요."
)

response = ask_ollama('deepseek-r1:8b', prompt_analysis)
with io.open('analysis_result_v2.txt', 'w', encoding='utf-8') as out:
    out.write(response)
