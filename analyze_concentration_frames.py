import os
import base64
import requests
import json
from typing import List, Dict, Any, Set, Optional
from pathlib import Path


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
        print(f"오류: 파일을 찾을 수 없습니다: {json_file}")
    except Exception as e:
        print(f"오류: 파일 읽기 실패: {e}")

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


def evaluate_frame_with_ollama(frame_path: str) -> Dict[str, Any]:
    """
    올라마 qwen3-vl 모델로 프레임 이미지 정성평가

    Args:
        frame_path: 프레임 이미지 파일 경로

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
        print(f"오류: 파일을 찾을 수 없습니다: {frame_path}")
        return None

    try:
        # 2. 이미지를 base64로 변환
        with open(frame_path, "rb") as f:
            image_data = f.read()
        base64_image = base64.b64encode(image_data).decode("utf-8")

        # 3. 올라마 API 호출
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
            print(f"오류: 응답에서 JSON을 찾을 수 없습니다: {response_text}")
            return None

        json_str = response_text[json_start:json_end]

        # 5. JSON 파싱 후 반환
        result = json.loads(json_str)
        return result

    except FileNotFoundError:
        print(f"오류: 파일을 열 수 없습니다: {frame_path}")
        return None
    except requests.exceptions.ConnectionError:
        print("오류: 올라마 서버에 연결할 수 없습니다. (http://localhost:11434)")
        return None
    except requests.exceptions.Timeout:
        print("오류: 올라마 서버 요청이 시간 초과되었습니다.")
        return None
    except json.JSONDecodeError as e:
        print(f"오류: JSON 파싱 실패: {e}")
        return None
    except Exception as e:
        print(f"오류: 예상치 못한 오류 발생: {e}")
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
        print(f"오류: 파싱된 프레임 데이터가 없습니다: {json_file}")
        return []

    # 2. detect_change_points로 변화점 감지
    changes = detect_change_points(frame_data)
    if not changes:
        print("정보: 감지된 변화점이 없습니다.")
        return []

    # 3. 변화점 각각에 대해 올라마 평가 수집
    evaluations = []
    total_changes = len(changes)

    for idx, change in enumerate(changes, 1):
        frame_index = change.get("frame_index")

        # a. extract_frame_image로 프레임 이미지 경로 추출
        frame_path = extract_frame_image(video_dir, frame_index)

        # 프레임을 못 찾으면 에러 정보와 함께 계속 진행
        if not frame_path:
            ollama_eval = {"error": f"Frame image not found for index {frame_index}"}
        else:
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
            "ollama_eval": ollama_eval
        }
        evaluations.append(eval_record)

        # d. 진행 상황 출력
        change_desc = f"{change.get('prev_state')} → {change.get('state')}" \
            if change.get("change_type") == "state" \
            else f"SCORE {change.get('prev_score')} → {change.get('score')}"
        print(f"[{idx}/{total_changes}] Frame {frame_index} ({timestamp}): {change_desc}")

    # 4. 모든 평가 레코드를 리스트로 반환
    return evaluations
