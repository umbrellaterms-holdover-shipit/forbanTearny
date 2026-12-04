from forbantearny.config import resource_path
import sys
import os
import json
import time
import random
import subprocess
import numpy as np
import pygame
from pprint import pprint

if __package__:
    from . import crystalrectangle
else:
    import crystalrectangle

# from waves.chaos.keflex import get_keflex

# random = get_keflex()
# print("Randomness Provided By:", random.name)
import random

# --- Configuration & Setup ---
WIDTH, HEIGHT = 1280, 720
FPS = 6

CONFIG_PATH = str(resource_path('runtime') / 'oscillators.json')
LOCK_PATH = CONFIG_PATH + ".lock"

OSCILLATOR_CONFIGS = [
    {"id": "osc_1", "freq": 120.0, "white_cp_count": 3, "trans_cp_count": 1, "color": (230, 70, 70)},
    {"id": "osc_2", "freq": 44.44, "white_cp_count": 4, "trans_cp_count": 2, "color": (70, 130, 240)},
    {"id": "osc_3", "freq": 213.3, "white_cp_count": 5, "trans_cp_count": 1, "color": (240, 210, 60)},
    {"id": "osc_4", "freq": 139.7, "white_cp_count": 7, "trans_cp_count": 1, "color": (70, 210, 110)}
]

pprint(OSCILLATOR_CONFIGS)

def evaluate_de_casteljau(points: list, t: float) -> tuple:
    """Evaluates a Bezier curve at parameter t (0.0 to 1.0)."""
    curr = points
    while len(curr) > 1:
        curr = [
            (
                (1 - t) * curr[j][0] + t * curr[j + 1][0],
                (1 - t) * curr[j][1] + t * curr[j + 1][1]
            )
            for j in range(len(curr) - 1)
        ]
    return curr[0]

def generate_bezier_path(control_points: list, steps: int = 100) -> list:
    """Generates discrete (x, y) coordinates for rendering."""
    return [evaluate_de_casteljau(control_points, s / steps) for s in range(steps + 1)]

def generate_white_line_points(cp_count: int, width: int, height: int) -> list:
    """Generates control points spaced along X with random Y positions."""
    points = []
    x_step = width / max(1, cp_count - 1)
    for i in range(cp_count):
        x = i * x_step
        y = random.randint(50, height - 50)
        points.append((x, y))
    return points

def generate_transition_control_points(start_pt: tuple, end_pt: tuple, inner_cp_count: int, width: int, height: int) -> list:
    """Generates transition line connecting last frame's end to next frame's start."""
    points = [start_pt]
    x_step = width / (inner_cp_count + 1)
    for i in range(1, inner_cp_count + 1):
        x = i * x_step
        y = random.randint(50, height - 50)
        points.append((x, y))
    points.append(end_pt)
    return points

def write_ipc_config(data_structure: list):
    """Writes oscillator payload safely via atomic lock file."""
    try:
        with open(LOCK_PATH, "w") as lock:
            lock.write("LOCKED")
        with open(CONFIG_PATH, "w") as f:
            json.dump(data_structure, f)
    finally:
        if os.path.exists(LOCK_PATH):
            os.remove(LOCK_PATH)

def main():
    # Clean old lock/config files before starting
    for p in [CONFIG_PATH, LOCK_PATH]:
        if os.path.exists(p):
            os.remove(p)

    # # Spawn gensound7 as an independent subprocess
    # audio_process = subprocess.Popen([sys.executable, "gensound7.py"])

    config = {
        "display": {
            "width": WIDTH,
            "height": HEIGHT,
            "fullscreen": False
        }
    }
    view = crystalrectangle.DisplayView(config)
    clock = pygame.time.Clock()

    current_white_cps = [
        generate_white_line_points(cfg["white_cp_count"], WIDTH, HEIGHT)
        for cfg in OSCILLATOR_CONFIGS
    ]

    running = True
    while running:
        for event in pygame.event.get():
            if event.type == pygame.QUIT:
                running = False
            elif event.type == pygame.KEYDOWN and event.key == pygame.K_ESCAPE:
                running = False

        next_white_cps = [
            generate_white_line_points(cfg["white_cp_count"], WIDTH, HEIGHT)
            for cfg in OSCILLATOR_CONFIGS
        ]

        transition_cps_list = []
        transition_curves = []
        white_curves = []

        for i, cfg in enumerate(OSCILLATOR_CONFIGS):
            prev_end = current_white_cps[i][-1]
            curr_start = next_white_cps[i][0]

            trans_cps = generate_transition_control_points(
                prev_end, curr_start, cfg["trans_cp_count"], WIDTH, HEIGHT
            )
            transition_cps_list.append(trans_cps)
            
            transition_curves.append(generate_bezier_path(trans_cps, steps=100))
            white_curves.append(generate_bezier_path(next_white_cps[i], steps=100))

        # --- Graphics ---
        view.screen.fill((10, 10, 12))

        # Draw colored background transition lines
        for i, cfg in enumerate(OSCILLATOR_CONFIGS):
            pygame.draw.aalines(view.screen, cfg["color"], False, transition_curves[i], 2)
            for pt in transition_cps_list[i]:
                pygame.draw.circle(view.screen, cfg["color"], (int(pt[0]), int(pt[1])), 4)

        # Draw main white lines
        for i in range(len(OSCILLATOR_CONFIGS)):
            pygame.draw.aalines(view.screen, (255, 255, 255), False, white_curves[i], 3)
            for pt in next_white_cps[i]:
                pygame.draw.circle(view.screen, (255, 255, 255), (int(pt[0]), int(pt[1])), 5)

        pygame.display.flip()

        # --- Calculate Amplitudes & Normalize ---
        raw_amps = []
        for i in range(len(OSCILLATOR_CONFIGS)):
            trans_cps = transition_cps_list[i]
            # Mean Y-position of the transition curve mapped to amplitude (0.0 bottom -> 1.0 top)
            y_samples = [evaluate_de_casteljau(trans_cps, t)[1] for t in np.linspace(0.0, 1.0, 20)]
            mean_y = float(np.mean(y_samples))
            amp = max(0.0, min(1.0, 1.0 - (mean_y / HEIGHT)))
            raw_amps.append(amp)

        total_amp = sum(raw_amps)
        norm_factor = max(total_amp, 1.0)
        normalized_amps = [a / norm_factor for a in raw_amps]

        # --- IPC Payload Update ---
        
        ipc_payload = [
            {
                "id": cfg["id"],
                "frequency": cfg["freq"],
                "balance": 0.5,
                "amplitude": normalized_amps[i] if random.random() > random.random() else 0
            }
            for i, cfg in enumerate(OSCILLATOR_CONFIGS)
        ]


        write_ipc_config(ipc_payload)

        current_white_cps = next_white_cps
        clock.tick(FPS)


    for p in [CONFIG_PATH, LOCK_PATH]:
        if os.path.exists(p):
            os.remove(p)

    pygame.quit()
    sys.exit()

if __name__ == "__main__":
    main()
