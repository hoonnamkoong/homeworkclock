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

with open(r'c:\Users\Hoon_DT\gemini\homework-clock\app\src\main\java\com\homework\clock\MainActivity.kt', 'r', encoding='utf-8') as f:
    main_code = f.read()
with open(r'c:\Users\Hoon_DT\gemini\homework-clock\app\src\main\java\com\homework\clock\ui\screens\SettingsViewModel.kt', 'r', encoding='utf-8') as f:
    vm_code = f.read()
with open(r'c:\Users\Hoon_DT\gemini\homework-clock\app\src\main\java\com\homework\clock\ui\screens\TimerScreen.kt', 'r', encoding='utf-8') as f:
    screen_code = f.read()
with open(r'c:\Users\Hoon_DT\gemini\homework-clock\app\src\main\java\com\homework\clock\utils\NotificationHelper.kt', 'r', encoding='utf-8') as f:
    helper_code = f.read()

prompt_analysis = (
    "당신은 구글의 안드로이드 시니어 개발자입니다. 현재 '미리 알림'이 울리지 않는 문제를 해결하기 위해 고군분투 중입니다.\n"
    "상황:\n"
    "1. 안드로이드 13 알림 권한 요청 추가됨.\n"
    "2. 시스템 알림 채널(v3, IMPORTANCE_HIGH) 사용함.\n"
    "3. 사용자가 시스템 설정에서 알림 차단을 풀었음.\n"
    "4. '종료 알람'은 잘 되는데 '미리 알림'만 안 됨.\n\n"
    "다음 코드를 분석하여 왜 '미리 알림'만 안 되는지, 그리고 어떤 로직 실수가 있는지 찾아주세요.\n\n"
    "[MainActivity.kt]\n" + main_code + "\n\n"
    "[NotificationHelper.kt]\n" + helper_code + "\n\n"
    "[TimerScreen.kt]\n" + screen_code + "\n\n"
    "한국어로 분석 결과를 작성해주세요."
)

# Qwen의 의견
review_qwen = ask_ollama('qwen2.5-coder:14b', prompt_analysis + "\n(Qwen 모델로서 로직의 흐름과 데이터 동기화를 중심으로 분석하세요)")
with io.open('analysis_qwen_v4.txt', 'w', encoding='utf-8') as out:
    out.write(review_qwen)

# Gemma의 의견
review_gemma = ask_ollama('gemma2:9b', prompt_analysis + "\n(Gemma 모델로서 안드로이드 프레임워크와 아키텍처 관점에서 분석하세요)")
with io.open('analysis_gemma_v4.txt', 'w', encoding='utf-8') as out:
    out.write(review_gemma)
