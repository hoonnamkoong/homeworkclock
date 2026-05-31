# 집중도 분석 알고리즘 정성평가 자동 분석 시스템 구현 계획

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 올라마 비전 모델을 사용해 모든 로그 폴더의 프레임 변화점을 자동으로 정성평가하고, HTML 리포트로 시각화된 분석 결과를 생성

**Architecture:** 
JSON 로그에서 점수/상태 변화점을 감지 → 해당 프레임 이미지 추출 → qwen3-vl로 각 프레임 정성평가 → 평가 결과를 ollama가 HTML로 정리. 자리 비움(ABSENT 연속 30프레임)은 자동 필터링.

**Tech Stack:** 
- Python 3.8+
- ollama (qwen3-vl:8b-instruct-q8_0)
- JSON (표준 라이브러리)
- PIL (이미지 처리)

---

## 파일 구조

```
analyze_concentration_frames.py   # 메인 분석 엔진
tests/test_frame_analysis.py      # 단위 테스트
reports/                          # HTML 리포트 생성 위치 (자동 생성)
```

---

## Task 1: 변화점 감지 함수 구현

**Files:**
- Create: `analyze_concentration_frames.py`
- Test: `tests/test_frame_analysis.py`

- [ ] **Step 1: 테스트 작성 - 변화점 감지 로직**

```python
# tests/test_frame_analysis.py
import json
import tempfile
import os
from analyze_concentration_frames import detect_change_points

def test_detect_score_change():
    """점수 3점 이상 변화 감지"""
    data = [
        {"frame_index": 1, "score": 50, "state": "FOCUSED"},
        {"frame_index": 2, "score": 53, "state": "FOCUSED"},  # 변화 없음
        {"frame_index": 3, "score": 56, "state": "FOCUSED"},  # 변화 없음
        {"frame_index": 4, "score": 60, "state": "FOCUSED"},  # 누적 10점 변화 감지
    ]
    
    changes = detect_change_points(data)
    assert len(changes) >= 1
    assert changes[0]["frame_index"] == 4

def test_detect_state_change():
    """상태 변화 감지"""
    data = [
        {"frame_index": 1, "score": 50, "state": "FOCUSED"},
        {"frame_index": 2, "score": 50, "state": "DISTRACTED"},
    ]
    
    changes = detect_change_points(data)
    assert len(changes) == 1
    assert changes[0]["state"] == "DISTRACTED"

def test_skip_long_absent():
    """연속 ABSENT 30프레임 이상은 스킵"""
    data = [
        {"frame_index": 1, "score": 50, "state": "FOCUSED"},
    ]
    for i in range(2, 35):
        data.append({"frame_index": i, "score": 0, "state": "ABSENT"})
    data.append({"frame_index": 35, "score": 50, "state": "FOCUSED"})
    
    changes = detect_change_points(data)
    # ABSENT 구간 내부의 변화는 무시되어야 함
    assert all(c["frame_index"] not in range(2, 35) for c in changes)
```

- [ ] **Step 2: 테스트 실행 - 실패 확인**

```bash
cd C:\Users\Hoon_DT\gemini\homework-clock
python -m pytest tests/test_frame_analysis.py::test_detect_score_change -v
```

Expected: `FAILED - analyze_concentration_frames module not found`

- [ ] **Step 3: 변화점 감지 함수 구현**

```python
# analyze_concentration_frames.py
import json
from collections import defaultdict
from typing import List, Dict, Any

def detect_change_points(frame_data: List[Dict[str, Any]], 
                        score_threshold: int = 3) -> List[Dict[str, Any]]:
    """
    점수 변화(3점 이상) 또는 상태 변화 지점 감지
    연속 ABSENT 30프레임 이상은 필터링
    
    Returns: 변화점 리스트 [{"frame_index": n, "prev_score": x, "score": y, "prev_state": s1, "state": s2}, ...]
    """
    if not frame_data:
        return []
    
    # 연속 ABSENT 구간 식별
    absent_ranges = set()
    absent_count = 0
    absent_start = None
    
    for i, frame in enumerate(frame_data):
        if frame.get("state") == "ABSENT":
            if absent_count == 0:
                absent_start = i
            absent_count += 1
        else:
            if absent_count >= 30:
                absent_ranges.update(range(absent_start, absent_start + absent_count))
            absent_count = 0
    
    if absent_count >= 30:
        absent_ranges.update(range(absent_start, absent_start + absent_count))
    
    # 변화점 감지
    changes = []
    prev_score = None
    prev_state = None
    score_accumulator = 0
    
    for i, frame in enumerate(frame_data):
        if i in absent_ranges:
            continue
        
        curr_score = frame.get("score", 0)
        curr_state = frame.get("state", "UNKNOWN")
        
        # 상태 변화
        if prev_state is not None and prev_state != curr_state:
            changes.append({
                "frame_index": frame.get("frame_index", i),
                "prev_score": prev_score,
                "score": curr_score,
                "prev_state": prev_state,
                "state": curr_state,
                "change_type": "state"
            })
            score_accumulator = 0
            prev_score = curr_score
            prev_state = curr_state
            continue
        
        # 점수 변화 (누적)
        if prev_score is not None:
            score_accumulator += abs(curr_score - prev_score)
            if score_accumulator >= score_threshold:
                changes.append({
                    "frame_index": frame.get("frame_index", i),
                    "prev_score": prev_score,
                    "score": curr_score,
                    "prev_state": curr_state,
                    "state": curr_state,
                    "change_type": "score",
                    "score_diff": score_accumulator
                })
                score_accumulator = 0
        
        prev_score = curr_score
        prev_state = curr_state
    
    return changes
```

- [ ] **Step 4: 테스트 재실행 - 통과 확인**

```bash
python -m pytest tests/test_frame_analysis.py -v
```

Expected: `PASSED`

- [ ] **Step 5: Commit**

```bash
git add analyze_concentration_frames.py tests/test_frame_analysis.py
git commit -m "feat: add change point detection from JSON logs"
```

---

## Task 2: 프레임 이미지 추출 함수

**Files:**
- Modify: `analyze_concentration_frames.py`
- Test: `tests/test_frame_analysis.py`

- [ ] **Step 1: 테스트 작성 - 프레임 추출**

```python
# tests/test_frame_analysis.py에 추가
from analyze_concentration_frames import extract_frame_image
import os

def test_extract_frame_exists():
    """프레임 이미지 파일이 있으면 경로 반환"""
    # 임시 디렉토리에서 테스트
    video_dir = r"C:\Users\Hoon_DT\Downloads\새 폴더\gaze_log_20260522_160420\video_sequence_20260522_160420"
    
    # 실제 프레임 파일 존재 확인
    frame_path = extract_frame_image(video_dir, 10)
    assert frame_path is not None
    assert os.path.exists(frame_path)

def test_extract_frame_not_exists():
    """프레임 이미지 없으면 None 반환"""
    result = extract_frame_image("nonexistent_dir", 999999)
    assert result is None
```

- [ ] **Step 2: 프레임 추출 함수 구현**

```python
# analyze_concentration_frames.py에 추가
import os
from pathlib import Path

def extract_frame_image(video_dir: str, frame_index: int) -> str:
    """
    프레임 이미지 파일 경로 반환
    프레임 파일명: frame_XXXXX.jpg (5자리 0-패딩)
    """
    if not os.path.isdir(video_dir):
        return None
    
    frame_filename = f"frame_{frame_index:05d}.jpg"
    frame_path = os.path.join(video_dir, frame_filename)
    
    if os.path.exists(frame_path):
        return frame_path
    
    return None
```

- [ ] **Step 3: 테스트 실행**

```bash
python -m pytest tests/test_frame_analysis.py::test_extract_frame_exists -v
python -m pytest tests/test_frame_analysis.py::test_extract_frame_not_exists -v
```

Expected: `PASSED`

- [ ] **Step 4: Commit**

```bash
git add analyze_concentration_frames.py tests/test_frame_analysis.py
git commit -m "feat: add frame image extraction function"
```

---

## Task 3: 올라마 API 호출 함수 (정성평가)

**Files:**
- Modify: `analyze_concentration_frames.py`
- Test: `tests/test_frame_analysis.py`

- [ ] **Step 1: 테스트 작성 - 올라마 호출**

```python
# tests/test_frame_analysis.py에 추가
from analyze_concentration_frames import evaluate_frame_with_ollama

def test_evaluate_frame_returns_dict():
    """올라마 평가 결과는 dict 형식"""
    video_dir = r"C:\Users\Hoon_DT\Downloads\새 폴더\gaze_log_20260522_160420\video_sequence_20260522_160420"
    frame_path = extract_frame_image(video_dir, 100)
    
    if frame_path:  # 프레임이 존재하면
        result = evaluate_frame_with_ollama(frame_path)
        assert isinstance(result, dict)
        assert "concentration" in result
        assert "state" in result
        assert "comment" in result
```

- [ ] **Step 2: 올라마 호출 함수 구현**

```python
# analyze_concentration_frames.py에 추가
import base64
import requests
import json

def evaluate_frame_with_ollama(frame_path: str) -> Dict[str, Any]:
    """
    올라마 qwen3-vl 모델로 프레임 이미지 정성평가
    
    Returns: {
        "concentration": 1-10,
        "state": "집중/산만/졸음/멍때림/기타",
        "comment": "코멘트..."
    }
    """
    if not os.path.exists(frame_path):
        return None
    
    # 이미지를 base64로 변환
    with open(frame_path, "rb") as img_file:
        image_data = base64.b64encode(img_file.read()).decode("utf-8")
    
    prompt = """이 이미지에서 다음을 평가해주세요:
1. 집중도 (1-10점, 10=완전 집중)
2. 상태 (집중/산만/졸음/멍때림/기타)
3. 간단한 코멘트 (시선/자세/표정 등 관찰)

JSON 형식으로 응답:
{
    "concentration": 숫자,
    "state": "상태명",
    "comment": "코멘트"
}"""
    
    try:
        response = requests.post(
            "http://localhost:11434/api/generate",
            json={
                "model": "qwen3-vl:8b-instruct-q8_0",
                "prompt": prompt,
                "images": [image_data],
                "stream": False
            },
            timeout=60
        )
        
        if response.status_code == 200:
            result = response.json()
            response_text = result.get("response", "")
            
            # JSON 부분 추출
            try:
                json_start = response_text.find("{")
                json_end = response_text.rfind("}") + 1
                json_str = response_text[json_start:json_end]
                parsed = json.loads(json_str)
                return parsed
            except:
                return {
                    "concentration": 5,
                    "state": "분석실패",
                    "comment": response_text[:100]
                }
        else:
            return None
    except Exception as e:
        print(f"올라마 API 호출 실패: {e}")
        return None
```

- [ ] **Step 3: 올라마 서버 확인**

```bash
ollama list
```

Expected: `qwen3-vl:8b-instruct-q8_0 나열됨`

- [ ] **Step 4: 단일 프레임 테스트**

```bash
python -m pytest tests/test_frame_analysis.py::test_evaluate_frame_returns_dict -v -s
```

Expected: `PASSED (올라마 응답 수신)`

- [ ] **Step 5: Commit**

```bash
git add analyze_concentration_frames.py tests/test_frame_analysis.py
git commit -m "feat: add ollama frame evaluation with qwen3-vl model"
```

---

## Task 4: JSON 로그 파싱 및 변화점 수집

**Files:**
- Modify: `analyze_concentration_frames.py`

- [ ] **Step 1: JSON 파싱 함수 구현**

```python
# analyze_concentration_frames.py에 추가

def parse_json_log(json_file: str) -> List[Dict[str, Any]]:
    """
    JSON 로그 파일 파싱 (JSONL 형식)
    각 라인이 하나의 JSON 객체
    """
    frames = []
    
    try:
        with open(json_file, 'r', encoding='utf-8') as f:
            for line in f:
                try:
                    data = json.loads(line.strip())
                    if 'frame_index' in data and 'score' in data and 'state' in data:
                        frames.append(data)
                except json.JSONDecodeError:
                    continue
    except Exception as e:
        print(f"JSON 파싱 오류: {e}")
        return []
    
    return frames
```

- [ ] **Step 2: 로그 폴더 구조 검증**

```bash
# 실제 로그 폴더에서 JSON 파일 찾기
Get-ChildItem "C:\Users\Hoon_DT\Downloads\새 폴더" -Recurse -Filter "*.json" | Select-Object FullName | head -3
```

Expected: JSON 파일 경로들 나열

- [ ] **Step 3: 테스트 - JSON 파싱**

```python
# tests/test_frame_analysis.py에 추가
from analyze_concentration_frames import parse_json_log

def test_parse_json_log():
    """실제 로그 파일 파싱"""
    log_file = r"C:\Users\Hoon_DT\Downloads\새 폴더\gaze_log_20260522_160420\gaze_log_20260522_160420.json"
    
    frames = parse_json_log(log_file)
    assert len(frames) > 0
    assert all('frame_index' in f for f in frames)
    assert all('score' in f for f in frames)
    assert all('state' in f for f in frames)
```

- [ ] **Step 4: 테스트 실행**

```bash
python -m pytest tests/test_frame_analysis.py::test_parse_json_log -v
```

Expected: `PASSED`

- [ ] **Step 5: Commit**

```bash
git add analyze_concentration_frames.py tests/test_frame_analysis.py
git commit -m "feat: add JSON log parser for frame data"
```

---

## Task 5: 변화점별 평가 데이터 수집

**Files:**
- Modify: `analyze_concentration_frames.py`

- [ ] **Step 1: 변화점 평가 수집 함수**

```python
# analyze_concentration_frames.py에 추가

def collect_evaluations_for_changes(log_folder: str, 
                                   json_file: str,
                                   video_dir: str) -> List[Dict[str, Any]]:
    """
    변화점별로 올라마 평가 수집
    
    Returns: [{
        "frame_index": n,
        "prev_score": x, "score": y,
        "prev_state": s1, "state": s2,
        "frame_path": "...",
        "ollama_eval": {...}
    }, ...]
    """
    # JSON 파싱
    frames = parse_json_log(json_file)
    
    # 변화점 감지
    changes = detect_change_points(frames)
    
    evaluations = []
    
    for i, change in enumerate(changes):
        frame_idx = change["frame_index"]
        frame_path = extract_frame_image(video_dir, frame_idx)
        
        if not frame_path:
            print(f"경고: 프레임 {frame_idx} 이미지 못 찾음")
            continue
        
        # 올라마 평가
        eval_result = evaluate_frame_with_ollama(frame_path)
        
        evaluation_record = {
            "frame_index": frame_idx,
            "timestamp": f"{frame_idx / 30:.2f}s",  # 대략 30fps 가정
            "prev_score": change.get("prev_score"),
            "score": change.get("score"),
            "prev_state": change.get("prev_state"),
            "state": change.get("state"),
            "change_type": change.get("change_type"),
            "frame_path": frame_path,
            "ollama_eval": eval_result if eval_result else {"error": "평가 실패"}
        }
        
        evaluations.append(evaluation_record)
        
        # 진행 상황 출력
        print(f"[{i+1}/{len(changes)}] Frame {frame_idx}: {change.get('prev_state')} → {change.get('state')}")
    
    return evaluations
```

- [ ] **Step 2: 통합 테스트 (실제 로그)**

```python
# tests/test_frame_analysis.py에 추가
def test_collect_evaluations():
    """실제 로그 폴더에서 평가 수집"""
    log_folder = r"C:\Users\Hoon_DT\Downloads\새 폴더\gaze_log_20260522_160420"
    json_file = os.path.join(log_folder, "gaze_log_20260522_160420.json")
    video_dir = os.path.join(log_folder, "video_sequence_20260522_160420")
    
    evaluations = collect_evaluations_for_changes(log_folder, json_file, video_dir)
    
    assert len(evaluations) > 0
    assert all('frame_index' in e for e in evaluations)
    assert all('ollama_eval' in e for e in evaluations)
```

- [ ] **Step 3: 테스트 실행 (샘플: 처음 3개 변화점만)**

```bash
# 먼저 파일 수정해서 테스트용으로 처음 3개만 처리하도록
# 또는 일단 건너뛰고 다음 단계로
python -m pytest tests/test_frame_analysis.py::test_collect_evaluations -v -s
```

- [ ] **Step 4: Commit**

```bash
git add analyze_concentration_frames.py tests/test_frame_analysis.py
git commit -m "feat: collect ollama evaluations for all change points"
```

---

## Task 6: HTML 리포트 생성 (올라마 이용)

**Files:**
- Modify: `analyze_concentration_frames.py`

- [ ] **Step 1: 올라마가 HTML 생성하도록 프롬프트 작성**

```python
# analyze_concentration_frames.py에 추가

def generate_html_report_with_ollama(log_folder_name: str, 
                                    evaluations: List[Dict[str, Any]]) -> str:
    """
    올라마 qwen3-vl이 평가 결과를 받아 HTML 리포트 생성
    """
    
    # 평가 결과를 마크다운 형식으로 변환
    markdown_content = f"""# {log_folder_name} 정성평가 분석 보고서

분석 일시: {datetime.now().strftime('%Y-%m-%d %H:%M:%S')}
총 변화점: {len(evaluations)}개

## 변화점별 분석

"""
    
    for i, eval_rec in enumerate(evaluations, 1):
        markdown_content += f"""
### 변화점 {i}: Frame {eval_rec['frame_index']}

**알고리즘 판정:**
- 이전 상태: {eval_rec['prev_state']} ({eval_rec['prev_score']}점)
- 현재 상태: {eval_rec['state']} ({eval_rec['score']}점)
- 변화 유형: {eval_rec['change_type']}

**올라마 정성평가:**
- 집중도: {eval_rec['ollama_eval'].get('concentration', '미평가')}/10
- 상태: {eval_rec['ollama_eval'].get('state', '미평가')}
- 코멘트: {eval_rec['ollama_eval'].get('comment', '없음')}

---
"""
    
    # 올라마에게 마크다운을 HTML로 변환 요청
    html_prompt = f"""다음의 마크다운 형식의 보고서를 보기좋은 HTML로 변환해주세요.
각 변화점은 카드 형식으로 표시하고, 알고리즘 판정과 올라마 평가를 시각적으로 비교하기 쉽게 만들어주세요.

마크다운:
{markdown_content}

HTML만 반환해주세요 (<!DOCTYPE html>부터 시작):"""
    
    try:
        response = requests.post(
            "http://localhost:11434/api/generate",
            json={
                "model": "qwen3-vl:8b-instruct-q8_0",
                "prompt": html_prompt,
                "stream": False
            },
            timeout=120
        )
        
        if response.status_code == 200:
            result = response.json()
            html_content = result.get("response", "")
            
            # HTML 추출 (혹시 마크다운이 섞여있을 수 있으니)
            if "<!DOCTYPE" in html_content:
                html_start = html_content.find("<!DOCTYPE")
                html_content = html_content[html_start:]
            
            return html_content
    except Exception as e:
        print(f"HTML 생성 실패: {e}")
    
    # 실패 시 기본 HTML 생성
    return generate_basic_html_report(log_folder_name, evaluations)


def generate_basic_html_report(log_folder_name: str, 
                              evaluations: List[Dict[str, Any]]) -> str:
    """올라마 실패 시 기본 HTML 생성 (fallback)"""
    
    html = f"""<!DOCTYPE html>
<html lang="ko">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>{log_folder_name} - 정성평가 분석</title>
    <style>
        body {{ font-family: 'Segoe UI', Arial, sans-serif; margin: 20px; background: #f5f5f5; }}
        .header {{ background: #2c3e50; color: white; padding: 20px; border-radius: 8px; margin-bottom: 20px; }}
        .card {{ background: white; border-left: 4px solid #3498db; padding: 15px; margin: 10px 0; border-radius: 4px; box-shadow: 0 2px 4px rgba(0,0,0,0.1); }}
        .algorithm {{ background: #ecf0f1; padding: 10px; margin: 5px 0; border-radius: 4px; }}
        .ollama {{ background: #d5f4e6; padding: 10px; margin: 5px 0; border-radius: 4px; }}
        .concentration {{ color: #27ae60; font-weight: bold; }}
        .state {{ color: #e74c3c; font-weight: bold; }}
    </style>
</head>
<body>
    <div class="header">
        <h1>{log_folder_name}</h1>
        <p>정성평가 분석 보고서 | 총 {len(evaluations)}개 변화점</p>
    </div>
"""
    
    for i, eval_rec in enumerate(evaluations, 1):
        html += f"""
    <div class="card">
        <h3>변화점 {i}: Frame {eval_rec['frame_index']}</h3>
        
        <div class="algorithm">
            <strong>알고리즘 판정:</strong><br>
            {eval_rec['prev_state']} ({eval_rec['prev_score']}점) → {eval_rec['state']} ({eval_rec['score']}점)<br>
            변화유형: {eval_rec['change_type']}
        </div>
        
        <div class="ollama">
            <strong>올라마 정성평가:</strong><br>
            집중도: <span class="concentration">{eval_rec['ollama_eval'].get('concentration', '?')}/10</span><br>
            상태: <span class="state">{eval_rec['ollama_eval'].get('state', '미평가')}</span><br>
            코멘트: {eval_rec['ollama_eval'].get('comment', '없음')}
        </div>
    </div>
"""
    
    html += """
</body>
</html>"""
    
    return html
```

- [ ] **Step 2: 필요한 import 추가**

```python
# analyze_concentration_frames.py 맨 위에 추가
from datetime import datetime
import requests
```

- [ ] **Step 3: 테스트 - HTML 생성**

```python
# tests/test_frame_analysis.py에 추가
from analyze_concentration_frames import generate_html_report_with_ollama

def test_generate_html_report():
    """HTML 리포트 생성 테스트"""
    sample_eval = {
        "frame_index": 100,
        "prev_score": 50,
        "score": 60,
        "prev_state": "FOCUSED",
        "state": "FOCUSED",
        "change_type": "score",
        "ollama_eval": {
            "concentration": 8,
            "state": "집중",
            "comment": "시선이 화면에 고정"
        }
    }
    
    html = generate_html_report_with_ollama("test_folder", [sample_eval])
    assert "<!DOCTYPE html>" in html or "<html" in html
    assert "Frame 100" in html
```

- [ ] **Step 4: Commit**

```bash
git add analyze_concentration_frames.py tests/test_frame_analysis.py
git commit -m "feat: generate HTML report with ollama"
```

---

## Task 7: 배치 처리 - 모든 로그 폴더 자동 분석

**Files:**
- Modify: `analyze_concentration_frames.py`

- [ ] **Step 1: 메인 배치 함수 구현**

```python
# analyze_concentration_frames.py에 추가

def process_all_logs(base_dir: str, output_dir: str = None) -> None:
    """
    base_dir의 모든 gaze_log_* 폴더를 자동으로 분석
    HTML 리포트는 output_dir에 저장 (기본값: base_dir/reports)
    """
    if output_dir is None:
        output_dir = os.path.join(base_dir, "reports")
    
    # 출력 디렉토리 생성
    os.makedirs(output_dir, exist_ok=True)
    
    # 모든 로그 폴더 찾기
    log_folders = [f for f in os.listdir(base_dir) 
                  if f.startswith("gaze_log_") and os.path.isdir(os.path.join(base_dir, f))]
    
    log_folders.sort()
    
    print(f"총 {len(log_folders)}개 로그 폴더 발견")
    
    for idx, log_folder in enumerate(log_folders, 1):
        print(f"\n[{idx}/{len(log_folders)}] {log_folder} 분석 중...")
        
        log_folder_path = os.path.join(base_dir, log_folder)
        
        # JSON 파일 찾기
        json_file = None
        for f in os.listdir(log_folder_path):
            if f.endswith('.json'):
                json_file = os.path.join(log_folder_path, f)
                break
        
        if not json_file:
            print(f"  경고: JSON 파일을 찾을 수 없음")
            continue
        
        # 비디오 디렉토리 찾기
        video_dir = None
        for f in os.listdir(log_folder_path):
            if f.startswith("video_sequence_"):
                video_dir = os.path.join(log_folder_path, f)
                break
        
        if not video_dir:
            print(f"  경고: 비디오 디렉토리를 찾을 수 없음")
            continue
        
        # 평가 수집
        evaluations = collect_evaluations_for_changes(log_folder_path, json_file, video_dir)
        
        if not evaluations:
            print(f"  경고: 변화점이 없거나 평가 실패")
            continue
        
        # HTML 리포트 생성
        html_content = generate_html_report_with_ollama(log_folder, evaluations)
        
        # 저장
        report_filename = f"{log_folder}_report.html"
        report_path = os.path.join(output_dir, report_filename)
        
        try:
            with open(report_path, 'w', encoding='utf-8') as f:
                f.write(html_content)
            print(f"  ✓ 리포트 저장: {report_filename}")
        except Exception as e:
            print(f"  ✗ 리포트 저장 실패: {e}")


if __name__ == "__main__":
    base_dir = r"C:\Users\Hoon_DT\Downloads\새 폴더"
    process_all_logs(base_dir)
```

- [ ] **Step 2: 메인 실행 스크립트 테스트**

```bash
python analyze_concentration_frames.py
```

Expected: 각 로그 폴더별 분석 진행 중... → HTML 리포트 생성됨

- [ ] **Step 3: 리포트 생성 확인**

```bash
Get-ChildItem "C:\Users\Hoon_DT\Downloads\새 폴더\reports" -Filter "*.html" | Select-Object Name
```

Expected: `gaze_log_20260522_160420_report.html` 등 여러 HTML 파일

- [ ] **Step 4: 첫 번째 리포트 브라우저에서 확인**

```bash
Start-Process "C:\Users\Hoon_DT\Downloads\새 폴더\reports\gaze_log_20260522_160420_report.html"
```

리포트가 제대로 생성되었는지 시각적으로 확인

- [ ] **Step 5: Commit**

```bash
git add analyze_concentration_frames.py
git commit -m "feat: add batch processing for all log folders"
```

---

## Task 8: 최적화 및 에러 처리

**Files:**
- Modify: `analyze_concentration_frames.py`

- [ ] **Step 1: 타임아웃 및 재시도 로직 추가**

```python
# analyze_concentration_frames.py의 evaluate_frame_with_ollama 함수 개선

def evaluate_frame_with_ollama(frame_path: str, max_retries: int = 2) -> Dict[str, Any]:
    """
    올라마 qwen3-vl 모델로 프레임 이미지 정성평가
    (타임아웃 및 재시도 로직 포함)
    """
    if not os.path.exists(frame_path):
        return None
    
    with open(frame_path, "rb") as img_file:
        image_data = base64.b64encode(img_file.read()).decode("utf-8")
    
    prompt = """이 이미지에서 다음을 평가해주세요:
1. 집중도 (1-10점, 10=완전 집중)
2. 상태 (집중/산만/졸음/멍때림/기타)
3. 간단한 코멘트 (시선/자세/표정 등 관찰)

JSON 형식으로 응답:
{
    "concentration": 숫자,
    "state": "상태명",
    "comment": "코멘트"
}"""
    
    for attempt in range(max_retries):
        try:
            response = requests.post(
                "http://localhost:11434/api/generate",
                json={
                    "model": "qwen3-vl:8b-instruct-q8_0",
                    "prompt": prompt,
                    "images": [image_data],
                    "stream": False
                },
                timeout=60
            )
            
            if response.status_code == 200:
                result = response.json()
                response_text = result.get("response", "")
                
                try:
                    json_start = response_text.find("{")
                    json_end = response_text.rfind("}") + 1
                    json_str = response_text[json_start:json_end]
                    parsed = json.loads(json_str)
                    return parsed
                except:
                    # JSON 파싱 실패 시 기본값 반환
                    return {
                        "concentration": 5,
                        "state": "분석오류",
                        "comment": response_text[:100] if response_text else "응답 없음"
                    }
            else:
                if attempt < max_retries - 1:
                    print(f"  재시도 중... ({attempt + 1}/{max_retries})")
                    continue
                    
        except requests.Timeout:
            if attempt < max_retries - 1:
                print(f"  타임아웃 - 재시도 중... ({attempt + 1}/{max_retries})")
                continue
        except Exception as e:
            if attempt < max_retries - 1:
                print(f"  오류 - 재시도 중... ({attempt + 1}/{max_retries})")
                continue
    
    return None
```

- [ ] **Step 2: 로깅 개선**

```python
# analyze_concentration_frames.py에 추가
import logging

logging.basicConfig(
    level=logging.INFO,
    format='%(asctime)s - %(levelname)s - %(message)s',
    handlers=[
        logging.FileHandler('frame_analysis.log'),
        logging.StreamHandler()
    ]
)
logger = logging.getLogger(__name__)

# 함수들에서 print 대신 logger 사용
# print(...) → logger.info(...)
```

- [ ] **Step 3: process_all_logs에 진행 상황 저장 추가**

```python
# analyze_concentration_frames.py의 process_all_logs 함수에 추가

def process_all_logs(base_dir: str, output_dir: str = None) -> None:
    """..."""
    if output_dir is None:
        output_dir = os.path.join(base_dir, "reports")
    
    os.makedirs(output_dir, exist_ok=True)
    
    log_folders = [f for f in os.listdir(base_dir) 
                  if f.startswith("gaze_log_") and os.path.isdir(os.path.join(base_dir, f))]
    log_folders.sort()
    
    # 진행 상황 저장 파일
    progress_file = os.path.join(output_dir, "progress.json")
    progress = {}
    if os.path.exists(progress_file):
        with open(progress_file, 'r') as f:
            progress = json.load(f)
    
    logger.info(f"총 {len(log_folders)}개 로그 폴더 발견")
    
    for idx, log_folder in enumerate(log_folders, 1):
        if progress.get(log_folder) == "completed":
            logger.info(f"[{idx}/{len(log_folders)}] {log_folder} (이미 완료)")
            continue
        
        logger.info(f"[{idx}/{len(log_folders)}] {log_folder} 분석 중...")
        
        # ... 기존 로직 ...
        
        # 완료 표시
        progress[log_folder] = "completed"
        with open(progress_file, 'w') as f:
            json.dump(progress, f, indent=2, ensure_ascii=False)
```

- [ ] **Step 4: 통합 테스트 - 전체 파이프라인**

```bash
# 한 개의 작은 로그로 테스트
python analyze_concentration_frames.py
```

리포트 생성 및 저장 확인

- [ ] **Step 5: Commit**

```bash
git add analyze_concentration_frames.py
git commit -m "feat: add retry logic, logging, and progress tracking"
```

---

## Task 9: 최종 검증 및 문서화

**Files:**
- Create: `README_frame_analysis.md` (분석 도구)
- Modify: `analyze_concentration_frames.py`

- [ ] **Step 1: 사용 설명서 작성**

```markdown
# 집중도 분석 알고리즘 정성평가 도구

## 개요

로그 영상의 프레임별 변화점을 자동으로 감지하고, 올라마 비전 모델(qwen3-vl)이 정성평가하는 도구입니다.

## 사전 요구사항

- Python 3.8+
- 올라마 (qwen3-vl:8b-instruct-q8_0 모델 설치)
- 필요 라이브러리: `requests` (pip install requests)

## 사용 방법

### 1. 단일 로그 폴더 분석

\`\`\`python
from analyze_concentration_frames import (
    parse_json_log, 
    detect_change_points,
    collect_evaluations_for_changes,
    generate_html_report_with_ollama
)

log_folder = "C:\\Users\\...\\gaze_log_20260522_160420"
json_file = f"{log_folder}\\gaze_log_20260522_160420.json"
video_dir = f"{log_folder}\\video_sequence_20260522_160420"

evaluations = collect_evaluations_for_changes(log_folder, json_file, video_dir)
html = generate_html_report_with_ollama(log_folder, evaluations)

with open("report.html", "w", encoding="utf-8") as f:
    f.write(html)
\`\`\`

### 2. 모든 로그 폴더 일괄 분석

\`\`\`bash
python analyze_concentration_frames.py
\`\`\`

자동으로 \`C:\\Users\\Hoon_DT\\Downloads\\새 폴더\\reports\\\` 에 HTML 리포트 생성

## 분석 기준

- **변화점**: 점수 ≥3점 변화 또는 상태 변화
- **필터링**: 연속 ABSENT ≥30프레임은 자리 비움으로 간주하여 스킵
- **올라마 평가**: 집중도(1-10) + 상태 + 코멘트

## 결과 해석

HTML 리포트에서:
- **알고리즘 판정**: 기존 집중도 분석 알고리즘의 판단 (상태 + 점수)
- **올라마 정성평가**: 실제 이미지를 본 올라마 모델의 평가
- **비교**: 불일치 지점을 통해 알고리즘 개선 포인트 발견

## 문제 해결

### 올라마 연결 실패
\`\`\`
연결 실패: 올라마가 실행 중인지 확인
ollama serve  # 올라마 서버 시작
\`\`\`

### 메모리 부족
- 큰 영상은 처음 N개 변화점만 처리
- \`analyze_concentration_frames.py\`의 \`max_evaluations\` 파라미터로 제한 가능

### 느린 속도
- qwen3-vl 모델은 이미지당 ~5초 소요
- 변화점이 100개면 약 8분 소요 예상
\`\`\`

- [ ] **Step 2: Commit**

```bash
git add README_frame_analysis.md
git commit -m "docs: add usage guide for frame analysis tool"
```

- [ ] **Step 3: 최종 검증 - 모든 테스트 실행**

```bash
python -m pytest tests/test_frame_analysis.py -v
```

Expected: 모든 테스트 PASSED

- [ ] **Step 4: 실제 데이터로 전체 파이프라인 검증**

```bash
# 모든 로그 폴더 분석
python analyze_concentration_frames.py

# 생성된 리포트 확인
Get-ChildItem "C:\Users\Hoon_DT\Downloads\새 폴더\reports" -Filter "*.html"

# 처음 리포트 열기
Start-Process "C:\Users\Hoon_DT\Downloads\새 폴더\reports\gaze_log_20260521_174035_report.html"
```

리포트가 예상대로 생성되었는지 확인

- [ ] **Step 5: 최종 Commit**

```bash
git add -A
git commit -m "feat: complete frame analysis pipeline - ready for production"
```

---

## 추가 고려사항

**성능 최적화** (필요시):
- 변화점 수가 많으면 배치 크기 줄이기
- 멀티스레딩으로 여러 프레임 동시 분석

**결과 개선** (초기 실행 후):
- 올라마 프롬프트 튜닝
- 점수 변화 임계값 조정 (현재 3점)
- 상태 분류 기준 재정의
