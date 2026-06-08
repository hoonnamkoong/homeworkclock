"""
졸음 재정의 골격 오프라인 테스트.
- 주 신호: 눈감김(PERCLOS + 마이크로슬립). 눈 보일 땐 head(nod) 무시.
- 보조: 눈동자 T초 미검출 시에만 head 처짐. (body 신호는 로그에 없어 근사/카운트만)
- 각성 veto: saccade 활발 | writing | 눈 또렷.
모든 세션에 돌려 졸음/수면 프레임 수와 실제 눈감김 발생을 본다.
"""
import json, os, math

BASE = r"C:\Users\Hoon_DT\Downloads\gaze_selected_1780925986521"

def dist(a, b): return math.hypot(a[0]-b[0], a[1]-b[1])

def proxy_ear(lm):
    def eye(c1, c2, t, b):
        if not all(i in lm for i in (c1, c2, t, b)): return None
        h = dist(lm[c1], lm[c2]); v = dist(lm[t], lm[b])
        return v/h if h > 0 else None
    vals = [x for x in (eye(33,133,159,145), eye(362,263,386,374)) if x is not None]
    return sum(vals)/len(vals) if vals else None

def load(path):
    recs = []
    for line in open(path, encoding='utf-8'):
        line = line.strip()
        if not line: continue
        try: d = json.loads(line)
        except: continue
        if 'score' not in d: continue
        lm = {p['index']: (p['x'], p['y']) for p in d.get('key_landmarks', [])}
        d['_lm'] = lm
        d['_ear'] = proxy_ear(lm)
        d['_track'] = (468 in lm and 473 in lm and d['_ear'] is not None)
        recs.append(d)
    return recs

def new_saccade_series(recs):
    """탈포화 saccade: 첫100 trackable median+1.5IQR 임계, 롤링5s rate."""
    vel = []  # (t, v or None)
    for i in range(1, len(recs)):
        a, b = recs[i-1], recs[i]
        la, lb = a['_lm'], b['_lm']
        if not (468 in la and 473 in la and 468 in lb and 473 in lb):
            vel.append((b['timestamp'], None)); continue
        dt = (b['timestamp']-a['timestamp'])/1000; scale = dist(lb[468], lb[473])
        if dt > 0 and scale > 0:
            v = (dist(la[468], lb[468]) + dist(la[473], lb[473]))/scale/dt
            vel.append((b['timestamp'], v))
        else:
            vel.append((b['timestamp'], None))
    cv = sorted([v for _, v in vel[:100] if v])
    if len(cv) >= 10:
        q1, q3, med = cv[len(cv)//4], cv[len(cv)*3//4], cv[len(cv)//2]
        TH = min(8, max(0.2, med + 1.5*(q3-q1)))
    else:
        TH = 0.5
    vlist = [(t, v) for t, v in vel if v is not None]
    sr = {}
    for t, _ in vel:
        win = [v for tt, v in vlist if 0 <= t-tt <= 5000]
        sr[t] = sum(1 for v in win if v > TH)/5.0 if win else 0.0
    sr[recs[0]['timestamp']] = 0.0
    return sr, TH

def motion_series(recs):
    """head motion(최근 2s rpitch/ryaw std)·hand motion(최근 1s 위치 std). 정지 판정용."""
    head = {}; hand = {}
    import statistics as st
    for i, r in enumerate(recs):
        w = [x for x in recs[max(0, i-30):i+1] if x.get('rpitch', 0) != 0 or x.get('ryaw', 0) != 0]
        if len(w) >= 5:
            sp = st.pstdev([x['rpitch'] for x in w]); sy = st.pstdev([x['ryaw'] for x in w])
            head[r['timestamp']] = math.hypot(sp, sy)
        else:
            head[r['timestamp']] = 99.0
        hw = [(x.get('hand_x', -1), x.get('hand_y', -1)) for x in recs[max(0, i-15):i+1]]
        hw = [(x, y) for x, y in hw if x >= 0]
        hand[r['timestamp']] = math.hypot(st.pstdev([x for x, _ in hw]), st.pstdev([y for _, y in hw])) if len(hw) >= 5 else None
    return head, hand

def run(recs):
    ears = [r['_ear'] for r in recs if r['_track']]
    if len(ears) < 30:
        return None
    base_ear = sorted(ears)[len(ears)//2]
    closed_thr = base_ear * 0.7
    open_thr = base_ear * 0.85
    sr, TH = new_saccade_series(recs)
    head_m, hand_m = motion_series(recs)

    PERCLOS_WIN = 60000
    PERCLOS_DROWSY = 0.15
    MICRO_MS = 700        # 정상 깜빡임보다 김
    SLEEP_MS = 6000
    SACC_ACTIVE = 1.0     # 이 이상이면 시선 활발 → 각성
    EYES_GONE_MS = 3000   # 눈동자 미검출 이만큼이면 head 보조 발동
    HEAD_STILL = 2.0      # deg, 이 미만이면 머리 정지
    HAND_STILL = 0.01     # 정규화 위치 std, 이 미만이면 손 정지

    closed_start = 0
    gone_start = 0
    ear_hist = []  # (t, closed_bool) for trackable frames
    out = []
    head_branch = 0
    for r in recs:
        t = r['timestamp']
        label = 'ALERT'
        if r['_track']:
            gone_start = 0
            closed = r['_ear'] < closed_thr
            eyes_open = r['_ear'] >= open_thr
            ear_hist.append((t, closed))
            ear_hist = [(tt, c) for tt, c in ear_hist if t-tt <= PERCLOS_WIN]
            if closed:
                if closed_start == 0: closed_start = t
                cdur = t - closed_start
            else:
                closed_start = 0; cdur = 0
            perclos = sum(1 for _, c in ear_hist if c)/len(ear_hist) if ear_hist else 0
            saccade = sr.get(t, 0)
            writing = r.get('writing', 0) >= 0.5
            veto = (saccade >= SACC_ACTIVE) or writing or eyes_open
            # 정지 동반 필수: 머리 정지 + (손 없음 or 손 정지). 그리기/필기는 손 움직여 탈락.
            still = (head_m.get(t, 99) < HEAD_STILL) and \
                    (hand_m.get(t) is None or hand_m.get(t) < HAND_STILL)
            if cdur >= SLEEP_MS and still:
                label = 'FALLING_ASLEEP'        # 눈 장시간 감김 + 정지
            elif (cdur >= MICRO_MS or perclos >= PERCLOS_DROWSY) and not veto and still:
                label = 'DROWSY'
            else:
                label = 'ALERT'
        else:
            # 눈동자 미검출
            if gone_start == 0: gone_start = t
            gdur = t - gone_start
            if gdur >= EYES_GONE_MS:
                head_branch += 1
                # body 신호 없음 → 여기선 '보조판정 후보'로만 집계(고개 처짐/정지 판단은 추후)
                label = 'HEAD_CHECK'
            else:
                label = 'ALERT'  # 짧은 미검출(깜빡임/순간 가림)
        out.append(label)
    return out, base_ear, closed_thr, TH, head_branch

def main():
    print(f"{'세션':<28}{'프레임':>6}{'DROWSY':>8}{'SLEEP':>7}{'HEAD후보':>9}{'최대눈감김':>9}  saccadeTH")
    print("-"*92)
    for date in sorted(os.listdir(BASE)):
        dp = os.path.join(BASE, date)
        if not os.path.isdir(dp): continue
        for sess in sorted(os.listdir(dp)):
            sp = os.path.join(dp, sess)
            if not os.path.isdir(sp): continue
            jf = [f for f in os.listdir(sp) if f.endswith('.json')]
            if not jf: continue
            recs = load(os.path.join(sp, jf[0]))
            res = run(recs)
            if res is None:
                print(f"{sess.replace('session_',''):<28}{len(recs):>6}  (ear 부족)")
                continue
            out, be, ct, th, hb = res
            n = len(out)
            dr = out.count('DROWSY'); sl = out.count('FALLING_ASLEEP')
            # 최대 연속 눈감김(초)
            maxc = 0; cs = 0
            for r in recs:
                if r['_track'] and r['_ear'] is not None and r['_ear'] < ct:
                    if cs == 0: cs = r['timestamp']
                    maxc = max(maxc, r['timestamp']-cs)
                else: cs = 0
            print(f"{sess.replace('session_',''):<28}{n:>6}{dr:>8}{sl:>7}{hb:>9}{maxc/1000:>8.1f}s  {th:>6.2f}")

if __name__ == '__main__':
    main()
