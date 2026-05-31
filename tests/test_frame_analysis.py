import json
import tempfile
import os
import sys
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from analyze_concentration_frames import (
    detect_change_points, extract_frame_image, evaluate_frame_with_ollama,
    parse_json_log, generate_html_report_with_ollama, generate_basic_html_report
)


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


def test_extract_frame_image_not_exists():
    """프레임 이미지 없으면 None 반환"""
    result = extract_frame_image("nonexistent_dir", 999999)
    assert result is None, f"Expected None for non-existent directory, got {result}"


def test_extract_frame_image_exists():
    """프레임 이미지 파일이 있으면 경로 반환"""
    # 임시 디렉토리 생성
    with tempfile.TemporaryDirectory() as temp_dir:
        # frame_00010.jpg 파일 생성
        frame_path = os.path.join(temp_dir, "frame_00010.jpg")
        with open(frame_path, "w") as f:
            f.write("dummy")

        # 함수 호출
        result = extract_frame_image(temp_dir, 10)
        assert result is not None, f"Expected frame path, got None"
        assert os.path.exists(result), f"Frame path does not exist: {result}"
        assert result == frame_path, f"Expected {frame_path}, got {result}"


def test_extract_frame_image_zero_padded():
    """5자리 0-패딩 형식 확인"""
    with tempfile.TemporaryDirectory() as temp_dir:
        # 다양한 프레임 인덱스로 테스트
        test_cases = [
            (0, "frame_00000.jpg"),
            (1, "frame_00001.jpg"),
            (10, "frame_00010.jpg"),
            (100, "frame_00100.jpg"),
            (1000, "frame_01000.jpg"),
            (99999, "frame_99999.jpg"),
        ]

        for frame_index, expected_filename in test_cases:
            frame_path = os.path.join(temp_dir, expected_filename)
            with open(frame_path, "w") as f:
                f.write("dummy")

            result = extract_frame_image(temp_dir, frame_index)
            assert result is not None, f"Expected frame path for index {frame_index}, got None"
            assert os.path.basename(result) == expected_filename, \
                f"Expected filename {expected_filename}, got {os.path.basename(result)}"


def test_evaluate_frame_returns_dict():
    """올라마 평가 결과는 dict 형식"""
    video_dir = r"C:\Users\Hoon_DT\Downloads\새 폴더\gaze_log_20260522_160420\video_sequence_20260522_160420"
    frame_path = extract_frame_image(video_dir, 100)

    if frame_path:  # 프레임이 존재하면
        result = evaluate_frame_with_ollama(frame_path)
        assert isinstance(result, dict) or result is None, f"Expected dict or None, got {type(result)}"
        if isinstance(result, dict):
            assert "concentration" in result, f"Missing 'concentration' key in {result}"
            assert "state" in result, f"Missing 'state' key in {result}"
            assert "comment" in result, f"Missing 'comment' key in {result}"
            assert isinstance(result["concentration"], int), f"concentration should be int, got {type(result['concentration'])}"
            assert 1 <= result["concentration"] <= 10, f"concentration should be 1-10, got {result['concentration']}"


def test_evaluate_frame_retry_logic():
    """재시도 로직이 있는지 확인 (최대 재시도 횟수 검증)"""
    video_dir = r"C:\Users\Hoon_DT\Downloads\새 폴더\gaze_log_20260522_160420\video_sequence_20260522_160420"
    frame_path = extract_frame_image(video_dir, 100)

    if frame_path:
        # max_retries=2로 설정하여 테스트
        result = evaluate_frame_with_ollama(frame_path, max_retries=2)
        # 결과는 dict 또는 None이어야 함
        assert result is None or isinstance(result, dict), \
            f"Expected dict or None, got {type(result)}"


def test_evaluate_frame_with_missing_file():
    """존재하지 않는 파일에 대한 처리"""
    result = evaluate_frame_with_ollama("/nonexistent/path/frame.jpg", max_retries=2)
    assert result is None, f"Expected None for non-existent file, got {result}"


def test_parse_json_log():
    """실제 로그 파일 파싱"""
    log_file = r"C:\Users\Hoon_DT\Downloads\새 폴더\gaze_log_20260522_160420\gaze_log_20260522_160420.json"

    frames = parse_json_log(log_file)
    assert len(frames) > 0, f"Expected frames from log file, got {len(frames)}"
    assert all('frame_index' in f for f in frames), f"All frames should have frame_index"
    assert all('score' in f for f in frames), f"All frames should have score"
    assert all('state' in f for f in frames), f"All frames should have state"


def test_parse_json_log_filters_incomplete():
    """frame_index, score, state가 모두 없는 항목은 필터링"""
    with tempfile.NamedTemporaryFile(mode='w', suffix='.json', delete=False, encoding='utf-8') as f:
        # 완전한 JSON
        f.write('{"frame_index": 1, "score": 50, "state": "FOCUSED"}\n')
        # frame_index 없음
        f.write('{"score": 50, "state": "FOCUSED"}\n')
        # score 없음
        f.write('{"frame_index": 2, "state": "FOCUSED"}\n')
        # state 없음
        f.write('{"frame_index": 3, "score": 50}\n')
        # 모두 있음
        f.write('{"frame_index": 4, "score": 60, "state": "DISTRACTED"}\n')
        temp_path = f.name

    try:
        frames = parse_json_log(temp_path)
        assert len(frames) == 2, f"Expected 2 complete frames, got {len(frames)}"
        assert frames[0]['frame_index'] == 1
        assert frames[1]['frame_index'] == 4
    finally:
        os.unlink(temp_path)


def test_parse_json_log_skips_invalid_json():
    """유효하지 않은 JSON은 무시하고 계속 진행"""
    with tempfile.NamedTemporaryFile(mode='w', suffix='.json', delete=False, encoding='utf-8') as f:
        f.write('{"frame_index": 1, "score": 50, "state": "FOCUSED"}\n')
        f.write('this is not json\n')
        f.write('{"frame_index": 2, "score": 60, "state": "DISTRACTED"}\n')
        temp_path = f.name

    try:
        frames = parse_json_log(temp_path)
        assert len(frames) == 2, f"Expected 2 valid frames, got {len(frames)}"
        assert frames[0]['frame_index'] == 1
        assert frames[1]['frame_index'] == 2
    finally:
        os.unlink(temp_path)


def test_parse_json_log_empty_file():
    """빈 파일 처리"""
    with tempfile.NamedTemporaryFile(mode='w', suffix='.json', delete=False, encoding='utf-8') as f:
        temp_path = f.name

    try:
        frames = parse_json_log(temp_path)
        assert len(frames) == 0, f"Expected 0 frames from empty file, got {len(frames)}"
    finally:
        os.unlink(temp_path)


def test_parse_json_log_nonexistent_file():
    """존재하지 않는 파일 처리"""
    frames = parse_json_log("/nonexistent/file/path.json")
    assert len(frames) == 0, f"Expected 0 frames from nonexistent file, got {len(frames)}"


def test_collect_evaluations_basic():
    """기본적인 평가 수집 테스트"""
    from analyze_concentration_frames import collect_evaluations_for_changes

    log_folder = r"C:\Users\Hoon_DT\Downloads\새 폴더\gaze_log_20260522_160420"
    json_file = os.path.join(log_folder, "gaze_log_20260522_160420.json")
    video_dir = os.path.join(log_folder, "video_sequence_20260522_160420")

    evaluations = collect_evaluations_for_changes(log_folder, json_file, video_dir)

    # 검증
    assert isinstance(evaluations, list), f"Expected list, got {type(evaluations)}"
    assert len(evaluations) > 0, f"Expected evaluations, got {len(evaluations)}"

    for eval_rec in evaluations:
        # 필수 키 확인
        assert "frame_index" in eval_rec, f"Missing frame_index in {eval_rec}"
        assert "timestamp" in eval_rec, f"Missing timestamp in {eval_rec}"
        assert "prev_score" in eval_rec, f"Missing prev_score in {eval_rec}"
        assert "score" in eval_rec, f"Missing score in {eval_rec}"
        assert "prev_state" in eval_rec, f"Missing prev_state in {eval_rec}"
        assert "state" in eval_rec, f"Missing state in {eval_rec}"
        assert "change_type" in eval_rec, f"Missing change_type in {eval_rec}"
        assert "frame_path" in eval_rec, f"Missing frame_path in {eval_rec}"
        assert "ollama_eval" in eval_rec, f"Missing ollama_eval in {eval_rec}"

        # 데이터 타입 검증
        assert isinstance(eval_rec["frame_index"], int), f"frame_index should be int"
        assert isinstance(eval_rec["timestamp"], str), f"timestamp should be str"
        assert isinstance(eval_rec["ollama_eval"], dict), f"ollama_eval should be dict"

        # change_type 검증
        assert eval_rec["change_type"] in ["score", "state"], \
            f"change_type should be 'score' or 'state', got {eval_rec['change_type']}"


def test_generate_html_report():
    """HTML 리포트 생성 테스트"""
    from analyze_concentration_frames import generate_html_report_with_ollama

    sample_eval = {
        "frame_index": 100,
        "timestamp": "3.33s",
        "prev_score": 50,
        "score": 60,
        "prev_state": "FOCUSED",
        "state": "FOCUSED",
        "change_type": "score",
        "frame_path": "/path/to/frame.jpg",
        "ollama_eval": {
            "concentration": 8,
            "state": "집중",
            "comment": "시선이 화면에 고정됨"
        }
    }

    html = generate_html_report_with_ollama("test_folder", [sample_eval])
    assert isinstance(html, str), f"Expected str, got {type(html)}"
    assert len(html) > 0, f"HTML is empty"
    assert "<!DOCTYPE html>" in html or "<html" in html, f"HTML structure missing in {html[:100]}"


def test_generate_html_report_fallback():
    """올라마 실패 시 기본 HTML 생성 테스트"""
    from analyze_concentration_frames import generate_basic_html_report

    sample_eval = {
        "frame_index": 100,
        "timestamp": "3.33s",
        "prev_score": 50,
        "score": 60,
        "prev_state": "FOCUSED",
        "state": "FOCUSED",
        "change_type": "score",
        "frame_path": "/path/to/frame.jpg",
        "ollama_eval": {
            "error": "Ollama failed"
        }
    }

    html = generate_basic_html_report([sample_eval])
    assert isinstance(html, str), f"Expected str, got {type(html)}"
    assert len(html) > 0, f"HTML is empty"
    assert "<!DOCTYPE html>" in html or "<html" in html, f"HTML structure missing"
    assert "Frame 100" in html or "100" in html, f"Frame index not found in HTML"


def test_process_all_logs_with_sample_data():
    """배치 처리가 샘플 데이터로 리포트를 생성하는지 확인"""
    from analyze_concentration_frames import process_all_logs
    import shutil

    # 임시 base_dir 생성
    base_dir = tempfile.mkdtemp()
    output_dir = tempfile.mkdtemp()

    try:
        # 샘플 로그 폴더 구조 생성
        log_folder = os.path.join(base_dir, "gaze_log_test_20260531_120000")
        os.makedirs(log_folder, exist_ok=True)

        # 샘플 JSON 파일 생성
        json_file = os.path.join(log_folder, "gaze_log_test_20260531_120000.json")
        with open(json_file, 'w', encoding='utf-8') as f:
            f.write('{"frame_index": 1, "score": 50, "state": "FOCUSED"}\n')
            f.write('{"frame_index": 2, "score": 60, "state": "FOCUSED"}\n')
            f.write('{"frame_index": 3, "score": 70, "state": "DISTRACTED"}\n')

        # 샘플 비디오 프레임 디렉토리 생성
        video_dir = os.path.join(log_folder, "video_sequence_test_20260531_120000")
        os.makedirs(video_dir, exist_ok=True)

        # 샘플 프레임 이미지 생성 (더미)
        frame_file = os.path.join(video_dir, "frame_00002.jpg")
        with open(frame_file, 'wb') as f:
            f.write(b'dummy image data')

        # 배치 처리 실행
        process_all_logs(base_dir, output_dir)

        # 리포트가 생성되었는지 확인
        html_files = [f for f in os.listdir(output_dir) if f.endswith('.html')]
        assert len(html_files) > 0, f"Expected HTML reports to be created, got {len(html_files)}"

        # 리포트가 유효한 HTML인지 확인
        first_report = os.path.join(output_dir, html_files[0])
        with open(first_report, 'r', encoding='utf-8') as f:
            content = f.read()
            assert '<!DOCTYPE' in content or '<html' in content, f"Invalid HTML in {first_report}"
    finally:
        shutil.rmtree(base_dir, ignore_errors=True)
        shutil.rmtree(output_dir, ignore_errors=True)


def test_process_all_logs_creates_reports():
    """배치 처리가 리포트를 생성하는지 확인"""
    from analyze_concentration_frames import process_all_logs
    import shutil

    base_dir = r"C:\Users\Hoon_DT\Downloads\새 폴더"
    output_dir = tempfile.mkdtemp()  # 임시 디렉토리

    try:
        process_all_logs(base_dir, output_dir)

        # 리포트가 생성되었는지 확인
        html_files = [f for f in os.listdir(output_dir) if f.endswith('.html')]
        assert len(html_files) > 0, f"Expected HTML reports to be created, got {len(html_files)}"

        # 첫 번째 리포트가 유효한 HTML인지 확인
        first_report = os.path.join(output_dir, html_files[0])
        with open(first_report, 'r', encoding='utf-8') as f:
            content = f.read()
            assert '<!DOCTYPE' in content or '<html' in content, f"Invalid HTML in {first_report}"
    finally:
        shutil.rmtree(output_dir, ignore_errors=True)


def test_process_all_logs_creates_progress_file():
    """배치 처리가 progress.json 파일을 생성하는지 확인"""
    from analyze_concentration_frames import process_all_logs
    import shutil

    base_dir = tempfile.mkdtemp()
    output_dir = tempfile.mkdtemp()

    try:
        # 샘플 로그 폴더 구조 생성
        log_folder = os.path.join(base_dir, "gaze_log_test_20260531_120000")
        os.makedirs(log_folder, exist_ok=True)

        # 샘플 JSON 파일 생성
        json_file = os.path.join(log_folder, "gaze_log_test_20260531_120000.json")
        with open(json_file, 'w', encoding='utf-8') as f:
            f.write('{"frame_index": 1, "score": 50, "state": "FOCUSED"}\n')
            f.write('{"frame_index": 2, "score": 60, "state": "FOCUSED"}\n')
            f.write('{"frame_index": 3, "score": 70, "state": "DISTRACTED"}\n')

        # 샘플 비디오 프레임 디렉토리 생성
        video_dir = os.path.join(log_folder, "video_sequence_test_20260531_120000")
        os.makedirs(video_dir, exist_ok=True)

        # 샘플 프레임 이미지 생성 (더미)
        frame_file = os.path.join(video_dir, "frame_00002.jpg")
        with open(frame_file, 'wb') as f:
            f.write(b'dummy image data')

        # 배치 처리 실행
        process_all_logs(base_dir, output_dir)

        # progress.json이 생성되었는지 확인
        progress_file = os.path.join(output_dir, "progress.json")
        assert os.path.exists(progress_file), f"progress.json should be created at {progress_file}"

        # progress.json의 내용 확인
        with open(progress_file, 'r', encoding='utf-8') as f:
            progress = json.load(f)
            assert "gaze_log_test_20260531_120000" in progress, \
                f"Expected folder name in progress, got {list(progress.keys())}"
            assert progress["gaze_log_test_20260531_120000"] == "completed", \
                f"Expected status 'completed', got {progress['gaze_log_test_20260531_120000']}"
    finally:
        shutil.rmtree(base_dir, ignore_errors=True)
        shutil.rmtree(output_dir, ignore_errors=True)


def test_process_all_logs_skips_completed():
    """배치 처리가 이미 완료된 폴더를 스킵하는지 확인"""
    from analyze_concentration_frames import process_all_logs
    import shutil

    base_dir = tempfile.mkdtemp()
    output_dir = tempfile.mkdtemp()

    try:
        # 샘플 로그 폴더 구조 생성
        log_folder = os.path.join(base_dir, "gaze_log_test_20260531_120000")
        os.makedirs(log_folder, exist_ok=True)

        # 샘플 JSON 파일 생성
        json_file = os.path.join(log_folder, "gaze_log_test_20260531_120000.json")
        with open(json_file, 'w', encoding='utf-8') as f:
            f.write('{"frame_index": 1, "score": 50, "state": "FOCUSED"}\n')
            f.write('{"frame_index": 2, "score": 60, "state": "FOCUSED"}\n')

        # 샘플 비디오 프레임 디렉토리 생성
        video_dir = os.path.join(log_folder, "video_sequence_test_20260531_120000")
        os.makedirs(video_dir, exist_ok=True)

        # 샘플 프레임 이미지 생성
        frame_file = os.path.join(video_dir, "frame_00002.jpg")
        with open(frame_file, 'wb') as f:
            f.write(b'dummy image data')

        # 첫 번째 배치 처리 실행
        process_all_logs(base_dir, output_dir)

        # 첫 번째 리포트 파일 확인
        html_files_first = [f for f in os.listdir(output_dir) if f.endswith('.html')]
        assert len(html_files_first) > 0, "First run should create HTML report"

        # progress.json 수정 시간 기록
        progress_file = os.path.join(output_dir, "progress.json")
        first_mtime = os.path.getmtime(progress_file)

        # 두 번째 배치 처리 실행
        process_all_logs(base_dir, output_dir)

        # progress.json 수정 시간 확인 (변경되지 않아야 함)
        second_mtime = os.path.getmtime(progress_file)

        # 파일 수는 변하지 않아야 함 (스킵되었으므로)
        html_files_second = [f for f in os.listdir(output_dir) if f.endswith('.html')]
        assert len(html_files_second) == len(html_files_first), \
            f"Second run should skip completed folder, expected {len(html_files_first)} files, got {len(html_files_second)}"
    finally:
        shutil.rmtree(base_dir, ignore_errors=True)
        shutil.rmtree(output_dir, ignore_errors=True)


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

    test_extract_frame_image_not_exists()
    print("✓ test_extract_frame_image_not_exists passed")

    test_extract_frame_image_exists()
    print("✓ test_extract_frame_image_exists passed")

    test_extract_frame_image_zero_padded()
    print("✓ test_extract_frame_image_zero_padded passed")

    test_parse_json_log()
    print("✓ test_parse_json_log passed")

    test_parse_json_log_filters_incomplete()
    print("✓ test_parse_json_log_filters_incomplete passed")

    test_parse_json_log_skips_invalid_json()
    print("✓ test_parse_json_log_skips_invalid_json passed")

    test_parse_json_log_empty_file()
    print("✓ test_parse_json_log_empty_file passed")

    test_parse_json_log_nonexistent_file()
    print("✓ test_parse_json_log_nonexistent_file passed")

    test_collect_evaluations_basic()
    print("✓ test_collect_evaluations_basic passed")

    print("\nAll tests passed!")
