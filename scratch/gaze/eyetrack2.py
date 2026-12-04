from forbantearny.config import resource_path
import os
import cv2
import numpy as np
import pygame
import mediapipe as mp
from mediapipe.tasks import python
from mediapipe.tasks.python import vision

# Locate face_landmarker.task relative to this script file
MODEL_PATH = os.path.join(resource_path('runtime'), "face_landmarker.task")

if not os.path.exists(MODEL_PATH):
    raise FileNotFoundError(f"Missing model file at {MODEL_PATH}.")

pygame.init()
pygame.font.init()
FONT = pygame.font.SysFont("monospace", 16, bold=True)

SCREEN_WIDTH, SCREEN_HEIGHT = 800, 600
screen = pygame.display.set_mode((SCREEN_WIDTH, SCREEN_HEIGHT), pygame.RESIZABLE)
pygame.display.set_caption("Head Gaze Tracking (PyGame + OpenCV)")
clock = pygame.time.Clock()

base_options = python.BaseOptions(model_asset_path=MODEL_PATH)
options = vision.FaceLandmarkerOptions(
    base_options=base_options,
    output_face_blendshapes=False,
    output_facial_transformation_matrixes=False,
    num_faces=1
)
detector = vision.FaceLandmarker.create_from_options(options)

# MediaPipe landmark indices for 3D PnP Head Pose Estimation
# 1: Nose tip, 152: Chin, 33: Left eye outer corner, 263: Right eye outer corner, 61: Left mouth corner, 291: Right mouth corner
FACE_3D_INDICES = [1, 152, 33, 263, 61, 291]

# Standard 3D facial model coordinates (in millimeters, centered at nose)
MODEL_POINTS_3D = np.array([
    (0.0, 0.0, 0.0),             # Nose tip
    (0.0, -330.0, -65.0),        # Chin
    (-225.0, 170.0, -135.0),     # Left eye corner
    (225.0, 170.0, -135.0),      # Right eye corner
    (-150.0, -150.0, -125.0),    # Left mouth corner
    (150.0, -150.0, -125.0)      # Right mouth corner
], dtype=np.float64)

# Sensitivity controls: max head rotation angles (in degrees) to reach screen edges
MAX_YAW_DEG = 18.0    # Turn head left/right by this many degrees for screen edges
MAX_PITCH_DEG = 12.0  # Tilt head up/down by this many degrees for screen top/bottom

# Offset angles (degrees) to center the resting head position
yaw_offset = 0.0
pitch_offset = 0.0

# Smoothing factor (0.05 = heavy lag/smooth, 0.3 = fast response)
SMOOTH_FACTOR = 0.20

cap = cv2.VideoCapture(0)
cap.set(cv2.CAP_PROP_FRAME_WIDTH, 640)
cap.set(cv2.CAP_PROP_FRAME_HEIGHT, 480)

target_pos = [float(SCREEN_WIDTH // 2), float(SCREEN_HEIGHT // 2)]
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
        elif event.type == pygame.KEYDOWN and event.key == pygame.K_r:
            # Press 'R' to recalibrate current resting position as screen center
            yaw_offset = raw_yaw
            pitch_offset = raw_pitch

    ret, frame = cap.read()
    if not ret:
        continue

    # Mirror webcam feed horizontally
    frame = cv2.flip(frame, 1)
    h, w, _ = frame.shape

    rgb_frame = cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)
    mp_image = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb_frame)
    detection_result = detector.detect(mp_image)

    raw_yaw, raw_pitch = 0.0, 0.0

    if detection_result.face_landmarks:
        landmarks = detection_result.face_landmarks[0]

        # Extract 2D image points from landmarks
        image_points = np.array([
            [landmarks[idx].x * w, landmarks[idx].y * h]
            for idx in FACE_3D_INDICES
        ], dtype=np.float64)

        # Camera intrinsic matrix estimation
        focal_length = w
        center = (w / 2, h / 2)
        camera_matrix = np.array([
            [focal_length, 0, center[0]],
            [0, focal_length, center[1]],
            [0, 0, 1]
        ], dtype=np.float64)

        dist_coeffs = np.zeros((4, 1), dtype=np.float64)  # Assuming no lens distortion

        # Solve Perspective-n-Point to calculate 3D head pose orientation
        success, rvec, tvec = cv2.solvePnP(
            MODEL_POINTS_3D,
            image_points,
            camera_matrix,
            dist_coeffs,
            flags=cv2.SOLVEPNP_ITERATIVE
        )

        if success:
            raw_pitch, raw_yaw, _ = get_euler_angles(rvec, tvec)

            # Apply zero-reference offsets
            rel_yaw = raw_yaw - yaw_offset
            rel_pitch = raw_pitch - pitch_offset

            # Map rotation angles to normalized [0.0, 1.0] screen space
            norm_x = np.clip((rel_yaw / (2 * MAX_YAW_DEG)) + 0.5, 0.0, 1.0)
            norm_y = np.clip((rel_pitch / (2 * MAX_PITCH_DEG)) + 0.5, 0.0, 1.0)

            goal_x = norm_x * SCREEN_WIDTH
            goal_y = norm_y * SCREEN_HEIGHT

            # Smooth target motion
            target_pos[0] += (goal_x - target_pos[0]) * SMOOTH_FACTOR
            target_pos[1] += (goal_y - target_pos[1]) * SMOOTH_FACTOR

            # Draw nose direction vector on OpenCV frame for visual debugging
            nose_2d = tuple(image_points[0].astype(int))
            pnp_point, _ = cv2.projectPoints(
                np.array([(0.0, 0.0, 500.0)]), rvec, tvec, camera_matrix, dist_coeffs
            )
            p1 = nose_2d
            p2 = (int(pnp_point[0][0][0]), int(pnp_point[0][0][1]))
            cv2.line(rgb_frame, p1, p2, (255, 255, 0), 2)
            cv2.circle(rgb_frame, p1, 4, (0, 255, 0), -1)

    # Render video background in PyGame
    frame_surface = pygame.surfarray.make_surface(np.rot90(rgb_frame))
    frame_surface = pygame.transform.scale(frame_surface, (SCREEN_WIDTH, SCREEN_HEIGHT))
    screen.blit(frame_surface, (0, 0))

    # Render tracking cursor
    render_pt = (int(target_pos[0]), int(target_pos[1]))
    pygame.draw.circle(screen, (255, 0, 0), render_pt, 16)
    pygame.draw.circle(screen, (255, 255, 255), render_pt, 6)

    # Debug readout
    debug_str = f"Yaw: {raw_yaw:+.1f}° | Pitch: {raw_pitch:+.1f}° | Target: ({int(target_pos[0])}, {int(target_pos[1])})"
    txt_surface = FONT.render(debug_str, True, (0, 255, 0))
    screen.blit(txt_surface, (10, 10))

    reset_txt = FONT.render("Press 'R' to center resting position", True, (255, 255, 255))
    screen.blit(reset_txt, (10, 32))

    pygame.display.flip()
    clock.tick(30)

cap.release()
pygame.quit()