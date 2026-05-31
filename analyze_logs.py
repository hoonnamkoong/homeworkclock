import json
import os
from collections import defaultdict

def analyze_all_logs(base_dir):
    folders = [f for f in os.listdir(base_dir) if os.path.isdir(os.path.join(base_dir, f))]
    
    for folder in folders:
        folder_path = os.path.join(base_dir, folder)
        json_file = None
        for f in os.listdir(folder_path):
            if f.endswith('.json'):
                json_file = os.path.join(folder_path, f)
                break
                
        if not json_file:
            continue
            
        print(f"\n{'='*50}")
        print(f"[Folder]: {folder}")
        
        scores = []
        frames_data = []
        states = defaultdict(int)
        
        NEW_SCORES = {
            "FOCUSED": 100,
            "ACTIVE_NOTE_TAKING": 100,
            "THINKING": 100,
            "BALANCED_ADJUSTING": 85,
            "MAINTAINING": 70,
            "CALIBRATING": 70,
            "ERROR": 70,
            "DISTRACTED": 30,
            "DROWSY": 20,
            "FALLING_ASLEEP": 10,
            "SPACING_OUT": 70,
            "ABSENT": 0
        }
        
        from collections import deque
        score_history = deque(maxlen=300)
        
        with open(json_file, 'r', encoding='utf-8') as f:
            for line in f:
                try:
                    data = json.loads(line)
                    if 'state' in data:
                        state = data.get('state', 'UNKNOWN')
                        states[state] += 1
                        frame = data.get('frame_index', -1)
                        
                        inst_score = NEW_SCORES.get(state, 50)
                        if state != 'ABSENT':
                            score_history.append(inst_score)
                            
                        # Calculate rolling average
                        current_avg = int(round(sum(score_history) / len(score_history))) if score_history else 0
                        scores.append(current_avg)
                        frames_data.append({'frame': frame, 'score': current_avg, 'state': state})
                except Exception as e:
                    pass
                    
        if not scores:
            print("  No data found.")
            continue
            
        valid_scores = [s for s, state in zip(scores, [x['state'] for x in frames_data]) if state != 'ABSENT']
        
        if not valid_scores:
            print("  No valid data found (all ABSENT).")
            continue

        avg_score = sum(valid_scores) / len(valid_scores)
        max_score = max(valid_scores)
        min_score = min(valid_scores)
        
        print(f"  - Total Frames: {len(scores)}")
        print(f"  - Valid Frames (excluding ABSENT): {len(valid_scores)}")
        print(f"  - Average Score: {avg_score:.2f}")
        print(f"  - Max Score: {max_score}")
        print(f"  - Min Score: {min_score}")
        
        frames_data.sort(key=lambda x: x['score'], reverse=True)
        
        print(f"\n  [High Concentration Points] (Max Score {max_score}):")
        for hp in frames_data[:5]:
            frame_str = f"frame_{hp['frame']:05d}.jpg"
            print(f"    - {frame_str} (Score: {hp['score']}, State: {hp['state']})")
            
        print(f"\n  [Low Concentration Points] (Min Score {min_score}):")
        for lp in frames_data[-5:]:
            frame_str = f"frame_{lp['frame']:05d}.jpg"
            print(f"    - {frame_str} (Score: {lp['score']}, State: {lp['state']})")

base_dir = r"C:\Users\Hoon_DT\Downloads\새 폴더"
analyze_all_logs(base_dir)
