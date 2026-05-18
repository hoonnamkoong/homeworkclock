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

prompt_gemma = (
    "당신은 구글의 안드로이드 아키텍처 전문가인 Gemma입니다.\n"
    "현재 '미리 알림' 기능이 첫 번째 과제(예: 수학)에서는 잘 작동하지만, 두 번째 과제(예: 영어)부터는 전혀 작동하지 않는 치명적인 버그가 있습니다.\n"
    "현 상황:\n"
    "1. 알림 권한 획득 완료.\n"
    "2. 시스템 알림 채널(v3) 정상 생성.\n"
    "3. 첫 번째 과제의 알림은 정확히 울림.\n"
    "4. 과제 전환 후(두 번째 과제 시작 후) 알림이 누락됨.\n\n"
    "제공된 코드를 '제로베이스'에서 검토하여, 과제 전환 시 어떤 상태 관리의 허점이나 생명주기 문제가 있는지 분석하고 해결 방안을 제안해주세요.\n"
    "**주의: 코딩하지 말고 문제 파악과 제안 내용만 한국어로 정리하세요.**\n\n"
    "[SettingsViewModel.kt]\n" + vm_code + "\n\n"
    "[TimerScreen.kt]\n" + screen_code
)

review_gemma = ask_ollama('gemma:7b', prompt_gemma)
with io.open('analysis_gemma_zerobase.txt', 'w', encoding='utf-8') as out:
    out.write(review_gemma)
