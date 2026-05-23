import json
import os
import shutil
import sys
import csv

def analyze_session(log_folder, output_folder):
    # Find JSON and video dir
    json_file = None
    video_dir = None
    for item in os.listdir(log_folder):
        path = os.path.join(log_folder, item)
        if item.endswith('.json'):
            json_file = path
        elif os.path.isdir(path) and item.startswith('video_sequence'):
            video_dir = path

    if not json_file or not video_dir:
        print(f"ERROR: JSON or video folder not found in {log_folder}")
        return []

    session_name = os.path.basename(log_folder)
    print(f"\n{'='*60}")
    print(f"Session: {session_name}")
    print(f"Log: {json_file}")
    print(f"Video: {video_dir}")

    # Parse JSON lines
    frames = []
    with open(json_file, 'r', encoding='utf-8') as f:
        for line in f:
            line = line.strip()
            if not line:
                continue
            obj = json.loads(line)
            if 'type' in obj:
                continue
            frames.append({
                'score': obj.get('score', 0),
                'state': obj.get('state', 'UNKNOWN'),
                'frame_index': obj.get('frame_index', 0),
            })

    print(f"Total frames: {len(frames)}")

    # Detect concentration drops
    drops = []
    window_size = 5
    for i in range(window_size, len(frames)):
        cur = frames[i]
        prev = frames[i - 1]

        # Moving average of previous window
        window_scores = [frames[j]['score'] for j in range(i - window_size, i)]
        avg_score = sum(window_scores) / len(window_scores)
        score_drop = avg_score - cur['score']

        # State transition detection
        state_transition = (
            prev['state'] in ('FOCUSED', 'CALIBRATING') and
            cur['state'] in ('DISTRACTED', 'ABSENT')
        )

        if score_drop >= 15 or state_transition:
            reason = []
            if score_drop >= 15:
                reason.append('score_drop')
            if state_transition:
                reason.append('state_change')

            drops.append({
                'frame_index': cur['frame_index'],
                'score': cur['score'],
                'score_drop': round(score_drop, 1),
                'state': cur['state'],
                'prev_state': prev['state'],
                'reason': '+'.join(reason),
            })

    print(f"Drop events (before filter): {len(drops)}")

    # Deduplicate: minimum 30 frame gap
    filtered = []
    last_idx = -100
    for d in drops:
        if d['frame_index'] - last_idx >= 30:
            filtered.append(d)
            last_idx = d['frame_index']

    print(f"Final drop points: {len(filtered)}")

    # Copy frames
    os.makedirs(output_folder, exist_ok=True)
    copied = 0
    for d in filtered:
        frame_name = f"frame_{d['frame_index']:05d}.jpg"
        src = os.path.join(video_dir, frame_name)
        if os.path.exists(src):
            dest_name = f"drop_{d['frame_index']:05d}_score{d['score']}_{d['reason']}.jpg"
            dest = os.path.join(output_folder, dest_name)
            shutil.copy2(src, dest)
            copied += 1
            print(f"  [{d['reason']}] frame#{d['frame_index']} | score:{d['score']} | drop:{d['score_drop']} | {d['prev_state']}->{d['state']}")

    # Write summary CSV
    csv_path = os.path.join(output_folder, '_drop_summary.csv')
    with open(csv_path, 'w', newline='', encoding='utf-8-sig') as f:
        writer = csv.DictWriter(f, fieldnames=['frame_index', 'score', 'score_drop', 'state', 'prev_state', 'reason'])
        writer.writeheader()
        writer.writerows(filtered)

    print(f"\nExtracted {copied} frames -> {output_folder}")
    print(f"Summary CSV -> {csv_path}")
    return filtered


if __name__ == '__main__':
    base_output = r'C:\Users\Hoon_DT\Downloads\drop_frames'

    sessions = [
        (r'C:\Users\Hoon_DT\Downloads\gaze_log_20260521_101604', os.path.join(base_output, 'session1_101604')),
        (r'C:\Users\Hoon_DT\Downloads\gaze_log_20260521_110700', os.path.join(base_output, 'session2_110700')),
    ]

    all_results = []
    for log_folder, out_folder in sessions:
        results = analyze_session(log_folder, out_folder)
        all_results.extend(results)

    print(f"\n{'='*60}")
    print(f"TOTAL: {len(all_results)} drop frames extracted across all sessions")
