from forbantearny.config import resource_path
import yaml
import sys
import random
import subprocess
import shutil
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont
from matplotlib import font_manager

class ImageSequenceModel:
    """Handles memory management, shuffling, and deterministic delta-time tracking."""
    def __init__(self, config):
        self.config = config['images']
        self.directory = Path(self.config['directory'])
        self.exposure_sec = self.config['exposure_ms'] / 1000.0
        
        display_cfg = config['display']
        self.screen_size = (display_cfg['width'], display_cfg['height'])
        
        self.images = []
        self._load_images()
        self._shuffle_images()
        
        self.current_index = 0
        self.accumulator = 0.0

    def _load_images(self):
        valid_exts = {'.png', '.jpg', '.jpeg', '.bmp'}
        if not self.directory.exists():
            print(f"Warning: Directory '{self.directory}' not found.")
            self._create_fallback_image()
            return

        num_files_to_load = self.config.get('num_images', 25)
        files_to_load = []
        for file_path in self.directory.iterdir():
            if file_path.suffix.lower() in valid_exts:
                files_to_load.append(file_path)
        random.shuffle(files_to_load)
        for file_path in files_to_load[:num_files_to_load]:
            try:
                with Image.open(file_path) as img:
                    img = img.convert("RGBA")
                    original_width, original_height = img.size
                    aspect_ratio = original_width / original_height
                    scaled_height = self.screen_size[1]
                    scaled_width = int(scaled_height * aspect_ratio)
                    
                    # Resize using high-quality downsampling
                    img = img.resize((scaled_width, scaled_height), Image.Resampling.LANCZOS)
                    self.images.append(img)
            except Exception as e:
                print(f"Failed to load {file_path}: {e}")
                    
        if not self.images:
            self._create_fallback_image()

    def _create_fallback_image(self):
        img = Image.new("RGBA", self.screen_size, (20, 20, 20, 255))
        self.images.append(img)

    def _shuffle_images(self):
        random.shuffle(self.images)

    def update(self, dt):
        """Advances the simulation by a fixed delta time."""
        self.accumulator += dt
        if self.accumulator >= self.exposure_sec:
            self.current_index += 1
            if self.current_index >= len(self.images):
                # self._shuffle_images()
                self.current_index = 0
            
            self.accumulator -= self.exposure_sec

    def get_current_images(self):
        first_index = self.current_index
        second_index = (first_index + 37) % len(self.images)
        third_index = (first_index + 93) % len(self.images)
        return self.images[first_index], self.images[second_index], self.images[third_index]
    
    def get_current_image(self):
        return self.images[self.current_index%len(self.images)]


class FrameRenderer:
    """Handles PIL canvas creation, image placement, and text rendering."""
    def __init__(self, config):
        display_cfg = config['display']
        self.width = display_cfg['width']
        self.height = display_cfg['height']
        
        text_cfg = config['text']
        
        # Note: PIL requires a file path (e.g., 'arial.ttf'), unlike Pygame's system font names.
        try:
            font_path = self.load_system_font(text_cfg['font_name'])
            self.font = ImageFont.truetype(font_path, text_cfg['font_size'])
        except IOError:
            print(f"Warning: Could not load font '{text_cfg['font_name']}'. Using default.")
            self.font = ImageFont.load_default()
            
        self.inner_color = tuple(text_cfg['inner_color'])
        self.outline_thickness = text_cfg['outline_thickness']

    @staticmethod
    def load_system_font(font_name):
        font_properties = font_manager.FontProperties(family=font_name)
        font_path = font_manager.findfont(font_properties)
        return Path(font_path)

    def get_image_x_position(self, image_width, position="center"):
        if position == "center":
            return (self.width - image_width) // 2
        elif position == 'right':
            return (self.width - image_width)
        else:
            return 0

    @staticmethod
    def produce_random_rgb_color():
        return tuple(random.randint(0, 255) for _ in range(3))

    def render(self, image_surface, text_string, output_path):
        canvas = Image.new("RGB", (self.width, self.height), (55, 55, 55))
        
        draw_order = ['left', 'right']
        random.shuffle(draw_order)

        # Draw left/right (Replicating the original logic exactly)
        # for i, img in enumerate(image_surfaces[:1]):
        #     pos_x = self.get_image_x_position(img.width, draw_order[i])
        #     canvas.paste(img, (pos_x, 0), img if img.mode == 'RGBA' else None)
            
        # Draw center on top
        center_img = image_surface
        pos_x_center = self.get_image_x_position(center_img.width, 'center')
        canvas.paste(center_img, (pos_x_center, 0), center_img if center_img.mode == 'RGBA' else None)
        
        # Render text utilizing PIL's native stroke features
        if text_string:
            draw = ImageDraw.Draw(canvas)
            outline_color = self.produce_random_rgb_color()
            y_offset = 259
            
            bbox = draw.textbbox((0, 0), text_string, font=self.font)
            text_width = bbox[2] - bbox[0]
            text_height = bbox[3] - bbox[1]
            
            text_x = (self.width - text_width) // 2
            text_y = (self.height // 2) + y_offset - (text_height // 2)

            draw.text(
                (text_x, text_y), 
                text_string, 
                font=self.font, 
                fill=self.inner_color,
                stroke_width=self.outline_thickness,
                stroke_fill=outline_color
            )
            
        canvas.save(output_path, format="PNG")


class VideoCompiler:
    """Manages the FFmpeg command execution for stitching frames."""
    @staticmethod
    def compile(fps, frames_dir, output_filename, num_loops=25):
        print(f"Stitching frames into {output_filename} at {fps} FPS...")
        ffmpeg_cmd = [
            'ffmpeg',
            '-y',
            '-framerate', str(fps),
            '-stream_loop', str(num_loops),
            '-i', f'{frames_dir}/frame_%05d.png',
            '-c:v', 'libx264',
            '-preset', 'fast',
            '-pix_fmt', 'yuv420p',
            output_filename
        ]
        
        try:
            subprocess.run(ffmpeg_cmd, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.STDOUT)
        except subprocess.CalledProcessError as e:
            print(f"FFmpeg failed: {e}")
            sys.exit(1)


def main():
    config_path = (resource_path('runtime') / 'hipnonono.yaml')
    if not config_path.exists():
        print(f"Config file not found at: {config_path}")
        sys.exit(1)

    with open(config_path, 'r', encoding='utf-8') as f:
        config = yaml.safe_load(f)

    model = ImageSequenceModel(config)
    renderer = FrameRenderer(config)
    
    fps = config['display'].get('fps', 144) 
    dt = fps
    
    text_cfg = config['text']
    max_message_size = 14
    messages = [m for m in text_cfg['messages'] if len(m) <= max_message_size]
    random.shuffle(messages)
    messages = messages[:10]
    frames_per_message = 1 #int(text_cfg['seconds_per_message'] * fps)
    seconds_per_image = config['images']['exposure_ms'] / 1000.0
    fps = 1/seconds_per_image
    num_loops = 25
    
    # Ensure temporary directory is clean
    frames_dir = Path("temp_frames")
    if frames_dir.exists():
        shutil.rmtree(frames_dir)
    frames_dir.mkdir(parents=True)

    frame_count = 0
    total_frames = len(messages) * frames_per_message
    
    print(f"Rendering {total_frames} frames to disk...")
    
    # Process each message consecutively without looping
    for i, msg in enumerate(messages):
        current_msg = msg.upper()
        
        model.current_index = i
        current_images = model.get_current_image()
        
        # Maintain the original 35% empty/65% text display ratio per frame
        if True: #random.random() > 0.35:
            display_text = current_msg 
        else:
            display_text = ""
            
        frame_path = frames_dir / f"frame_{frame_count:05d}.png"
        renderer.render(current_images, display_text, frame_path)
        
        frame_count += 1
        if frame_count % 100 == 0:
            print(f"Rendered {frame_count}/{total_frames} frames")

    # Generate final video file
    output_cfg = config.get('output', {})
    video_filename = output_cfg.get('video_filename', 'output.mp4')
    
    VideoCompiler.compile(fps, frames_dir, video_filename, num_loops=num_loops)

    print("Cleaning up temporary frame directory...")
    shutil.rmtree(frames_dir)
    print("Done!")

if __name__ == "__main__":
    main()
