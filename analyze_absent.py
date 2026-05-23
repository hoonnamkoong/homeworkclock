import json
import os
from collections import defaultdict

def analyze_logs_excluding_absent(base_dir):
    folders = [f for f in os.listdir(base_dir) if os.path.isdir(os.path.join(base_dir, f))]
    
    print(f"\n{'='*60}")
    print(f"{'폴더명':<30} | {'기존 평균':<10} | {'새 평균(ABSENT제외)':<15} | {'부재 프레임/전체 (%)'}")
    print(f"{'-'*60}")
    
    for folder in folders:
        folder_path = os.path.join(base_dir, folder)
        json_file = None
        for f in os.listdir(folder_path):
            if f.endswith('.json'):
                json_file = os.path.join(folder_path, f)
                break
                
        if not json_file:
            continue
            
        all_scores = []
        valid_scores = []
        absent_frames_count = 0
        
        with open(json_file, 'r', encoding='utf-8') as f:
            for line in f:
                try:
                    data = json.loads(line)
                    if 'score' in data:
                        score = data['score']
                        state = data.get('state', 'UNKNOWN')
                        
                        all_scores.append(score)
                        
                        if state == 'ABSENT':
                            absent_frames_count += 1
                        else:
                            valid_scores.append(score)
                except Exception as e:
                    pass
                    
        if not all_scores:
            continue
            
        total_frames = len(all_scores)
        old_avg = sum(all_scores) / total_frames if total_frames > 0 else 0
        new_avg = sum(valid_scores) / len(valid_scores) if valid_scores else 0
        absent_ratio = (absent_frames_count / total_frames) * 100
        
        print(f"{folder:<30} | {old_avg:5.2f}점    | {new_avg:5.2f}점          | {absent_frames_count} / {total_frames} ({absent_ratio:.1f}%)")

base_dir = r"C:\Users\Hoon_DT\Downloads\새 폴더"
analyze_logs_excluding_absent(base_dir)
