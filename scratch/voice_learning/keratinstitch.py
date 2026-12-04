from forbantearny.config import resource_path
import os
import re
import glob
import time
import numpy as np
import soundfile as sf
import librosa
import pyaudio
import tensorflow as tf
from tensorflow import keras
from tensorflow.keras import layers
from g2p_en import G2p

# -------------------------------------------------------------------
# Audio Hardware I/O (Persistent Engine)
# -------------------------------------------------------------------
FORMAT = pyaudio.paInt16
CHANNELS = 1
RATE = 22050  # Matches standard Librosa resampling rate


class AudioEngine:
    """Manages audio output stream without repeatedly opening/closing PyAudio."""
    def __init__(self, sr=RATE):
        self.sr = sr
        self.p = pyaudio.PyAudio()

    def play(self, audio_np: np.ndarray):
        stream = self.p.open(format=FORMAT, channels=CHANNELS, rate=self.sr, output=True)
        audio_clipped = np.clip(audio_np, -1.0, 1.0)
        pcm_data = (audio_clipped * 32767.0).astype(np.int16).tobytes()
        
        stream.write(pcm_data)
        stream.stop_stream()
        stream.close()

    def close(self):
        self.p.terminate()


# -------------------------------------------------------------------
# Audio Database & DSP Concatenation Engine
# -------------------------------------------------------------------
class SpeechLibrary:
    def __init__(self, directory_path, sr=RATE):
        self.sr = sr
        self.db = {}
        self.symbol_to_id = {}
        self.id_to_symbol = {}
        self.max_variations = 0
        self.g2p = G2p()  # Persistent G2P instance
        
        if os.path.exists(directory_path):
            self._load_library(directory_path)

    def _load_library(self, directory_path):
        """
        Expects wav files named as [Label]NNN.wav:
        e.g., 'KWIHK001.wav', 'BRAWN001.wav', 'HH001.wav'
        """
        wav_files = glob.glob(os.path.join(directory_path, "*.wav"))
        raw_db = {}

        for filepath in wav_files:
            filename = os.path.basename(filepath)
            # Strip trailing 3-digit index and extension (e.g. 'KWIHK001.wav' -> 'KWIHK')
            match = re.match(r"^([A-Z0-9_]+?)(?=\d{3}\.wav$)", filename, re.IGNORECASE)
            
            if match:
                symbol = match.group(1).upper()
                audio, _ = librosa.load(filepath, sr=self.sr)
                if symbol not in raw_db:
                    raw_db[symbol] = []
                raw_db[symbol].append(audio)

        self.db = raw_db
        unique_symbols = sorted(list(self.db.keys()))
        
        self.symbol_to_id = {s: i for i, s in enumerate(unique_symbols)}
        self.id_to_symbol = {i: s for i, s in enumerate(unique_symbols)}
        
        for s in self.db:
            if len(self.db[s]) > self.max_variations:
                self.max_variations = len(self.db[s])
                
        print(f"[Library Loaded] {len(self.db)} unique units. Max variations: {self.max_variations}")

    def _group_phonemes_to_syllables(self, phonemes: list[str]) -> list[str]:
        """Groups G2P phoneme list into syllable labels matching extractor format."""
        syllables = []
        current = []

        for p in phonemes:
            current.append(p)
            # Vowels end with a stress digit 0-2
            if re.search(r'\d$', p):
                label = "".join([re.sub(r'\d', '', x) for x in current])
                syllables.append(label)
                current = []

        if current and syllables:
            syllables[-1] += "".join([re.sub(r'\d', '', x) for x in current])
        elif current:
            syllables.append("".join([re.sub(r'\d', '', x) for x in current]))

        return syllables

    def text_to_ids(self, text: str) -> list[int]:
        """Converts string input to valid library symbol IDs (handles phonemes or syllables)."""
        raw_tokens = self.g2p(text)
        phonemes = [t for t in raw_tokens if re.match(r'^[A-Z]+[0-2]?$', t)]
        
        # Try matching syllables first
        syllable_labels = self._group_phonemes_to_syllables(phonemes)
        unit_ids = []

        for syl in syllable_labels:
            if syl in self.symbol_to_id:
                unit_ids.append(self.symbol_to_id[syl])
            else:
                # Fallback to individual phoneme resolution if syllable isn't in DB
                for p in phonemes:
                    clean_p = re.sub(r"[0-2]", "", p)
                    if p in self.symbol_to_id:
                        unit_ids.append(self.symbol_to_id[p])
                    elif clean_p in self.symbol_to_id:
                        unit_ids.append(self.symbol_to_id[clean_p])

        return unit_ids

    def render_sequence(self, symbol_ids, variation_indices, crossfade_ms=15):
        """Stitches chosen audio variations together using Equal-Power Crossfading."""
        fade_samples = int(self.sr * (crossfade_ms / 1000.0))
        audio_chunks = []

        for s_id, var_idx in zip(symbol_ids, variation_indices):
            symbol = self.id_to_symbol[s_id]
            available_clips = self.db[symbol]
            chosen_clip = available_clips[var_idx % len(available_clips)]
            audio_chunks.append(chosen_clip)

        if not audio_chunks:
            return np.zeros(self.sr)

        out_signal = audio_chunks[0]

        for next_snippet in audio_chunks[1:]:
            if len(out_signal) < fade_samples or len(next_snippet) < fade_samples:
                out_signal = np.concatenate([out_signal, next_snippet])
                continue

            fade_out = np.cos(np.linspace(0, np.pi / 2, fade_samples))
            fade_in = np.sin(np.linspace(0, np.pi / 2, fade_samples))

            overlap_left = out_signal[-fade_samples:] * fade_out
            overlap_right = next_snippet[:fade_samples] * fade_in
            blended = overlap_left + overlap_right

            out_signal = np.concatenate([
                out_signal[:-fade_samples],
                blended,
                next_snippet[fade_samples:]
            ])

        return out_signal


# -------------------------------------------------------------------
# Keras Machine Learning Components
# -------------------------------------------------------------------
class SequencePolicyGenerator(keras.Model):
    """Outputs variation probabilities per unit index in the target sequence."""
    def __init__(self, vocab_size, max_variations):
        super().__init__()
        self.embed = layers.Embedding(vocab_size + 1, 32)
        self.latent_proj = layers.Dense(32)
        self.gru = layers.GRU(64, return_sequences=True)
        self.logits_out = layers.Dense(max_variations)

    def call(self, symbol_ids, latent_z):
        x = self.embed(symbol_ids)
        z_feat = self.latent_proj(latent_z)[:, None, :]
        
        x = x + z_feat
        h = self.gru(x)
        return self.logits_out(h)

    def sample_variation_pair(self, symbol_ids):
        z_a = tf.random.normal((1, 16))
        z_b = tf.random.normal((1, 16))

        logits_a = self(symbol_ids, z_a)
        logits_b = self(symbol_ids, z_b)

        indices_a = tf.squeeze(tf.random.categorical(logits_a[0], num_samples=1), axis=-1)
        indices_b = tf.squeeze(tf.random.categorical(logits_b[0], num_samples=1), axis=-1)

        return indices_a.numpy(), indices_b.numpy()


class DifferentiableScoringSurface(keras.Model):
    """Learns audio quality preferences using Bradley-Terry pairwise cross-entropy."""
    def __init__(self):
        super().__init__()
        self.scorer = keras.Sequential([
            layers.Conv1D(16, kernel_size=31, strides=4, padding="same", activation="swish"),
            layers.GlobalAveragePooling1D(),
            layers.Dense(32, activation="swish"),
            layers.Dense(1)
        ])
        self.optimizer = keras.optimizers.Adam(learning_rate=1e-3)

    def call(self, x, training=False):
        return self.scorer(x, training=training)

    def train_on_pair(self, winner_audio, loser_audio):
        """Updates preference surface using target comparison pair."""
        with tf.GradientTape() as tape:
            win_tensor = tf.convert_to_tensor(winner_audio[None, :, None], dtype=tf.float32)
            lose_tensor = tf.convert_to_tensor(loser_audio[None, :, None], dtype=tf.float32)

            r_win = self(win_tensor, training=True)
            r_lose = self(lose_tensor, training=True)
            
            logits = r_win - r_lose
            loss = tf.reduce_mean(
                tf.nn.sigmoid_cross_entropy_with_logits(
                    labels=tf.ones_like(logits), logits=logits
                )
            )

        grads = tape.gradient(loss, self.trainable_variables)
        self.optimizer.apply_gradients(zip(grads, self.trainable_variables))
        return float(loss)


# -------------------------------------------------------------------
# Interactive Loop & Tree Manager
# -------------------------------------------------------------------
def run_interactive_pipeline(wav_dir="phoneme_library", target_depth=5):
    lib = SpeechLibrary(directory_path=wav_dir)
    audio_hw = AudioEngine(sr=RATE)
    
    if not lib.db:
        print(f"Error: No valid .wav files found in directory '{wav_dir}'. Exiting.")
        audio_hw.close()
        return

    vocab_size = len(lib.symbol_to_id)
    generator = SequencePolicyGenerator(vocab_size, lib.max_variations)
    surface = DifferentiableScoringSurface()

    # Model Weights Setup
    gen_weights_file = "speech_gen.weights.h5"
    surf_weights_file = "speech_surf.weights.h5"

    dummy_ids = tf.zeros((1, 4), dtype=tf.int32)
    dummy_z = tf.zeros((1, 16))
    dummy_audio = tf.zeros((1, RATE * 2, 1))
    
    generator(dummy_ids, dummy_z)
    surface(dummy_audio)

    if os.path.exists(gen_weights_file):
        generator.load_weights(gen_weights_file)
    if os.path.exists(surf_weights_file):
        surface.load_weights(surf_weights_file)

    print("\n"*8)
    user_text = input("\nEnter text to synthesize: ").strip()
    symbol_ids = lib.text_to_ids(user_text)
    
    if not symbol_ids:
        print("Error: Could not parse text into available dictionary units.")
        audio_hw.close()
        return

    symbol_tensor = tf.convert_to_tensor([symbol_ids], dtype=tf.int32)
    
    initial_indices = np.zeros(len(symbol_ids), dtype=int)
    initial_audio = lib.render_sequence(symbol_ids, initial_indices)
    
    tree_stack = [(initial_indices, initial_audio)]
    depth = 0

    try:
        while depth < target_depth:
            print(f"\n--- Current Tree Depth {depth}/{target_depth} ---")
            current_indices, _ = tree_stack[-1]

            var_a, var_b = generator.sample_variation_pair(symbol_tensor)

            audio_a = lib.render_sequence(symbol_ids, var_a)
            audio_b = lib.render_sequence(symbol_ids, var_b)

            choice = ""
            while choice not in ["a", "b", "n"]:
                print("Playing Option A...")
                audio_hw.play(audio_a)
                time.sleep(0.1)

                print("Playing Option B...")
                audio_hw.play(audio_b)
                
                choice = input("Which is better? (A / B) or (N) for Neither: ").strip().lower()

            if choice == "n":
                print("Walking back...")
                if len(tree_stack) > 1:
                    tree_stack.pop()
                    depth -= 1
                else:
                    print("At root! Resampling initial candidates.")
                continue

            elif choice == "a":
                winner_var, winner_audio = var_a, audio_a
                loser_audio = audio_b
            elif choice == "b":
                winner_var, winner_audio = var_b, audio_b
                loser_audio = audio_a

            # Single pair gradient step
            loss = surface.train_on_pair(winner_audio, loser_audio)
            print(f"Scoring Surface updated. Pair Loss: {loss:.4f}")

            tree_stack.append((winner_var, winner_audio))
            depth += 1

        _, final_audio = tree_stack[-1]
        sf.write("final_synthesized_output.wav", final_audio, RATE)
        generator.save_weights(gen_weights_file)
        surface.save_weights(surf_weights_file)
        print("\nTarget depth reached. Saved result to 'final_synthesized_output.wav'.")

    finally:
        audio_hw.close()


if __name__ == "__main__":
    run_interactive_pipeline(wav_dir=str(resource_path('runtime') / 'phoneme_library'), target_depth=5)
