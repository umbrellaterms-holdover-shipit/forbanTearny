from forbantearny.config import resource_path
import os
import cv2
import numpy as np
import pygame
import mediapipe as mp
from mediapipe.tasks import python
from mediapipe.tasks.python import vision

MODEL_PATH = os.path.join(resource_path('runtime'), "face_landmarker.task")

if not os.path.exists(MODEL_PATH):
    raise FileNotFoundError(f"Missing model file at {MODEL_PATH}.")

pygame.init()
pygame.font.init()
FONT = pygame.font.SysFont("monospace", 16, bold=True)

# Window configuration
DEFAULT_WIDTH, DEFAULT_HEIGHT = 1200, 800
SCREEN_WIDTH, SCREEN_HEIGHT = DEFAULT_WIDTH, DEFAULT_HEIGHT

screen = pygame.display.set_mode((SCREEN_WIDTH, SCREEN_HEIGHT), pygame.RESIZABLE)
pygame.display.set_caption("X-Axis Head Gaze Tracking")
clock = pygame.time.Clock()

is_fullscreen = False

base_options = python.BaseOptions(model_asset_path=MODEL_PATH)
options = vision.FaceLandmarkerOptions(
    base_options=base_options,
    output_face_blendshapes=False,
    output_facial_transformation_matrixes=False,
    num_faces=1
)
detector = vision.FaceLandmarker.create_from_options(options)

# MediaPipe landmark indices for 3D PnP Head Pose Estimation
FACE_3D_INDICES = [1, 152, 33, 263, 61, 291]

# Standard 3D facial model coordinates (millimeters, centered at nose)
MODEL_POINTS_3D = np.array([
    (0.0, 0.0, 0.0),             # Nose tip
    (0.0, -330.0, -65.0),        # Chin
    (-225.0, 170.0, -135.0),     # Left eye corner
    (225.0, 170.0, -135.0),      # Right eye corner
    (-150.0, -150.0, -125.0),    # Left mouth corner
    (150.0, -150.0, -125.0)      # Right mouth corner
], dtype=np.float64)

# Sensitivity controls
MAX_YAW_DEG = 18.0
yaw_offset = 0.0
SMOOTH_FACTOR = 0.20

cap = cv2.VideoCapture(0)
cap.set(cv2.CAP_PROP_FRAME_WIDTH, 640)
cap.set(cv2.CAP_PROP_FRAME_HEIGHT, 480)

target_x = float(SCREEN_WIDTH // 2)
running = True

def get_euler_angles(rvec, tvec):
    """Converts OpenCV rotation vector to Yaw, Pitch, Roll in degrees."""
    rmat, _ = cv2.Rodrigues(rvec)
    proj_matrix = np.hstack((rmat, tvec))
    _, _, _, _, _, _, euler_angles = cv2.decomposeProjectionMatrix(proj_matrix)
    pitch, yaw, roll = euler_angles.flatten()
    return pitch, yaw, roll

while running:
    for event in pygame.event.get():
        if event.type == pygame.QUIT or (event.type == pygame.KEYDOWN and event.key == pygame.K_ESCAPE):
            running = False
        
        elif event.type == pygame.KEYDOWN:
            if event.key == pygame.K_f:
                # Toggle Fullscreen
                is_fullscreen = not is_fullscreen
                if is_fullscreen:
                    screen = pygame.display.set_mode((0, 0), pygame.FULLSCREEN)
                else:
                    screen = pygame.display.set_mode((DEFAULT_WIDTH, DEFAULT_HEIGHT), pygame.RESIZABLE)
                
                SCREEN_WIDTH, SCREEN_HEIGHT = screen.get_size()

            elif event.key == pygame.K_r:
                # Recenter resting posture
                yaw_offset = raw_yaw

        elif event.type == pygame.VIDEORESIZE and not is_fullscreen:
            SCREEN_WIDTH, SCREEN_HEIGHT = event.w, event.h
            screen = pygame.display.set_mode((SCREEN_WIDTH, SCREEN_HEIGHT), pygame.RESIZABLE)

    ret, frame = cap.read()
    if not ret:
        continue

    frame = cv2.flip(frame, 1)
    h, w, _ = frame.shape

    rgb_frame = cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)
    mp_image = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb_frame)
    detection_result = detector.detect(mp_image)

    raw_yaw = 0.0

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
            MODEL_POINTS_3D,
            image_points,
            camera_matrix,
            dist_coeffs,
            flags=cv2.SOLVEPNP_ITERATIVE
        )

        if success:
            _, raw_yaw, _ = get_euler_angles(rvec, tvec)

            rel_yaw = raw_yaw - yaw_offset

            # Map horizontal rotation to screen width space
            norm_x = np.clip((-rel_yaw / (2 * MAX_YAW_DEG)) + 0.5, 0.0, 1.0)
            goal_x = norm_x * SCREEN_WIDTH

            # Smooth horizontal position
            target_x += (goal_x - target_x) * SMOOTH_FACTOR

    # Fill solid background (no webcam surface)
    screen.fill((20, 20, 25))

    # Center Y fixed to vertical midpoint
    target_y = SCREEN_HEIGHT // 2
    render_pt = (int(target_x), int(target_y))

    # Render horizontal guide rail and tracking target
    pygame.draw.line(screen, (50, 50, 60), (0, target_y), (SCREEN_WIDTH, target_y), 2)
    pygame.draw.circle(screen, (255, 0, 0), render_pt, 20)
    pygame.draw.circle(screen, (255, 255, 255), render_pt, 6)

    # Debug / Controls Overlay
    debug_str = f"Yaw: {raw_yaw:+.1f}° | X Pos: {int(target_x)}px / {SCREEN_WIDTH}px"
    screen.blit(FONT.render(debug_str, True, (0, 255, 0)), (15, 15))

    controls_str = "Controls: 'F' Fullscreen | 'R' Recenter | 'ESC' Quit"
    screen.blit(FONT.render(controls_str, True, (200, 200, 200)), (15, 40))

    pygame.display.flip()
    clock.tick(30)

cap.release()
pygame.quit()