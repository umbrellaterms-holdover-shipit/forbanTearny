"""A four-string, continuously controlled violin-style synthesizer.

Dependencies: numpy, scipy, pyaudio
Run: python streaming_violin.py

This is an efficient bowed-string approximation, not a physical string solver.
"""

import numpy as np
from scipy.signal import iirpeak, sosfilt, tf2sos
import pyaudio


class Violin:
    # G3, D4, A4, E5
    OPEN_FREQUENCIES = np.array([196.0, 293.6648, 440.0, 659.2551])

    def __init__(self, sample_rate=44100, harmonics=20):
        self.sample_rate = sample_rate
        self.harmonics = np.arange(1, harmonics + 1, dtype=np.float64)
        self.phase = np.zeros(4, dtype=np.float64)
        self.frequency = self.OPEN_FREQUENCIES.copy()
        self.level = np.zeros(4, dtype=np.float64)

        # Broad resonances approximate the violin's shared wooden body.
        self.body_filters = []
        for center_hz, q, mix in [
            (280, 1.3, 0.22),
            (520, 1.8, 0.28),
            (1050, 2.7, 0.23),
            (2600, 3.5, 0.12),
        ]:
            b, a = iirpeak(center_hz, q, fs=sample_rate)
            sos = tf2sos(b, a)
            zi = np.zeros((sos.shape[0], 2))
            self.body_filters.append([sos, zi, mix])

    def process(
        self,
        fingers,
        bow_strings,
        bow_speed,
        bow_pressure,
        bow_position,
        frames=256,
    ):
        """Return float32 audio and retain state for the next call.

        fingers:      4 positions, G D A E, each 0..1.
                      0=open, 1=stopped at 75% of open length.
        bow_strings:  4 contact weights, G D A E, each 0..1.
        bow_speed:    signed -1..1; 0=stopped.
        bow_pressure: 0..1.
        bow_position: 0..1; 0=near bridge, 1=farther away.
        frames:       number of samples to generate.
        """
        fingers = np.clip(np.asarray(fingers, dtype=float), 0.0, 1.0)
        contacts = np.clip(np.asarray(bow_strings, dtype=float), 0.0, 1.0)

        if fingers.shape != (4,) or contacts.shape != (4,):
            raise ValueError(
                "fingers and bow_strings must each contain four values (G D A E)"
            )

        if frames < 1:
            return np.zeros(0, dtype=np.float32)

        speed = np.clip(abs(bow_speed), 0.0, 1.0)
        pressure = np.clip(bow_pressure, 0.0, 1.0)
        bow_position = np.clip(bow_position, 0.0, 1.0)

        # Finger position shortens vibrating length and raises pitch.
        target_frequencies = (
            self.OPEN_FREQUENCIES / (1.0 - 0.75 * fingers)
        )

        # One bow drives all selected strings.
        target_levels = contacts * speed * pressure

        dt = 1.0 / self.sample_rate
        indices = np.arange(1, frames + 1)
        audio = np.zeros(frames, dtype=np.float64)

        # Near the bridge, bowing excites different harmonic strengths.
        contact_fraction = 0.035 + 0.13 * bow_position
        n = self.harmonics

        weights = (
            np.abs(np.sin(np.pi * n * contact_fraction))
            / (np.sin(np.pi * contact_fraction) + 1e-12)
        ) / n**1.25

        weights *= (
            1.0
            + (pressure - 0.5) * (n - 1) / (2 * len(n))
        )

        weights /= np.sum(weights)

        for i in range(4):
            # Transition to new finger position without resetting phase.
            freq = np.linspace(
                self.frequency[i],
                target_frequencies[i],
                frames,
            )

            phi = (
                self.phase[i]
                + 2.0 * np.pi * np.cumsum(freq) * dt
            )

            self.phase[i] = phi[-1] % (2.0 * np.pi)
            self.frequency[i] = target_frequencies[i]

            # Bow engages quickly; released strings fade more slowly.
            tau = (
                0.025
                if target_levels[i] > self.level[i]
                else 0.12
            )

            decay = np.exp(-indices * dt / tau)

            envelope = (
                target_levels[i]
                + (self.level[i] - target_levels[i]) * decay
            )

            self.level[i] = envelope[-1]

            partials = np.sin(n[:, None] * phi[None, :])
            string_sound = np.dot(weights, partials)

            audio += envelope * string_sound

        # Shared body responds to all four strings together.
        colored = 0.55 * audio

        for entry in self.body_filters:
            sos, zi, mix = entry
            band, entry[1] = sosfilt(sos, audio, zi=zi)
            colored += mix * band

        # Fixed gain, avoiding per-block normalization.
        return np.asarray(
            np.tanh(1.1 * colored),
            dtype=np.float32,
        )


def demo_controls(time_seconds):
    """Example control stream. Replace with your own input source."""
    t = time_seconds % 10.0

    fingers = [0.0, 0.0, 0.0, 0.0]
    strings = [0.0, 0.0, 0.0, 0.0]

    if t < 2.0:
        strings[0] = 1.0

    elif t < 4.0:
        strings[1] = 1.0
        fingers[1] = (t - 2.0) / 2.0 * 0.35

    elif t < 6.0:
        strings[1] = strings[2] = 1.0
        fingers[1] = 0.15

    elif t < 8.0:
        strings[2] = strings[3] = 1.0
        fingers[2] = 0.25

    else:
        strings[:] = [1.0, 1.0, 1.0, 1.0]

    # Brief deceleration every two seconds for bow reversal.
    bow_cycle = (t % 2.0) / 2.0

    speed = (
        (1.0 if bow_cycle < 0.5 else -1.0)
        * min(1.0, abs(bow_cycle - 0.5) * 14)
    )

    return fingers, strings, speed, 0.75, 0.25


def main():

    sample_rate = 44100
    block_size = 256

    violin = Violin(sample_rate=sample_rate)
    samples_played = 0

    audio = pyaudio.PyAudio()

    def callback(in_data, frame_count, time_info, status_flags):
        nonlocal samples_played

        controls = demo_controls(samples_played / sample_rate)

        samples = violin.process(
            *controls,
            frames=frame_count,
        )

        samples_played += frame_count

        return (samples.tobytes(), pyaudio.paContinue)

    stream = None

    try:
        stream = audio.open(
            format=pyaudio.paFloat32,
            channels=1,
            rate=sample_rate,
            output=True,
            frames_per_buffer=block_size,
            stream_callback=callback,
        )

        stream.start_stream()

        print("Playing a live violin demo. Press Enter to stop.")
        input()

    finally:
        if stream is not None:
            stream.stop_stream()
            stream.close()

        audio.terminate()


if __name__ == "__main__":
    main()