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

prompt_deepc = (
    "당신은 안드로이드 전문 디버깅 AI인 DeepC입니다.\n"
    "사용자 리포트: '수학, 영어' 순서로 과제를 진행할 때, 수학은 미리 알림이 오는데 영어는 오지 않습니다.\n"
    "시스템 알림 권한 및 채널(v3)은 정상이며, 종료 알람은 두 과제 모두 잘 울립니다.\n\n"
    "제공된 코드의 '미리 알림 트리거 로직'을 현미경 보듯이 정밀하게 분석하여, 왜 두 번째 과제부터 로직이 침묵하는지 근본 원인을 찾아주세요.\n"
    "특히 StateFlow의 생명주기, LaunchedEffect의 취소/재시작, 그리고 데이터 동기화 이슈를 중점적으로 봐주세요.\n"
    "**주의: 코딩하지 말고 분석 결과만 한국어로 정리하세요.**\n\n"
    "[SettingsViewModel.kt]\n" + vm_code + "\n\n"
    "[TimerScreen.kt]\n" + screen_code
)

review_deepc = ask_ollama('deepseek-r1:8b', prompt_deepc)
with io.open('analysis_deepc_debug.txt', 'w', encoding='utf-8') as out:
    out.write(review_deepc)
