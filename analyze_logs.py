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
        
        with open(json_file, 'r', encoding='utf-8') as f:
            for line in f:
                try:
                    data = json.loads(line)
                    if 'score' in data:
                        score = data['score']
                        scores.append(score)
                        state = data.get('state', 'UNKNOWN')
                        states[state] += 1
                        frame = data.get('frame_index', -1)
                        frames_data.append({'frame': frame, 'score': score, 'state': state})
                except Exception as e:
                    pass
                    
        if not scores:
            print("  No data found.")
            continue
            
        avg_score = sum(scores) / len(scores)
        max_score = max(scores)
        min_score = min(scores)
        
        print(f"  - Total Frames: {len(scores)}")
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
