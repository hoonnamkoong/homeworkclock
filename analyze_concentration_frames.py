import os
import base64
import requests
import json
import logging
from typing import List, Dict, Any, Set, Optional
from pathlib import Path
from datetime import datetime

# Step 1: 로깅 설정 추가
logging.basicConfig(
    level=logging.INFO,
    format='%(asctime)s - %(levelname)s - %(message)s',
    handlers=[
        logging.FileHandler('frame_analysis.log'),
        logging.StreamHandler()
    ]
)
logger = logging.getLogger(__name__)

# 올라마 배치 처리 설정 (메모리 오버로드 방지)
MAX_FRAMES_PER_BATCH = 30  # 한 번에 최대 30개 프레임만 처리


def parse_json_log(json_file: str) -> List[Dict[str, Any]]:
    """
    JSON 로그 파일 파싱 (JSONL 형식)
    각 라인이 하나의 JSON 객체

    Args:
        json_file: JSON 로그 파일 경로

    Returns:
        frame_index, score, state를 포함하는 프레임 데이터 리스트
    """
    frames = []

    try:
        with open(json_file, 'r', encoding='utf-8') as f:
            for line in f:
                line = line.strip()
                if not line:
                    continue

                try:
                    obj = json.loads(line)

                    # frame_index, score, state가 모두 있는지 확인
                    if 'frame_index' in obj and 'score' in obj and 'state' in obj:
                        frames.append({
                            'frame_index': obj['frame_index'],
                            'score': obj['score'],
                            'state': obj['state']
                        })
                except json.JSONDecodeError:
                    # JSON 파싱 오류는 무시하고 계속
                    continue
    except FileNotFoundError:
        logger.error(f"오류: 파일을 찾을 수 없습니다: {json_file}")
    except Exception as e:
        logger.error(f"오류: 파일 읽기 실패: {e}")

    return frames


def detect_change_points(frame_data: List[Dict[str, Any]],
                        score_threshold: int = 3) -> List[Dict[str, Any]]:
    """
    점수 변화(3점 이상) 또는 상태 변화 지점 감지
    연속 ABSENT 30프레임 이상은 필터링

    Args:
        frame_data: 프레임 데이터 리스트. 각 항목은 다음을 포함:
                   - frame_index: 프레임 번호
                   - score: 점수
                   - state: 상태 (FOCUSED, ABSENT, DISTRACTED 등)
        score_threshold: 점수 변화 감지 임계값 (기본값 3점)

    Returns:
        변화점 리스트. 각 항목은 다음을 포함:
        - frame_index: 변화가 감지된 프레임 번호
        - prev_score: 이전 점수
        - score: 현재 점수
        - prev_state: 이전 상태
        - state: 현재 상태
        - change_type: "score" 또는 "state"
    """
    if not frame_data:
        return []

    # Step 1: 연속 ABSENT 30프레임 이상인 범위를 찾아서 스킵 목록에 추가
    skip_indices = _find_long_absent_ranges(frame_data, min_absent_frames=30)

    # Step 2: 프레임을 순회하면서 변화점 감지
    changes = []
    baseline_score = None
    baseline_state = None
    last_recorded_score = None

    for i, frame in enumerate(frame_data):
        frame_index = frame.get("frame_index")
        current_score = frame.get("score")
        current_state = frame.get("state")

        # ABSENT 범위에 속하면 스킵
        if frame_index in skip_indices:
            continue

        # 첫 프레임 초기화
        if baseline_score is None:
            baseline_score = current_score
            baseline_state = current_state
            last_recorded_score = current_score
            continue

        # 상태 변화 감지
        if current_state != baseline_state:
            changes.append({
                "frame_index": frame_index,
                "prev_score": last_recorded_score,
                "score": current_score,
                "prev_state": baseline_state,
                "state": current_state,
                "change_type": "state"
            })
            # 상태 변화 후 새로운 baseline 설정
            baseline_score = current_score
            baseline_state = current_state
            last_recorded_score = current_score
        else:
            # 같은 상태에서 점수 변화 누적
            score_diff = abs(current_score - baseline_score)

            # 누적된 점수 변화가 임계값 이상이면 변화점 기록
            if score_diff >= score_threshold:
                changes.append({
                    "frame_index": frame_index,
                    "prev_score": last_recorded_score,
                    "score": current_score,
                    "prev_state": baseline_state,
                    "state": current_state,
                    "change_type": "score"
                })
                # 변화점 기록 후 새로운 baseline 설정
                baseline_score = current_score
                last_recorded_score = current_score

    return changes


def _find_long_absent_ranges(frame_data: List[Dict[str, Any]],
                            min_absent_frames: int = 30) -> Set[int]:
    """
    연속 ABSENT 상태가 min_absent_frames 이상인 프레임 인덱스를 찾음

    Args:
        frame_data: 프레임 데이터 리스트
        min_absent_frames: 최소 ABSENT 프레임 개수

    Returns:
        스킵해야 할 frame_index들의 집합
    """
    skip_indices = set()

    if not frame_data:
        return skip_indices

    # 연속 ABSENT 구간 찾기
    i = 0
    while i < len(frame_data):
        if frame_data[i].get("state") == "ABSENT":
            # ABSENT 시작점
            start = i
            while i < len(frame_data) and frame_data[i].get("state") == "ABSENT":
                i += 1
            # ABSENT 종료점
            absent_length = i - start

            # 30프레임 이상이면 스킵 목록에 추가
            if absent_length >= min_absent_frames:
                for j in range(start, i):
                    skip_indices.add(frame_data[j].get("frame_index"))
        else:
            i += 1

    return skip_indices


def extract_frame_image(video_dir: str, frame_index: int):
    """
    프레임 이미지 파일 경로 반환
    프레임 파일명: frame_XXXXX.jpg (5자리 0-패딩)

    Args:
        video_dir: 비디오 프레임 디렉토리 경로
        frame_index: 프레임 인덱스

    Returns:
        프레임 이미지 파일 경로 (파일 존재 시) 또는 None
    """
    frame_filename = f"frame_{frame_index:05d}.jpg"
    frame_path = os.path.join(video_dir, frame_filename)

    if os.path.exists(frame_path):
        return frame_path

    return None


def evaluate_frame_with_ollama(frame_path: str, max_retries: int = 2) -> Dict[str, Any]:
    """
    올라마 qwen3-vl 모델로 프레임 이미지 정성평가
    타임아웃 및 재시도 로직 포함

    Args:
        frame_path: 프레임 이미지 파일 경로
        max_retries: 최대 재시도 횟수 (기본값: 2)

    Returns:
        {
            "concentration": 1-10,
            "state": "집중/산만/졸음/멍때림/기타",
            "comment": "코멘트..."
        }
        또는 오류 시 None
    """
    # 1. 파일 존재 확인
    if not os.path.exists(frame_path):
        logger.error(f"오류: 파일을 찾을 수 없습니다: {frame_path}")
        return None

    # 2. 이미지를 base64로 변환
    try:
        with open(frame_path, "rb") as f:
            image_data = f.read()
        base64_image = base64.b64encode(image_data).decode("utf-8")
    except FileNotFoundError:
        logger.error(f"오류: 파일을 열 수 없습니다: {frame_path}")
        return None

    # 3. 재시도 로직 포함 올라마 API 호출
    for attempt in range(max_retries):
        try:
            api_url = "http://localhost:11434/api/generate"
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

            payload = {
                "model": "qwen3-vl:8b-instruct-q8_0",
                "prompt": prompt,
                "images": [base64_image],
                "stream": False
            }

            response = requests.post(api_url, json=payload, timeout=60)
            response.raise_for_status()

            response_data = response.json()
            response_text = response_data.get("response", "")

            # 4. 응답에서 JSON 부분 추출
            json_start = response_text.find("{")
            json_end = response_text.rfind("}") + 1

            if json_start == -1 or json_end == 0:
                logger.error(f"오류: 응답에서 JSON을 찾을 수 없습니다: {response_text}")
                return None

            json_str = response_text[json_start:json_end]

            # 5. JSON 파싱 후 반환
            result = json.loads(json_str)
            return result

        except requests.exceptions.ConnectionError as e:
            logger.warning(f"연결 오류 (시도 {attempt + 1}/{max_retries}): {e}")
            if attempt < max_retries - 1:
                logger.info(f"재시도 중... ({attempt + 1}/{max_retries})")
                continue
            else:
                logger.error(f"올라마 서버에 연결할 수 없습니다. (http://localhost:11434)")
                return None
        except requests.exceptions.Timeout as e:
            logger.warning(f"타임아웃 오류 (시도 {attempt + 1}/{max_retries}): {e}")
            if attempt < max_retries - 1:
                logger.info(f"재시도 중... ({attempt + 1}/{max_retries})")
                continue
            else:
                logger.error(f"올라마 서버 요청이 시간 초과되었습니다.")
                return None
        except json.JSONDecodeError as e:
            logger.error(f"오류: JSON 파싱 실패: {e}")
            return None
        except Exception as e:
            logger.error(f"오류: 예상치 못한 오류 발생: {e}")
            return None


def collect_evaluations_for_changes(log_folder: str,
                                   json_file: str,
                                   video_dir: str) -> List[Dict[str, Any]]:
    """
    변화점별로 올라마 평가 수집

    Args:
        log_folder: 로그 폴더 경로 (미사용, 호환성 유지)
        json_file: JSON 로그 파일 경로
        video_dir: 비디오 프레임 디렉토리 경로

    Returns:
        [{
            "frame_index": int,
            "timestamp": "X.XXs",
            "prev_score": int,
            "score": int,
            "prev_state": str,
            "state": str,
            "change_type": "score" | "state",
            "frame_path": str,
            "ollama_eval": {"concentration": int, "state": str, "comment": str} | {"error": str}
        }, ...]
    """
    # 1. parse_json_log로 프레임 데이터 파싱
    frame_data = parse_json_log(json_file)
    if not frame_data:
        logger.error(f"오류: 파싱된 프레임 데이터가 없습니다: {json_file}")
        return []

    # 2. detect_change_points로 변화점 감지
    changes = detect_change_points(frame_data)
    if not changes:
        logger.info("정보: 감지된 변화점이 없습니다.")
        return []

    # 3. 변화점 각각에 대해 올라마 평가 수집
    evaluations = []
    total_changes = len(changes)

    # 배치 크기 제한 (메모리 오버로드 방지)
    if total_changes > MAX_FRAMES_PER_BATCH:
        logger.warning(f"경고: {total_changes}개 변화점이 감지되었으나, 메모리 관리를 위해 처음 {MAX_FRAMES_PER_BATCH}개만 처리합니다.")
        changes = changes[:MAX_FRAMES_PER_BATCH]
        total_changes = len(changes)

    for idx, change in enumerate(changes, 1):
        frame_index = change.get("frame_index")

        # a. extract_frame_image로 프레임 이미지 경로 추출
        frame_path = extract_frame_image(video_dir, frame_index)
        image_base64 = None

        # 프레임을 못 찾으면 에러 정보와 함께 계속 진행
        if not frame_path:
            ollama_eval = {"error": f"Frame image not found for index {frame_index}"}
        else:
            # 이미지를 base64로 인코딩
            try:
                with open(frame_path, 'rb') as img_file:
                    image_base64 = base64.b64encode(img_file.read()).decode('utf-8')
            except Exception as e:
                logger.warning(f"경고: 이미지 인코딩 실패 ({frame_index}): {e}")

            # b. evaluate_frame_with_ollama로 올라마 평가 수집
            ollama_eval = evaluate_frame_with_ollama(frame_path)
            if ollama_eval is None:
                ollama_eval = {"error": f"Ollama evaluation failed for frame {frame_index}"}

        # timestamp 계산 (frame_index / 30, 대략 30fps 가정)
        timestamp = f"{frame_index / 30:.2f}s"

        # c. 결과를 evaluation_record 딕셔너리로 조합
        eval_record = {
            "frame_index": frame_index,
            "timestamp": timestamp,
            "prev_score": change.get("prev_score"),
            "score": change.get("score"),
            "prev_state": change.get("prev_state"),
            "state": change.get("state"),
            "change_type": change.get("change_type"),
            "frame_path": frame_path if frame_path else "NOT_FOUND",
            "image_base64": image_base64,
            "ollama_eval": ollama_eval
        }
        evaluations.append(eval_record)

        # d. 진행 상황 출력
        change_desc = f"{change.get('prev_state')} → {change.get('state')}" \
            if change.get("change_type") == "state" \
            else f"SCORE {change.get('prev_score')} → {change.get('score')}"
        logger.info(f"[{idx}/{total_changes}] Frame {frame_index} ({timestamp}): {change_desc}")

    # 4. 모든 평가 레코드를 리스트로 반환
    return evaluations


def generate_basic_html_report(evaluations: List[Dict[str, Any]]) -> str:
    """
    올라마 실패 시 기본 HTML 리포트 생성 (Fallback)

    Args:
        evaluations: collect_evaluations_for_changes에서 반환한 평가 데이터 리스트

    Returns:
        HTML 문자열
    """
    html = """<!DOCTYPE html>
<html lang="ko">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>집중도 분석 리포트</title>
    <style>
        * {
            margin: 0;
            padding: 0;
            box-sizing: border-box;
        }
        body {
            font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, sans-serif;
            background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
            color: #333;
            padding: 20px;
            min-height: 100vh;
        }
        .container {
            max-width: 1200px;
            margin: 0 auto;
            background: white;
            border-radius: 12px;
            box-shadow: 0 20px 60px rgba(0, 0, 0, 0.3);
            overflow: hidden;
        }
        .header {
            background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
            color: white;
            padding: 40px;
            text-align: center;
        }
        .header h1 {
            font-size: 32px;
            margin-bottom: 10px;
        }
        .header p {
            font-size: 16px;
            opacity: 0.9;
        }
        .content {
            padding: 40px;
        }
        .frame-card {
            background: #f8f9fa;
            border: 1px solid #dee2e6;
            border-radius: 8px;
            padding: 24px;
            margin-bottom: 24px;
            transition: all 0.3s ease;
        }
        .frame-card:hover {
            box-shadow: 0 4px 12px rgba(0, 0, 0, 0.1);
            border-color: #667eea;
        }
        .frame-header {
            display: grid;
            grid-template-columns: 1fr 1fr 1fr;
            gap: 16px;
            margin-bottom: 20px;
            padding-bottom: 20px;
            border-bottom: 2px solid #dee2e6;
        }
        .frame-header-item {
            display: flex;
            flex-direction: column;
        }
        .frame-header-item label {
            font-size: 12px;
            font-weight: 600;
            color: #666;
            text-transform: uppercase;
            letter-spacing: 0.5px;
            margin-bottom: 4px;
        }
        .frame-header-item value {
            font-size: 18px;
            font-weight: 500;
            color: #333;
        }
        .frame-details {
            display: grid;
            grid-template-columns: 1fr 1fr;
            gap: 20px;
        }
        .detail-group {
            padding: 16px;
            background: white;
            border-radius: 6px;
        }
        .detail-group h3 {
            font-size: 14px;
            font-weight: 600;
            color: #667eea;
            margin-bottom: 12px;
            text-transform: uppercase;
        }
        .detail-row {
            display: flex;
            justify-content: space-between;
            margin-bottom: 10px;
            font-size: 14px;
        }
        .detail-row:last-child {
            margin-bottom: 0;
        }
        .detail-label {
            color: #666;
            font-weight: 500;
        }
        .detail-value {
            color: #333;
            font-weight: 600;
        }
        .score-change {
            display: inline-block;
            padding: 6px 12px;
            background: #e7f3ff;
            color: #0066cc;
            border-radius: 4px;
            font-weight: 600;
            font-size: 12px;
        }
        .state-change {
            display: inline-block;
            padding: 6px 12px;
            background: #fff1e6;
            color: #ff7700;
            border-radius: 4px;
            font-weight: 600;
            font-size: 12px;
        }
        .footer {
            background: #f8f9fa;
            padding: 20px 40px;
            text-align: center;
            color: #666;
            font-size: 12px;
        }
        @media (max-width: 768px) {
            .frame-header {
                grid-template-columns: 1fr;
            }
            .frame-details {
                grid-template-columns: 1fr;
            }
        }
    </style>
</head>
<body>
    <div class="container">
        <div class="header">
            <h1>집중도 분석 리포트</h1>
            <p>프레임 변화점 평가 결과</p>
        </div>
        <div class="content">
"""

    for eval_rec in evaluations:
        frame_index = eval_rec.get("frame_index", "N/A")
        timestamp = eval_rec.get("timestamp", "N/A")
        prev_score = eval_rec.get("prev_score", "N/A")
        score = eval_rec.get("score", "N/A")
        prev_state = eval_rec.get("prev_state", "N/A")
        state = eval_rec.get("state", "N/A")
        change_type = eval_rec.get("change_type", "N/A")

        html += f"""            <div class="frame-card">
                <div class="frame-header">
                    <div class="frame-header-item">
                        <label>프레임</label>
                        <value>{frame_index}</value>
                    </div>
                    <div class="frame-header-item">
                        <label>타임스탬프</label>
                        <value>{timestamp}</value>
                    </div>
                    <div class="frame-header-item">
                        <label>변화 유형</label>
                        <value>{'점수 변화' if change_type == 'score' else '상태 변화'}</value>
                    </div>
                </div>
                <div style="margin-bottom: 20px; text-align: center;">"""

        image_base64 = eval_rec.get("image_base64")
        if image_base64:
            html += f"""<img src="data:image/jpeg;base64,{image_base64}" style="max-width: 100%; max-height: 400px; border-radius: 8px; box-shadow: 0 2px 8px rgba(0, 0, 0, 0.1);" />"""
        else:
            html += """<div style="padding: 40px; background: #f0f0f0; border-radius: 8px; color: #999;">이미지를 사용할 수 없습니다</div>"""

        html += """
                </div>
                <div class="frame-details">
                    <div class="detail-group">
                        <h3>점수</h3>
                        <div class="detail-row">
                            <span class="detail-label">이전:</span>
                            <span class="detail-value">{prev_score}</span>
                        </div>
                        <div class="detail-row">
                            <span class="detail-label">현재:</span>
                            <span class="detail-value">{score}</span>
                        </div>
"""
        if change_type == "score":
            score_diff = score - prev_score if isinstance(score, int) and isinstance(prev_score, int) else "N/A"
            html += f"""                        <div class="detail-row" style="margin-top: 10px; padding-top: 10px; border-top: 1px solid #eee;">
                            <span class="detail-label">변화:</span>
                            <span class="score-change">{'+' if score_diff > 0 else ''}{score_diff}</span>
                        </div>
"""

        html += """                    </div>
                    <div class="detail-group">
                        <h3>상태</h3>
                        <div class="detail-row">
                            <span class="detail-label">이전:</span>
                            <span class="detail-value">"""

        state_labels = {
            "FOCUSED": "집중",
            "DISTRACTED": "산만",
            "ABSENT": "부재중"
        }
        html += state_labels.get(prev_state, prev_state)
        html += """</span>
                        </div>
                        <div class="detail-row">
                            <span class="detail-label">현재:</span>
                            <span class="detail-value">"""
        html += state_labels.get(state, state)

        html += """</span>
                        </div>
"""
        if change_type == "state":
            html += f"""                        <div class="detail-row" style="margin-top: 10px; padding-top: 10px; border-top: 1px solid #eee;">
                            <span class="detail-label">변화:</span>
                            <span class="state-change">{state_labels.get(prev_state, prev_state)} → {state_labels.get(state, state)}</span>
                        </div>
"""

        html += """                    </div>
                </div>
            </div>
"""

    html += """        </div>
        <div class="footer">
            <p>이 리포트는 자동 생성되었습니다. 정확한 분석을 위해 올라마 서버 연결을 확인하세요.</p>
        </div>
    </div>
</body>
</html>
"""

    return html


def generate_html_report_with_ollama(folder_path: str, evaluations: List[Dict[str, Any]]) -> str:
    """
    평가 데이터를 HTML 리포트로 생성 (이미지 포함)

    Args:
        folder_path: 폴더 경로 (로깅/참고용)
        evaluations: collect_evaluations_for_changes에서 반환한 평가 데이터 리스트

    Returns:
        HTML 문자열 (이미지 포함)
    """
    # 이미지를 포함한 전문적인 HTML 리포트 생성
    # (올라마 서버 부하를 고려하여 직접 HTML 생성)
    return generate_basic_html_report(evaluations)


def _evaluations_to_markdown(evaluations: List[Dict[str, Any]]) -> str:
    """
    평가 데이터를 마크다운 형식으로 변환

    Args:
        evaluations: 평가 데이터 리스트

    Returns:
        마크다운 형식의 문자열
    """
    markdown = """# 집중도 분석 리포트

## 개요
- 분석 시간: {timestamp}
- 총 변화점: {total_changes}개

""".format(
        timestamp=datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
        total_changes=len(evaluations)
    )

    state_labels = {
        "FOCUSED": "집중",
        "DISTRACTED": "산만",
        "ABSENT": "부재중"
    }

    for i, eval_rec in enumerate(evaluations, 1):
        frame_index = eval_rec.get("frame_index", "N/A")
        timestamp = eval_rec.get("timestamp", "N/A")
        prev_score = eval_rec.get("prev_score", "N/A")
        score = eval_rec.get("score", "N/A")
        prev_state = eval_rec.get("prev_state", "N/A")
        state = eval_rec.get("state", "N/A")
        change_type = eval_rec.get("change_type", "N/A")
        ollama_eval = eval_rec.get("ollama_eval", {})

        markdown += f"""## 변화점 {i}: Frame {frame_index}

**기본 정보:**
- 타임스탬프: {timestamp}
- 변화 유형: {'점수 변화' if change_type == 'score' else '상태 변화'}

**점수 변화:**
- 이전: {prev_score}점
- 현재: {score}점"""

        if isinstance(score, int) and isinstance(prev_score, int):
            score_diff = score - prev_score
            markdown += f"""
- 변화: {'+' if score_diff > 0 else ''}{score_diff}점"""

        markdown += f"""

**상태 변화:**
- 이전: {state_labels.get(prev_state, prev_state)}
- 현재: {state_labels.get(state, state)}

"""

        if "error" not in ollama_eval:
            concentration = ollama_eval.get("concentration", "N/A")
            state_eval = ollama_eval.get("state", "N/A")
            comment = ollama_eval.get("comment", "N/A")

            markdown += f"""**올라마 평가:**
- 집중도: {concentration}/10
- 상태: {state_eval}
- 코멘트: {comment}

"""

    return markdown


def _convert_markdown_to_html_with_ollama(markdown_content: str) -> Optional[str]:
    """
    올라마를 통해 마크다운을 HTML로 변환

    Args:
        markdown_content: 마크다운 형식의 컨텐츠

    Returns:
        HTML 문자열 또는 None (실패 시)
    """
    try:
        api_url = "http://localhost:11434/api/generate"

        prompt = f"""다음 마크다운을 보기 좋은 HTML로 변환해주세요.
CSS를 포함하여 완전한 HTML 문서를 만들어주세요.
색상은 전문적이고 현대적인 디자인을 사용하세요.

마크다운 내용:
{markdown_content}

응답은 <!DOCTYPE html>부터 시작하는 완전한 HTML만 제공해주세요.
다른 설명이나 코멘트는 추가하지 마세요."""

        payload = {
            "model": "qwen3-vl:8b-instruct-q8_0",
            "prompt": prompt,
            "stream": False
        }

        response = requests.post(api_url, json=payload, timeout=120)
        response.raise_for_status()

        response_data = response.json()
        response_text = response_data.get("response", "")

        # HTML 부분 추출 (<!DOCTYPE html>부터 </html>까지)
        html_start = response_text.find("<!DOCTYPE html>")
        if html_start == -1:
            html_start = response_text.find("<html")

        html_end = response_text.rfind("</html>") + len("</html>")

        if html_start == -1 or html_end <= html_start:
            logger.error("올라마 응답에서 HTML을 찾을 수 없습니다.")
            return None

        html = response_text[html_start:html_end]
        return html if html else None

    except requests.exceptions.ConnectionError:
        logger.error("올라마 서버에 연결할 수 없습니다. (http://localhost:11434)")
        return None
    except requests.exceptions.Timeout:
        logger.error("올라마 서버 요청이 시간 초과되었습니다.")
        return None
    except Exception as e:
        logger.error(f"올라마 HTML 변환 중 오류: {e}")
        return None


def process_all_logs(base_dir: str, output_dir: str = None) -> None:
    """
    base_dir의 모든 gaze_log_* 폴더를 자동으로 분석
    HTML 리포트는 output_dir에 저장 (기본값: base_dir/reports)
    진행 상황은 progress.json에 저장되어 중단 후 재실행 시 건너뛸 수 있음

    처리 순서:
    1. 출력 디렉토리 생성 (없으면)
    2. 기존 진행 상황 로드 (progress.json)
    3. base_dir에서 gaze_log_*로 시작하는 모든 디렉토리 찾기
    4. 각 폴더에 대해:
       a. JSON 파일 찾기 (*.json)
       b. 비디오 디렉토리 찾기 (video_sequence_*)
       c. collect_evaluations_for_changes로 평가 수집
       d. generate_html_report_with_ollama로 HTML 생성
       e. output_dir에 {log_folder}_report.html로 저장
       f. 진행 상황을 progress.json에 저장
    5. 진행 상황 출력 (예: "[1/10] gaze_log_20260522_160420 분석 중...")

    Args:
        base_dir: 분석할 로그 폴더들이 있는 기본 디렉토리
        output_dir: 리포트를 저장할 디렉토리 (기본값: base_dir/reports)
    """
    # Step 1: 출력 디렉토리 설정 및 생성
    if output_dir is None:
        output_dir = os.path.join(base_dir, "reports")

    os.makedirs(output_dir, exist_ok=True)
    logger.info(f"리포트 출력 디렉토리: {output_dir}")

    # Step 2: 기존 진행 상황 로드
    progress_file = os.path.join(output_dir, "progress.json")
    progress = {}

    if os.path.exists(progress_file):
        try:
            with open(progress_file, 'r', encoding='utf-8') as f:
                progress = json.load(f)
            logger.info(f"기존 진행 상황 로드: {len(progress)}개 폴더 완료됨")
        except Exception as e:
            logger.warning(f"진행 상황 파일 읽기 실패: {e}")

    # Step 3: gaze_log_*로 시작하는 모든 디렉토리 찾기
    log_folders = []
    try:
        for item in os.listdir(base_dir):
            item_path = os.path.join(base_dir, item)
            if os.path.isdir(item_path) and item.startswith("gaze_log_"):
                log_folders.append(item_path)
    except Exception as e:
        logger.error(f"오류: base_dir 읽기 실패: {e}")
        return

    if not log_folders:
        logger.warning(f"경고: {base_dir}에서 gaze_log_*로 시작하는 디렉토리를 찾을 수 없습니다.")
        return

    log_folders.sort()
    logger.info(f"발견된 로그 폴더: {len(log_folders)}개")

    # Step 4: 각 폴더 분석
    successful = 0
    failed = 0
    skipped = 0

    for idx, log_folder in enumerate(log_folders, 1):
        folder_name = os.path.basename(log_folder)

        # 이미 완료된 폴더는 스킵
        if folder_name in progress and progress[folder_name] == "completed":
            logger.info(f"[{idx}/{len(log_folders)}] {folder_name} (이미 완료됨, 스킵)")
            skipped += 1
            continue

        logger.info(f"[{idx}/{len(log_folders)}] {folder_name} 분석 중...")

        try:
            # Step 4a: JSON 파일 찾기
            json_files = [f for f in os.listdir(log_folder) if f.endswith('.json')]
            if not json_files:
                logger.warning(f"  경고: JSON 파일을 찾을 수 없습니다.")
                failed += 1
                continue

            json_file = os.path.join(log_folder, json_files[0])

            # Step 4b: 비디오 디렉토리 찾기
            video_dirs = [d for d in os.listdir(log_folder)
                         if os.path.isdir(os.path.join(log_folder, d))
                         and d.startswith("video_sequence_")]

            if not video_dirs:
                logger.warning(f"  경고: video_sequence_*로 시작하는 디렉토리를 찾을 수 없습니다.")
                failed += 1
                continue

            video_dir = os.path.join(log_folder, video_dirs[0])

            # Step 4c: 평가 수집
            evaluations = collect_evaluations_for_changes(log_folder, json_file, video_dir)

            if not evaluations:
                logger.warning(f"  경고: 평가 데이터를 수집할 수 없습니다.")
                failed += 1
                continue

            # Step 4d: HTML 리포트 생성
            html_report = generate_html_report_with_ollama(log_folder, evaluations)

            # Step 4e: 리포트 저장
            report_filename = f"{folder_name}_report.html"
            report_path = os.path.join(output_dir, report_filename)

            with open(report_path, 'w', encoding='utf-8') as f:
                f.write(html_report)

            # Step 4f: 진행 상황을 progress.json에 저장
            progress[folder_name] = "completed"
            with open(progress_file, 'w', encoding='utf-8') as f:
                json.dump(progress, f, indent=2, ensure_ascii=False)

            logger.info(f"  완료: {report_filename}")
            successful += 1

        except Exception as e:
            logger.error(f"  오류: {e}")
            failed += 1
            continue

    # 최종 결과 출력
    logger.info(f"{'=' * 50}")
    logger.info(f"처리 완료:")
    logger.info(f"  성공: {successful}개")
    logger.info(f"  실패: {failed}개")
    logger.info(f"  스킵: {skipped}개")
    logger.info(f"  리포트 위치: {output_dir}")
    logger.info(f"{'=' * 50}")


if __name__ == "__main__":
    base_dir = r"C:\Users\Hoon_DT\Downloads\새 폴더"
    process_all_logs(base_dir)
