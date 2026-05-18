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

prompt_qwen = (
    "당신은 안드로이드 로직 및 데이터 스트림 전문가인 Qwen입니다.\n"
    "현재 '미리 알림'이 첫 번째 과제는 잘 되는데, 두 번째 과제(영어)부터는 안 되는 심각한 문제가 있습니다.\n"
    "사용자는 '수학, 영어'를 설정해서 테스트했고, 수학은 알림이 오지만 영어는 오지 않는다고 합니다.\n\n"
    "다음 코드를 정밀 분석하여 데이터 흐름(StateFlow, combine, collect)과 리스트 인덱싱 측면에서 어떤 결함이 있는지 찾아주세요.\n"
    "**주의: 코딩하지 말고 분석과 의견만 한국어로 정리하세요.**\n\n"
    "[SettingsViewModel.kt]\n" + vm_code + "\n\n"
    "[TimerScreen.kt]\n" + screen_code
)

review_qwen = ask_ollama('qwen2.5-coder:14b', prompt_qwen)
with io.open('analysis_qwen_logic.txt', 'w', encoding='utf-8') as out:
    out.write(review_qwen)
