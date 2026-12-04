import numpy as np
from pydub import AudioSegment
import pyaudio

SAMPLE_RATE = 44100  # Hz


def generate_chirp_segment(f_start, f_end, duration, amp_start=1.0, amp_end=1.0, initial_phase=0.0):
    """
    Generates a floating-point numpy array for a sine chirp and calculates ending phase
    to ensure seamless phase alignment across adjacent segments.
    
    Returns:
        samples (np.ndarray): Audio sample values ranging [-1.0, 1.0].
        ending_phase (float): The continuous phase to pass into the next segment.
    """
    num_samples = int(SAMPLE_RATE * duration)
    if num_samples <= 0:
        return np.array([], dtype=np.float32), initial_phase

    # Time array running from 0 to T
    t = np.linspace(0, duration, num_samples, endpoint=False)
    
    # Frequency slope: k = (f_end - f_start) / T
    k = (f_end - f_start) / duration
    
    # Instantaneous phase trajectory: theta(t) = initial_phase + 2*pi * (f_start * t + 0.5 * k * t^2)
    phase = initial_phase + 2 * np.pi * (f_start * t + 0.5 * k * t**2)
    
    # Amplitude trajectory (linear interpolation)
    amplitude = np.linspace(amp_start, amp_end, num_samples)
    
    # Generate continuous sine wave samples
    samples = amplitude * np.sin(phase)
    
    # Calculate exact ending phase for seamless chaining
    ending_phase = initial_phase + 2 * np.pi * (f_start * duration + 0.5 * k * (duration ** 2))
    ending_phase = ending_phase % (2 * np.pi)  # Keep phase inside [0, 2pi)
    
    return samples.astype(np.float32), ending_phase


def numpy_to_pydub(samples, sample_rate=SAMPLE_RATE):
    """Converts a float32 numpy array [-1.0, 1.0] to a standard 16-bit mono pydub AudioSegment."""
    int16_samples = (samples * 32767).astype(np.int16)
    return AudioSegment(
        data=int16_samples.tobytes(),
        sample_width=2,         # 16-bit = 2 bytes
        frame_rate=sample_rate,
        channels=1              # Mono
    )


class ChirpTimeline:
    def __init__(self, sample_rate=SAMPLE_RATE):
        self.sample_rate = sample_rate
        self.mix_canvas = AudioSegment.silent(duration=0, frame_rate=sample_rate)

    def add_chained_sequence(self, chirp_specs, start_time_sec=0.0):
        """
        Sequences adjacent chirps end-to-end with guaranteed phase synchronization.
        
        `chirp_specs` is a list of dictionaries with keys:
        - 'f_start': Starting frequency (Hz)
        - 'f_end': Ending frequency (Hz)
        - 'duration': Duration in seconds
        - 'amp_start': Starting amplitude [0.0 - 1.0] (default 1.0)
        - 'amp_end': Ending amplitude [0.0 - 1.0] (default 1.0)
        """
        phase = 0.0
        sequence_samples = []

        for spec in chirp_specs:
            samples, phase = generate_chirp_segment(
                f_start=spec['f_start'],
                f_end=spec['f_end'],
                duration=spec['duration'],
                amp_start=spec.get('amp_start', 1.0),
                amp_end=spec.get('amp_end', 1.0),
                initial_phase=phase
            )
            sequence_samples.append(samples)

        if not sequence_samples:
            return

        # Concatenate all phase-aligned segments into a single array
        full_sequence = np.concatenate(sequence_samples)
        segment = numpy_to_pydub(full_sequence, sample_rate=self.sample_rate)

        start_ms = int(start_time_sec * 1000)
        required_duration_ms = start_ms + len(segment)

        # Expand the canvas with silence if the new segment extends beyond current canvas duration
        if len(self.mix_canvas) < required_duration_ms:
            padding_needed = required_duration_ms - len(self.mix_canvas)
            self.mix_canvas += AudioSegment.silent(duration=padding_needed, frame_rate=self.sample_rate)

        # Layer onto the canvas
        self.mix_canvas = self.mix_canvas.overlay(segment, position=start_ms)

    def export(self, filename="output.wav", format="wav"):
        """Exports the composed audio to a file."""
        self.mix_canvas.export(filename, format=format)

    def play(self):
        """Plays the composed timeline using PyAudio."""
        p = pyaudio.PyAudio()
        stream = p.open(
            format=p.get_format_from_width(self.mix_canvas.sample_width),
            channels=self.mix_canvas.channels,
            rate=self.mix_canvas.frame_rate,
            output=True
        )

        raw_data = self.mix_canvas.raw_data
        chunk_size = 1024
        
        for i in range(0, len(raw_data), chunk_size):
            stream.write(raw_data[i:i + chunk_size])

        stream.stop_stream()
        stream.close()
        p.terminate()


if __name__ == "__main__":
    timeline = ChirpTimeline()

    # Voice 1: Continuous 3-part chirp sequence starting at t = 0.0s
    voice_1 = [
        {
            "f_start": 200,
            "f_end": 800,
            "duration": 0.5,
            "amp_start": 0.0,
            "amp_end": 0.8,
        },
        {
            "f_start": 800,
            "f_end": 400,
            "duration": 0.3,
            "amp_start": 0.8,
            "amp_end": 0.8,
        },
        {
            "f_start": 400,
            "f_end": 1200,
            "duration": 0.7,
            "amp_start": 0.8,
            "amp_end": 0.0,
        },
    ]
    timeline.add_chained_sequence(voice_1, start_time_sec=0.0)

    # Voice 2: High-frequency layer starting at t = 0.5s
    voice_2 = [
        {
            "f_start": 1500,
            "f_end": 2000,
            "duration": 0.4,
            "amp_start": 0.0,
            "amp_end": 0.5,
        },
        {
            "f_start": 2000,
            "f_end": 1000,
            "duration": 0.6,
            "amp_start": 0.5,
            "amp_end": 0.0,
        },
    ]
    timeline.add_chained_sequence(voice_2, start_time_sec=0.5)

    # Export to WAV and play through default audio driver
    timeline.export("chirp_mix.wav")
    timeline.play()
