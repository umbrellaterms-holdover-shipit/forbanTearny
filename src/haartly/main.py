import pygame
import sys
import math
from .model import WorkbenchModel, Wave
from .ui import Slider
from .view import WorkbenchView
from .audio import AudioEngine

def main():
    pygame.init()
    
    # Setup window and frame timing mechanics
    screen = pygame.display.set_mode((800, 600))
    pygame.display.set_caption("Wave/Wavelet Workbench")
    clock = pygame.time.Clock()

    # Initialize isolated systemic layers
    model = WorkbenchModel(sample_rate=44100)
    view = WorkbenchView()
    audio = AudioEngine(sample_rate=44100, chunk_size=1024)

    # Instantiate two starting waves with distinct left/right pan configurations
    w1 = Wave(amplitude=50.0, frequency=220.0, phase=0.0, pan=0.20)
    w2 = Wave(amplitude=35.0, frequency=440.0, phase=1.5, pan=0.80)
    model.add_wave(w1)
    model.add_wave(w2)

    # Establish the drawing boundaries for the oscilloscope graph canvas
    canvas_rect = pygame.Rect(20, 20, 760, 260)

    # Lay out parameters grid (X, Y, Width, Height, Min, Max, Initial, Label)
    # Left Column: Wave 1 properties | Right Column: Wave 2 properties
    sliders = [
        Slider(20, 340, 350, 15, 0.0, 100.0, w1.amplitude, "W1 Amplitude"),
        Slider(20, 400, 350, 15, 40.0, 880.0, w1.frequency, "W1 Freq (Hz)"),
        Slider(20, 460, 350, 15, 0.0, 2 * math.pi, w1.phase, "W1 Phase"),
        Slider(20, 520, 350, 15, 0.0, 1.0, w1.pan, "W1 Pan (L/R)"),
        
        Slider(430, 340, 350, 15, 0.0, 100.0, w2.amplitude, "W2 Amplitude"),
        Slider(430, 400, 350, 15, 40.0, 880.0, w2.frequency, "W2 Freq (Hz)"),
        Slider(430, 460, 350, 15, 0.0, 2 * math.pi, w2.phase, "W2 Phase"),
        Slider(430, 520, 350, 15, 0.0, 1.0, w2.pan, "W2 Pan (L/R)")
    ]

    # Prime and activate the sound card queue loop
    audio.start(model)
    running = True

    while running:
        # Calculate visual playhead sweep coordinate relative to the master audio clock.
        # This converts time domain samples back into an absolute spatial loop fraction (0.0 to 1.0)
        seconds_elapsed = model.audio_sample_index / 44100.0
        playhead_x = (seconds_elapsed * 1.5) % 1.0  # Sweeps screen completely every 1.5 seconds

        # Event Input Loop
        for event in pygame.event.get():
            if event.type == pygame.QUIT:
                running = False
            
            # Forward mouse interactions down to individual active sliders
            for i, slider in enumerate(sliders):
                if slider.handle_event(event):
                    # Intercept value updates and modify state parameters instantly
                    if i < 4:
                        if i == 0: w1.amplitude = slider.value
                        elif i == 1: w1.frequency = slider.value
                        elif i == 2: w1.phase = slider.value
                        elif i == 3: w1.pan = slider.value
                    else:
                        if i == 4: w2.amplitude = slider.value
                        elif i == 5: w2.frequency = slider.value
                        elif i == 6: w2.phase = slider.value
                        elif i == 7: w2.pan = slider.value

        # Top up sound card playback buffer to prevent underruns
        audio.update(model)

        # Clear screen and draw structural layers
        screen.fill((25, 25, 30))
        
        # Pull visual line coordinate arrays compiled dynamically inside NumPy
        individual_layers, composite_layer = model.get_visual_layers(canvas_rect.width)
        
        # Render vector graph and vertical audio tracker probe
        view.render(screen, canvas_rect, individual_layers, composite_layer, playhead_x)
        
        # Render standard controls
        for slider in sliders:
            slider.draw(screen)

        pygame.display.flip()
        clock.tick(60)  # Lock execution frame cadence safely to normal refresh rates

    # Graceful thread teardown on exit windows
    audio.stop()
    pygame.quit()
    sys.exit()

if __name__ == "__main__":
    main()