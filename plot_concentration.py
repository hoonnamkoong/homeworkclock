import json
import os
import numpy as np
import matplotlib.pyplot as plt
import matplotlib.patches as mpatches

plt.rcParams['font.family'] = 'Malgun Gothic'
plt.rcParams['axes.unicode_minus'] = False

STATE_COLORS = {
    'FOCUSED':     '#1f77b4',
    'CALIBRATING': '#aaaaaa',
    'DISTRACTED':  '#ff7f0e',
    'DROWSY':      '#9467bd',
    'ABSENT':      '#d62728',
}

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
            except:
                pass
    if not records:
        return None
    if start_ts is None:
        start_ts = records[0]['timestamp']
    for r in records:
        r['elapsed'] = (r['timestamp'] - start_ts) / 1000.0
    return records

def find_sessions(base_dir):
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
                    sessions.append((sess, os.path.join(sp, f)))
                    break
    return sessions

def find_inflections(scores):
    arr = np.array(scores, dtype=float)
    n = len(arr)

    # 데이터 밀도에 맞는 스무딩 (약 5초 윈도우: 5000ms / 70ms ≈ 70 포인트)
    w = max(5, min(70, n // 50))
    smoothed = np.convolve(arr, np.ones(w) / w, mode='same')

    score_range = arr.max() - arr.min()
    min_prom = max(3.0, score_range * 0.08)   # 스코어 범위의 8%
    min_dist = max(30, n // 50)                # 최대 50개 변곡점

    try:
        from scipy.signal import find_peaks
        peaks,   _ = find_peaks( smoothed, distance=min_dist, prominence=min_prom)
        valleys, _ = find_peaks(-smoothed, distance=min_dist, prominence=min_prom)
        return sorted(peaks.tolist() + valleys.tolist())
    except ImportError:
        result = []
        last = -min_dist
        for i in range(1, n - 1):
            is_peak   = smoothed[i] > smoothed[i-1] and smoothed[i] > smoothed[i+1]
            is_valley = smoothed[i] < smoothed[i-1] and smoothed[i] < smoothed[i+1]
            if not (is_peak or is_valley):
                continue
            if i - last < min_dist:
                continue
            window = arr[max(0, i - min_dist):min(n, i + min_dist)]
            if max(window) - min(window) >= min_prom:
                result.append(i)
                last = i
        return result

def plot_session_on_ax(ax, records, session_name):
    times  = np.array([r['elapsed']              for r in records])
    scores = np.array([r['score']                for r in records])
    states = [r.get('state', 'UNKNOWN')          for r in records]
    frames = [r.get('frame_index', 0)            for r in records]

    # ── 상태별 컬러로 선분 그리기 ──────────────────────────────
    for i in range(len(records) - 1):
        c = STATE_COLORS.get(states[i], '#888888')
        ax.plot(times[i:i+2], scores[i:i+2],
                color=c, linewidth=1.6, solid_capstyle='round')

    # ── 변곡점 탐지 & 어노테이션 ───────────────────────────────
    inflections = find_inflections(scores.tolist())
    total_time  = times[-1] - times[0]
    min_gap     = total_time * 0.04  # 총 시간의 4% 이상 간격

    labeled_x = []
    for idx in inflections:
        t, s = float(times[idx]), float(scores[idx])
        frame = frames[idx]
        state = states[idx]
        c = STATE_COLORS.get(state, '#888888')

        if any(abs(t - lx) < min_gap for lx in labeled_x):
            continue
        labeled_x.append(t)

        # 피크/밸리 판별 (좌우 5포인트 평균)
        left_mean  = float(np.mean(scores[max(0, idx-5):idx]))   if idx > 0   else s
        right_mean = float(np.mean(scores[idx+1:min(len(scores), idx+6)])) if idx < len(scores)-1 else s
        is_peak = s >= left_mean and s >= right_mean

        offset = 7.0 if is_peak else -7.0
        # 경계 넘지 않도록 클리핑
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
    ax.set_title(f'{session_name}  |  {m}분 {s_rem}초  |  평균 {avg:.1f}점', fontsize=10)
    ax.set_ylim(0, 105)
    ax.set_xlim(left=0)
    ax.set_xlabel('경과 시간 (초)', fontsize=9)
    ax.set_ylabel('집중도 점수', fontsize=9)
    ax.grid(True, linestyle='--', alpha=0.3)

    # ── 범례 (실제 등장 상태만) ────────────────────────────────
    seen = set(states)
    legend_items = [
        mpatches.Patch(color=STATE_COLORS[st], label=st)
        for st in ['FOCUSED', 'CALIBRATING', 'DISTRACTED', 'DROWSY', 'ABSENT']
        if st in seen
    ]
    if legend_items:
        ax.legend(handles=legend_items, loc='upper right', fontsize=8,
                  ncol=min(len(legend_items), 5))

def main():
    base_dir = r"C:\Users\Hoon_DT\Downloads\gaze_selected_1780411115033"
    output   = os.path.join(base_dir, "session_analysis.png")

    sessions = find_sessions(base_dir)
    if not sessions:
        print("세션을 찾을 수 없습니다.")
        return

    n = len(sessions)
    fig, axes = plt.subplots(n, 1, figsize=(16, 5.5 * n))
    if n == 1:
        axes = [axes]

    fig.suptitle('세션별 집중도 분석 차트', fontsize=14, fontweight='bold')

    for ax, (name, jfile) in zip(axes, sessions):
        print(f"  처리 중: {name}")
        records = load_session(jfile)
        if records:
            plot_session_on_ax(ax, records, name)
        else:
            ax.set_title(f'{name} — 데이터 없음')

    plt.tight_layout()
    plt.savefig(output, dpi=150, bbox_inches='tight')
    plt.close()
    print(f"\n저장 완료: {output}")

main()
