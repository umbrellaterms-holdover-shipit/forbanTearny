import pygame
import yaml
import sys
import random
import time
import subprocess
import numpy as np
from pathlib import Path


class ImageModel:
    """Handles memory management, shuffling, and exact delta-time tracking."""
    def __init__(self, config):
        self.config = config['images']
        self.directory = Path(self.config['directory'])
        self.exposure_ms = self.config['exposure_ms']
        self.exposure_sec = self.exposure_ms / 1000.0
        display_cfg = config['display']
        self.screen_size = (display_cfg['width'], display_cfg['height'])
        
        self.images = []
        self._load_images()
        self._shuffle_images()
        
        self.current_index = 0
        self.accumulator = 0.0
        
        self.last_time = time.perf_counter()

    def _load_images(self):
        valid_exts = {'.png', '.jpg', '.jpeg', '.bmp'}
        if not self.directory.exists():
            print(f"Warning: Directory '{self.directory}' not found.")
            self._create_fallback_image()
            return

        for file_path in self.directory.iterdir():
            if file_path.suffix.lower() in valid_exts:
                try:
                    img = pygame.image.load(str(file_path)).convert()
                    # img = pygame.transform.scale(img, self.screen_size)
                    original_width, original_height = img.get_size()
                    aspect_ratio = original_width/original_height
                    scaled_height = self.screen_size[1]//2
                    scaled_width = int(scaled_height*aspect_ratio)
                    img = pygame.transform.smoothscale(img, (scaled_width, scaled_height))
                    # bg_x = (WIDTH-scaled_width)//2
                    self.images.append(img)
                except Exception as e:
                    print(f"Failed to load {file_path}: {e}")
                    
        if not self.images:
            self._create_fallback_image()

    def _create_fallback_image(self):
        surf = pygame.Surface(self.screen_size)
        surf.fill((20, 20, 20))
        self.images.append(surf)

    def _shuffle_images(self):
        random.shuffle(self.images)

    def update(self):
        current_time = time.perf_counter()
        dt = current_time - self.last_time
        self.last_time = current_time
        
        self.accumulator += dt
        
        if self.accumulator >= self.exposure_sec:
            self.current_index += 3
            if self.current_index >= len(self.images):
                # self._shuffle_images()
                self.current_index = 0
            
            self.accumulator -= self.exposure_sec

    def get_current_images(self):
        first_index = self.current_index
        return self.images[first_index], self.images[-first_index]


class DisplayView:
    """Handles Pygame initialization and dual-color text rendering."""
    def __init__(self, config):
        pygame.init()
        display_cfg = config['display']
        self.width = display_cfg['width']
        self.height = display_cfg['height']
        
        flags = 0
        if display_cfg.get('fullscreen', False):
            flags |= pygame.FULLSCREEN
            
        self.screen = pygame.display.set_mode((self.width, self.height), flags)
        pygame.display.set_caption("hipnononono")
        
        text_cfg = config['text']
        pygame.font.init()
        self.font = pygame.font.SysFont(text_cfg['font_name'], text_cfg['font_size'])
        
        self.inner_color = tuple(text_cfg['inner_color'])
        self.outline_color = tuple(text_cfg['outline_color'])
        self.outline_thickness = text_cfg['outline_thickness']


    def get_image_x_position(self, image_surface, x_width, position="center"):
        """position: 'center', 'left', 'right'"""
        if position == "center":
            return (x_width-image_surface.get_width())//2
        elif position == 'right':
            return (x_width-image_surface.get_width())-random.randint(0, self.width)
        else:
            return 0+random.randint(0, self.width)


    def render(self, image_surfaces, text_string, image_index):
        block_size = 4*4
        grid_width = self.width // block_size
        grid_height = self.height // block_size
        random_grid = np.random.randint(0, 256,(grid_width, grid_height, 3), dtype=np.uint8)

        small_surface = pygame.surfarray.make_surface(random_grid)

        scaled_surface = pygame.transform.scale(small_surface, (self.width, self.height))
        self.screen.blit(scaled_surface, (0,0))
        # self.screen.fill((0,0,0))

        # Black out every other frame
        if True: #image_index % 2 == 0:
            draw_order = ['left', 'right']

            for i, image_surface in enumerate(image_surfaces):
                self.screen.blit(image_surface, (self.get_image_x_position(image_surface, self.width, draw_order[i]), random.randint(0, self.height//2)))
            
            if text_string:
                self._draw_outlined_text(text_string)
            
        pygame.display.flip()

    @staticmethod
    def produce_random_rgb_color():
        return tuple([random.randint(0,255) for _ in range(3)])
        
    def _draw_outlined_text(self, text):
        inner_surface = self.font.render(text, True, self.inner_color)
        outline_surface = self.font.render(text, True, self.produce_random_rgb_color())
        y_offset = random.choice([1, -1])*random.randint(0,self.height//4)
        x_offset = random.choice([1, -1])*random.randint(0,self.width//4)
        text_rect = inner_surface.get_rect(center=((self.width // 2)+x_offset, (self.height // 2)+y_offset))
        
        t = self.outline_thickness
        offsets = [
            (-t, -t), (0, -t), (t, -t),
            (-t,  0),          (t,  0),
            (-t,  t), (0,  t), (t,  t)
        ]
        
        for dx, dy in offsets:
            self.screen.blit(outline_surface, (text_rect.x + dx, text_rect.y + dy))
            
        self.screen.blit(inner_surface, text_rect)


def main():
    try:
        with open('config/hipnonono copy.yaml', 'r', encoding='utf-8') as f:
            config = yaml.safe_load(f)
    except FileNotFoundError:
        print("Config file not found at: var/hipnononono.yaml")
        sys.exit(1)

    view = DisplayView(config)
    model = ImageModel(config)
    
    
    clock = pygame.time.Clock()
    fps = config['display'].get('fps', 144) 
    
    # Text Timer Setup
    text_cfg = config['text']
    messages = text_cfg['messages']
    max_message_size = 140
    messages = [m for m in messages if len(m) <= max_message_size]
    msg_index = 0
    
    TEXT_CHANGE_EVENT = pygame.USEREVENT + 1
    pygame.time.set_timer(TEXT_CHANGE_EVENT, int(text_cfg['seconds_per_message'] * 1000))

    # Optional FFmpeg Video Recording Setup
    process = None
    output_cfg = config.get('output', {})
    if output_cfg.get('save_video', False):
        video_filename = f'hipnonono_{model.exposure_ms}ms_per_image.mp4'
        ffmpeg_cmd = [
            'ffmpeg',
            '-y',
            '-f', 'rawvideo',
            '-vcodec', 'rawvideo',
            '-s', f'{view.width}x{view.height}',
            '-pix_fmt', 'rgb24',
            '-r', str(fps),
            '-i', '-',
            '-c:v', 'libx264',
            '-preset', 'fast',
            '-pix_fmt', 'yuv420p',
            video_filename
        ] #[span_6](start_span)[span_6](end_span)
        process = subprocess.Popen(ffmpeg_cmd, stdin=subprocess.PIPE) #[span_7](start_span)[span_7](end_span)
    
    running = True
    while running:
        for event in pygame.event.get():
            if event.type == pygame.QUIT:
                running = False
            elif event.type == pygame.KEYDOWN:
                if event.key == pygame.K_ESCAPE:
                    running = False
            elif event.type == TEXT_CHANGE_EVENT:
                if msg_index %len(messages) == 0:
                    random.shuffle(messages)
                msg_index = (msg_index + 1) % len(messages)
                
        model.update()
        
        current_images = model.get_current_images()
        if True: #random.random() > 0.35:
            current_text = messages[msg_index].upper() if messages else ""
        else:
            current_text = ""
        
        view.render(current_images, current_text, model.current_index)

        # Write frame to FFmpeg if recording
        if process:
            raw_frame = pygame.image.tobytes(view.screen, "RGB") #[span_8](start_span)[span_8](end_span)
            process.stdin.write(raw_frame) #[span_9](start_span)[span_9](end_span)
        
        clock.tick(fps)
        
    # Cleanup FFmpeg process
    if process:
        process.stdin.close() #[span_10](start_span)[span_10](end_span)
        process.wait() #[span_11](start_span)[span_11](end_span)

    pygame.quit()
    sys.exit()

if __name__ == "__main__":
    main()