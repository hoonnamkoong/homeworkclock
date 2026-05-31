# 집중도 분석 알고리즘 정성평가 도구

## 개요

로그 영상의 프레임별 변화점을 자동으로 감지하고, 올라마 비전 모델(qwen3-vl)이 정성평가하는 도구입니다.
생성된 **HTML 리포트에는 프레임 이미지가 base64로 인코딩되어 직접 포함**되므로, 원본 이미지 파일이 없어도 HTML 파일만으로 완전한 분석 결과를 볼 수 있습니다.

## 사전 요구사항

- Python 3.8+
- 올라마 (qwen3-vl:8b-instruct-q8_0 모델 설치)
- 필요 라이브러리: requests (pip install requests)

## 사용 방법

### 1. 단일 로그 폴더 분석

```python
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
```

### 2. 모든 로그 폴더 일괄 분석

```bash
python analyze_concentration_frames.py
```

자동으로 `C:\Users\Hoon_DT\Downloads\새 폴더\reports\` 에 HTML 리포트 생성

## 분석 기준

- **변화점**: 점수 ≥3점 변화 또는 상태 변화
- **필터링**: 연속 ABSENT ≥30프레임은 자리 비움으로 간주하여 스킵
- **올라마 평가**: 집중도(1-10) + 상태 + 코멘트
- **배치 처리**: 메모리 관리를 위해 최대 30개 변화점씩 처리 (MAX_FRAMES_PER_BATCH = 30)

## 결과 해석

HTML 리포트에서:
- **알고리즘 판정**: 기존 집중도 분석 알고리즘의 판단 (상태 + 점수)
- **올라마 정성평가**: 실제 이미지를 본 올라마 모델의 평가
- **비교**: 불일치 지점을 통해 알고리즘 개선 포인트 발견

## 문제 해결

### 올라마 연결 실패
올라마가 실행 중인지 확인하세요:
```bash
ollama serve
```

### 느린 속도
qwen3-vl 모델은 이미지당 ~5초 소요됩니다. 변화점이 100개면 약 8분 소요 예상입니다.

## 로깅 및 진행 상황

모든 활동은 `frame_analysis.log`에 기록됩니다:
```bash
Get-Content frame_analysis.log -Tail 20
```

중단 후 재실행 시 이미 완료된 폴더는 자동으로 스킵됩니다.
