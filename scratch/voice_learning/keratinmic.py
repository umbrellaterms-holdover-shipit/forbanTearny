import os
import numpy as np
import tensorflow as tf
from tensorflow import keras
from tensorflow.keras import layers
import pyaudio
import time

# -------------------------------------------------------------------
# PyAudio Configuration & I/O
# -------------------------------------------------------------------
FORMAT = pyaudio.paInt16
CHANNELS = 1
RATE = 16000
CHUNK = 1024

def countdown(seconds):
    for i in range(seconds):
        print(i)
        time.sleep(1)

    
def record_audio(duration=2.0) -> np.ndarray:
    p = pyaudio.PyAudio()
    stream = p.open(format=FORMAT, channels=CHANNELS, rate=RATE, input=True, frames_per_buffer=CHUNK, input_device_index=1)
    print("Recording starting in 3 seconds")
    countdown(3)
    print(f"\n[Recording {duration} seconds...]")
    frames = []
    for _ in range(0, int(RATE / CHUNK * duration)):
        data = stream.read(CHUNK)
        frames.append(data)
    stream.stop_stream()
    stream.close()
    p.terminate()
    print("[Recording Complete]")
    return np.frombuffer(b''.join(frames), dtype=np.int16)

def play_audio(audio_np: np.ndarray):
    p = pyaudio.PyAudio()
    stream = p.open(format=FORMAT, channels=CHANNELS, rate=RATE, output=True)
    stream.write(audio_np.tobytes())
    stream.stop_stream()
    stream.close()
    p.terminate()

def pyaudio_to_tensor(audio_np: np.ndarray) -> tf.Tensor:
    audio_float = audio_np.astype(np.float32) / 32768.0
    return tf.convert_to_tensor(audio_float[None, :, None], dtype=tf.float32)

def tensor_to_pyaudio(audio_tensor: tf.Tensor) -> np.ndarray:
    audio_np = tf.squeeze(audio_tensor).numpy()
    audio_np = np.clip(audio_np, -1.0, 1.0)
    return (audio_np * 32767.0).astype(np.int16)

# -------------------------------------------------------------------
# Keras Models
# -------------------------------------------------------------------
class DualPassAudioModel(keras.Model):
    def __init__(self):
        super().__init__()
        self.conv1 = layers.Conv1D(16, kernel_size=15, padding="same", activation="swish")
        self.conv2 = layers.Conv1D(1, kernel_size=15, padding="same", activation="tanh")
        self.latent_proj = layers.Dense(16)

    def call(self, inputs, latent=None, training=False):
        x = self.conv1(inputs)
        if latent is not None:
            x = x + self.latent_proj(latent)[:, None, :]
        
        modification = self.conv2(x)
        
        # RESIDUAL CONNECTION: Add modification to the original input.
        # This prevents immediate silence and forces the model to learn perturbations.
        return tf.clip_by_value(inputs + modification, -1.0, 1.0)

    def generate_pair(self, input_tensor):
        z_a = tf.random.normal((1, 8))
        z_b = tf.random.normal((1, 8))
        return self(input_tensor, latent=z_a), self(input_tensor, latent=z_b)

class DifferentiableScoringSurface(keras.Model):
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

    def train_on_history(self, node_history):
        if not node_history:
            return 0.0
        
        with tf.GradientTape() as tape:
            loss = 0.0
            for winner, loser in node_history:
                r_win = self(winner, training=True)
                r_lose = self(loser, training=True)
                logits = r_win - r_lose
                loss += tf.reduce_mean(
                    tf.nn.sigmoid_cross_entropy_with_logits(
                        labels=tf.ones_like(logits), logits=logits
                    )
                )
            loss = loss / len(node_history)
            
        grads = tape.gradient(loss, self.trainable_variables)
        self.optimizer.apply_gradients(zip(grads, self.trainable_variables))
        return float(loss)

# -------------------------------------------------------------------
# Interactive Loop & Tree Manager
# -------------------------------------------------------------------
def run_interactive_pipeline(target_depth=3):
    generator = DualPassAudioModel()
    surface = DifferentiableScoringSurface()
    
    gen_weights_file = "generator_weights.weights.h5"
    surf_weights_file = "surface_weights.weights.h5"
    
    dummy_input = tf.zeros((1, RATE*2, 1))
    generator.generate_pair(dummy_input)
    surface(dummy_input)

    if os.path.exists(gen_weights_file):
        generator.load_weights(gen_weights_file)
    if os.path.exists(surf_weights_file):
        surface.load_weights(surf_weights_file)

    raw_audio = record_audio(duration=50.0)
    root_tensor = pyaudio_to_tensor(raw_audio)
    
    # Use a stack to track our path down the tree
    tree_stack = [root_tensor]
    node_history = [] 

    depth = 0
    while depth < target_depth:
        print(f"\n--- Current Tree Depth {depth}/{target_depth} ---")
        current_tensor = tree_stack[-1]
        
        tensor_a, tensor_b = generator.generate_pair(current_tensor)
        
        
        choice = ""
        while choice not in ['a', 'b', 'n']:
            print("Playing Option A...")
            play_audio(tensor_to_pyaudio(tensor_a))
            
            print("Playing Option B...")
            play_audio(tensor_to_pyaudio(tensor_b))
            choice = input("Which is better? (A / B) or (N) for Neither (walk back): ").strip().lower()
            
        if choice == 'n':
            print("Both are bad! Walking back up the tree...")
            if len(tree_stack) > 1:
                tree_stack.pop() # Remove current parent, go back one step
                depth -= 1
            else:
                print("Already at the root! Regenerating from original audio.")
            # Skip surface training and don't append to tree_stack
            continue 
            
        elif choice == 'a':
            winner, loser = tensor_a, tensor_b
        elif choice == 'b':
            winner, loser = tensor_b, tensor_a
            
        node_history.append((winner, loser))
        loss = surface.train_on_history(node_history)
        print(f"Scoring Surface updated. Current Loss: {loss:.4f}")
        
        # Push winner to stack and move deeper
        tree_stack.append(winner)
        depth += 1

    generator.save_weights(gen_weights_file)
    surface.save_weights(surf_weights_file)
    print("\nTarget depth reached. Weights saved.")

if __name__ == "__main__":
    run_interactive_pipeline(target_depth=9)
