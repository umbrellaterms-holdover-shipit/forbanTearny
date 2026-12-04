from forbantearny.config import resource_path
import os
import cv2
import socket
import json
import numpy as np
import mediapipe as mp
from mediapipe.tasks import python
from mediapipe.tasks.python import vision

MODEL_PATH = os.path.join(resource_path('runtime'), "face_landmarker.task")

if not os.path.exists(MODEL_PATH):
    raise FileNotFoundError(f"Missing model file at {MODEL_PATH}.")

# Configure UDP connection to Godot on localhost
UDP_IP = "127.0.0.1"
UDP_PORT = 4242
sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)

base_options = python.BaseOptions(model_asset_path=MODEL_PATH)
options = vision.FaceLandmarkerOptions(
    base_options=base_options,
    output_face_blendshapes=False,
    output_facial_transformation_matrixes=False,
    num_faces=1
)
detector = vision.FaceLandmarker.create_from_options(options)

FACE_3D_INDICES = [1, 152, 33, 263, 61, 291]
MODEL_POINTS_3D = np.array([
    (0.0, 0.0, 0.0),             # Nose tip
    (0.0, -330.0, -65.0),        # Chin
    (-225.0, 170.0, -135.0),     # Left eye corner
    (225.0, 170.0, -135.0),      # Right eye corner
    (-150.0, -150.0, -125.0),    # Left mouth corner
    (150.0, -150.0, -125.0)      # Right mouth corner
], dtype=np.float64)

MAX_YAW_DEG = 18.0
yaw_offset = 0.0

cap = cv2.VideoCapture(0)
cap.set(cv2.CAP_PROP_FRAME_WIDTH, 640)
cap.set(cv2.CAP_PROP_FRAME_HEIGHT, 480)

def get_yaw(rvec, tvec):
    rmat, _ = cv2.Rodrigues(rvec)
    proj_matrix = np.hstack((rmat, tvec))
    _, _, _, _, _, _, euler_angles = cv2.decomposeProjectionMatrix(proj_matrix)
    return euler_angles.flatten()[1]

print("Python tracker broadcasting to Godot on UDP port 4242...")

while True:
    ret, frame = cap.read()
    if not ret:
        continue

    frame = cv2.flip(frame, 1)
    h, w, _ = frame.shape

    rgb_frame = cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)
    mp_image = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb_frame)
    detection_result = detector.detect(mp_image)

    if detection_result.face_landmarks:
        landmarks = detection_result.face_landmarks[0]
        image_points = np.array([
            [landmarks[idx].x * w, landmarks[idx].y * h]
            for idx in FACE_3D_INDICES
        ], dtype=np.float64)

        focal_length = w
        center = (w / 2, h / 2)
        camera_matrix = np.array([
            [focal_length, 0, center[0]],
            [0, focal_length, center[1]],
            [0, 0, 1]
        ], dtype=np.float64)

        dist_coeffs = np.zeros((4, 1), dtype=np.float64)

        success, rvec, tvec = cv2.solvePnP(
            MODEL_POINTS_3D, image_points, camera_matrix, dist_coeffs, flags=cv2.SOLVEPNP_ITERATIVE
        )

        if success:
            raw_yaw = get_yaw(rvec, tvec)
            rel_yaw = raw_yaw - yaw_offset

            # Compute normalized float value (0.0 to 1.0)
            norm_x = float(np.clip((-rel_yaw / (2 * MAX_YAW_DEG)) + 0.5, 0.0, 1.0))

            # Send packet to Godot
            data_packet = json.dumps({"x": norm_x}).encode('utf-8')
            sock.sendto(data_packet, (UDP_IP, UDP_PORT))

cap.release()