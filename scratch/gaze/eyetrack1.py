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
    raise FileNotFoundError(
        f"Missing model file at {MODEL_PATH}. "
        "Place face_landmarker.task in var/ before running."
    )

# Initialize PyGame
pygame.init()
SCREEN_WIDTH, SCREEN_HEIGHT = 800, 600
screen = pygame.display.set_mode((SCREEN_WIDTH, SCREEN_HEIGHT))
pygame.display.set_caption("Eye Tracking (MediaPipe Tasks)")
clock = pygame.time.Clock()

# Configure Face Landmarker task
base_options = python.BaseOptions(model_asset_path=MODEL_PATH)
options = vision.FaceLandmarkerOptions(
    base_options=base_options,
    output_face_blendshapes=False,
    output_facial_transformation_matrixes=False,
    num_faces=1
)
detector = vision.FaceLandmarker.create_from_options(options)

# Left iris landmark indices in the 478-landmark mesh
LEFT_IRIS = [474, 475, 476, 477]

cap = cv2.VideoCapture(0)
cap.set(cv2.CAP_PROP_FRAME_WIDTH, 640)
cap.set(cv2.CAP_PROP_FRAME_HEIGHT, 480)

target_pos = [SCREEN_WIDTH // 2, SCREEN_HEIGHT // 2]
running = True

while running:
    for event in pygame.event.get():
        if event.type == pygame.QUIT or (event.type == pygame.KEYDOWN and event.key == pygame.K_ESCAPE):
            running = False

    ret, frame = cap.read()
    if not ret:
        continue

    # Mirror video feed
    frame = cv2.flip(frame, 1)
    h, w, _ = frame.shape

    # Prepare image for MediaPipe
    rgb_frame = cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)
    mp_image = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb_frame)

    # Detect landmarks
    detection_result = detector.detect(mp_image)

    if detection_result.face_landmarks:
        landmarks = detection_result.face_landmarks[0]

        # Extract left iris coordinates and compute mean center
        iris_pts = np.array([[landmarks[i].x * w, landmarks[i].y * h] for i in LEFT_IRIS])
        pupil_x, pupil_y = iris_pts.mean(axis=0)

        # Draw green tracking point directly on RGB frame
        cv2.circle(rgb_frame, (int(pupil_x), int(pupil_y)), 3, (0, 255, 0), -1)

        # Map normalized pupil location (0.0 to 1.0) to screen size
        target_pos[0] = int((pupil_x / w) * SCREEN_WIDTH)
        target_pos[1] = int((pupil_y / h) * SCREEN_HEIGHT)

    # Convert RGB frame into a PyGame surface
    frame_surface = pygame.surfarray.make_surface(np.rot90(rgb_frame))
    frame_surface = pygame.transform.scale(frame_surface, (SCREEN_WIDTH, SCREEN_HEIGHT))

    # Render background feed and target marker
    screen.blit(frame_surface, (0, 0))
    pygame.draw.circle(screen, (255, 0, 0), target_pos, 15)
    pygame.draw.circle(screen, (255, 255, 255), target_pos, 5)

    pygame.display.flip()
    clock.tick(30)

cap.release()
pygame.quit()