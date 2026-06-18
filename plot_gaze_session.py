import json
import os
import numpy as np
import matplotlib.pyplot as plt
import matplotlib.patches as mpatches

plt.rcParams['font.family'] = 'Malgun Gothic'
plt.rcParams['axes.unicode_minus'] = False

# 알고리즘 판정 상태 → 색상 (이번 데이터에 등장하는 9종)
STATE_COLORS = {
    'FOCUSED':            '#1f77b4',  # 파랑 - 집중
    'ACTIVE_NOTE_TAKING': '#2ca02c',  # 초록 - 능동 필기
    'BALANCED_ADJUSTING': '#17becf',  # 청록 - 자세 조정
    'THINKING':           '#8c564b',  # 갈색 - 사고
    'CALIBRATING':        '#aaaaaa',  # 회색 - 보정
    'DISTRACTED':         '#ff7f0e',  # 주황 - 산만
    'DROWSY':             '#9467bd',  # 보라 - 졸림
    'FALLING_ASLEEP':     '#7f0000',  # 진한 빨강 - 잠듦
    'ABSENT':             '#d62728',  # 빨강 - 부재
}

# 범례 표시 순서 (양호 → 위험)
STATE_ORDER = [
    'FOCUSED', 'ACTIVE_NOTE_TAKING', 'BALANCED_ADJUSTING', 'THINKING',
    'CALIBRATING', 'DISTRACTED', 'DROWSY', 'FALLING_ASLEEP', 'ABSENT',
]


def load_session(json_file):
    records = []
    start_ts = None
    with open(json_file, 'r', encoding='utf-8') as f:
        for line in f:
            line = line.strip()
            if not line:
                continue
            try:
                d = json.loads(line)
                if d.get('type') == 'session_start':
                    start_ts = d['timestamp']
                elif 'score' in d:
                    records.append(d)
            except Exception:
                pass
    if not records:
        return None
    if start_ts is None:
        start_ts = records[0]['timestamp']
    for r in records:
        r['elapsed'] = (r['timestamp'] - start_ts) / 1000.0
    return records


def find_sessions(base_dir):
    """(session_name, json_path, session_dir) 목록 반환."""
    sessions = []
    for date in sorted(os.listdir(base_dir)):
        dp = os.path.join(base_dir, date)
        if not os.path.isdir(dp):
            continue
        for sess in sorted(os.listdir(dp)):
            sp = os.path.join(dp, sess)
            if not os.path.isdir(sp):
                continue
            for f in sorted(os.listdir(sp)):
                if f.endswith('.json'):
                    sessions.append((sess, os.path.join(sp, f), sp))
                    break
    return sessions


SMOOTH_SEC = 1.5  # 스무딩 윈도우 길이 (초)


def find_trend_changes(scores, win_points, dt):
    """추세(상승/평탄/하강)가 바뀌는 모든 경계 인덱스.

    반전(상승↔하강)뿐 아니라 상승→평탄, 하강→평탄처럼
    추세가 멈추는 구간도 포함한다.
    """
    arr = np.array(scores, dtype=float)
    n = len(arr)

    # 실제 샘플링 간격 기준 SMOOTH_SEC 초에 해당하는 윈도우
    w = int(np.clip(win_points, 3, n))
    smoothed = np.convolve(arr, np.ones(w) / w, mode='same')

    # 초당 점수 변화율(기울기)로 상승(+1)/평탄(0)/하강(-1) 분류
    slope = np.gradient(smoothed) / max(dt, 1e-3)
    score_range = float(arr.max() - arr.min())
    eps = max(0.4, score_range * 0.02)  # 평탄 판정 데드밴드 (점수/초)

    cls = np.zeros(n, dtype=int)
    cls[slope > eps] = 1
    cls[slope < -eps] = -1

    # 분류가 바뀌는 경계 = 추세 변화 지점
    return [i for i in range(1, n) if cls[i] != cls[i - 1]]


def plot_session(records, session_name, out_path):
    times  = np.array([r['elapsed']       for r in records])
    scores = np.array([r['score']         for r in records])
    states = [r.get('state', 'UNKNOWN')   for r in records]
    frames = [r.get('frame_index', 0)     for r in records]

    fig, ax = plt.subplots(figsize=(16, 6))

    # ── 50프레임마다 보조 세로선 (frame_index 50배수 지점의 시간) ──
    last_frame = -1
    for i, fr in enumerate(frames):
        if fr % 50 == 0 and fr != last_frame:
            ax.axvline(times[i], color='#cccccc', linewidth=0.6,
                       linestyle=':', zorder=0)
            ax.text(times[i], 104, str(fr), fontsize=5.5, color='#aaaaaa',
                    ha='center', va='top', rotation=90, zorder=0)
        last_frame = fr

    # ── 상태별 컬러로 선분 그리기 ──────────────────────────────
    for i in range(len(records) - 1):
        c = STATE_COLORS.get(states[i], '#888888')
        ax.plot(times[i:i + 2], scores[i:i + 2],
                color=c, linewidth=1.6, solid_capstyle='round')

    # ── 추세 변화 탐지 & 이미지 파일명 어노테이션 ──────────────
    # 실제 샘플 간격(중앙값)으로 SMOOTH_SEC 초에 해당하는 포인트 수 산출
    dt = float(np.median(np.diff(times))) if len(times) > 1 else 0.07
    win_points = max(3, round(SMOOTH_SEC / max(dt, 1e-3)))
    inflections = find_trend_changes(scores.tolist(), win_points, dt)
    total_time  = times[-1] - times[0]
    min_gap     = total_time * 0.04  # 총 시간의 4% 이상 간격만 라벨

    labeled_x = []
    for idx in inflections:
        t, s = float(times[idx]), float(scores[idx])
        frame = frames[idx]
        c = STATE_COLORS.get(states[idx], '#888888')

        if any(abs(t - lx) < min_gap for lx in labeled_x):
            continue
        labeled_x.append(t)

        # 피크/밸리 판별 (좌우 5포인트 평균)
        left_mean  = float(np.mean(scores[max(0, idx - 5):idx])) if idx > 0 else s
        right_mean = float(np.mean(scores[idx + 1:min(len(scores), idx + 6)])) if idx < len(scores) - 1 else s
        is_peak = s >= left_mean and s >= right_mean

        offset = 7.0 if is_peak else -7.0
        text_y = s + offset
        if text_y > 102:
            text_y = s - abs(offset)
        if text_y < 2:
            text_y = s + abs(offset)
        va = 'bottom' if text_y > s else 'top'

        ax.plot(t, s, 'o', color=c, markersize=4.5, zorder=5)
        ax.annotate(
            f'frame_{frame:05d}.jpg',
            xy=(t, s),
            xytext=(t, text_y),
            fontsize=7.0,
            color=c,
            ha='center',
            va=va,
            arrowprops=dict(arrowstyle='->', color=c, lw=0.8, shrinkA=0, shrinkB=2),
        )

    # ── 제목 & 축 ──────────────────────────────────────────────
    total_sec = float(times[-1])
    m, s_rem = divmod(int(total_sec), 60)
    avg = float(np.mean(scores))
    ax.set_title(f'{session_name}  |  {m}분 {s_rem}초  |  평균 {avg:.1f}점  |  추세변화 {len(labeled_x)}개',
                 fontsize=11, fontweight='bold')
    ax.set_ylim(0, 105)
    ax.set_xlim(left=0)
    ax.set_xlabel('경과 시간 (초)', fontsize=10)
    ax.set_ylabel('집중도 점수', fontsize=10)
    ax.grid(True, linestyle='--', alpha=0.3)

    # ── 범례 (실제 등장 상태만) ────────────────────────────────
    seen = set(states)
    legend_items = [
        mpatches.Patch(color=STATE_COLORS[st], label=st)
        for st in STATE_ORDER if st in seen
    ]
    if legend_items:
        ax.legend(handles=legend_items, loc='upper right', fontsize=8,
                  ncol=min(len(legend_items), 5))

    fig.tight_layout()
    fig.savefig(out_path, dpi=150, bbox_inches='tight')
    plt.close(fig)


def main():
    base_dirs = [
        r"C:\Users\Hoon_DT\Downloads\gaze_selected_1780925986521",
        r"C:\Users\Hoon_DT\Downloads\gaze_selected_1781012882843",
    ]

    for base_dir in base_dirs:
        sessions = find_sessions(base_dir)
        if not sessions:
            print(f"세션 없음: {base_dir}")
            continue
        print(f"[{os.path.basename(base_dir)}]")
        for name, jfile, sdir in sessions:
            records = load_session(jfile)
            if not records:
                print(f"  건너뜀(데이터 없음): {name}")
                continue
            out_path = os.path.join(sdir, f"chart_{name}.png")
            plot_session(records, name, out_path)
            print(f"  저장: {out_path}  ({len(records)} 포인트)")

    print("\n완료.")


main()
