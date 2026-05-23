import json
import os
import matplotlib.pyplot as plt
from collections import defaultdict
import matplotlib.font_manager as fm

# 한글 폰트 설정 (Windows 맑은 고딕)
plt.rcParams['font.family'] = 'Malgun Gothic'
plt.rcParams['axes.unicode_minus'] = False

def plot_all_logs(base_dir):
    folders = [f for f in os.listdir(base_dir) if os.path.isdir(os.path.join(base_dir, f))]
    
    # 그래프를 저장할 디렉토리 생성
    output_dir = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'plots')
    os.makedirs(output_dir, exist_ok=True)
    
    for folder in folders:
        folder_path = os.path.join(base_dir, folder)
        json_file = None
        for f in os.listdir(folder_path):
            if f.endswith('.json'):
                json_file = os.path.join(folder_path, f)
                break
                
        if not json_file:
            continue
            
        print(f"Plotting {folder}...")
        
        frames = []
        scores = []
        states = []
        frames_data = []
        
        with open(json_file, 'r', encoding='utf-8') as f:
            for line in f:
                try:
                    data = json.loads(line)
                    if 'score' in data:
                        score = data['score']
                        frame = data.get('frame_index', -1)
                        state = data.get('state', 'UNKNOWN')
                        
                        frames.append(frame)
                        scores.append(score)
                        states.append(state)
                        frames_data.append({'frame': frame, 'score': score, 'state': state})
                except Exception as e:
                    pass
                    
        if not frames:
            continue
            
        plt.figure(figsize=(15, 6))
        plt.plot(frames, scores, label='Score', color='blue', alpha=0.6)
        plt.title(f'Concentration Score over Time - {folder}')
        plt.xlabel('Frame Index')
        plt.ylabel('Score')
        
        # 특이점 찾기
        max_score = max(scores)
        min_score = min(scores)
        
        frames_sorted = sorted(frames_data, key=lambda x: x['score'])
        min_point = frames_sorted[0]
        max_point = frames_sorted[-1]
        
        # 상태 변화 포인트 (최고점 근처에서 ABSENT나 DISTRACTED 등으로 바뀌는 경우)
        change_point = None
        for i in range(1, len(frames_data)):
            if frames_data[i]['score'] >= max_score - 10 and frames_data[i]['state'] != frames_data[i-1]['state']:
                change_point = frames_data[i]
                break
                
        # Annotations
        def annotate_point(pt, text, offset_y=10):
            plt.annotate(f"{text}\nframe_{pt['frame']:05d}.jpg\n({pt['score']}, {pt['state']})",
                         xy=(pt['frame'], pt['score']),
                         xytext=(pt['frame'], pt['score'] + offset_y),
                         arrowprops=dict(facecolor='red', shrink=0.05),
                         fontsize=9,
                         bbox=dict(boxstyle="round,pad=0.3", fc="yellow", ec="b", lw=1, alpha=0.8))

        annotate_point(max_point, "최고점 (High)", offset_y=5)
        annotate_point(min_point, "최저점 (Low)", offset_y=-15)
        
        if change_point and change_point['frame'] != max_point['frame'] and change_point['frame'] != min_point['frame']:
            annotate_point(change_point, "상태 변화 (Change)", offset_y=20)
            
        plt.ylim(-10, 110)
        plt.grid(True, linestyle='--', alpha=0.7)
        plt.tight_layout()
        
        # 저장
        save_path = os.path.join(output_dir, f"{folder}_plot.png")
        plt.savefig(save_path)
        plt.close()
        print(f"Saved {save_path}")

base_dir = r"C:\Users\Hoon_DT\Downloads\새 폴더"
plot_all_logs(base_dir)
