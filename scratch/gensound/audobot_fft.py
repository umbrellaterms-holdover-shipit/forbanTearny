import numpy as np
import pyaudio
from scipy.fft import rfft, rfftfreq
from scipy.signal.windows import hann
import matplotlib.pyplot as plt

# Recording Parameters
FORMAT = pyaudio.paInt16
CHANNELS = 1
RATE = 44100
RECORD_SECONDS = 6
CHUNK = 1024

# Step 1: Record Audio via PyAudio
p = pyaudio.PyAudio()

print(f'Recording for {RECORD_SECONDS} seconds')
stream = p.open(
    format=FORMAT,
    channels=CHANNELS,
    rate=RATE,
    input=True,
    frames_per_buffer=CHUNK
)

frames = []
for _ in range(0, int(RATE/CHUNK*RECORD_SECONDS)):
    data = stream.read(CHUNK, exception_on_overflow=False)
    numpy_data = np.frombuffer(data, dtype=np.int16)
    frames.append(numpy_data)

stream.stop_stream()
stream.close()
p.terminate()

print("Recording Complete. Processing...")

# Concatenate recorded chunks into a single 1D numpy array
signal = np.concatenate(frames).astype(np.float32)
time_axis = np.linspace(0, RECORD_SECONDS, num=len(signal))

# Step 2: Analyze recroded buffer with FFT
n_samples = len(signal)
windowed_signal = signal * hann(n_samples)

# Compute Real FFT and corresponding frequency bins
fft_complex = rfft(windowed_signal)
freqs = rfftfreq(n_samples, d=1.0/RATE)

# Magnitude on a dB scale
fft_magnitude = np.abs(fft_complex)
magnitude_db = 20 * np.log10(fft_magnitude + 1e-6)  # Add small value to avoid log(0)

# Step 3: Plot Spectrum
# Amplitude Plot
plt.figure(1, figsize=(10,5))
plt.plot(time_axis, signal, color='darkorange', lw=0.5)
plt.plot.title = "Figure 1: Time Domain Waveform"
plt.xlabel('Time (seconds)')
plt.ylabel('Raw PCM Amplitude (16 bit int)')
plt.grid(True, which='both', linestyle='--', alpha=0.5)
plt.tight_layout()

# Frequency Plot
plt.figure(2, figsize=(10, 5))
plt.plot(freqs, fft_magnitude, color='navy', lw=0.5)
# plt.xscale('log')
plt.xscale('linear')
plt.xlim(0, 444.4)
plt.xlabel('Frequency (Hz)')
plt.ylabel('Magnitude (linear scale)')
plt.title('FFT Frequency Spectrum')
plt.grid(True, which='both', linestyle='--', alpha=0.5)
plt.tight_layout()
plt.show()

