"""
집중도 판정 오프라인 튜닝 하니스 (Phase 0 + Phase 1)

목적: 기기 빌드 없이 로그(JSON)만으로 졸음/수면/딴짓 판정 로직을 재현·튜닝한다.
- 로그에 있는 신호(rpitch, saccade, sigma, mar, key_landmarks)로 EAR을 근사 재구성.
- NodDetector를 Kotlin과 동일하게 포팅.
- (구) 로직 재현으로 로그 라벨과 상관 확인(하니스 신뢰성).
- (신) 재설계 로직(Kotlin 동기화): 졸음=60s PERCLOS, 수면=얼굴 미검출 경로(오프라인 재현 불가).
- 이미지로 확인한 정답 구간(GROUND_TRUTH)에 대해 자동 채점.

사용: python concentration_replay.py
"""
import json
import os
import math
from collections import Counter

BASE_DIRS = [
    r"C:\Users\Hoon_DT\Downloads\gaze_selected_1780725692527",
    r"C:\Users\Hoon_DT\Downloads\gaze_selected_1780726384615",
]

# ── 이미지로 확인한 정답: 해당 frame 구간에서 "있어선 안 되는" 상태 ──────────
# (session_name 부분일치, (f0, f1, {금지 상태들}, 설명))
GROUND_TRUTH = [
    ("175014", 707, 845,  {"FALLING_ASLEEP"}, "엎드려 필기-수면 아님"),
    ("175014", 929, 962,  {"DROWSY", "FALLING_ASLEEP", "DISTRACTED"}, "필기 집중"),
    ("170310", 230, 280,  {"DROWSY", "FALLING_ASLEEP"}, "딴짓-졸음 아님"),
    ("170310", 440, 470,  {"DROWSY", "FALLING_ASLEEP"}, "딴짓-졸음 아님"),
    ("153219", 130, 483,  {"DROWSY", "FALLING_ASLEEP"}, "깨어있음(딴짓/혼잣말)"),
    ("153219", 925, 1304, {"DROWSY", "FALLING_ASLEEP"}, "필기 집중"),
    ("170536", 1155, 1287,{"DROWSY", "FALLING_ASLEEP"}, "책상 응시-졸음 아님"),
    ("164340", 480, 520,  {"DROWSY", "FALLING_ASLEEP"}, "읽는 중"),
    ("164340", 1100, 1200,{"DROWSY", "FALLING_ASLEEP"}, "집중"),
    ("163001", 409, 439,  {"FALLING_ASLEEP"}, "책 읽는 중-수면 아님"),
]


def euclid(a, b):
    return math.hypot(a[0] - b[0], a[1] - b[1])


def proxy_ear(lm):
    """로그에 있는 4점(33,133 가로 / 159,145 세로)으로 단일 수직쌍 EAR 근사. 양안 평균."""
    def eye(corner1, corner2, top, bot):
        if not all(i in lm for i in (corner1, corner2, top, bot)):
            return None
        h = euclid(lm[corner1], lm[corner2])
        v = euclid(lm[top], lm[bot])
        return v / h if h > 0 else None
    left = eye(33, 133, 159, 145)
    right = eye(362, 263, 386, 374)
    vals = [v for v in (left, right) if v is not None]
    return sum(vals) / len(vals) if vals else None


def load_records(path):
    recs = []
    for line in open(path, encoding="utf-8"):
        line = line.strip()
        if not line:
            continue
        try:
            d = json.loads(line)
        except Exception:
            continue
        if "score" not in d:
            continue
        lm = {p["index"]: (p["x"], p["y"]) for p in d.get("key_landmarks", [])}
        face = bool(lm) and d.get("face_detected", True) is not False
        recs.append({
            "frame": d.get("frame_index", -1),
            "t": d["timestamp"],
            "state": d["state"],
            "score": d["score"],
            "rpitch": d.get("rpitch", 0.0),
            "ryaw": d.get("ryaw", 0.0),
            "saccade": d.get("saccade", 0.0),
            "sigma": d.get("sigma", 0.0),
            "mar": d.get("mar", 0.0),
            "wq": d.get("wq", 0.0),
            "face": face,
            "ear": proxy_ear(lm) if face else None,
            # 항목 10 실측 검증용 (로깅 보강 이후 세션부터 존재)
            "writing": d.get("writing"),      # 1.0=필기(펜이 노트에 닿음)
            "hand_y": d.get("hand_y"),        # 손 무게중심 y (-1=없음)
            "base_pitch": d.get("base_pitch"),
            "base_yaw": d.get("base_yaw"),
            "pitch_dev": d.get("pitch_dev"),
            "yaw_dev": d.get("yaw_dev"),
        })
    return recs


def validate_item10(path):
    """로깅 보강 이후 세션(필기 신호 포함)에서 필기 앵커 baseline + 딴짓 판정을 재현/점검.
    'writing' 필드가 없으면(구 로그) 안내만 출력."""
    recs = load_records(path)
    if not any(r.get("writing") is not None for r in recs):
        print("이 로그엔 필기 신호(writing)가 없습니다 — 로깅 보강 이후 세션에서만 검증 가능.")
        return
    # 필기 프레임의 자세 median = baseline (Kotlin FocusBaseline과 동일 개념)
    wf = [(r["rpitch"], r["ryaw"]) for r in recs
          if r.get("writing") and r["face"] and abs(r["rpitch"]) <= 90]
    if len(wf) < 30:
        print(f"필기 프레임 부족({len(wf)}개) — baseline 미확정. 딴짓 미발화(집중 보존).")
        return
    import statistics as st
    bp = st.median([p for p, _ in wf]); by = st.median([y for _, y in wf])
    from collections import Counter
    c = Counter()
    for r in recs:
        if not (r["face"] and abs(r["rpitch"]) <= 90):
            continue
        pdev = r["rpitch"] - bp; ydev = abs(r["ryaw"] - by)
        c["DISTRACT" if (pdev > 19 or ydev > 23) else "FOCUS"] += 1
    print(f"필기앵커 baseline: pitch={bp:.1f} yaw={by:.1f} (필기 {len(wf)}프레임)")
    print(f"판정 분포: {dict(c)}")


# ── NodDetector 포팅 (Kotlin과 동일 상수) ──────────────────────────────────
class NodDetector:
    EMA_ALPHA = 0.005
    NOD_DROOP_DEG = 12.0
    NOD_RECOVER_MS = 2500
    NOD_WINDOW_MS = 30_000
    NOD_COUNT_THRESHOLD = 2

    def __init__(self):
        self.ema = None
        self.drooping = False
        self.droop_start = 0
        self.nods = []

    def update(self, now, pitch):
        if self.ema is None:
            self.ema = pitch
            return
        baseline = self.ema
        self.ema += self.EMA_ALPHA * (pitch - self.ema)
        droop = baseline - pitch
        if not self.drooping:
            if droop > self.NOD_DROOP_DEG:
                self.drooping = True
                self.droop_start = now
        else:
            if pitch >= baseline - self.NOD_DROOP_DEG * 0.4:
                if now - self.droop_start <= self.NOD_RECOVER_MS:
                    self.nods.append(now)
                self.drooping = False
            elif now - self.droop_start > self.NOD_RECOVER_MS:
                self.drooping = False
        self.nods = [t for t in self.nods if now - t <= self.NOD_WINDOW_MS]

    def count(self):
        return len(self.nods)

    def is_nodding(self):
        return len(self.nods) >= self.NOD_COUNT_THRESHOLD


# ── DrowsinessTracker 포팅 (Kotlin과 동일 상수: 60s 윈도우 PERCLOS) ──────────
class DrowsinessTracker:
    WINDOW_MS = 60_000      # 누적 윈도우 60초
    MIN_SPAN_MS = 30_000    # 최소 30초 관측해야 판정
    MIN_GATED = 150         # 정지·무활동 표본 최소(약 10초@15fps)
    ENTER_PERCLOS = 0.8     # 진입: 정지·무활동 시간의 80%가 눈감김
    EXIT_PERCLOS = 0.3      # 해제: 30% 이하로 떨어지면

    def __init__(self):
        self.window = []  # (t, gated=정지·무활동, gated and closed)
        self.drowsy = False

    def update(self, now, closed, still, active):
        gated = still and not active
        self.window.append((now, gated, gated and closed))
        self.window = [w for w in self.window if now - w[0] <= self.WINDOW_MS]

        span = now - self.window[0][0]
        gated_count = sum(1 for w in self.window if w[1])
        closed_gated = sum(1 for w in self.window if w[2])
        perclos = closed_gated / gated_count if gated_count > 0 else 0.0
        enough = span >= self.MIN_SPAN_MS and gated_count >= self.MIN_GATED

        if active:                                          # 각성 신호 즉시 해제
            self.drowsy = False
        elif not enough:                                    # 관측 부족: 직전 유지
            pass
        elif not self.drowsy and perclos >= self.ENTER_PERCLOS:
            self.drowsy = True                              # 진입
        elif self.drowsy and perclos <= self.EXIT_PERCLOS:
            self.drowsy = False                             # 해제
        return self.drowsy


# ── EAR "감김" 임계 추정: 세션별 열린 눈 EAR 중앙값의 일정 비율 ───────────────
def closed_threshold(recs):
    ears = sorted(r["ear"] for r in recs if r["ear"] is not None)
    if not ears:
        return 0.0
    med = ears[len(ears) // 2]
    return med * 0.55  # 열린 눈의 55% 미만이면 감김으로 간주


# ── (구) 졸음/수면 재현 (검증용) ───────────────────────────────────────────
def replay_old(recs):
    nod = NodDetector()
    closed_thr = closed_threshold(recs)
    eye_closed_start = 0
    out = []
    for r in recs:
        st = None
        if r["face"]:
            nod.update(r["t"], r["rpitch"])
            if nod.is_nodding():
                st = "DROWSY"
            if r["ear"] is not None and r["ear"] < closed_thr:
                if eye_closed_start == 0:
                    eye_closed_start = r["t"]
                elif r["t"] - eye_closed_start >= 3000:
                    st = "FALLING_ASLEEP"
            else:
                eye_closed_start = 0
        out.append(st)
    return out


# ── (신) 재설계 로직 (Kotlin GazeAnalyzer 동기화) ──────────────────────────
# - 수면(FALLING_ASLEEP): 얼굴(눈) 미검출 10초+ + 몸통 존재로만 판정 → 얼굴이 보이는
#   로그 프레임에서는 구조상 발생 불가. 단, 로그에 몸통 검출 신호가 없어 얼굴 미검출
#   구간을 ABSENT로만 처리(엎드려 잠을 오프라인에서 재현 불가 — 실측 한계).
# - 졸음(DROWSY): 정지·무활동 눈감김의 60s 윈도우 PERCLOS 누적(DrowsinessTracker).
class NewConfig:
    HEAD_STILL_STD = 2.0    # 정지 게이트(rpitch std, deg) — Kotlin SLEEP_HEAD_STILL_STD
    SIGMA_DISTRACT = 0.25   # 시선 흩어짐
    SAC_DISTRACT = 2.0      # 딴짓성 saccade


def replay_new(recs, cfg=NewConfig):
    closed_thr = closed_threshold(recs)
    drowsy = DrowsinessTracker()

    pitch_hist = []  # (t, rpitch) 최근 2초
    out = []
    for r in recs:
        if not r["face"]:
            # 얼굴 미검출: 몸통 신호가 로그에 없어 엎드려 잠을 가릴 수 없음 → ABSENT만
            out.append("ABSENT")
            continue

        pitch_hist.append((r["t"], r["rpitch"]))
        pitch_hist = [(t, p) for t, p in pitch_hist if r["t"] - t <= 2000]

        writing = r["wq"] > 0.5
        closed = r["ear"] is not None and r["ear"] < closed_thr

        # 머리 정지도(정지 게이트용)
        pitches = [p for _, p in pitch_hist]
        if len(pitches) >= 2:
            m = sum(pitches) / len(pitches)
            head_std = (sum((p - m) ** 2 for p in pitches) / len(pitches)) ** 0.5
        else:
            head_std = 99
        still = head_std < cfg.HEAD_STILL_STD

        # 기본 상태: 딴짓 우선, 아니면 필기/집중
        if r["sigma"] >= cfg.SIGMA_DISTRACT and r["saccade"] >= cfg.SAC_DISTRACT and not writing:
            st = "DISTRACTED"
        else:
            st = "ACTIVE_NOTE_TAKING" if writing else "FOCUSED"

        # 졸음 누적기(60s PERCLOS)는 매 프레임 갱신 → 발화 시 override (Kotlin과 동일)
        if drowsy.update(r["t"], closed, still, writing):
            st = "DROWSY"

        out.append(st)
    return out


# 집중이어야 하는 구간(필기/독서) — FOCUSED/ACTIVE_NOTE_TAKING 비율이 높아야
GT_FOCUS = [
    ("175014", 707, 845), ("175014", 929, 962),
    ("170310", 2976, 3093),
    ("153219", 925, 1304),
    ("163001", 409, 439),
    ("164340", 1100, 1200),
]
# 명백히 딴짓하는 구간 — DISTRACTED여야(최소한 FOCUSED/ANT는 아니어야)
# (사용자가 리뷰에서 "딴짓인데 졸음/수면 오판"이라 지적한 구간 = 딴짓 정답 라벨)
GT_DISTRACT = [
    ("170310", 230, 280), ("170310", 440, 470), ("170310", 1205, 1320),
    ("170536", 1390, 1550), ("170536", 1822, 2000), ("170536", 2000, 2123),
    ("153219", 130, 483),
    ("164340", 615, 650), ("164340", 719, 750),
]


def score_focus_distract(session, recs, labels):
    foc = dist = None
    for sname, f0, f1 in GT_FOCUS:
        if sname in session:
            idx = [i for i, r in enumerate(recs) if f0 <= r["frame"] <= f1]
            if idx:
                good = sum(1 for i in idx if labels[i] in ("FOCUSED", "ACTIVE_NOTE_TAKING"))
                foc = (foc or []) + [(f0, f1, 100 * good / len(idx))]
    for sname, f0, f1 in GT_DISTRACT:
        if sname in session:
            idx = [i for i, r in enumerate(recs) if f0 <= r["frame"] <= f1]
            if idx:
                d = sum(1 for i in idx if labels[i] == "DISTRACTED")
                rewarded = sum(1 for i in idx if labels[i] in ("FOCUSED", "ACTIVE_NOTE_TAKING"))
                dist = (dist or []) + [(f0, f1, 100 * d / len(idx), 100 * rewarded / len(idx))]
    return foc, dist


def score_ground_truth(session, recs, labels):
    """정답 구간에서 금지 상태가 몇 % 나오는지."""
    results = []
    for sname, f0, f1, banned, desc in GROUND_TRUTH:
        if sname not in session:
            continue
        idxs = [i for i, r in enumerate(recs) if f0 <= r["frame"] <= f1]
        if not idxs:
            continue
        bad = sum(1 for i in idxs if labels[i] in banned)
        results.append((f"{f0}-{f1}", desc, bad, len(idxs), 100 * bad / len(idxs)))
    return results


def find_sessions():
    for base in BASE_DIRS:
        if not os.path.isdir(base):
            continue
        for date in sorted(os.listdir(base)):
            dp = os.path.join(base, date)
            if not os.path.isdir(dp):
                continue
            for sess in sorted(os.listdir(dp)):
                sp = os.path.join(dp, sess)
                if not os.path.isdir(sp):
                    continue
                for f in sorted(os.listdir(sp)):
                    if f.endswith(".json"):
                        yield sess, os.path.join(sp, f)
                        break


def pct(c, n):
    return f"{100*c/n:.0f}%" if n else "-"


def main():
    print("session                         | OLD log DR+FA | NEW DR+FA | NEW DIST | GT위반")
    print("-" * 92)
    for sess, path in find_sessions():
        recs = load_records(path)
        n = len(recs)
        if n == 0:
            continue
        logged = Counter(r["state"] for r in recs)
        old_logged_drfa = logged["DROWSY"] + logged["FALLING_ASLEEP"]

        new = replay_new(recs)
        cnew = Counter(new)
        new_drfa = cnew["DROWSY"] + cnew["FALLING_ASLEEP"]
        new_dist = cnew["DISTRACTED"]

        gt = score_ground_truth(sess, recs, new)
        gt_str = " ".join(f"[{rng}:{p:.0f}%]" for rng, _, b, t, p in gt) if gt else "-"

        print(f"{sess:31s} | {old_logged_drfa:5d} ({pct(old_logged_drfa,n):>3}) | "
              f"{new_drfa:4d} ({pct(new_drfa,n):>3}) | {new_dist:4d} ({pct(new_dist,n):>3}) | {gt_str}")

    print("\n[해석] OLD=로그 라벨, NEW=재설계(Kotlin 동기화). GT위반=정답 구간에서 졸음/수면 오판 비율(0%가 목표).")


if __name__ == "__main__":
    main()
