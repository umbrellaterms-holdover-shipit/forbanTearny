import numpy as np

class Wave:
    """
    Represents a single sinusoidal component with properties modifiable in real-time.
    """
    def __init__(self, amplitude: float = 50.0, frequency: float = 440.0, phase: float = 0.0, pan: float = 0.5):
        self.amplitude = amplitude    # Visual: height in pixels. Audio: volume.
        self.frequency = frequency    # Visual: spatial density. Audio: pitch (Hz).
        self.phase = phase            # Horizontal shift in radians (0 to 2*pi).
        self.pan = pan                # Left-Right balance: 0.0 (full left) to 1.0 (full right).

    def evaluate_spatial(self, x_array: np.ndarray) -> np.ndarray:
        """
        Calculates wave coordinates for visual drawing based on pixel screen columns.
        """
        # Convert frequency to a spatial wavelength scaling factor
        wavelength_factor = self.frequency / 100.0  
        return self.amplitude * np.sin(wavelength_factor * x_array + self.phase)

    def evaluate_temporal(self, t_array: np.ndarray) -> np.ndarray:
        """
        Calculates wave values over a high-density time array for audio synthesis.
        """
        return self.amplitude * np.sin(2 * np.pi * self.frequency * t_array + self.phase)


class WorkbenchModel:
    """
    Manages the collection of active waves and aggregates them for the view and audio layers.
    """
    def __init__(self, sample_rate: int = 44100):
        self.waves: list[Wave] = []
        self.sample_rate = sample_rate
        self.audio_sample_index = 0  # Tracks elapsed time continuously to prevent audio pops

    def add_wave(self, wave: Wave) -> None:
        self.waves.append(wave)

    def remove_wave(self, index: int) -> None:
        if 0 <= index < len(self.waves):
            self.waves.pop(index)

    def get_visual_layers(self, screen_width: int) -> tuple[list[np.ndarray], np.ndarray]:
        """
        Generates individual point sets for each wave and one summed composite wave.
        Returns: (list of individual wave y-arrays, single composite y-array)
        """
        x_array = np.arange(screen_width)
        individual_layers = []
        composite_layer = np.zeros(screen_width)

        for wave in self.waves:
            y_values = wave.evaluate_spatial(x_array)
            individual_layers.append(y_values)
            composite_layer += y_values

        return list(individual_layers), composite_layer

    def generate_stereo_audio_chunk(self, chunk_size: int) -> np.ndarray:
        """
        Synthesizes a chunk of 16-bit signed integer stereo PCM data.
        Fills separate Left/Right channels using individual wave panning settings.
        """
        # Construct the precise time slice array for this chunk
        start_time = self.audio_sample_index / self.sample_rate
        end_time = (self.audio_sample_index + chunk_size) / self.sample_rate
        t_array = np.linspace(start_time, end_time, chunk_size, endpoint=False)

        # Advance global clock tracking
        self.audio_sample_index += chunk_size

        left_master = np.zeros(chunk_size, dtype=np.float64)
        right_master = np.zeros(chunk_size, dtype=np.float64)

        for wave in self.waves:
            wave_audio = wave.evaluate_temporal(t_array)
            
            # Linear panning laws
            left_gain = 1.0 - wave.pan
            right_gain = wave.pan

            left_master += wave_audio * left_gain
            right_master += wave_audio * right_gain

        # Normalize or scale to avoid hard clipping if multiple waves sum over limits
        # 16-bit signed integer limits: -32768 to 32767. 
        # Scaled assuming base amplitude values are mapped reasonably.
        scale_factor = 32767.0 / (max(len(self.waves), 1) * 100.0)
        
        left_pcm = np.clip(left_master * scale_factor, -32768, 32767).astype(np.int16)
        right_pcm = np.clip(right_master * scale_factor, -32768, 32767).astype(np.int16)

        # Interleave channels to match standard stereo configuration: [L, R, L, R...]
        stereo_buffer = np.empty((chunk_size, 2), dtype=np.int16)
        stereo_buffer[:, 0] = left_pcm
        stereo_buffer[:, 1] = right_pcm

        return stereo_buffer