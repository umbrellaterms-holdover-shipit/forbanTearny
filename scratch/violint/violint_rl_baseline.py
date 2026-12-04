"""Streaming violin environment and random-search baseline.

Keep streaming_violin.py and sound_similarity.py alongside this script.
Requires numpy and scipy. No CLI flags, PyAudio, or Keras required.
"""
from pathlib import Path
from time import perf_counter
import csv

import numpy as np
from scipy.io import wavfile
from scipy.signal import resample_poly
from math import gcd

if __package__:
    from .violint3 import Violin
else:
    from violint3 import Violin
if __package__:
    from .violint_similarity2 import extract_features, compare_features
else:
    from violint_similarity2 import extract_features, compare_features

# ---------------- Configuration ----------------
from forbantearny.config import resource_path
FOLDER = resource_path('runtime')

TARGET_FILE = resource_path("assets") / "audio/you_dont_need_to_think.wav"
OUTPUT_FOLDER = FOLDER / "violin_rl_results"

SAMPLE_RATE = 22050             # lower CPU cost; target is resampled
STEP_SECONDS = 0.10             # one action every 100 ms
STEPS_PER_EPISODE = 20         # 2-second performance
SCORING_WINDOW_SECONDS = 0.50 # rolling sound used for comparison
EPISODES = 100                # use 3 for a quick smoke test
SEED = 42

# Only use a generated target if the user recording isn't accessible.
# For real experiments, set to False so missing WAV raises an error.
ALLOW_SYNTHETIC_TARGET = False

# ------------------------------------------------


def load_mono(path, rate):
    source_rate, samples = wavfile.read(path)

    if np.issubdtype(samples.dtype, np.integer):
        info = np.iinfo(samples.dtype)
        samples = samples.astype(np.float64) / max(
            abs(info.min), info.max
        )
    else:
        samples = samples.astype(np.float64)

    if samples.ndim == 2:
        samples = samples.mean(axis=1)
    if source_rate != rate:
        divisor = gcd(int(source_rate), int(rate))
        samples = resample_poly(samples, rate // divisor, source_rate // divisor)
    if len(samples) == 0 or not np.all(np.isfinite(samples)):
        raise ValueError("Target must contain finite, nonempty audio")
    return samples.astype(np.float32)


def synthetic_voice_like(rate):
    t = np.arange(rate * 2) / rate
    phase = 2 * np.pi * (140 * t + 4 * np.sin(2 * np.pi * 3 * t) / (2 * np.pi * 3))
    result = np.zeros_like(t)
    # Harmonics filtered by three broad voice-like resonances.
    for n in range(1, 40):
        f = 140 * n
        formant = (np.exp(-0.5 * ((f - 650) / 180) ** 2)
                   + 0.7 * np.exp(-0.5 * ((f - 1300) / 230) ** 2)
                   + 0.35 * np.exp(-0.5 * ((f - 2400) / 350) ** 2))
        result += formant * np.sin(n * phase) / n
    return (0.2 * result * np.minimum(t / 0.12, 1.0)
            * np.minimum((2 - t) / 0.15, 1.0)).astype(np.float32)


class ViolinEnvironment:
    """Gym-style environment with a fixed target acoustic character.

    Observation: 11 previous actions + 5 latest reward components +
    normalized progress + 3 target texture statistics = 20 numbers.
    (This initial observation doesn't yet encode the complete target sound.)
    Actions: 11 normalized numbers in [0,1].
    """

    def __init__(self, target, sample_rate=SAMPLE_RATE,
                 step_seconds=STEP_SECONDS, steps=STEPS_PER_EPISODE,
                 window_seconds=SCORING_WINDOW_SECONDS):
        self.sample_rate = sample_rate
        self.step_frames = round(step_seconds * sample_rate)
        self.window_frames = round(window_seconds * sample_rate)
        self.steps = steps
        self.violin = Violin(sample_rate=sample_rate)
        self.target_features = extract_features(target, sample_rate)
        self.reset()

    def reset(self):
        # Reconstruct to reset all internal state, including filters,
        # compatible with both versions of the existing Violin class.
        self.violin = Violin(sample_rate=self.sample_rate)
        self.previous_action = np.zeros(11, dtype=np.float64)
        self.latest_scores = None
        self.step_number = 0
        self.history = np.empty(0, dtype=np.float32)
        self.audio_chunks = []
        return self.observation()

    def observation(self):
        scores = self.latest_scores or {}
        metrics = [scores.get(k, 0.0) for k in
                   ("total", "timbre", "dynamics", "tonality", "loudness")]
        reference = self.target_features
        return np.array([
            *self.previous_action, *metrics,
            self.step_number / self.steps,
            reference["flatness"], reference["periodicity"], reference["flux"],
        ], dtype=np.float32)

    def step(self, action):
        action = np.asarray(action, dtype=np.float64)
        if action.shape != (11,) or not np.all(np.isfinite(action)):
            raise ValueError("Action must be 11 finite numbers")
        if self.step_number >= self.steps:
            raise RuntimeError("Episode finished. Call reset().")
        action = np.clip(action, 0.0, 1.0)
        # Preserve the shared-bow semantics: 4 finger locations, 4 contact
        # amounts, 1 speed, 1 pressure, 1 position.
        if hasattr(self.violin, "process_vector"):
            audio = self.violin.process_vector(action, frames=self.step_frames)
        else:
            audio = self.violin.process(action[:4], action[4:8],
                                        action[8], action[9], action[10],
                                        frames=self.step_frames)
        self.audio_chunks.append(audio)
        self.history = np.concatenate((self.history, audio))[-self.window_frames:]
        generated_features = extract_features(self.history, self.sample_rate)
        scores = compare_features(self.target_features, generated_features)
        self.latest_scores = scores
        self.previous_action = action.copy()
        self.step_number += 1
        done = self.step_number >= self.steps
        return self.observation(), float(scores["total"]), done, scores

    def complete_audio(self):
        return np.concatenate(self.audio_chunks) if self.audio_chunks else np.empty(0)


def random_action(rng, previous=None):
    # Mix full random exploration with local changes to learn whether
    # transitions help, without imposing conventional violin-playing rules.
    if previous is None or rng.random() < 0.25:
        action = rng.uniform(0.0, 1.0, 11)
    else:
        action = np.clip(previous + rng.normal(0, 0.18, 11), 0, 1)
    # Occasionally force an individual string or silence for broad coverage.
    if rng.random() < 0.20:
        action[4:8] = 0
        action[4 + rng.integers(4)] = 1
    return action


def main():
    if TARGET_FILE.exists():
        target = load_mono(TARGET_FILE, SAMPLE_RATE)
        print(f"Target: {TARGET_FILE} ({len(target)/SAMPLE_RATE:.2f}s)")
    elif ALLOW_SYNTHETIC_TARGET:
        target = synthetic_voice_like(SAMPLE_RATE)
        print("Target: synthetic voice-like test signal (NOT supplied recording)")
    else:
        raise FileNotFoundError(
            f"Cannot find {TARGET_FILE}. Put the WAV next to this script."
        )

    OUTPUT_FOLDER.mkdir(parents=True, exist_ok=True)
    rng = np.random.default_rng(SEED)
    env = ViolinEnvironment(target)
    best_mean = -np.inf
    results = []
    start_time = perf_counter()

    for episode in range(EPISODES):
        env.reset()
        rewards = []
        actions = []
        previous = None
        for step in range(STEPS_PER_EPISODE):
            action = random_action(rng, previous)
            previous = action.copy()
            _, reward, done, detail = env.step(action)
            actions.append(action)
            rewards.append(reward)

        # Reward is mean of the later steps, after the initial attack.
        mean_reward = float(np.mean(rewards[len(rewards)//4:]))
        results.append((episode + 1, mean_reward, rewards[-1]))
        if mean_reward > best_mean:
            best_mean = mean_reward
            wavfile.write(OUTPUT_FOLDER / "best_random.wav", SAMPLE_RATE,
                          env.complete_audio().astype(np.float32))
            np.save(OUTPUT_FOLDER / "best_actions.npy", np.array(actions))
            best_scores = detail.copy()
            best_episode = episode + 1
        if (episode + 1) % max(1, EPISODES // 10) == 0:
            print(f"{episode+1:4d}/{EPISODES}: score={mean_reward:.3f} | best={best_mean:.3f}")

    with (OUTPUT_FOLDER / "episode_scores.csv").open("w", newline="") as f:
        writer = csv.writer(f)
        writer.writerow(["episode", "mean_reward", "last_reward"])
        writer.writerows(results)

    print(f"Elapsed: {perf_counter()-start_time:.1f} s")
    print(f"Best episode: {best_episode}, mean reward={best_mean:.4f}")
    print(f"Best final-step components: {best_scores}")
    print(f"Outputs: {OUTPUT_FOLDER}")


if __name__ == "__main__":
    main()
