from forbantearny.config import resource_path
import pygame
import sys
import math
import json
import os
import time
from typing import Tuple
import random

CONFIG = {
    "display": {
        "width": 1920,
        "height": 1080,
        "fullscreen": True,
        "fps": 60,
        "visual_scale": 100  
    },
    "ipc": {
        "config_path": str(resource_path('runtime') / 'oscillators.json'),
        "write_interval": 0.1 
    },
    "nodes": [
        {
            "id": f"node{x}",
            "xy": (random.randint(300, 1500), random.randint(400, 600)),
            "self_amplitude": 0.1,
            "frequency": random.randint(65, 1100),   
            "orbit_speed": random.random(),
            "radius": random.randint(0, 3)+random.random(),  
        }
        for x in range(random.randint(3, 1100))
    ]
}

# Normalize amplitudes to a maximum combined amplitude of 0.6
max_amplitude = 0.2

total_amplitude = sum(
    abs(node["self_amplitude"])
    for node in CONFIG["nodes"]
)

if total_amplitude > max_amplitude:
    scale = max_amplitude / total_amplitude

    for node in CONFIG["nodes"]:
        node["self_amplitude"] *= scale


sample_nodes = [
        {
            "id": "center",
            "xy": (980, 540),
            "self_amplitude": random.random(),
            "frequency": 200,   
            "orbit_speed": 2,
            "radius": 3,  
        },
        {
            "id": "left",
            "xy": (400, 540),
            "self_amplitude": random.random(),
            "frequency": 300,   
            "orbit_speed": 1,
            "radius": 1,  
        },
        {
            "id": "right",
            "xy": (1400, 540),
            "self_amplitude": random.random(),
            "frequency": 400,   
            "orbit_speed": 2.4,
            "radius": 2,  
        }
    ]

class IPCWriter:
    """Handles thread-safe atomic file writing to prevent JSONDecodeErrors in external watchers."""
    def __init__(self, config_path, write_interval):
        self.config_path = config_path
        self.lock_path = config_path + ".lock"
        self.write_interval = write_interval
        self.last_write = 0.0

        os.makedirs(os.path.dirname(self.config_path), exist_ok=True)

    def write_state(self, nodes):
        current_time = time.time()
        if current_time - self.last_write < self.write_interval:
            return

        payload = []
        random.shuffle(nodes)
        for node in nodes:
            payload.append({
                "id": node.id,
                "frequency": node.frequency,
                "balance": node.current_lr_balance,
                "amplitude": node.current_perceived_amplitude
            })

        temp_path = self.config_path + ".tmp"
        
        try:
            # Write to a temporary file first
            with open(temp_path, "w") as f:
                json.dump(payload, f)
                f.flush()
                os.fsync(f.fileno()) 

            # Establish lock for the watcher
            with open(self.lock_path, "w") as lock:
                lock.write("LOCKED")
            
            # Atomic replace guarantees the watcher never reads a half-written file
            try:
                os.replace(temp_path, self.config_path)
            except PermissionError:
                # If gensound is currently holding the file open on Windows, replace fails.
                # Safe to pass; it will try again next frame.
                pass 
                
        finally:
            if os.path.exists(self.lock_path):
                os.remove(self.lock_path)
            if os.path.exists(temp_path):
                os.remove(temp_path)

        self.last_write = current_time

class DisplayView:
    def __init__(self, config):
        pygame.init()
        display_cfg = config['display']
        self.width = display_cfg['width']
        self.height = display_cfg['height']
        self.scale = display_cfg.get('visual_scale', 50)
        self.flash = True
        
        flags = 0
        if display_cfg.get('fullscreen', False):
            flags |= pygame.FULLSCREEN
            
        self.screen = pygame.display.set_mode((self.width, self.height), flags)
        pygame.display.set_caption("crystalrectangle")

    def render(self, nodes):
        self.screen.fill((0, 0, 0))
        
        if self.flash:
            for node in nodes:
                node.draw(self.screen, self.scale)
            
        pygame.display.flip()
        # self.flash = not self.flash

class NormalizedPosition:
    def __init__(self, xy: Tuple[float, float], max_xy: Tuple[float, float], min_xy: Tuple[float, float] = (0, 0)):
        self.absolute_x, self.absolute_y = xy
        self.max_x, self.max_y = max_xy
        self.min_x, self.min_y = min_xy

    @staticmethod
    def normalize(absolute_v, min_v, max_v):
        if max_v == min_v: return 0.0
        return (absolute_v - min_v) / (max_v - min_v)
    
    @staticmethod
    def denormalize(norm_v, min_v, max_v):
        return min_v + norm_v * (max_v - min_v)
    
    @property
    def normalized_x(self):
        return self.normalize(self.absolute_x, self.min_x, self.max_x)
    
    @property
    def normalized_y(self):
        return self.normalize(self.absolute_y, self.min_y, self.max_y)    

    def current(self):
        return self.normalized_x, self.normalized_y

class DoubleCircle:
    def __init__(self, node_id: str, normalized_position: NormalizedPosition, self_amplitude=1.0, frequency=1.0, orbit_speed=1.0, radius=1.0):
        self.id = node_id
        self.pos = normalized_position
        self.self_amplitude = self_amplitude
        self.frequency = frequency
        self.orbit_speed = orbit_speed
        self.radius = radius
        
        self.c2_angle = 0.0
        self.dot_angle = 0.0
        
        self.current_c2_x = self.pos.absolute_x
        self.current_c2_y = self.pos.absolute_y
        self.current_perceived_amplitude = self_amplitude
        self.current_lr_balance = self.pos.normalized_x

    def update(self, dt, scale):
        self.c2_angle += self.orbit_speed * dt
        # self.c2_angle += self.frequency * dt
        
        self.dot_angle += self.orbit_speed * dt
        # self.dot_angle += self.frequency * dt
        
        c1_x = self.pos.absolute_x
        c1_y = self.pos.absolute_y
        c1_r = self.radius * scale
        
        self.current_c2_x = c1_x + c1_r * math.cos(self.c2_angle)
        self.current_c2_y = c1_y + c1_r * math.sin(self.c2_angle)
        
        screen_height = self.pos.max_y
        normalized_y = max(0.0, self.current_c2_y / screen_height)
        
        self.current_perceived_amplitude = self.self_amplitude * (normalized_y ** 2)
        self.current_lr_balance = NormalizedPosition.normalize(self.current_c2_x, self.pos.min_x, self.pos.max_x)

    def draw(self, surface, scale):
        c1_x = self.pos.absolute_x
        c1_y = self.pos.absolute_y
        c1_r = self.radius * scale
        

        pygame.draw.circle(surface, (100, 100, 100), (int(c1_x), int(c1_y)), max(1, int(c1_r)), 1)

        c2_r = self.current_perceived_amplitude * scale
        pygame.draw.circle(surface, (200, 200, 200), (int(self.current_c2_x), int(self.current_c2_y)), max(1, int(c2_r)), 1)

        dot_x = self.current_c2_x + c2_r * math.cos(self.dot_angle)
        dot_y = self.current_c2_y + c2_r * math.sin(self.dot_angle)

        pygame.draw.circle(surface, (255, 100, 100), (int(dot_x), int(dot_y)), 6)


def main():
    view = DisplayView(CONFIG)
    clock = pygame.time.Clock()
    screen_bounds = (view.width//4, view.height//4)
    
    ipc_writer = IPCWriter(CONFIG["ipc"]["config_path"], CONFIG["ipc"]["write_interval"])

    nodes = []
    for node_cfg in CONFIG["nodes"]:
        pos = NormalizedPosition(node_cfg["xy"], max_xy=screen_bounds)
        node = DoubleCircle(
            node_id=node_cfg["id"],
            normalized_position=pos,
            self_amplitude=node_cfg["self_amplitude"],
            frequency=node_cfg["frequency"],
            orbit_speed=node_cfg["orbit_speed"],
            radius=node_cfg['radius']
        )
        nodes.append(node)

    running = True
    while running:
        dt = clock.tick(CONFIG["display"]["fps"]) / 1000.0

        for event in pygame.event.get():
            if event.type == pygame.QUIT:
                running = False
            elif event.type == pygame.KEYDOWN:
                if event.key == pygame.K_ESCAPE:
                    running = False
        
        for node in nodes:
            node.update(dt, view.scale)

        ipc_writer.write_state(nodes)

        view.render(nodes)

    pygame.quit()
    sys.exit()

if __name__ == "__main__":
    main()
