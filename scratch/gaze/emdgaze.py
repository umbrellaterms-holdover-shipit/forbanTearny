from __future__ import annotations
from forbantearny.config import resource_path
import math
import os
import random
import sys
from pathlib import Path
import cv2
import numpy as np
import pygame
import yaml
import mediapipe as mp
from mediapipe.tasks import python
from mediapipe.tasks.python import vision


class CombinedEMDGaze:
    # 3D facial landmark indices and standard 3D model coordinates for head pose estimation
    FACE_3D_INDICES = [1, 152, 33, 263, 61, 291]
    MODEL_POINTS_3D = np.array([
        (0.0, 0.0, 0.0),             # Nose tip
        (0.0, -330.0, -65.0),        # Chin
        (-225.0, 170.0, -135.0),     # Left eye corner
        (225.0, 170.0, -135.0),      # Right eye corner
        (-150.0, -150.0, -125.0),    # Left mouth corner
        (150.0, -150.0, -125.0)      # Right mouth corner
    ], dtype=np.float64)

    def __init__(self, config_path: str | Path = "./var/EMDRemember.yaml") -> None:
        self.config = self._load_config(config_path)

        pygame.init()

        # Display setup with fixed logical dimensions for SCALED mode
        screen_cfg = self.config.get("screen", {})
        self.width = screen_cfg.get("width", 1200)
        self.height = screen_cfg.get("height", 800)

        flags = 0
        if screen_cfg.get("fullscreen", True):
            flags |= pygame.FULLSCREEN
        if screen_cfg.get("scaled", True):
            flags |= pygame.SCALED

        # self.screen maintains logical coordinate dimensions (self.width x self.height)
        # Pygame handles monitor scaling automatically when SCALED is active
        self.screen = pygame.display.set_mode((self.width, self.height), flags)
        pygame.display.set_caption(screen_cfg.get("title", "EMD Gaze Combination"))

        # Color palette setup
        raw_colors = self.config.get("colors", {
            "bg1": [20, 20, 25],
            "text": [200, 200, 200],
            "dot": [255, 255, 255]
        })
        self.color_palette = {name: tuple(rgb) for name, rgb in raw_colors.items()}
        
        bg_seq = self.config.get("background_sequence", list(raw_colors.keys()))
        self.colors = [self.color_palette[name] for name in bg_seq if name in self.color_palette]
        if not self.colors:
            self.colors = [(20, 20, 25)]
        self.color_index = 0

        # Text setup
        text_cfg = self.config.get("text", {
            "font_name": "monospace",
            "font_size": 20,
            "color": "text",
            "y_offset": 0,
            "messages": ["EMD Gaze Tracking"],
            "seconds_per_message": 5
        })
        self.font = pygame.font.SysFont(text_cfg.get("font_name", "monospace"), text_cfg.get("font_size", 20))
        self.text_color = self.color_palette.get(text_cfg.get("color", "text"), (200, 200, 200))
        self.text_y_offset = text_cfg.get("y_offset", 0)
        self.messages = list(text_cfg.get("messages", ["EMD Gaze Tracking"]))
        self.msg_index = 0

        # Top Moving Dot Setup (Placed in the top third of logical height)
        dot_cfg = self.config.get("dot", {
            "radius": 15,
            "initial_x": self.width // 2,
            "speed": 40.0,
            "gutter": 40,
            "color": "dot"
        })
        self.top_dot_radius = dot_cfg.get("radius", 15)
        self.top_dot_x = float(dot_cfg.get("initial_x", self.width // 2))
        self.top_dot_y = float(self.height // 2)  # Middle
        self.top_dot_speed = float(dot_cfg.get("speed", 12.0))
        self.gutter = dot_cfg.get("gutter", 40)
        self.top_dot_color = self.color_palette.get(dot_cfg.get("color", "dot"), (255, 255, 255))

        # Bottom Eye-Tracking Dot Setup (Placed in the bottom third of logical height)
        self.track_dot_y = float((2 * self.height) // 3)  # Bottom 3rd
        self.track_dot_x = float(self.width // 2)
        self.track_dot_radius = 18

        # Distance line & Pop Effect Thresholds
        self.link_distance_threshold = self.config.get("link_distance_threshold", 300.0)
        self.alignment_tolerance = self.config.get("alignment_tolerance", 40.0)  # Horizontal proximity trigger
        self.aligned_last_frame = False
        self.bubbles: list[dict] = []  # Active expanding bubbles

        # MediaPipe & Camera Setup
        model_path = os.path.join(resource_path('runtime'), "face_landmarker.task")
        if not os.path.exists(model_path):
            raise FileNotFoundError(f"Missing MediaPipe landmarker model file at: {os.path.abspath(model_path)}")

        base_options = python.BaseOptions(model_asset_path=model_path)
        options = vision.FaceLandmarkerOptions(
            base_options=base_options,
            output_face_blendshapes=False,
            output_facial_transformation_matrixes=False,
            num_faces=1
        )
        self.detector = vision.FaceLandmarker.create_from_options(options)

        self.cap = cv2.VideoCapture(0)
        self.cap.set(cv2.CAP_PROP_FRAME_WIDTH, 640)
        self.cap.set(cv2.CAP_PROP_FRAME_HEIGHT, 480)

        # Yaw sensitivity parameters
        self.max_yaw_deg = 18.0
        self.yaw_offset = 0.0
        self.smooth_factor = 0.20
        self.raw_yaw = 0.0

        # Timers & FPS
        self.fps = self.config.get("fps", 60)
        seconds_per_message = text_cfg.get("seconds_per_message", 5)
        color_interval = self.config.get("timers", {}).get("color_change_interval_ms", 10000)

        self.TEXT_CHANGE_EVENT = pygame.USEREVENT + 101
        self.COLOR_CHANGE_EVENT = pygame.USEREVENT + 102
        pygame.time.set_timer(self.TEXT_CHANGE_EVENT, int(1000 * seconds_per_message))
        pygame.time.set_timer(self.COLOR_CHANGE_EVENT, color_interval)

        self.clock = pygame.time.Clock()
        self.running = True

    @staticmethod
    def _load_config(path: str | Path) -> dict:
        config_file = Path(path)
        if config_file.exists():
            with config_file.open("r", encoding="utf-8") as f:
                return yaml.safe_load(f) or {}
        return {}

    def _get_euler_angles(self, rvec: np.ndarray, tvec: np.ndarray) -> tuple[float, float, float]:
        rmat, _ = cv2.Rodrigues(rvec)
        proj_matrix = np.hstack((rmat, tvec))
        _, _, _, _, _, _, euler_angles = cv2.decomposeProjectionMatrix(proj_matrix)
        pitch, yaw, roll = euler_angles.flatten()
        return float(pitch), float(yaw), float(roll)

    def process_camera_tracking(self) -> None:
        ret, frame = self.cap.read()
        if not ret:
            return

        frame = cv2.flip(frame, 1)
        h, w, _ = frame.shape

        rgb_frame = cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)
        mp_image = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb_frame)
        detection_result = self.detector.detect(mp_image)

        if detection_result.face_landmarks:
            landmarks = detection_result.face_landmarks[0]

            image_points = np.array([
                [landmarks[idx].x * w, landmarks[idx].y * h]
                for idx in self.FACE_3D_INDICES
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
                self.MODEL_POINTS_3D,
                image_points,
                camera_matrix,
                dist_coeffs,
                flags=cv2.SOLVEPNP_ITERATIVE
            )

            if success:
                _, self.raw_yaw, _ = self._get_euler_angles(rvec, tvec)
                rel_yaw = self.raw_yaw - self.yaw_offset

                # Normalize yaw [-1, 1] and map directly to logical window space (self.width)
                norm_x = np.clip((-rel_yaw / (2 * self.max_yaw_deg)) + 0.5, 0.0, 1.0)
                goal_x = norm_x * self.width

                # Smooth targeting transition
                self.track_dot_x += (goal_x - self.track_dot_x) * self.smooth_factor

    def handle_events(self) -> None:
        for event in pygame.event.get():
            if event.type == pygame.QUIT:
                self.running = False

            elif event.type == self.TEXT_CHANGE_EVENT and self.messages:
                if self.msg_index % len(self.messages) == 0:
                    random.shuffle(self.messages)
                self.msg_index = (self.msg_index + 1) % len(self.messages)

            elif event.type == self.COLOR_CHANGE_EVENT and self.colors:
                self.color_index = (self.color_index + 1) % len(self.colors)

            elif event.type == pygame.KEYDOWN:
                if event.key == pygame.K_ESCAPE:
                    self.running = False
                elif event.key == pygame.K_r:
                    # Recenter resting head position yaw
                    self.yaw_offset = self.raw_yaw

    def update(self) -> None:
        # Process head pose gaze tracking
        self.process_camera_tracking()

        # Update autonomous horizontal bouncing dot
        self.top_dot_x += self.top_dot_speed
        if (self.top_dot_x - self.top_dot_radius <= self.gutter) or (
            self.top_dot_x + self.top_dot_radius >= self.width - self.gutter
        ):
            self.top_dot_speed *= -1

        # Check alignment state to trigger expanding bubble pop from center
        is_aligned = abs(self.top_dot_x - self.track_dot_x) <= self.alignment_tolerance
        if is_aligned and not self.aligned_last_frame:
            self.bubbles.append({
                "radius": 10.0,
                "max_radius": float(max(self.width, self.height) * 0.75),
                "speed": 18.0
            })
        self.aligned_last_frame = is_aligned

        # Advance bubble expansion effects
        for bubble in self.bubbles[:]:
            bubble["radius"] += bubble["speed"]
            if bubble["radius"] >= bubble["max_radius"]:
                self.bubbles.remove(bubble)

    def draw(self) -> None:
        self.screen.fill(self.colors[self.color_index])

        # 1. Render expanding popping bubbles centered on screen
        center_pt = (self.width // 2, self.height // 2)
        for bubble in self.bubbles:
            progress = bubble["radius"] / bubble["max_radius"]
            alpha = max(0, int(255 * (1.0 - progress)))
            if alpha > 0:
                bubble_surf = pygame.Surface((self.width, self.height), pygame.SRCALPHA)
                pygame.draw.circle(
                    bubble_surf,
                    (255, 255, 255, alpha),
                    center_pt,
                    int(bubble["radius"]),
                    width=4
                )
                self.screen.blit(bubble_surf, (0, 0))

        # 2. Render Text
        if self.messages:
            text_surface = self.font.render(
                self.messages[self.msg_index], True, self.text_color
            )
            text_rect = text_surface.get_rect(
                center=(self.width // 2, (self.height // 2) + self.text_y_offset)
            )
            self.screen.blit(text_surface, text_rect)

        top_pt = (int(self.top_dot_x), int(self.top_dot_y))
        bottom_pt = (int(self.track_dot_x), int(self.track_dot_y))

        # 3. Calculate distance & draw connecting line if within threshold
        dist = math.hypot(self.top_dot_x - self.track_dot_x, self.top_dot_y - self.track_dot_y)
        if dist <= self.link_distance_threshold:
            # Line intensity scales slightly with proximity
            pygame.draw.line(self.screen, (255, 255, 255), top_pt, bottom_pt, width=2)

        # 4. Render Top Moving Circle
        pygame.draw.circle(
            surface=self.screen,
            color=self.top_dot_color,
            center=top_pt,
            radius=self.top_dot_radius,
        )

        # 5. Render Bottom Eye-Tracking Circle
        pygame.draw.line(
            self.screen, (50, 50, 60), (0, int(self.track_dot_y)), (self.width, int(self.track_dot_y)), 1
        )
        pygame.draw.circle(self.screen, (255, 0, 0), bottom_pt, self.track_dot_radius)
        pygame.draw.circle(self.screen, (255, 255, 255), bottom_pt, 6)

        pygame.display.flip()

    def run(self) -> None:
        while self.running:
            self.handle_events()
            self.update()
            self.draw()
            self.clock.tick(self.fps)

        self.cap.release()
        pygame.quit()
        sys.exit()


if __name__ == "__main__":
    app = CombinedEMDGaze()
    app.run()
