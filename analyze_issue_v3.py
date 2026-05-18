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
with open(r'c:\Users\Hoon_DT\gemini\homework-clock\app\src\main\java\com\homework\clock\utils\NotificationHelper.kt', 'r', encoding='utf-8') as f:
    helper_code = f.read()

prompt_analysis = (
    "당신은 시니어 안드로이드 개발자입니다. 현재 앱은 수동 소리 재생 로직을 제거하고 안드로이드 시스템 알림 기능을 사용하도록 수정되었습니다.\n"
    "그런데도 사용자는 여전히 '미리 알림'이 제대로 작동하지 않는다고 보고하고 있습니다. (종료 알림은 잘 됨)\n\n"
    "다음 코드를 리뷰하여 '미리 알림'이 시스템 알림으로도 잘 울리지 않거나 사용자에게 인지되지 않을 수 있는 원인을 분석해주세요.\n\n"
    "[NotificationHelper.kt]\n" + helper_code + "\n\n"
    "[TimerScreen.kt]\n" + screen_code + "\n\n"
    "특히 알림 채널의 중요도(Importance), 빌더의 우선순위(Priority), 그리고 LaunchedEffect 내부의 collect 로직 등을 면밀히 검토하여 한국어로 답변해주세요."
)

response = ask_ollama('deepseek-r1:8b', prompt_analysis)
with io.open('analysis_result_v3.txt', 'w', encoding='utf-8') as out:
    out.write(response)
