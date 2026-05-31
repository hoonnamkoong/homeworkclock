import json
import tempfile
import os
import sys
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from analyze_concentration_frames import detect_change_points


def test_detect_score_change():
    """점수 3점 이상 변화 감지"""
    data = [
        {"frame_index": 1, "score": 50, "state": "FOCUSED"},
        {"frame_index": 2, "score": 52, "state": "FOCUSED"},  # 변화 없음 (누적 2점)
        {"frame_index": 3, "score": 54, "state": "FOCUSED"},  # 변화 없음 (누적 4점 -> 감지!)
        {"frame_index": 4, "score": 58, "state": "FOCUSED"},  # 변화 없음
    ]

    changes = detect_change_points(data)
    assert len(changes) >= 1, f"Expected at least 1 change, got {len(changes)}"
    # 프레임 3에서 누적 변화가 3점 이상이므로 감지되어야 함
    assert any(c["frame_index"] == 3 for c in changes), f"Frame 3 should be detected, got {changes}"


def test_detect_state_change():
    """상태 변화 감지"""
    data = [
        {"frame_index": 1, "score": 50, "state": "FOCUSED"},
        {"frame_index": 2, "score": 50, "state": "DISTRACTED"},
    ]

    changes = detect_change_points(data)
    assert len(changes) == 1, f"Expected 1 change, got {len(changes)}"
    assert changes[0]["frame_index"] == 2, f"Expected frame 2, got {changes[0]['frame_index']}"
    assert changes[0]["prev_state"] == "FOCUSED", f"Expected prev_state FOCUSED, got {changes[0]['prev_state']}"
    assert changes[0]["state"] == "DISTRACTED", f"Expected state DISTRACTED, got {changes[0]['state']}"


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
    # ABSENT 시작점 (frame 2)도 변화로 기록되지 않아야 함
    absent_range = range(1, 35)
    for c in changes:
        assert c["frame_index"] not in absent_range, \
            f"Frame {c['frame_index']} in ABSENT range should not be detected"


def test_no_change():
    """동일한 상태와 점수 유지"""
    data = [
        {"frame_index": 1, "score": 50, "state": "FOCUSED"},
        {"frame_index": 2, "score": 51, "state": "FOCUSED"},  # 1점 변화
        {"frame_index": 3, "score": 52, "state": "FOCUSED"},  # 1점 변화
        {"frame_index": 4, "score": 50, "state": "FOCUSED"},  # 2점 변화 (총 2점)
    ]

    changes = detect_change_points(data)
    assert len(changes) == 0, f"Expected no changes, got {len(changes)}: {changes}"


def test_state_change_after_absent():
    """ABSENT 제외 후 다시 상태 변화 감지"""
    data = [
        {"frame_index": 1, "score": 50, "state": "FOCUSED"},
        {"frame_index": 2, "score": 0, "state": "ABSENT"},
        {"frame_index": 3, "score": 0, "state": "ABSENT"},
        {"frame_index": 4, "score": 0, "state": "ABSENT"},
        {"frame_index": 5, "score": 40, "state": "DISTRACTED"},
    ]

    changes = detect_change_points(data)
    # ABSENT 구간은 무시되고, frame 5의 상태 변화만 감지
    assert any(c["frame_index"] == 5 for c in changes), \
        f"Frame 5 state change should be detected, got {changes}"


def test_multiple_changes():
    """여러 변화점 감지"""
    data = [
        {"frame_index": 1, "score": 50, "state": "FOCUSED"},
        {"frame_index": 2, "score": 60, "state": "FOCUSED"},  # 10점 변화 -> 감지!
        {"frame_index": 3, "score": 60, "state": "DISTRACTED"},  # 상태 변화 -> 감지!
        {"frame_index": 4, "score": 70, "state": "DISTRACTED"},  # 10점 변화 -> 감지!
    ]

    changes = detect_change_points(data)
    assert len(changes) >= 3, f"Expected at least 3 changes, got {len(changes)}"


if __name__ == "__main__":
    # 수동 테스트 실행
    test_detect_score_change()
    print("✓ test_detect_score_change passed")

    test_detect_state_change()
    print("✓ test_detect_state_change passed")

    test_skip_long_absent()
    print("✓ test_skip_long_absent passed")

    test_no_change()
    print("✓ test_no_change passed")

    test_state_change_after_absent()
    print("✓ test_state_change_after_absent passed")

    test_multiple_changes()
    print("✓ test_multiple_changes passed")

    print("\nAll tests passed!")
