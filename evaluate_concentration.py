import os
import cv2
import numpy as np
import glob
import math
import csv
from collections import deque
import mediapipe as mp
from mediapipe.tasks import python
from mediapipe.tasks.python import vision

# ---------------------------------------------------------
# 1. One Euro Filter
# ---------------------------------------------------------
class LowPassFilter:
    def __init__(self, alpha):
        self.alpha = alpha
        self.y = 0.0
        self.s = 0.0
        self.initialized = False

    def filter(self, value, new_alpha):
        self.alpha = new_alpha
        if self.initialized:
            self.s = self.alpha * value + (1.0 - self.alpha) * self.s
            return self.s
        else:
            self.s = value
            self.initialized = True
            return value

    def is_initialized(self):
        return self.initialized

    def last_value(self):
        return self.s

class OneEuroFilter:
    def __init__(self, freq=15.0, min_cutoff=1.0, beta=0.007, d_cutoff=1.0):
        self.freq = freq
        self.min_cutoff = min_cutoff
        self.beta = beta
        self.d_cutoff = d_cutoff
        self.x_filter = LowPassFilter(self.alpha(self.min_cutoff))
        self.dx_filter = LowPassFilter(self.alpha(self.d_cutoff))
        self.last_time = -1

    def alpha(self, cutoff):
        te = 1.0 / self.freq
        tau = 1.0 / (2.0 * math.pi * cutoff)
        return 1.0 / (1.0 + tau / te)

    def filter(self, value, timestamp):
        if self.last_time != -1 and timestamp != self.last_time:
            self.freq = 1000.0 / (timestamp - self.last_time)
        self.last_time = timestamp

        if self.x_filter.is_initialized():
            d_value = (value - self.x_filter.last_value()) * self.freq
        else:
            d_value = 0.0

        ed_value = self.dx_filter.filter(d_value, self.alpha(self.d_cutoff))
        cutoff = self.min_cutoff + self.beta * abs(ed_value)
        return self.x_filter.filter(value, self.alpha(cutoff))

    def reset(self):
        self.x_filter = LowPassFilter(self.alpha(self.min_cutoff))
        self.dx_filter = LowPassFilter(self.alpha(self.d_cutoff))
        self.last_time = -1

# ---------------------------------------------------------
# 2. Domain Components
# ---------------------------------------------------------
class GracePeriodBuffer:
    def __init__(self):
        self.last_face_detected_time = 0
        self.last_known_valid_state = "FOCUSED"
        self.last_known_valid_pitch = 0.0

    def handle_face_absent(self, now, writing_activity):
        elapsed = now - self.last_face_detected_time
        is_eligible_for_grace = self.last_known_valid_state == "FOCUSED" or writing_activity > 0.4
        is_pitched_deep = self.last_known_valid_pitch < -15.0

        if is_eligible_for_grace and is_pitched_deep and elapsed <= 4500:
            return {
                "state": "FOCUSED",
                "saccadeRate": 0.0,
                "deviation": 0.0,
                "ear": 0.0,
                "yaw": 0.0,
                "pitch": self.last_known_valid_pitch
            }
        return None

    def update_or_reset_buffer(self, now, yaw, pitch, YAW_DISTRACTED_THRESHOLD):
        is_escaped = abs(yaw) > YAW_DISTRACTED_THRESHOLD * 1.5 or pitch > -5.0
        if is_escaped:
            self.last_face_detected_time = 0
        else:
            self.last_face_detected_time = now

    def cache_valid_state(self, state, pitch):
        if state != "ABSENT":
            self.last_known_valid_state = state
            self.last_known_valid_pitch = pitch

    def reset(self):
        self.last_face_detected_time = 0
        self.last_known_valid_state = "FOCUSED"
        self.last_known_valid_pitch = 0.0

class HeadPoseStabilizer:
    def calculate_head_stability(self, history_list):
        if not history_list:
            return 99.0
        mean_yaw = sum(h["yaw"] for h in history_list) / len(history_list)
        mean_pitch = sum(h["pitch"] for h in history_list) / len(history_list)

        variance_sum = sum(
            (h["yaw"] - mean_yaw)**2 + (h["pitch"] - mean_pitch)**2 for h in history_list
        ) / len(history_list)

        return math.sqrt(variance_sum)

class WritingAssessor:
    def assess_deep_study_focused(self, head_stability, writing_activity, WEIGHT_DEEP_POSE, WEIGHT_DEEP_PEN):
        val = (head_stability - 1.0) / 9.0
        val = max(0.0, min(1.0, val))
        pose_score = 1.0 - val

        composite_score = (pose_score * WEIGHT_DEEP_POSE) + (writing_activity * WEIGHT_DEEP_PEN)
        return composite_score >= 0.4

# ---------------------------------------------------------
# 3. Gaze Analyzer
# ---------------------------------------------------------
class GazeAnalyzer:
    def __init__(self):
        self.history = []
        self.window_ms = 5000

        self.filter_left_x = OneEuroFilter()
        self.filter_left_y = OneEuroFilter()
        self.filter_right_x = OneEuroFilter()
        self.filter_right_y = OneEuroFilter()

        self.ear_history = []
        self.ear_window_ms = 60000
        self.blink_count = 0
        self.last_blink_timestamp = 0

        self.is_calibrating = True
        self.calibration_samples = []
        self.calibration_duration_ms = 5000
        self.calibration_start_time = 0
        self.baseline_sigma = 0.0
        self.baseline_ear = 0.0
        self.baseline_yaw = 0.0
        self.baseline_pitch = 0.0

        self.eye_closed_start_time = 0
        self.last_valid_gaze_state = "FOCUSED"

        self.saccade_velocity_threshold = 0.1
        self.sigma_spacing_out = 0.05
        self.sigma_thinking = 0.15
        self.sigma_distracted = 0.2
        self.ear_blink_threshold = 0.2

        self.grace_period_buffer = GracePeriodBuffer()
        self.head_pose_stabilizer = HeadPoseStabilizer()
        self.writing_assessor = WritingAssessor()

        self.LEFT_EYE_INDICES = [33, 159, 158, 133, 153, 145]
        self.RIGHT_EYE_INDICES = [362, 386, 385, 263, 380, 374]
        self.YAW_DISTRACTED_THRESHOLD = 15.0
        self.PITCH_LOOKING_PHONE_THRESHOLD = -5.0
        self.PERCLOS_DROWSY_THRESHOLD = 0.2
        self.WEIGHT_DEEP_POSE = 0.4
        self.WEIGHT_DEEP_PEN = 0.6

    def distance(self, p1, p2):
        return math.sqrt((p1[0] - p2[0])**2 + (p1[1] - p2[1])**2)

    def calculate_ear(self, landmarks, indices):
        p1 = (landmarks[indices[0]].x, landmarks[indices[0]].y)
        p2 = (landmarks[indices[1]].x, landmarks[indices[1]].y)
        p3 = (landmarks[indices[2]].x, landmarks[indices[2]].y)
        p4 = (landmarks[indices[3]].x, landmarks[indices[3]].y)
        p5 = (landmarks[indices[4]].x, landmarks[indices[4]].y)
        p6 = (landmarks[indices[5]].x, landmarks[indices[5]].y)

        vertical1 = self.distance(p2, p6)
        vertical2 = self.distance(p3, p5)
        horizontal = self.distance(p1, p4)
        return (vertical1 + vertical2) / (2.0 * horizontal) if horizontal > 0 else 0.0

    def estimate_yaw(self, landmarks):
        nose_tip = landmarks[1].x
        left_eye_outer = landmarks[33].x
        right_eye_outer = landmarks[263].x
        eye_mid_x = (left_eye_outer + right_eye_outer) / 2.0
        eye_width = abs(right_eye_outer - left_eye_outer)
        return ((nose_tip - eye_mid_x) / eye_width) * 90.0 if eye_width > 0 else 0.0

    def estimate_pitch(self, landmarks):
        nose_tip_y = landmarks[1].y
        eye_mid_y = (landmarks[33].y + landmarks[263].y) / 2.0
        chin_y = landmarks[152].y
        face_height = chin_y - eye_mid_y
        if face_height > 0:
            nose_ratio = (nose_tip_y - eye_mid_y) / face_height
            return (nose_ratio - 0.55) * 180.0
        return 0.0

    def calculate_current_sigma(self):
        if len(self.history) < 2: return 0.0
        mean_x = sum(h["leftIris"][0] for h in self.history) / len(self.history)
        mean_y = sum(h["leftIris"][1] for h in self.history) / len(self.history)
        variance = sum((h["leftIris"][0] - mean_x)**2 + (h["leftIris"][1] - mean_y)**2 for h in self.history) / len(self.history)
        return math.sqrt(variance)

    def finalize_calibration(self):
        self.is_calibrating = False
        if not self.calibration_samples: return

        self.baseline_sigma = sum(c["sigma"] for c in self.calibration_samples) / len(self.calibration_samples)
        self.baseline_ear = sum(c["ear"] for c in self.calibration_samples) / len(self.calibration_samples)
        self.baseline_yaw = sum(c["yaw"] for c in self.calibration_samples) / len(self.calibration_samples)
        self.baseline_pitch = sum(c["pitch"] for c in self.calibration_samples) / len(self.calibration_samples)

        if self.baseline_sigma > 0.001:
            self.sigma_spacing_out = self.baseline_sigma * 1.5
            self.sigma_thinking = self.baseline_sigma * 4.0
            self.sigma_distracted = self.baseline_sigma * 6.0
        if self.baseline_ear > 0.1:
            self.ear_blink_threshold = self.baseline_ear * 0.7

    def determine_state(self, saccade_rate, sigma, ear, perclos, yaw, pitch, writing_activity):
        is_deep_study_pose = pitch < -15.0

        if is_deep_study_pose and len(self.history) >= 3:
            head_stability = self.head_pose_stabilizer.calculate_head_stability(self.history)
            deep_focused = self.writing_assessor.assess_deep_study_focused(head_stability, writing_activity, self.WEIGHT_DEEP_POSE, self.WEIGHT_DEEP_PEN)
            if deep_focused:
                return "FOCUSED"

        if perclos > self.PERCLOS_DROWSY_THRESHOLD:
            return "DROWSY"

        if abs(yaw) > self.YAW_DISTRACTED_THRESHOLD:
            return "DISTRACTED"
        if pitch > self.PITCH_LOOKING_PHONE_THRESHOLD:
            return "DISTRACTED"

        is_spacing_out = saccade_rate < 0.5 and sigma < self.sigma_spacing_out
        is_thinking = saccade_rate < 0.5 and sigma < self.sigma_thinking
        is_gaze_distracted = saccade_rate >= 1.0 and sigma > self.sigma_distracted

        if is_spacing_out and writing_activity < 0.2: return "SPACING_OUT"
        if is_thinking: return "THINKING"
        if is_gaze_distracted and writing_activity < 0.3: return "DISTRACTED"
        return "FOCUSED"

    def analyze(self, landmarks, now, writing_activity=0.0):
        if not landmarks:
            buffered_result = self.grace_period_buffer.handle_face_absent(now, writing_activity)
            if buffered_result: return buffered_result
            return {"state": "ABSENT", "saccadeRate": 0.0, "deviation": 0.0, "ear": 0.0, "yaw": 0.0, "pitch": 0.0}

        raw_left_iris = (landmarks[468].x, landmarks[468].y)
        raw_right_iris = (landmarks[473].x, landmarks[473].y)

        left_iris = (self.filter_left_x.filter(raw_left_iris[0], now), self.filter_left_y.filter(raw_left_iris[1], now))
        right_iris = (self.filter_right_x.filter(raw_right_iris[0], now), self.filter_right_y.filter(raw_right_iris[1], now))

        left_ear = self.calculate_ear(landmarks, self.LEFT_EYE_INDICES)
        right_ear = self.calculate_ear(landmarks, self.RIGHT_EYE_INDICES)
        ear = (left_ear + right_ear) / 2.0

        is_closed = ear < self.ear_blink_threshold
        self.ear_history.append({"timestamp": now, "ear": ear, "is_closed": is_closed})
        self.ear_history = [e for e in self.ear_history if now - e["timestamp"] <= self.ear_window_ms]

        if is_closed and (now - self.last_blink_timestamp > 200):
            self.blink_count += 1
            self.last_blink_timestamp = now

        if is_closed:
            if self.eye_closed_start_time == 0:
                self.eye_closed_start_time = now
        else:
            self.eye_closed_start_time = 0

        yaw = self.estimate_yaw(landmarks)
        pitch = self.estimate_pitch(landmarks)

        self.grace_period_buffer.update_or_reset_buffer(now, yaw, pitch, self.YAW_DISTRACTED_THRESHOLD)

        self.history.append({"timestamp": now, "leftIris": left_iris, "rightIris": right_iris, "ear": ear, "yaw": yaw, "pitch": pitch})
        self.history = [h for h in self.history if now - h["timestamp"] <= self.window_ms]

        if self.is_calibrating:
            if self.calibration_start_time == 0: self.calibration_start_time = now

            if now - self.calibration_start_time < self.calibration_duration_ms:
                sigma = self.calculate_current_sigma()
                self.calibration_samples.append({"sigma": sigma, "ear": ear, "yaw": yaw, "pitch": pitch})
                return {"state": "CALIBRATING", "saccadeRate": 0.0, "deviation": 0.0, "ear": ear, "yaw": yaw, "pitch": pitch}
            else:
                self.finalize_calibration()

        if len(self.history) < 3:
            return {"state": "CALIBRATING", "saccadeRate": 0.0, "deviation": 0.0, "ear": ear, "yaw": yaw, "pitch": pitch}

        perclos = sum(1 for e in self.ear_history if e["is_closed"]) / len(self.ear_history) if self.ear_history else 0.0

        eye_distance = self.distance(left_iris, right_iris)
        scale = eye_distance if eye_distance > 0 else 1.0

        saccade_count = 0
        for i in range(1, len(self.history)):
            prev = self.history[i-1]
            curr = self.history[i]
            dist = self.distance(prev["leftIris"], curr["leftIris"]) + self.distance(prev["rightIris"], curr["rightIris"])
            dt = (curr["timestamp"] - prev["timestamp"]) / 1000.0
            if dt > 0:
                velocity = (dist / scale) / dt
                if velocity > self.saccade_velocity_threshold:
                    saccade_count += 1
        saccade_rate = saccade_count / (self.window_ms / 1000.0)

        normalized_sigma = self.calculate_current_sigma() / scale

        relative_yaw = yaw - self.baseline_yaw
        relative_pitch = pitch - self.baseline_pitch

        state = self.determine_state(saccade_rate, normalized_sigma, ear, perclos, relative_yaw, relative_pitch, writing_activity)

        if is_closed and self.eye_closed_start_time != 0 and (now - self.eye_closed_start_time < 600):
            state = self.last_valid_gaze_state
        elif not is_closed:
            self.last_valid_gaze_state = state

        self.grace_period_buffer.cache_valid_state(state, relative_pitch)

        return {
            "state": state,
            "saccadeRate": saccade_rate,
            "deviation": normalized_sigma,
            "ear": ear,
            "yaw": relative_yaw,
            "pitch": relative_pitch
        }

# ---------------------------------------------------------
# 4. Concentration Manager
# ---------------------------------------------------------
GAZE_STATE_SCORE = {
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

class ConcentrationManager:
    def __init__(self):
        self.gaze_analyzer = GazeAnalyzer()
        self.score_history = deque(maxlen=300)

    def process_result(self, landmarks, is_hand_detected, objects, now):
        gaze_result = self.gaze_analyzer.analyze(landmarks, now)
        state_str = gaze_result["state"]

        # ConcentrationAnalyzer.kt 의 후처리 페널티 적용
        if state_str == "FOCUSED" and is_hand_detected:
            state_str = "DISTRACTED"
        
        if "cell phone" in objects or "laptop" in objects:
            if state_str == "FOCUSED":
                state_str = "DISTRACTED"

        gaze_result["state"] = state_str
        score = GAZE_STATE_SCORE.get(state_str, 50)

        if state_str != "ABSENT":
            self.score_history.append(score)

        return gaze_result, score

    def get_average_score(self):
        if not self.score_history: return 0
        return int(round(sum(self.score_history) / len(self.score_history)))

# ---------------------------------------------------------
# 5. MediaPipe Inference & Folder Processing
# ---------------------------------------------------------
def process_folders(base_dir, output_csv):
    import mediapipe as mp
    from mediapipe.tasks import python
    from mediapipe.tasks.python import vision

    # 모델 경로 지정
    model_dir = os.path.join("app", "src", "main", "assets")
    face_model_path = os.path.join(model_dir, "face_landmarker.task")
    hand_model_path = os.path.join(model_dir, "hand_landmarker.task")
    object_model_path = os.path.join(model_dir, "efficientdet_lite0.tflite")

    # Options
    base_options_face = python.BaseOptions(model_asset_path=face_model_path)
    options_face = vision.FaceLandmarkerOptions(base_options=base_options_face, num_faces=1)

    base_options_hand = python.BaseOptions(model_asset_path=hand_model_path)
    options_hand = vision.HandLandmarkerOptions(base_options=base_options_hand, num_hands=2)

    base_options_obj = python.BaseOptions(model_asset_path=object_model_path)
    options_obj = vision.ObjectDetectorOptions(base_options=base_options_obj, max_results=3, score_threshold=0.3)

    results_data = []

    with open(output_csv, 'w', newline='', encoding='utf-8-sig') as f:
        writer = csv.DictWriter(f, fieldnames=["폴더명", "프레임 수", "평균 점수"])
        writer.writeheader()

    with vision.FaceLandmarker.create_from_options(options_face) as face_landmarker, \
         vision.HandLandmarker.create_from_options(options_hand) as hand_landmarker, \
         vision.ObjectDetector.create_from_options(options_obj) as object_detector:

        for log_dir_name in os.listdir(base_dir):
            log_dir_path = os.path.join(base_dir, log_dir_name)
            if not os.path.isdir(log_dir_path): continue

            # video sequence 폴더 찾기
            video_seq_dir = None
            for item in os.listdir(log_dir_path):
                if item.startswith("video_sequence") and os.path.isdir(os.path.join(log_dir_path, item)):
                    video_seq_dir = os.path.join(log_dir_path, item)
                    break
            
            if not video_seq_dir:
                print(f"[{log_dir_name}] video_sequence folder not found. Skipping.", flush=True)
                continue

            frames = sorted(glob.glob(os.path.join(video_seq_dir, "*.jpg")))
            if not frames:
                print(f"[{log_dir_name}] No frames found.", flush=True)
                continue

            print(f"Processing {log_dir_name} ({len(frames)} frames)...", flush=True)
            manager = ConcentrationManager()
            
            # FPS 가정 (프레임 간 100ms 정도라 가정)
            timestamp_ms = 0
            
            for frame_path in frames:
                img_array = np.fromfile(frame_path, np.uint8)
                img_cv2 = cv2.imdecode(img_array, cv2.IMREAD_COLOR)
                if img_cv2 is None:
                    continue
                image = mp.Image(image_format=mp.ImageFormat.SRGB, data=cv2.cvtColor(img_cv2, cv2.COLOR_BGR2RGB))
                
                # Inference
                face_result = face_landmarker.detect(image)
                hand_result = hand_landmarker.detect(image)
                obj_result = object_detector.detect(image)

                landmarks = face_result.face_landmarks[0] if face_result.face_landmarks else None
                is_hand_detected = len(hand_result.hand_landmarks) > 0
                
                detected_objects = set()
                if obj_result.detections:
                    for det in obj_result.detections:
                        for cat in det.categories:
                            detected_objects.add(cat.category_name)
                
                # Analyze
                gaze_result, score = manager.process_result(landmarks, is_hand_detected, detected_objects, timestamp_ms)
                timestamp_ms += 100 # 가상의 시간 진행
            
            avg_score = manager.get_average_score()
            print(f"[{log_dir_name}] Average Score: {avg_score}", flush=True)
            
            with open(output_csv, 'a', newline='', encoding='utf-8-sig') as f:
                writer = csv.DictWriter(f, fieldnames=["폴더명", "프레임 수", "평균 점수"])
                writer.writerow({
                    "폴더명": log_dir_name,
                    "프레임 수": len(frames),
                    "평균 점수": avg_score
                })
    
    print(f"Evaluation complete. Results saved to {output_csv}", flush=True)

if __name__ == "__main__":
    target_dir = r"C:\Users\Hoon_DT\Downloads\새 폴더"
    output_file = "recalc_evaluation_results.csv"
    process_folders(target_dir, output_file)
