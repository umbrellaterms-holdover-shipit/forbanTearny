from forbantearny.config import resource_path
import pygame
import pyaudio
import numpy as np
import yaml
import sys
from collections import deque

# --- UI COMPONENTS ---

class Slider:
    """A lightweight interactive slider for PyGame."""
    def __init__(self, x, y, w, h, min_val, max_val, start_val, label):
        self.rect = pygame.Rect(x, y, w, h)
        self.min_val = min_val
        self.max_val = max_val
        self.val = float(start_val)
        self.label = label
        self.dragging = False

    def handle_event(self, event):
        if event.type == pygame.MOUSEBUTTONDOWN:
            if event.button == 1 and self.rect.collidepoint(event.pos):
                self.dragging = True
                self.update_val(event.pos[0])
                return True
        elif event.type == pygame.MOUSEBUTTONUP:
            if event.button == 1:
                self.dragging = False
        elif event.type == pygame.MOUSEMOTION:
            if self.dragging:
                self.update_val(event.pos[0])
                return True
        return False

    def update_val(self, mouse_x):
        rel_x = max(0, min(mouse_x - self.rect.x, self.rect.width))
        pct = rel_x / self.rect.width
        self.val = self.min_val + pct * (self.max_val - self.min_val)

    def draw(self, surface, font):
        pygame.draw.rect(surface, (100, 100, 100), self.rect)
        pct = (self.val - self.min_val) / (self.max_val - self.min_val)
        fill_rect = pygame.Rect(self.rect.x, self.rect.y, int(self.rect.width * pct), self.rect.height)
        pygame.draw.rect(surface, (150, 200, 255), fill_rect)
        pygame.draw.rect(surface, (200, 200, 200), self.rect, 2)
        
        text_surf = font.render(f"{self.label}: {int(self.val)}", True, (255, 255, 255))
        surface.blit(text_surf, (self.rect.x, self.rect.y - 20))


# --- CORE PIPELINE ---

class AudioStream:
    """Handles the raw data ingestion via PyAudio."""
    def __init__(self, config):
        self.config = config['audio']
        self.p = pyaudio.PyAudio()
        self.stream = self.p.open(
            format=pyaudio.paInt16,
            channels=self.config['channels'],
            rate=self.config['rate'],
            input=True,
            frames_per_buffer=self.config['chunk'],
            input_device_index=1
        )

    def read_chunk(self):
        try:
            raw_data = self.stream.read(self.config['chunk'], exception_on_overflow=False)
            return np.frombuffer(raw_data, dtype=np.int16)
        except Exception:
            return np.zeros(self.config['chunk'])

    def close(self):
        self.stream.stop_stream()
        self.stream.close()
        self.p.terminate()


class SignalModel:
    """Handles the mathematical transformations and telemetry history."""
    def __init__(self, config):
        self.chunk = config['audio']['chunk']
        self.rate = config['audio']['rate']
        self.history_len = config['telemetry']['history_length']
        
        self.amplitude_history = deque(maxlen=self.history_len)
        self.amp_std_history = deque(maxlen=self.history_len)
        self.pitch_history = deque(maxlen=self.history_len)
        self.pitch_std_history = deque(maxlen=self.history_len)
        self.timbre_trajectory = deque(maxlen=self.history_len)

    def resize_history(self, new_len):
        if new_len == self.history_len: return
        self.history_len = new_len
        self.amplitude_history = deque(self.amplitude_history, maxlen=new_len)
        self.amp_std_history = deque(self.amp_std_history, maxlen=new_len)
        self.pitch_history = deque(self.pitch_history, maxlen=new_len)
        self.pitch_std_history = deque(self.pitch_std_history, maxlen=new_len)
        self.timbre_trajectory = deque(self.timbre_trajectory, maxlen=new_len)

    def process(self, audio_data):
        rms_amplitude = np.sqrt(np.mean(audio_data.astype(np.float32)**2))
        self.amplitude_history.append(rms_amplitude)
        amp_std = np.std(self.amplitude_history) if len(self.amplitude_history) > 1 else 0
        self.amp_std_history.append(amp_std)

        windowed = audio_data * np.hamming(len(audio_data))
        fft_complex = np.fft.rfft(windowed)
        fft_mag = np.abs(fft_complex)
        
        f_ratio = self.rate / self.chunk
        # Skip bin 0 to avoid pegging to DC offset (0 Hz)
        fundamental_bin = np.argmax(fft_mag[1:]) + 1 if len(fft_mag) > 1 else 0
        pitch = fundamental_bin * f_ratio
        
        self.pitch_history.append(pitch)
        pitch_std = np.std(self.pitch_history) if len(self.pitch_history) > 1 else 0
        self.pitch_std_history.append(pitch_std)

        self.timbre_trajectory.append((pitch, rms_amplitude))

        harmonics = []
        if fundamental_bin > 0:
            for n in range(1, 9):
                h_bin = fundamental_bin * n
                harmonics.append(fft_mag[h_bin] if h_bin < len(fft_mag) else 0)
        
        return {
            'amplitude': rms_amplitude,
            'pitch': pitch,
            'fft_mag': fft_mag,
            'harmonics': harmonics
        }


class DashboardView:
    def __init__(self, config):
        pygame.init()
        self.width = config['display']['width']
        self.height = config['display']['height']
        self.screen = pygame.display.set_mode((self.width, self.height))
        pygame.display.set_caption("Wavelet Telemetry Workbench")
        self.clock = pygame.time.Clock()
        
        pygame.font.init()
        self.font = pygame.font.SysFont('consolas', 14)
        self.title_font = pygame.font.SysFont('consolas', 18, bold=True)
        
        # Initialize UI Sliders
        self.sliders = {
            'target': Slider(50, 520, 200, 15, 100, 1000, config['telemetry']['target_pitch'], "Target Pitch"),
            'history': Slider(50, 580, 200, 15, 10, 500, config['telemetry']['history_length'], "Window Size")
        }

    def draw_text(self, surface, text, pos, font, color=(200, 200, 200)):
        surface.blit(font.render(text, True, color), pos)

    def draw_telemetry_line(self, surface, data_deque, rect, title, color=(0, 255, 100)):
        pygame.draw.rect(surface, (50, 50, 50), rect, 1)
        self.draw_text(surface, title, (rect.x, rect.y - 25), self.title_font)
        
        if len(data_deque) < 2: return
            
        points = []
        max_val = max(data_deque) if max(data_deque) > 0 else 1.0
        x_step = rect.width / (len(data_deque) - 1)
        
        for i, val in enumerate(data_deque):
            x = rect.x + (i * x_step)
            y = rect.y + rect.height - float((val / max_val) * rect.height)
            points.append((float(x), float(y)))
            
        if len(points) >= 2:
            pygame.draw.lines(surface, color, False, points, 2)

    def draw_timbre_plot(self, surface, trajectory, rect, title):
        """2D Phase Space: Pitch vs Amplitude with color gradient for time."""
        pygame.draw.rect(surface, (50, 50, 50), rect, 1)
        self.draw_text(surface, title, (rect.x, rect.y - 25), self.title_font)
        
        if len(trajectory) < 2: return
            
        pitches, amps = [p[0] for p in trajectory], [p[1] for p in trajectory]
        min_p, max_p = min(pitches), max(pitches)
        min_a, max_a = min(amps), max(amps)
        
        if max_p - min_p < 1: max_p = min_p + 1
        if max_a - min_a < 0.001: max_a = min_a + 0.001

        for i in range(1, len(trajectory)):
            p1, a1 = trajectory[i-1]
            p2, a2 = trajectory[i]
            
            x1 = rect.x + ((p1 - min_p) / (max_p - min_p)) * rect.width
            y1 = rect.y + rect.height - ((a1 - min_a) / (max_a - min_a)) * rect.height
            x2 = rect.x + ((p2 - min_p) / (max_p - min_p)) * rect.width
            y2 = rect.y + rect.height - ((a2 - min_a) / (max_a - min_a)) * rect.height
            
            intensity = int((i / len(trajectory)) * 255)
            pygame.draw.line(surface, (0, intensity, 255), (int(x1), int(y1)), (int(x2), int(y2)), 2)

    def draw_target_gauge(self, pitch, target_pitch):
        center = (self.width // 2, self.height - 80)
        radius = 120
        pygame.draw.arc(self.screen, (200, 200, 200), 
                        (center[0]-radius, center[1]-radius, radius*2, radius*2), 0, np.pi, 2)
        
        self.draw_text(self.screen, f"Target: {int(target_pitch)} Hz", (center[0] - 60, center[1] - radius - 30), self.title_font)
        self.draw_text(self.screen, f"Current: {int(pitch)} Hz", (center[0] - 60, center[1] + 20), self.font)
        
        diff = pitch - target_pitch
        angle = np.clip((diff / 100.0) * (np.pi/2), -np.pi/2, np.pi/2) + (np.pi / 2)
        
        end_x = center[0] + radius * 0.9 * np.cos(np.pi - angle)
        end_y = center[1] - radius * 0.9 * np.sin(np.pi - angle)
        pygame.draw.line(self.screen, (255, 50, 50), center, (end_x, end_y), 4)

    def draw_histogram(self, surface, fft_mag, rect, title):
        pygame.draw.rect(surface, (50, 50, 50), rect, 1)
        self.draw_text(surface, title, (rect.x, rect.y - 25), self.title_font)
        
        bins = fft_mag[:100] if len(fft_mag) > 100 else fft_mag
        if len(bins) == 0: return
            
        max_val = np.max(bins) if np.max(bins) > 0 else 1.0
        bar_width = rect.width / len(bins)
        
        for i, val in enumerate(bins):
            h = float((val / max_val) * rect.height)
            pygame.draw.rect(surface, (100, 150, 255), 
                             (rect.x + (i * bar_width), rect.y + rect.height - h, bar_width * 0.8, h))

    def draw_harmonic_balance(self, surface, harmonics, center, radius):
        self.draw_text(surface, "Harmonic Balance", (center[0] - 70, center[1] - radius - 30), self.title_font)
        pygame.draw.circle(surface, (50, 50, 50), center, radius, 1)
        
        if not harmonics or sum(harmonics) == 0: return
            
        max_h = max(harmonics)
        angle_step = (2 * np.pi) / len(harmonics)
        
        for i, val in enumerate(harmonics):
            angle = i * angle_step - (np.pi / 2)
            length = radius * (val / max_h)
            end_x = center[0] + length * np.cos(angle)
            end_y = center[1] + length * np.sin(angle)
            pygame.draw.line(surface, (255, 200, 50), center, (end_x, end_y), 3)

    def render(self, metrics, model):
        self.screen.fill((20, 20, 20))
        
        # ROW 1 (Top)
        self.draw_timbre_plot(self.screen, model.timbre_trajectory, pygame.Rect(50, 80, 300, 100), "Timbre Plot")
        self.draw_harmonic_balance(self.screen, metrics['harmonics'], (self.width // 2, 160), 70)
        self.draw_telemetry_line(self.screen, model.amp_std_history, pygame.Rect(self.width-350, 80, 300, 100), "Std. Dev Amplitude", (255, 100, 100))

        # ROW 2 (Center)
        self.draw_telemetry_line(self.screen, model.amplitude_history, pygame.Rect(50, 300, 300, 100), "Amplitude")
        self.draw_telemetry_line(self.screen, model.pitch_std_history, pygame.Rect(self.width//2 - 150, 300, 300, 100), "Std. Dev Pitch", (255, 100, 100))
        self.draw_telemetry_line(self.screen, model.pitch_history, pygame.Rect(self.width-350, 300, 300, 100), "Pitch (Hz)")

        # ROW 3 (Bottom)
        self.draw_text(self.screen, "Controls", (50, 480), self.title_font)
        for slider in self.sliders.values():
            slider.draw(self.screen, self.font)
            
        self.draw_target_gauge(metrics['pitch'], self.sliders['target'].val)
        self.draw_histogram(self.screen, metrics['fft_mag'], pygame.Rect(self.width-350, 520, 300, 100), "Frequency Dist.")

        pygame.display.flip()


def main():
    with open(str(resource_path('runtime') / 'pitchbench.yaml'), 'r') as f:
        config = yaml.safe_load(f)

    audio_stream = AudioStream(config)
    model = SignalModel(config)
    view = DashboardView(config)

    running = True
    while running:
        for event in pygame.event.get():
            if event.type == pygame.QUIT:
                running = False
            
            # Pass events to sliders
            if view.sliders['history'].handle_event(event):
                model.resize_history(int(view.sliders['history'].val))
            view.sliders['target'].handle_event(event)

        raw_audio = audio_stream.read_chunk()
        metrics = model.process(raw_audio)
        view.render(metrics, model)
        view.clock.tick(config['display']['fps'])

    audio_stream.close()
    pygame.quit()
    sys.exit()

if __name__ == "__main__":
    main()
