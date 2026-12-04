
"""Streaming four-string violin synthesizer.

Dependencies:
    pip install numpy scipy

Optional real-time demonstration:
    pip install pyaudio

The synthesis engine does not require an audio device.
"""

import numpy as np
from scipy.signal import iirpeak, sosfilt, tf2sos


class Violin:
    OPEN_FREQUENCIES = np.array(
        [196.0, 293.6648, 440.0, 659.2551],
        dtype=np.float64,
    )

    ACTION_SIZE = 11

    def __init__(self, sample_rate=44100, harmonics=20):
        self.sample_rate = int(sample_rate)
        self.harmonics = np.arange(
            1, harmonics + 1, dtype=np.float64
        )

        self.nyquist = self.sample_rate / 2
        self.dt = 1.0 / self.sample_rate

        # Responsiveness of individual controls, in seconds.
        self.pitch_time = 0.012
        self.level_attack_time = 0.025
        self.level_release_time = 0.120
        self.bow_time = 0.015

        # Shared violin-body resonances.
        self.body_filters = []

        for center_hz, q, mix in [
            (280, 1.3, 0.22),
            (520, 1.8, 0.28),
            (1050, 2.7, 0.23),
            (2600, 3.5, 0.12),
        ]:
            b, a = iirpeak(
                center_hz, q, fs=self.sample_rate
            )

            sos = tf2sos(b, a)

            self.body_filters.append({
                "sos": sos,
                "mix": mix,
                "zi": np.zeros((sos.shape[0], 2)),
            })

        self.reset()

    def reset(self):
        """Restore the instrument to its initial silent state."""

        self.phase = np.zeros(4, dtype=np.float64)

        self.frequency = self.OPEN_FREQUENCIES.copy()

        self.level = np.zeros(4, dtype=np.float64)

        self.bow_pressure_state = 0.0
        self.bow_speed_state = 0.0
        self.bow_position_state = 0.5

        for body_filter in self.body_filters:
            body_filter["zi"][:] = 0.0

    def get_state(self):
        """Return an independent snapshot of the instrument."""

        return {
            "phase": self.phase.copy(),
            "frequency": self.frequency.copy(),
            "level": self.level.copy(),
            "bow_pressure": self.bow_pressure_state,
            "bow_speed": self.bow_speed_state,
            "bow_position": self.bow_position_state,
            "body_filters": [
                entry["zi"].copy()
                for entry in self.body_filters
            ],
        }

    def set_state(self, state):
        """Restore a previously captured instrument state."""

        phase = np.asarray(state["phase"], dtype=np.float64)
        frequency = np.asarray(
            state["frequency"], dtype=np.float64
        )
        level = np.asarray(state["level"], dtype=np.float64)

        if any(x.shape != (4,) for x in (phase, frequency, level)):
            raise ValueError("Invalid four-string state")

        filters = state["body_filters"]

        if len(filters) != len(self.body_filters):
            raise ValueError("Incompatible body-filter state")

        for saved, entry in zip(filters, self.body_filters):
            if np.shape(saved) != entry["zi"].shape:
                raise ValueError("Invalid filter-state shape")

        self.phase = phase.copy()
        self.frequency = frequency.copy()
        self.level = level.copy()

        self.bow_pressure_state = float(state["bow_pressure"])
        self.bow_speed_state = float(state["bow_speed"])
        self.bow_position_state = float(state["bow_position"])

        for saved, entry in zip(filters, self.body_filters):
            entry["zi"] = np.array(
                saved, dtype=np.float64, copy=True
            )

    def smooth(self, start, target, duration, frames):
        """Generate an exponential control transition."""

        t = np.arange(1, frames + 1) * self.dt

        return target + (start - target) * np.exp(
            -t / duration
        )

    def process_vector(self, action, frames=256):
        """Process an 11-element numeric action vector."""

        action = np.asarray(action, dtype=np.float64)

        if action.shape != (self.ACTION_SIZE,):
            raise ValueError("Expected 11 control values")

        return self.process(
            fingers=action[0:4],
            bow_strings=action[4:8],
            bow_speed=action[8],
            bow_pressure=action[9],
            bow_position=action[10],
            frames=frames,
        )

    def process(
        self,
        fingers,
        bow_strings,
        bow_speed,
        bow_pressure,
        bow_position,
        frames=256,
    ):
        """Generate the next chunk of continuous audio.

        fingers:
            Four normalized finger positions, G D A E.
            0 = open string.
            1 = string stopped at 75% of its open length.

        bow_strings:
            Four bow-contact weights, G D A E.
            0 = no contact.
            1 = full contact.

        bow_speed:
            Bow speed magnitude, 0..1.

        bow_pressure:
            Shared bow pressure, 0..1.

        bow_position:
            Contact point along the strings, 0..1.
            0 = near bridge.
            1 = farther from bridge.

        frames:
            Number of audio samples to generate.

        Returns:
            One-dimensional float32 NumPy audio array.
        """

        frames = int(frames)

        if frames < 0:
            raise ValueError("frames must be nonnegative")

        if frames == 0:
            return np.zeros(0, dtype=np.float32)

        fingers = np.asarray(fingers, dtype=np.float64)
        contacts = np.asarray(
            bow_strings, dtype=np.float64
        )

        if fingers.shape != (4,) or contacts.shape != (4,):
            raise ValueError(
                "Expected four fingers and four bow contacts"
            )

        scalars = np.array(
            [bow_speed, bow_pressure, bow_position],
            dtype=np.float64,
        )

        if not (
            np.all(np.isfinite(fingers))
            and np.all(np.isfinite(contacts))
            and np.all(np.isfinite(scalars))
        ):
            raise ValueError("Controls must be finite numbers")

        fingers = np.clip(fingers, 0.0, 1.0)
        contacts = np.clip(contacts, 0.0, 1.0)

        bow_speed = float(np.clip(bow_speed, 0.0, 1.0))
        bow_pressure = float(np.clip(bow_pressure, 0.0, 1.0))
        bow_position = float(np.clip(bow_position, 0.0, 1.0))

        # --------------------------------------------------
        # Shared bow controls
        # --------------------------------------------------

        speed = self.smooth(
            self.bow_speed_state,
            bow_speed,
            self.bow_time,
            frames,
        )

        pressure = self.smooth(
            self.bow_pressure_state,
            bow_pressure,
            self.bow_time,
            frames,
        )

        position = self.smooth(
            self.bow_position_state,
            bow_position,
            self.bow_time,
            frames,
        )

        self.bow_speed_state = float(speed[-1])
        self.bow_pressure_state = float(pressure[-1])
        self.bow_position_state = float(position[-1])

        # Shared contact point affects all four strings.
        contact_fraction = 0.035 + 0.13 * position

        n = self.harmonics[:, None]

        # --------------------------------------------------
        # Harmonic spectrum
        # --------------------------------------------------

        # Each harmonic is affected by bow position.
        weights = np.abs(
            np.sin(np.pi * n * contact_fraction[None, :])
        )

        weights /= (
            np.sin(np.pi * contact_fraction[None, :])
            + 1e-12
        )

        weights /= n**1.25

        # Bow pressure also changes harmonic balance.
        weights *= (
            1.0
            + (pressure[None, :] - 0.5)
            * (n - 1)
            / (2.0 * len(self.harmonics))
        )

        # Normalize harmonic strengths.
        weights /= (
            np.sum(weights, axis=0, keepdims=True)
            + 1e-12
        )

        # --------------------------------------------------
        # Four strings
        # --------------------------------------------------

        audio = np.zeros(frames, dtype=np.float64)

        target_frequencies = (
            self.OPEN_FREQUENCIES
            / (1.0 - 0.75 * fingers)
        )

        # One shared bow generates excitation.
        bow_excitation = speed * pressure

        for i in range(4):

            # Smooth finger movements.
            frequency = self.smooth(
                self.frequency[i],
                target_frequencies[i],
                self.pitch_time,
                frames,
            )

            self.frequency[i] = float(frequency[-1])

            # Maintain continuous oscillator phase.
            phase = (
                self.phase[i]
                + 2.0 * np.pi * np.cumsum(frequency) * self.dt
            )

            self.phase[i] = float(
                phase[-1] % (2.0 * np.pi)
            )

            # Each string has its own bow-contact strength.
            target_level = contacts[i] * bow_excitation

            # Different response times for attack and release.
            level = np.empty(frames, dtype=np.float64)

            previous_level = self.level[i]

            attack_alpha = np.exp(
                -self.dt / self.level_attack_time
            )

            release_alpha = np.exp(
                -self.dt / self.level_release_time
            )

            for j in range(frames):
                target = target_level[j]

                alpha = (
                    attack_alpha
                    if target > previous_level
                    else release_alpha
                )

                previous_level = (
                    target
                    + (previous_level - target) * alpha
                )

                level[j] = previous_level

            self.level[i] = float(level[-1])

            # ----------------------------------------------
            # Anti-aliasing
            # ----------------------------------------------

            harmonic_frequencies = (
                n * frequency[None, :]
            )

            # Smoothly attenuate harmonics approaching
            # the Nyquist limit, and remove those above it.
            #
            # Fade from 85% to 95% of Nyquist.
            lower = self.nyquist * 0.85
            upper = self.nyquist * 0.95

            alias_mask = np.clip(
                (upper - harmonic_frequencies)
                / (upper - lower),
                0.0,
                1.0,
            )

            # ----------------------------------------------
            # Generate string vibration
            # ----------------------------------------------

            partials = np.sin(
                n * phase[None, :]
            )

            string_sound = np.sum(
                weights * alias_mask * partials,
                axis=0,
            )

            audio += level * string_sound

        # --------------------------------------------------
        # Shared resonant violin body
        # --------------------------------------------------

        colored = 0.55 * audio

        for entry in self.body_filters:
            filtered, entry["zi"] = sosfilt(
                entry["sos"],
                audio,
                zi=entry["zi"],
            )

            colored += entry["mix"] * filtered

        # Fixed output scaling.
        # Do not normalize each block independently.
        output = np.tanh(1.1 * colored)

        return output.astype(np.float32)


# ----------------------------------------------------------
# Demonstration controls
# ----------------------------------------------------------

def demo_controls(time_seconds):
    """Generate a changing 11-dimensional control vector."""

    t = time_seconds % 12.0

    action = np.zeros(11, dtype=np.float64)

    # Four fingers.
    fingers = action[0:4]

    # Four bow contacts.
    strings = action[4:8]

    if t < 2.0:
        # Open G string.
        strings[0] = 1.0

    elif t < 4.0:
        # Slide upward on D string.
        strings[1] = 1.0
        fingers[1] = 0.4 * (t - 2.0) / 2.0

    elif t < 6.0:
        # D and A together.
        strings[1] = 1.0
        strings[2] = 1.0
        fingers[1] = 0.15

    elif t < 8.0:
        # A and E together.
        strings[2] = 1.0
        strings[3] = 1.0
        fingers[2] = 0.25

    elif t < 10.0:
        # All four strings.
        strings[:] = 1.0

    else:
        # Release bow contact.
        strings[:] = 0.0

    # Bow speed: slow briefly at each reversal.
    cycle = t % 2.0
    action[8] = min(
        1.0,
        abs(cycle - 1.0) * 4.0,
    )

    # Pressure.
    action[9] = 0.75

    # Bow position.
    action[10] = 0.25

    return action


# ----------------------------------------------------------
# Optional real-time playback
# ----------------------------------------------------------

def main():
    import pyaudio

    sample_rate = 44100
    block_size = 256

    violin = Violin(sample_rate=sample_rate)

    samples_played = 0
    audio = pyaudio.PyAudio()
    stream = None

    def callback(in_data, frame_count, time_info, status_flags):
        nonlocal samples_played

        t = samples_played / sample_rate
        action = demo_controls(t)

        samples = violin.process_vector(
            action,
            frames=frame_count,
        )

        samples_played += frame_count

        return samples.tobytes(), pyaudio.paContinue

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

        print("Streaming violin demo. Press Enter to stop.")
        input()

    finally:
        if stream is not None:
            stream.stop_stream()
            stream.close()

        audio.terminate()


if __name__ == "__main__":
    main()
