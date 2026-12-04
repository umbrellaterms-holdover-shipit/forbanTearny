from __future__ import annotations
import random
import sys
from pathlib import Path
import pygame
import yaml


class EMDRemember:
    def __init__(self, config_path: str | Path = "./config/EMDRemember.yaml") -> None:
        self.config = self._load_config(config_path)

        pygame.init()

        # Screen Setup
        screen_cfg = self.config["screen"]
        self.width = screen_cfg["width"]
        self.height = screen_cfg["height"]

        flags = 0
        if screen_cfg.get("fullscreen", True):
            flags |= pygame.FULLSCREEN
        if screen_cfg.get("scaled", True):
            flags |= pygame.SCALED

        self.screen = pygame.display.set_mode((self.width, self.height), flags)
        pygame.display.set_caption(screen_cfg.get("title", "EMDRemember"))

        # Color Palette & Sequence Resolution
        raw_colors = self.config["colors"]
        self.color_palette = {name: tuple(rgb) for name, rgb in raw_colors.items()}
        self.colors = [
            self.color_palette[name]
            for name in self.config["background_sequence"]
        ]
        self.color_index = 0

        # Text Setup
        text_cfg = self.config["text"]
        self.font = pygame.font.SysFont(text_cfg["font_name"], text_cfg["font_size"])
        self.text_color = self.color_palette[text_cfg["color"]]
        self.text_y_offset = text_cfg.get("y_offset", -80)
        self.messages = list(text_cfg["messages"])
        self.msg_index = 0

        # Dot Setup
        dot_cfg = self.config["dot"]
        self.dot_radius = dot_cfg["radius"]
        self.dot_x = float(dot_cfg["initial_x"])
        self.dot_y = self.height // 2
        self.dot_speed = float(dot_cfg["speed"])
        self.gutter = dot_cfg["gutter"]
        self.dot_color = self.color_palette[dot_cfg["color"]]

        # Timers & FPS
        self.fps = self.config.get("fps", 60)
        seconds_per_message = text_cfg["seconds_per_message"]

        self.TEXT_CHANGE_EVENT = pygame.USEREVENT + 101
        self.COLOR_CHANGE_EVENT = pygame.USEREVENT + 102
        pygame.time.set_timer(
            self.TEXT_CHANGE_EVENT, int(1000 * seconds_per_message)
        )
        pygame.time.set_timer(
            self.COLOR_CHANGE_EVENT, self.config["timers"]["color_change_interval_ms"]
        )

        self.clock = pygame.time.Clock()
        self.running = True

    @staticmethod
    def _load_config(path: str | Path) -> dict:
        config_file = Path(path)
        if not config_file.exists():
            raise FileNotFoundError(f"Config file not found at: {config_file.resolve()}")
        with config_file.open("r", encoding="utf-8") as f:
            return yaml.safe_load(f)

    def handle_events(self) -> None:
        for event in pygame.event.get():
            if event.type == pygame.QUIT:
                self.running = False
            elif event.type == self.TEXT_CHANGE_EVENT:
                if self.msg_index % len(self.messages) == 0:
                    random.shuffle(self.messages)
                self.msg_index = (self.msg_index + 1) % len(self.messages)
                
            elif event.type == self.COLOR_CHANGE_EVENT:
                self.color_index = (self.color_index + 1) % len(self.colors)
            elif event.type == pygame.KEYDOWN:
                if event.key == pygame.K_ESCAPE:
                    self.running = False

    def update(self) -> None:
        self.dot_x += self.dot_speed
        if (self.dot_x - self.dot_radius <= self.gutter) or (
            self.dot_x + self.dot_radius >= self.width - self.gutter
        ):
            self.dot_speed *= -1

    def draw(self) -> None:
        self.screen.fill(self.colors[self.color_index])

        # Text rendering
        text_surface = self.font.render(
            self.messages[self.msg_index], True, self.text_color
        )
        text_rect = text_surface.get_rect(
            center=(self.width // 2, (self.height // 2) + self.text_y_offset)
        )
        self.screen.blit(text_surface, text_rect)

        # Dot rendering
        dot_center = (int(self.dot_x), int(self.dot_y))
        pygame.draw.circle(
            surface=self.screen,
            color=self.dot_color,
            center=dot_center,
            radius=self.dot_radius,
        )

        pygame.display.flip()

    def run(self) -> None:
        while self.running:
            self.handle_events()
            self.update()
            self.draw()
            self.clock.tick(self.fps)

        pygame.quit()
        sys.exit()


if __name__ == "__main__":
    app = EMDRemember()
    app.run()