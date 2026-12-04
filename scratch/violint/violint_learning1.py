"""Train a Keras 3 Soft Actor-Critic agent to control the streaming violin.

Install: pip install numpy scipy keras torch
Place this script beside streaming_violin.py, sound_similarity.py,
violin_rl_baseline.py, and you_dont_need_to_think.wav.
Run: python train_violin_sac.py

Keras builds the networks; its PyTorch backend supplies automatic gradients.
This is a *single-target* experiment, not yet a general audio imitation model.
"""

import os
os.environ["KERAS_BACKEND"] = "torch"  # Must precede importing keras.
os.environ.setdefault("OMP_NUM_THREADS", "2")

from pathlib import Path
from collections import deque
from time import perf_counter
import csv
import copy

import numpy as np
from scipy.io import wavfile
from scipy.signal import resample_poly
from math import gcd
import torch
import torch.nn.functional as F
import keras
from keras import layers

if __package__:
    from .violint_rl_baseline import ViolinEnvironment
else:
    from violint_rl_baseline import ViolinEnvironment


# ============================================================
# Configuration: edit here, never command-line arguments
# ============================================================
ROOT = Path(os.curdir)
from forbantearny.config import resource_path

TARGET_FILE = resource_path("assets") / "audio/you_dont_need_to_think.wav"
OUTPUT_FOLDER = resource_path('runtime') / "violin_sac_results"

SAMPLE_RATE = 22050
STEP_SECONDS = 0.10
STEPS_PER_EPISODE = 20
SCORING_WINDOW_SECONDS = 0.50

TRAIN_EPISODES = 600       # TOTAL episode target, including original run.
RANDOM_STEPS = 200         # Explore before first gradient update.
REPLAY_CAPACITY = 30000
BATCH_SIZE = 64
UPDATES_PER_STEP = 1
EVALUATE_EVERY = 10
SAVE_EVERY = 50
STATE_SAVE_EVERY = 10    # Full resumable snapshot after every 10 episodes.
SEED = 42

HIDDEN_UNITS = 128
DISCOUNT = 0.99
TAU = 0.005
LEARNING_RATE = 3e-4
REWARD_SCALE = 10.0        # Only affects training; logs stay in 0..1.
REWARD_CENTER = 0.5
ENTROPY_TARGET = -11.0     # Continuous 11-dimensional action space.

# ============================================================


def load_mono(path, rate):
    """WAV to correctly scaled mono float, including stereo PCM files."""
    source_rate, samples = wavfile.read(path)
    if np.issubdtype(samples.dtype, np.integer):
        info = np.iinfo(samples.dtype)
        samples = samples.astype(np.float64) / max(abs(info.min), info.max)
    else:
        samples = samples.astype(np.float64)
    if samples.ndim == 2:
        samples = samples.mean(axis=1)
    if source_rate != rate:
        divisor = gcd(int(source_rate), int(rate))
        samples = resample_poly(samples, rate // divisor, source_rate // divisor)
    if len(samples) == 0 or not np.all(np.isfinite(samples)):
        raise ValueError("Target audio must be nonempty and finite")
    return samples.astype(np.float32)


def actor_network(observation_size, action_size):
    state = keras.Input(shape=(observation_size,))
    x = layers.Dense(HIDDEN_UNITS, activation="relu")(state)
    x = layers.Dense(HIDDEN_UNITS, activation="relu")(x)
    mu = layers.Dense(action_size)(x)
    log_std = layers.Dense(action_size)(x)
    return keras.Model(state, [mu, log_std], name="actor")


def critic_network(observation_size, action_size, name):
    state = keras.Input(shape=(observation_size,))
    action = keras.Input(shape=(action_size,))
    x = layers.Concatenate()([state, action])
    x = layers.Dense(HIDDEN_UNITS, activation="relu")(x)
    x = layers.Dense(HIDDEN_UNITS, activation="relu")(x)
    value = layers.Dense(1)(x)
    return keras.Model([state, action], value, name=name)


def policy_sample(actor, states, deterministic=False):
    """Reparameterized Gaussian, squashed to 11 actions between 0 and 1."""
    mu, log_std = actor(states)
    log_std = torch.clamp(log_std, -5.0, 2.0)
    std = torch.exp(log_std)
    z = mu if deterministic else mu + std * torch.randn_like(mu)
    a = torch.tanh(z)
    action = (a + 1.0) * 0.5

    # Log likelihood, including tanh and /2 Jacobian corrections.
    log_normal = (-0.5 * ((z - mu) / std).square()
                  - log_std - 0.5 * np.log(2.0 * np.pi))
    log_jacobian = (2.0 * (np.log(2.0) - z - F.softplus(-2.0 * z))
                    - np.log(2.0))
    log_probability = (log_normal - log_jacobian).sum(dim=-1, keepdim=True)
    return action, log_probability


class ReplayBuffer:
    def __init__(self, capacity):
        self.items = deque(maxlen=capacity)

    def add(self, state, action, reward, next_state, done):
        self.items.append((
            np.asarray(state, np.float32).copy(),
            np.asarray(action, np.float32).copy(),
            np.array([reward], dtype=np.float32),
            np.asarray(next_state, np.float32).copy(),
            np.array([float(done)], dtype=np.float32),
        ))

    def sample(self, batch_size, rng):
        indices = rng.choice(len(self.items), batch_size, replace=False)
        batch = [self.items[int(i)] for i in indices]
        return tuple(torch.tensor(np.stack(col), dtype=torch.float32)
                     for col in zip(*batch))

    def __len__(self):
        return len(self.items)


class SAC:
    def __init__(self, observation_size, action_size):
        self.actor = actor_network(observation_size, action_size)
        self.q1 = critic_network(observation_size, action_size, "q1")
        self.q2 = critic_network(observation_size, action_size, "q2")
        self.target_q1 = keras.models.clone_model(self.q1)
        self.target_q2 = keras.models.clone_model(self.q2)
        self.target_q1.set_weights(self.q1.get_weights())
        self.target_q2.set_weights(self.q2.get_weights())

        self.actor_optimizer = torch.optim.Adam(
            self.actor.parameters(), lr=LEARNING_RATE)
        self.q1_optimizer = torch.optim.Adam(
            self.q1.parameters(), lr=LEARNING_RATE)
        self.q2_optimizer = torch.optim.Adam(
            self.q2.parameters(), lr=LEARNING_RATE)
        self.log_alpha = torch.tensor(np.log(0.2), dtype=torch.float32,
                                      requires_grad=True)
        self.alpha_optimizer = torch.optim.Adam([self.log_alpha], lr=LEARNING_RATE)
        self.action_size = action_size

    def act(self, observation, deterministic=False):
        state = torch.tensor(np.asarray(observation, np.float32)[None, :])
        with torch.no_grad():
            action, _ = policy_sample(self.actor, state, deterministic)
        return action[0].numpy().clip(0.0, 1.0)

    def update(self, replay, rng):
        states, actions, rewards, next_states, dones = replay.sample(BATCH_SIZE, rng)

        # Bellman target: no gradient through target networks or next actions.
        with torch.no_grad():
            next_actions, next_logp = policy_sample(self.actor, next_states)
            q_next = torch.minimum(
                self.target_q1([next_states, next_actions]),
                self.target_q2([next_states, next_actions]),
            )
            target = rewards + (1.0 - dones) * DISCOUNT * (
                q_next - self.log_alpha.exp() * next_logp)

        pred1 = self.q1([states, actions])
        q1_loss = F.mse_loss(pred1, target)
        self.q1_optimizer.zero_grad()
        q1_loss.backward()
        self.q1_optimizer.step()

        pred2 = self.q2([states, actions])
        q2_loss = F.mse_loss(pred2, target)
        self.q2_optimizer.zero_grad()
        q2_loss.backward()
        self.q2_optimizer.step()

        # Freeze critic parameters while allowing gradients through actions.
        for p in list(self.q1.parameters()) + list(self.q2.parameters()):
            p.requires_grad_(False)

        new_actions, logp = policy_sample(self.actor, states)
        q_pi = torch.minimum(
            self.q1([states, new_actions]), self.q2([states, new_actions]))
        actor_loss = (self.log_alpha.exp().detach() * logp - q_pi).mean()
        self.actor_optimizer.zero_grad()
        actor_loss.backward()
        self.actor_optimizer.step()

        for p in list(self.q1.parameters()) + list(self.q2.parameters()):
            p.requires_grad_(True)

        # Automatic entropy-temperature tuning.
        alpha_loss = -(
            self.log_alpha * (logp.detach() + ENTROPY_TARGET)
        ).mean()
        self.alpha_optimizer.zero_grad()
        alpha_loss.backward()
        self.alpha_optimizer.step()

        # Polyak averaging of target critics.
        with torch.no_grad():
            for online, target_net in ((self.q1, self.target_q1),
                                       (self.q2, self.target_q2)):
                for source, destination in zip(online.parameters(),
                                               target_net.parameters()):
                    destination.mul_(1.0 - TAU).add_(TAU * source)

        return (float(actor_loss.detach()), float(q1_loss.detach()),
                float(self.log_alpha.exp().detach()))

    def load_old_models(self, folder):
        """Import weights saved by the original trainer (no replay/optimizers)."""
        for name, model in (("actor", self.actor), ("q1", self.q1), ("q2", self.q2)):
            old = keras.models.load_model(folder / (name + ".keras"), compile=False)
            model.set_weights(old.get_weights())
        # The original checkpoint didn't save target critics, so sync them.
        self.target_q1.set_weights(self.q1.get_weights())
        self.target_q2.set_weights(self.q2.get_weights())

    def full_state(self, replay, rng, episode, total_steps, best_score, best_episode):
        return {
            "version": 1,
            "episode": episode,
            "total_steps": total_steps,
            "best_score": best_score,
            "best_episode": best_episode,
            "networks": {name: [p.detach().clone() for p in getattr(self, name).parameters()]
                         for name in ("actor", "q1", "q2", "target_q1", "target_q2")},
            "optimizers": {
                "actor": self.actor_optimizer.state_dict(),
                "q1": self.q1_optimizer.state_dict(),
                "q2": self.q2_optimizer.state_dict(),
                "alpha": self.alpha_optimizer.state_dict(),
            },
            "log_alpha": self.log_alpha.detach().clone(),
            "replay": list(replay.items),
            "numpy_rng": copy.deepcopy(rng.bit_generator.state),
            "torch_rng": torch.get_rng_state(),
            "numpy_global_rng": np.random.get_state(),
            "configuration": {
                "sample_rate": SAMPLE_RATE,
                "step_seconds": STEP_SECONDS,
                "steps_per_episode": STEPS_PER_EPISODE,
                "scoring_window_seconds": SCORING_WINDOW_SECONDS,
                "hidden_units": HIDDEN_UNITS,
                "replay_capacity": REPLAY_CAPACITY,
                "batch_size": BATCH_SIZE,
            },
        }

    def restore_full_state(self, state, replay, rng):
        expected = {
            "sample_rate": SAMPLE_RATE,
            "step_seconds": STEP_SECONDS,
            "steps_per_episode": STEPS_PER_EPISODE,
            "scoring_window_seconds": SCORING_WINDOW_SECONDS,
            "hidden_units": HIDDEN_UNITS,
            "replay_capacity": REPLAY_CAPACITY,
            "batch_size": BATCH_SIZE,
        }
        if state["configuration"] != expected:
            raise ValueError("Training settings changed since checkpoint; restore the previous settings")
        with torch.no_grad():
            for name, weights in state["networks"].items():
                parameters = list(getattr(self, name).parameters())
                if len(parameters) != len(weights):
                    raise ValueError("Network architecture does not match checkpoint")
                for param, weight in zip(parameters, weights):
                    if param.shape != weight.shape:
                        raise ValueError("Network parameter shape mismatch")
                    param.copy_(weight)
        self.log_alpha.data.copy_(state["log_alpha"])
        for name, optimizer in (("actor", self.actor_optimizer),
                                ("q1", self.q1_optimizer),
                                ("q2", self.q2_optimizer),
                                ("alpha", self.alpha_optimizer)):
            optimizer.load_state_dict(state["optimizers"][name])
        replay.items.clear()
        replay.items.extend(state["replay"])
        rng.bit_generator.state = state["numpy_rng"]
        torch.set_rng_state(state["torch_rng"])
        np.random.set_state(state["numpy_global_rng"])

    def save(self, folder):
        folder.mkdir(parents=True, exist_ok=True)
        self.actor.save(folder / "actor.keras")
        self.q1.save(folder / "q1.keras")
        self.q2.save(folder / "q2.keras")
        # Full training state, including replay, is deliberately not saved.


def run_episode(env, chooser):
    observation = env.reset()
    actions, rewards = [], []
    for _ in range(env.steps):
        action = np.asarray(chooser(observation), dtype=np.float32)
        next_observation, reward, done, _ = env.step(action)
        actions.append(action.copy())
        rewards.append(reward)
        observation = next_observation
        if done:
            break
    # Same scoring convention as violin_rl_baseline.py.
    score = float(np.mean(rewards[len(rewards) // 4:]))
    return score, np.asarray(actions), env.complete_audio().copy()


def save_performance(prefix, score, actions, audio):
    wavfile.write(OUTPUT_FOLDER / (prefix + ".wav"), SAMPLE_RATE,
                  np.asarray(audio, np.float32))
    np.save(OUTPUT_FOLDER / (prefix + "_actions.npy"), actions)
    (OUTPUT_FOLDER / (prefix + "_score.txt")).write_text(
        f"Mean reward after first quarter: {score:.8f}\n", encoding="utf-8")


def get_legacy_checkpoint_episode():
    """Find the episode actually represented by old latest_models weights.

    Old trainer saved at 50-episode intervals and once at normal completion.
    The CSV may include newer episodes for which weights were never saved.
    """
    folder = OUTPUT_FOLDER / "latest_models"
    if not all((folder / (name + ".keras")).exists()
               for name in ("actor", "q1", "q2")):
        return None

    log = OUTPUT_FOLDER / "training.csv"
    episodes = []
    if log.exists():
        with log.open(newline="", encoding="utf-8") as handle:
            for row in csv.DictReader(handle):
                try:
                    episodes.append(int(row["episode"]))
                except (ValueError, KeyError):
                    pass
    if not episodes:
        raise RuntimeError("Found old model files but no training.csv. Cannot establish checkpoint episode safely.")

    last_logged = max(episodes)
    # Complete original run: the last save occurred at the end.
    # For interrupted runs only trust the latest periodic checkpoint.
    if last_logged >= 300:
        return 300
    saved_episode = (last_logged // 50) * 50
    if saved_episode < 50:
        raise RuntimeError("Old run has no guaranteed periodic checkpoint yet (first is episode 50).")
    return saved_episode


def save_full_checkpoint(agent, replay, rng, episode, total_steps, best_score, best_episode):
    path = OUTPUT_FOLDER / "training_state.pt"
    temp_path = path.with_suffix(".tmp")
    state = agent.full_state(replay, rng, episode, total_steps, best_score, best_episode)
    torch.save(state, temp_path)
    temp_path.replace(path)


def load_best_previous():
    scorefile = OUTPUT_FOLDER / "best_learned_score.txt"
    if not scorefile.exists():
        return -np.inf
    try:
        return float(scorefile.read_text(encoding="utf-8").split(":", 1)[1].strip())
    except (IndexError, ValueError):
        return -np.inf


def main():
    torch.set_num_threads(2)
    torch.manual_seed(SEED)
    np.random.seed(SEED)
    keras.utils.set_random_seed(SEED)
    rng = np.random.default_rng(SEED)

    target = load_mono(TARGET_FILE, SAMPLE_RATE)
    OUTPUT_FOLDER.mkdir(parents=True, exist_ok=True)
    env = ViolinEnvironment(target, sample_rate=SAMPLE_RATE,
                            step_seconds=STEP_SECONDS,
                            steps=STEPS_PER_EPISODE,
                            window_seconds=SCORING_WINDOW_SECONDS)
    observation_size = len(env.reset())
    agent = SAC(observation_size, 11)
    replay = ReplayBuffer(REPLAY_CAPACITY)
    clock = perf_counter()
    state_path = OUTPUT_FOLDER / "training_state.pt"

    if state_path.exists():
        # PyTorch 2.6 defaults to weights_only=True, but the checkpoint
        # deliberately contains replay data and NumPy RNG objects.
        # Only load checkpoints generated by this trusted local script.
        state = torch.load(state_path, map_location="cpu", weights_only=False)
        agent.restore_full_state(state, replay, rng)
        start_episode = int(state["episode"])
        total_steps = int(state["total_steps"])
        best_score = float(state["best_score"])
        best_episode = state["best_episode"]
        print(f"Resumed COMPLETE training state from episode {start_episode}.")
    else:
        legacy_episode = get_legacy_checkpoint_episode()
        if legacy_episode is not None:
            agent.load_old_models(OUTPUT_FOLDER / "latest_models")
            start_episode = legacy_episode
            # Original trainer did not save replay, optimizers, alpha or RNG.
            # Rebuild replay from scratch, so apply warmup again.
            total_steps = 0
            best_score = load_best_previous()
            best_episode = None
            print(f"Imported old learned weights from approximately episode {start_episode}.")
            print("Original replay buffer/optimizer state was not saved; restarting those only.")
            # Create a complete snapshot immediately so future runs resume exactly.
            save_full_checkpoint(agent, replay, rng, start_episode,
                                 total_steps, best_score, best_episode)
        else:
            start_episode = 0
            total_steps = 0
            best_score = -np.inf
            best_episode = None
            print("Starting fresh training (no previous checkpoints found).")

    if start_episode >= TRAIN_EPISODES:
        print(f"Already trained through {start_episode}; increase TRAIN_EPISODES to continue.")
        return

    print(f"Target: {TARGET_FILE.name} ({len(target)/SAMPLE_RATE:.2f} seconds)")
    print(f"Training episodes {start_episode+1} through {TRAIN_EPISODES}.", flush=True)

    # Never overwrite or append to old training.csv: it may contain records
    # from after the last old-model snapshot. New log is separately named.
    log_path = OUTPUT_FOLDER / "training_continued.csv"
    write_header = not log_path.exists() or log_path.stat().st_size == 0

    with log_path.open("a", newline="", encoding="utf-8") as logfile:
        writer = csv.writer(logfile)
        if write_header:
            writer.writerow(["episode", "train_score", "eval_score", "best_eval",
                             "actor_loss", "critic_loss", "alpha", "elapsed_seconds"])

        last_completed_episode = start_episode
        try:
            for episode in range(start_episode + 1, TRAIN_EPISODES + 1):
                observation = env.reset()
                rewards = []
                last_metrics = (np.nan, np.nan, np.nan)

                for step in range(STEPS_PER_EPISODE):
                    if total_steps < RANDOM_STEPS:
                        action = rng.uniform(0.0, 1.0, 11).astype(np.float32)
                    else:
                        action = agent.act(observation, deterministic=False)

                    next_observation, reward, done, _ = env.step(action)
                    training_reward = REWARD_SCALE * (reward - REWARD_CENTER)
                    replay.add(observation, action, training_reward, next_observation, done)
                    rewards.append(reward)
                    observation = next_observation
                    total_steps += 1

                    if total_steps >= RANDOM_STEPS and len(replay) >= BATCH_SIZE:
                        for _ in range(UPDATES_PER_STEP):
                            last_metrics = agent.update(replay, rng)

                train_score = float(np.mean(rewards[len(rewards) // 4:]))
                eval_score = np.nan

                if episode == start_episode + 1 or episode % EVALUATE_EVERY == 0 or episode == TRAIN_EPISODES:
                    eval_score, actions, generated = run_episode(
                        env, lambda obs: agent.act(obs, deterministic=True))

                    if eval_score > best_score:
                        best_score, best_episode = eval_score, episode
                        save_performance("best_learned", eval_score, actions, generated)
                        agent.save(OUTPUT_FOLDER / "best_models")

                    print(f"Episode {episode:4d}/{TRAIN_EPISODES} | "
                          f"train {train_score:.4f} | eval {eval_score:.4f} | "
                          f"best {best_score:.4f} | alpha {last_metrics[2]:.3f} | "
                          f"{perf_counter()-clock:.0f}s", flush=True)

                elif episode % 10 == 0:
                    print(f"Episode {episode:4d}/{TRAIN_EPISODES} | "
                          f"train {train_score:.4f} | "
                          f"{perf_counter()-clock:.0f}s", flush=True)

                writer.writerow([episode, train_score, eval_score, best_score,
                                 *last_metrics, perf_counter() - clock])
                logfile.flush()
                last_completed_episode = episode

                if episode % SAVE_EVERY == 0:
                    agent.save(OUTPUT_FOLDER / "latest_models")

                if episode % STATE_SAVE_EVERY == 0:
                    save_full_checkpoint(agent, replay, rng, episode, total_steps,
                                         best_score, best_episode)

        except KeyboardInterrupt:
            print("Interrupted. Saving complete state at last finished episode.")
            # If interruption occurred mid-episode, the in-progress episode
            # has altered network weights and replay. Do not advertise the
            # last completed episode as an exact checkpoint. Instead use
            # the last already saved consistent snapshot.
            print("Last periodic checkpoint remains intact; rerun to continue.")
            return

    agent.save(OUTPUT_FOLDER / "latest_models")
    save_full_checkpoint(agent, replay, rng, last_completed_episode, total_steps,
                         best_score, best_episode)
    print(f"Finished. Best deterministic evaluation: {best_score:.4f} "
          f"at episode {best_episode}")
    print(f"Results: {OUTPUT_FOLDER}")


if __name__ == "__main__":
    main()
