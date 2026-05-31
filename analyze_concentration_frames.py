import os
from typing import List, Dict, Any, Set
from pathlib import Path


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
