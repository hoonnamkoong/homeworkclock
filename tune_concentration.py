"""
집중도 점수 오프라인 튜닝 도구 (Phase 5).

로그에 기록된 중간 신호(sigma, saccade, ryaw, rpitch, blink, mar, wq, eq)를 읽어
Kotlin 엔진의 engagementQuality + scoreForState 수식을 Python에서 그대로 재현한다.
아래 WEIGHTS / THRESHOLDS / SCORE_BANDS만 바꿔 재빌드 없이 점수 곡선을 비교하고,
ground-truth 라벨(있으면)과의 오차(MAE)를 측정해 가중치를 보정한다.

사용:
    python tune_concentration.py <로그_폴더>
    python tune_concentration.py <로그_폴더> --labels labels.csv

labels.csv 형식 (선택):
    session,t_start_sec,t_end_sec,true_score
    session_20260601_173148,0,60,80
"""
import json
import os
import sys
import csv
import numpy as np
import matplotlib.pyplot as plt

plt.rcParams['font.family'] = 'Malgun Gothic'
plt.rcParams['axes.unicode_minus'] = False

# ─────────────────────────────────────────────────────────────────────────
# 튜닝 노브 — 여기만 바꿔 가며 재계산 (Kotlin GazeAnalyzer/ConcentrationManager와 동기화 대상)
# ─────────────────────────────────────────────────────────────────────────
WEIGHTS = {           # engagementQuality 가중치 (합 1.0 권장)
    'stability': 0.35,
    'pose':      0.30,
    'saccade':   0.10,
    'blink':     0.10,
    'writing':   0.15,
}
THRESH = {
    'yaw':            15.0,   # YAW_DISTRACTED_THRESHOLD
    'pitch':          20.0,   # PITCH_LOOKING_PHONE_THRESHOLD
    'sigma_distract': 0.20,   # sigmaDistracted (캘리브레이션 후 per-user; 기본 0.2)
    'saccade_ok':     2.0,
    'blink_ok':       20.0,
}
SCORE_BANDS = {       # (base, range) — score = base + quality*range
    'ABSENT':             (0,   0),
    'FALLING_ASLEEP':     (10,  0),
    'DROWSY':             (18,  7),
    'DISTRACTED':         (25,  15),
    'OUT_OF_FRAME':       (45,  0),
    'BALANCED_ADJUSTING': (55,  20),
    'MAINTAINING':        (60,  15),
    'CALIBRATING':        (70,  0),
    'ERROR':              (70,  0),
    'THINKING':           (60,  40),
    'FOCUSED':            (60,  40),
    'ACTIVE_NOTE_TAKING': (60,  40),
}
SCORE_WINDOW = 90     # MAX_HISTORY_SIZE (이동평균 프레임 수)
# ─────────────────────────────────────────────────────────────────────────


def clamp(v, lo, hi):
    return max(lo, min(hi, v))


def engagement_quality(sig):
    """Kotlin computeEngagementQuality 재현."""
    stability = 1.0 - clamp(sig['sigma'] / THRESH['sigma_distract'], 0, 1)
    pose_dev = (abs(sig['ryaw']) / THRESH['yaw'] + abs(sig['rpitch']) / THRESH['pitch']) / 2.0
    pose = 1.0 - clamp(pose_dev, 0, 1)
    sac = 1.0 if sig['saccade'] <= THRESH['saccade_ok'] else clamp(1 - (sig['saccade'] - THRESH['saccade_ok']) / 3.0, 0, 1)
    blink = 1.0 if sig['blink'] <= THRESH['blink_ok'] else clamp(1 - (sig['blink'] - THRESH['blink_ok']) / 30.0, 0.2, 1)
    writing = clamp(sig['wq'], 0, 1)
    return clamp(
        stability * WEIGHTS['stability'] + pose * WEIGHTS['pose'] + sac * WEIGHTS['saccade']
        + blink * WEIGHTS['blink'] + writing * WEIGHTS['writing'], 0, 1)


def instant_score(state, quality):
    """Kotlin scoreForState 재현."""
    base, rng = SCORE_BANDS.get(state, (60, 40))
    return base + clamp(quality, 0, 1) * rng


def load_session(json_file):
    records, start_ts = [], None
    with open(json_file, 'r', encoding='utf-8') as f:
        for line in f:
            line = line.strip()
            if not line:
                continue
            try:
                d = json.loads(line)
            except Exception:
                continue
            if d.get('type') == 'session_start':
                start_ts = d['timestamp']
            elif 'score' in d:
                records.append(d)
    if not records:
        return None
    if start_ts is None:
        start_ts = records[0]['timestamp']
    for r in records:
        r['elapsed'] = (r['timestamp'] - start_ts) / 1000.0
    return records


def find_sessions(base_dir):
    sessions = []
    for root, _, files in os.walk(base_dir):
        for fn in files:
            if fn.endswith('.json'):
                sessions.append((os.path.basename(root), os.path.join(root, fn)))
    return sorted(sessions)


def load_labels(path):
    """{session: [(t_start, t_end, true_score), ...]}"""
    labels = {}
    if not path or not os.path.exists(path):
        return labels
    with open(path, newline='', encoding='utf-8') as f:
        for row in csv.DictReader(f):
            labels.setdefault(row['session'], []).append(
                (float(row['t_start_sec']), float(row['t_end_sec']), float(row['true_score'])))
    return labels


def true_score_at(label_ranges, t):
    for s, e, v in label_ranges:
        if s <= t <= e:
            return v
    return None


def has_signals(records):
    return any('eq' in r for r in records)


def process(name, records, label_ranges):
    times = np.array([r['elapsed'] for r in records])
    logged = np.array([r['score'] for r in records], dtype=float)
    states = [r.get('state', '?') for r in records]

    if not has_signals(records):
        return times, logged, None, states, None  # 구버전 로그: 신호 없음

    # recordAndAverage 재현: ABSENT은 누적 제외, 그 외는 instant score를 90프레임 이동평균
    acc, recomputed, last_avg = [], [], 0.0
    for r, st in zip(records, states):
        if st != 'ABSENT':
            sig = {k: float(r.get(k, 0.0)) for k in ('sigma', 'saccade', 'ryaw', 'rpitch', 'blink', 'wq')}
            acc.append(instant_score(st, engagement_quality(sig)))
            if len(acc) > SCORE_WINDOW:
                acc.pop(0)
            last_avg = sum(acc) / len(acc)
        recomputed.append(last_avg)
    recomputed = np.array(recomputed)

    truth = None
    if label_ranges:
        truth = np.array([true_score_at(label_ranges, t) if true_score_at(label_ranges, t) is not None else np.nan
                          for t in times])
    return times, logged, recomputed, states, truth


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        return
    base_dir = sys.argv[1]
    labels_path = None
    if '--labels' in sys.argv:
        labels_path = sys.argv[sys.argv.index('--labels') + 1]
    labels = load_labels(labels_path)

    sessions = find_sessions(base_dir)
    if not sessions:
        print(f"세션을 찾을 수 없습니다: {base_dir}")
        return

    n = len(sessions)
    fig, axes = plt.subplots(n, 1, figsize=(16, 4.5 * n), squeeze=False)
    fig.suptitle('집중도 점수 튜닝 — 현재 가중치 재계산 vs 로깅값', fontsize=14, fontweight='bold')

    total_mae = []
    for ax, (name, jfile) in zip(axes[:, 0], sessions):
        records = load_session(jfile)
        if not records:
            ax.set_title(f'{name} — 데이터 없음')
            continue
        label_ranges = labels.get(name)
        times, logged, recomputed, states, truth = process(name, records, label_ranges)

        ax.plot(times, logged, color='#1f77b4', lw=1.6, label='로깅 점수(현재 엔진)')
        if recomputed is not None:
            ax.plot(times, recomputed, color='#ff7f0e', lw=1.6, ls='--', label='재계산(튜닝 가중치)')
        if truth is not None:
            ax.plot(times, truth, color='#2ca02c', lw=2.2, alpha=0.7, label='ground truth')
            mask = ~np.isnan(truth)
            if mask.any() and recomputed is not None:
                mae = float(np.mean(np.abs(recomputed[mask] - truth[mask])))
                total_mae.append(mae)
                ax.text(0.01, 0.96, f'MAE(재계산 vs GT) = {mae:.1f}', transform=ax.transAxes,
                        va='top', fontsize=9, bbox=dict(fc='yellow', alpha=0.6))

        avg = float(np.mean(logged))
        sig_note = '' if recomputed is not None else '  (구버전 로그: 신호 없음 — 재계산 불가)'
        ax.set_title(f'{name}  |  평균 {avg:.1f}점{sig_note}', fontsize=10)
        ax.set_ylim(0, 105)
        ax.set_xlim(left=0)
        ax.set_xlabel('경과 시간(초)', fontsize=9)
        ax.set_ylabel('점수', fontsize=9)
        ax.grid(True, ls='--', alpha=0.3)
        ax.legend(loc='upper right', fontsize=8)

    if total_mae:
        fig.text(0.5, 0.005, f'전체 평균 MAE = {np.mean(total_mae):.2f}  (낮을수록 정성 평가와 일치)',
                 ha='center', fontsize=11, fontweight='bold')

    out = os.path.join(base_dir, 'tuning_analysis.png')
    plt.tight_layout(rect=[0, 0.02, 1, 0.99])
    plt.savefig(out, dpi=150, bbox_inches='tight')
    plt.close()
    print(f"저장: {out}")
    if total_mae:
        print(f"전체 평균 MAE = {np.mean(total_mae):.2f}")
    print("WEIGHTS/THRESH/SCORE_BANDS를 바꿔 재실행하며 MAE를 낮춘 뒤, 값을 Kotlin 상수로 이식하세요.")


if __name__ == '__main__':
    main()
