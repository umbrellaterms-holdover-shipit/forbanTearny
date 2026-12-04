"""A small, continuously learning violin creature.

Windows: press A S D F G H J K L to interact; ESC = save and quit.
Requires: pip install numpy scipy torch pyaudio

No command-line arguments. Edit the settings directly below.

This is a playful online-learning experiment, not a voice recognizer.
Its internal needs and key effects are hidden from the playing interface.
"""

# ------------------------- SETTINGS -------------------------
SAMPLE_RATE = 22050
BLOCK_SIZE = 512
CONTROL_EVERY_BLOCKS = 5             # About 116 ms per action
INPUT_DEVICE_INDEX = None           # None = default microphone
OUTPUT_DEVICE_INDEX = None          # None = default speakers
MASTER_VOLUME = 0.20                # Keep this low on first launch
SAVE_FILE = "violin_creature_state.pt"
SAVE_EVERY_SECONDS = 30
RANDOM_SEED = 1739
MAX_TRAINING_HISTORY = 20           # Recent decisions credited for a key
REWARD_TRAINING_STEPS = 3
HARMONICS = 12

# Keyboard: only these home-row letters are used for interactions.
HOME_KEYS = "asdfghjkl"

# Debugging (both disabled by default to preserve the discovery game).
DEBUG_SHOW_NEEDS = True          # Periodically show all four need levels
DEBUG_SHOW_KEYS = False           # Show home-key effects and keypress events
DEBUG_EVERY_SECONDS = 2.0        # Needs display interval, if enabled
# ------------------------------------------------------------

import os
import time
import math
import collections
import numpy as np
from scipy.signal import iirpeak, lfilter
import torch
from torch import nn

# Avoid monopolizing the CPU used by the audio stream.
torch.set_num_threads(1)


def make_mlp(inputs, outputs, hidden=48):
    return nn.Sequential(
        nn.Linear(inputs, hidden), nn.Tanh(),
        nn.Linear(hidden, hidden), nn.Tanh(),
        nn.Linear(hidden, outputs),
    )


class Violin:
    """A small persistent four-string additive synthesizer; no recording needed."""
    OPEN = np.array([196., 293.6648, 440., 659.2551])

    def __init__(self, rate):
        self.rate = rate
        self.partials = np.arange(1, HARMONICS + 1, dtype=np.float64)
        self.phase = np.zeros(4)
        self.freq = self.OPEN.copy()
        self.level = np.zeros(4)
        self.bands = []
        for center, q, mix in [(280, 1.4, .22), (520, 1.8, .24), (1050, 2.5, .20)]:
            b, a = iirpeak(center, q, fs=rate)
            self.bands.append((b, a, mix, np.zeros(max(len(a), len(b)) - 1)))

    def process(self, action, frames):
        # The final gate is a genuinely selectable silent/non-silent decision.
        fingers = np.clip(action[:4], 0, 1)
        contacts = np.clip(action[4:8], 0, 1) * float(action[11] >= .5)
        speed = float(np.clip(action[8], 0, 1))
        pressure = float(np.clip(action[9], 0, 1))
        position = float(np.clip(action[10], 0, 1))
        target_freq = self.OPEN / (1.0 - .75 * fingers)
        targets = contacts * speed * pressure
        idx = np.arange(1, frames + 1, dtype=np.float64)
        n = self.partials
        frac = .035 + .13 * position
        weights = (np.abs(np.sin(np.pi * n * frac)) /
                   max(abs(np.sin(np.pi * frac)), 1e-9)) / n**1.25
        weights *= 1 + (pressure - .5) * (n - 1) / (2 * len(n))
        weights /= max(np.sum(weights), 1e-12)
        out = np.zeros(frames, dtype=np.float64)
        for i in range(4):
            f = np.linspace(self.freq[i], target_freq[i], frames)
            self.freq[i] = target_freq[i]
            phase = self.phase[i] + 2 * np.pi * np.cumsum(f) / self.rate
            self.phase[i] = phase[-1] % (2 * np.pi)
            tau = .025 if targets[i] > self.level[i] else .065
            amp = targets[i] + (self.level[i] - targets[i]) * np.exp(-idx / (self.rate * tau))
            self.level[i] = amp[-1]
            # Avoid high-frequency aliasing when fingers move up the string.
            anti_alias = np.clip((.46 * self.rate - n[:, None] * f[None, :]) /
                                 (.06 * self.rate), 0, 1)
            out += amp * np.sum(weights[:, None] * anti_alias *
                                np.sin(n[:, None] * phase[None, :]), axis=0)
        colored = .55 * out
        for i, (b, a, mix, zi) in enumerate(self.bands):
            band, zi = lfilter(b, a, out, zi=zi)
            self.bands[i] = (b, a, mix, zi)
            colored += mix * band
        return (MASTER_VOLUME * np.tanh(colored)).astype(np.float32)


class Creature:
    def __init__(self):
        self.rng = np.random.default_rng(RANDOM_SEED)
        torch.manual_seed(RANDOM_SEED)
        # Microphone: 12 normalized spectral bands, RMS, change in RMS.
        self.feature_count = 14
        # Observation: current sound + 3-frame smoothed sound + previous action + needs.
        self.obs_count = self.feature_count * 2 + 12 + 4
        self.actor = make_mlp(self.obs_count, 12)
        self.reward_net = make_mlp(26 + 4, 1)
        self.actor_opt = torch.optim.Adam(self.actor.parameters(), lr=0.0002)
        self.reward_opt = torch.optim.Adam(self.reward_net.parameters(), lr=0.001)
        self.needs = np.full(4, .65, dtype=np.float32)
        # Keep all 26 slots for compatibility with existing saved checkpoints.
        # Only the nine home-row slots are accessible to the user.
        # Fixed latent physiology. Its meaning is not announced to the user.
        self.key_effects = self.rng.normal(0, .11, (26, 4)).astype(np.float32)
        self.key_effects *= self.rng.uniform(.4, 1, (26, 4)).astype(np.float32)
        self.depletion = self.rng.uniform(.001, .004, 4).astype(np.float32)
        self.prev_action = np.zeros(12, dtype=np.float32)
        self.prev_action[11] = 0
        self.features = np.zeros(self.feature_count, dtype=np.float32)
        self.smoothed = np.zeros(self.feature_count, dtype=np.float32)
        self.last_rms = 0.0
        self.history = collections.deque(maxlen=MAX_TRAINING_HISTORY)
        self.reward_examples = collections.deque(maxlen=5000)
        self.num_keys = 0
        self.num_updates = 0
        self.last_tick = time.monotonic()
        self.current_action = self.prev_action.copy()
        self.load()

    def observe_audio(self, audio):
        audio = np.asarray(audio, dtype=np.float32)
        rms = float(np.sqrt(np.mean(audio * audio) + 1e-12))
        spectrum = np.abs(np.fft.rfft(audio * np.hanning(len(audio))))
        bins = np.geomspace(1, max(2, len(spectrum) - 1), 13).astype(int)
        bands = np.array([np.mean(spectrum[bins[i]:max(bins[i]+1, bins[i+1])])
                          for i in range(12)], dtype=np.float32)
        bands = np.log1p(bands)
        bands /= max(np.linalg.norm(bands), 1e-9)
        self.features = np.concatenate((bands, [min(rms * 8, 2),
                                                min(abs(rms-self.last_rms) * 8, 2)])).astype(np.float32)
        self.last_rms = rms
        self.smoothed = .85 * self.smoothed + .15 * self.features

    def observation(self):
        return np.concatenate((self.features, self.smoothed, self.prev_action,
                               self.needs)).astype(np.float32)

    def decide(self):
        obs = self.observation()
        with torch.no_grad():
            mu = self.actor(torch.from_numpy(obs)).numpy()
        # Exploration remains active; this is online learning.
        raw = np.clip(mu[:11] + self.rng.normal(0, .55, 11), -8, 8)
        continuous = 1 / (1 + np.exp(-raw))
        p_play = 1 / (1 + np.exp(-np.clip(mu[11], -8, 8)))
        gate = float(self.rng.random() < p_play)
        action = np.concatenate((continuous, [gate])).astype(np.float32)
        self.history.append((obs.copy(), np.concatenate((raw, [gate])).astype(np.float32)))
        self.prev_action = action.copy()
        self.current_action = action
        return action

    def tick(self):
        now = time.monotonic()
        dt = min(now - self.last_tick, 1.0)
        self.last_tick = now
        self.needs = np.clip(self.needs - self.depletion * dt, 0, 1)

    def key(self, index):
        if not 0 <= index < 26:
            return
        before = self.needs.copy()
        # The need dynamics are fixed and secret, not controlled by the reward NN.
        self.needs = np.clip(before + self.key_effects[index], 0, 1)
        # Improvement in homeostasis is the teacher for the reward network.
        deficit = lambda n: float(np.sum((1 - n) ** 2))
        actual_reward = np.clip(deficit(before) - deficit(self.needs), -.5, .5)
        keyvec = np.zeros(26, dtype=np.float32)
        keyvec[index] = 1
        x = np.concatenate((keyvec, before)).astype(np.float32)
        self.reward_examples.append((x, np.float32(actual_reward)))
        self.num_keys += 1
        if DEBUG_SHOW_KEYS:
            print(f"[key {chr(ord('A') + index)}] "
                  f"need delta={np.round(self.needs - before, 3)} "
                  f"reward={float(actual_reward):+.3f}", flush=True)
        # Before this small NN has learned enough, favor the real observed change.
        with torch.no_grad():
            predicted = float(self.reward_net(torch.from_numpy(x)).item())
        reliance = min(.8, self.num_keys / 60)
        reinforcement = (1-reliance)*actual_reward + reliance*np.clip(predicted, -.5, .5)
        self.update_actor(float(reinforcement))
        self.train_reward_net()
        # No printed reward/needs/key meanings. Only interaction is visible.

    def update_actor(self, reward):
        if not self.history or abs(reward) < 1e-7:
            return
        recent = list(self.history)
        states = torch.from_numpy(np.stack([s for s, a in recent]))
        played = torch.from_numpy(np.stack([a for s, a in recent]))
        mu = self.actor(states)
        sigma = .55
        dist = torch.distributions.Normal(mu[:, :11], sigma)
        logp = dist.log_prob(played[:, :11]).sum(dim=1)
        logp += torch.distributions.Bernoulli(logits=mu[:, 11]).log_prob(played[:, 11])
        # Credit recent behavior, with a gradual delay decay for late keypresses.
        weights = torch.tensor([.91**(len(recent)-i-1) for i in range(len(recent))], dtype=torch.float32)
        weights /= weights.sum()
        # Reward is not a supervised key label; key meanings can be discovered.
        loss = -(logp * weights * reward).sum()
        self.actor_opt.zero_grad()
        loss.backward()
        nn.utils.clip_grad_norm_(self.actor.parameters(), 2.0)
        self.actor_opt.step()
        self.num_updates += 1
        # Avoid counting the same actions repeatedly on rapid keypresses.
        self.history.clear()

    def train_reward_net(self):
        if not self.reward_examples:
            return
        for _ in range(REWARD_TRAINING_STEPS):
            ids = self.rng.integers(0, len(self.reward_examples), size=min(32, len(self.reward_examples)))
            batch = [self.reward_examples[int(i)] for i in ids]
            x = torch.from_numpy(np.stack([v[0] for v in batch]))
            y = torch.from_numpy(np.array([v[1] for v in batch], dtype=np.float32)).unsqueeze(1)
            pred = self.reward_net(x)
            loss = torch.mean((pred - y)**2)
            self.reward_opt.zero_grad()
            loss.backward()
            self.reward_opt.step()

    def save(self):
        data = {
            'version': 1, 'actor': self.actor.state_dict(),
            'reward_net': self.reward_net.state_dict(),
            'actor_opt': self.actor_opt.state_dict(),
            'reward_opt': self.reward_opt.state_dict(),
            'needs': self.needs, 'key_effects': self.key_effects,
            'depletion': self.depletion, 'prev_action': self.prev_action,
            'smoothed': self.smoothed, 'num_keys': self.num_keys,
            'num_updates': self.num_updates, 'rng': self.rng.bit_generator.state,
            'reward_examples': list(self.reward_examples),
        }
        temp = SAVE_FILE + '.tmp'
        torch.save(data, temp)
        os.replace(temp, SAVE_FILE)

    def load(self):
        if not os.path.exists(SAVE_FILE):
            return
        # Only load your own locally created checkpoint; pickle can execute code.
        try:
            data = torch.load(SAVE_FILE, map_location='cpu', weights_only=False)
            if data.get('version') != 1:
                raise ValueError('incompatible checkpoint version')
            self.actor.load_state_dict(data['actor'])
            self.reward_net.load_state_dict(data['reward_net'])
            self.actor_opt.load_state_dict(data['actor_opt'])
            self.reward_opt.load_state_dict(data['reward_opt'])
            for name in ('needs', 'key_effects', 'depletion', 'prev_action', 'smoothed'):
                setattr(self, name, data[name])
            self.num_keys = data['num_keys']
            self.num_updates = data['num_updates']
            self.rng.bit_generator.state = data['rng']
            self.reward_examples.extend(data['reward_examples'])
            print('Previous experience loaded.')
        except Exception as exc:
            raise RuntimeError(f'Cannot load {SAVE_FILE}: {exc}') from exc


def show_debug_keys(creature):
    """Reveal home-row key-to-need effects only when explicitly enabled."""
    print("[debug] Home-row key effects (columns = needs 1, 2, 3, 4):")
    for letter in HOME_KEYS:
        index = ord(letter) - ord('a')
        print(f"  {letter.upper()}: {np.array2string(creature.key_effects[index], precision=3)}")
    print("[debug] Positive delta replenishes a need; negative delta depletes it.", flush=True)


def show_debug_needs(creature):
    values = " ".join(f"{i + 1}={value:.3f}" for i, value in enumerate(creature.needs))
    print(f"[needs] {values}", flush=True)


def main():
    import pyaudio
    if os.name != 'nt':
        raise RuntimeError('This first version uses Windows msvcrt for keyboard input.')
    import msvcrt

    creature = Creature()
    violin = Violin(SAMPLE_RATE)
    pa = pyaudio.PyAudio()
    stream_in = stream_out = None
    last_save = time.monotonic()
    last_debug = time.monotonic()
    block_index = 0
    try:
        stream_in = pa.open(format=pyaudio.paFloat32, channels=1, rate=SAMPLE_RATE,
                            input=True, frames_per_buffer=BLOCK_SIZE,
                            input_device_index=INPUT_DEVICE_INDEX)
        stream_out = pa.open(format=pyaudio.paFloat32, channels=1, rate=SAMPLE_RATE,
                             output=True, frames_per_buffer=BLOCK_SIZE,
                             output_device_index=OUTPUT_DEVICE_INDEX)
        print('Violin creature awake. Use A S D F G H J K L; ESC to save and quit.')
        if DEBUG_SHOW_KEYS:
            show_debug_keys(creature)
        if DEBUG_SHOW_NEEDS:
            show_debug_needs(creature)
        if not DEBUG_SHOW_NEEDS and not DEBUG_SHOW_KEYS:
            print('Internal needs and key meanings are intentionally hidden.')
        print('Use headphones / low volume for the first test.')
        while True:
            while msvcrt.kbhit():
                key = msvcrt.getwch()
                if key == '\x1b':
                    return
                if len(key) == 1 and key.lower() in HOME_KEYS:
                    creature.key(ord(key.lower()) - ord('a'))
                elif key in ('\x00', '\xe0') and msvcrt.kbhit():
                    msvcrt.getwch()  # Consume Windows special-key scan code

            # Dedicated microphone: audio output does not feed the microphone.
            data = stream_in.read(BLOCK_SIZE, exception_on_overflow=False)
            incoming = np.frombuffer(data, dtype=np.float32)
            creature.observe_audio(incoming)
            creature.tick()
            if DEBUG_SHOW_NEEDS and time.monotonic() - last_debug >= DEBUG_EVERY_SECONDS:
                show_debug_needs(creature)
                last_debug = time.monotonic()
            if block_index % CONTROL_EVERY_BLOCKS == 0:
                creature.decide()
            sound = violin.process(creature.current_action, BLOCK_SIZE)
            stream_out.write(sound.tobytes())
            block_index += 1
            if time.monotonic() - last_save >= SAVE_EVERY_SECONDS:
                creature.save()
                last_save = time.monotonic()
    except KeyboardInterrupt:
        pass
    finally:
        print('\nSaving...')
        creature.save()
        for stream in (stream_in, stream_out):
            if stream is not None:
                stream.stop_stream()
                stream.close()
        pa.terminate()
        print('Saved. Goodbye.')


if __name__ == '__main__':
    main()
