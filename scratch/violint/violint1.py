import numpy as np
from scipy.io import wavfile

sample_rate = 44100
duration = 4.0
frequency = 440.0

num_samples = int(sample_rate*duration)
t = np.arange(num_samples) / sample_rate

# Vibrato: Slowly modulate the fundamental frequency
vibrato_rate = 5.5
vibrato_depth = 0.006

phase = 2*np.pi * (
    frequency * t 
    - frequency * vibrato_depth
    / (2 * np.pi * vibrato_rate)
    * np.cos(2 * np.pi * vibrato_rate * t)
)

# Harmonic Structure
sound = np.zeros_like(t)

for harmonic in range(1, 25):
    amplitude = 1.0 / harmonic**1.3
    sound += amplitude * np.sin(harmonic * phase)

# Bow attack and release
attack = np.clip(t / 0.15, 0, 1)
release = np.clip((duration - t) / 0.4, 0, 1)

sound *= attack * release

#Normalize and save
sound /= np.max(np.abs(sound))
wavfile.write("violin.wav", sample_rate, (sound*32767).astype(np.int16))