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

prompt_debate = (
    "당신은 구글의 시니어 안드로이드 엔지니어입니다. 현재 '숙제 시계' 앱에서 '미리 알림'이 울리지 않는 심각한 버그가 발생하고 있습니다.\n"
    "사용자 리포트: \"상단 알림 바에 메시지는 뜨지만, 소리나 진동이 전혀 발생하지 않음. 앱 재설치 후에도 동일함.\"\n\n"
    "코드 현황:\n"
    "1. NotificationChannel은 IMPORTANCE_HIGH이며 소리/진동이 활성화됨.\n"
    "2. NotificationBuilder는 DEFAULT_ALL을 사용함.\n"
    "3. TimerScreen에서 LaunchedEffect를 통해 알림을 호출함.\n"
    "4. NotificationHelper에서 고정된 ID(1)를 사용함.\n\n"
    "다음 코드를 분석하여 '소리가 나지 않는 근본 원인'을 찾아내고, 다른 엔지니어들과 토론하기 위한 의견을 작성해주세요.\n\n"
    "[SettingsViewModel.kt]\n" + vm_code + "\n\n"
    "[TimerScreen.kt]\n" + screen_code + "\n\n"
    "[NotificationHelper.kt]\n" + helper_code + "\n\n"
    "한국어로 분석 의견을 작성해주세요."
)

# DeepR의 의견
review_deepr = ask_ollama('deepseek-r1:8b', prompt_debate + "\n(당신은 DeepSeek-R1 모델로서 기술적 엣지 케이스를 중심으로 분석하세요)")
with io.open('debate_deepr.txt', 'w', encoding='utf-8') as out:
    out.write(review_deepr)

# Qwen의 의견
review_qwen = ask_ollama('qwen2.5-coder:14b', prompt_debate + "\n(당신은 Qwen 모델로서 로직의 흐름과 상태 일관성을 중심으로 분석하세요)")
with io.open('debate_qwen.txt', 'w', encoding='utf-8') as out:
    out.write(review_qwen)
