import sys
import numpy as np
import pyaudio
import pywt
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

# Step 2: Analyze Recorded Buffer with Wavelets
wavelet_name = 'cmor1.5-1.0'

#Set target frequency range
min_freq, max_freq = 20.0, 250.0
num_frequencies = 500
frequencies = np.linspace(min_freq, max_freq, num=num_frequencies)

# Convert physical target frequencies (hz) into wavelet scales
scale0 = pywt.central_frequency(wavelet_name) * RATE
scales = scale0/frequencies

# Compute Continuous Wavelet Transform on the reccorded buffer
coefficients, _ = pywt.cwt(signal, scales, wavelet_name, sampling_period=1.0/RATE)

# Extract magnitude across the recording duration
magnitude = np.abs(coefficients)

# Average magnitude across time to produce a frequency spectrum
spectrum = np.mean(magnitude, axis=1)
spectrum_db = 20*np.log10(spectrum+1e-6)

# Step 3: Plot the figure
plt.figure(figsize=(10, 5))
plt.plot(frequencies, spectrum_db, color='teal', lw=1.5)
# plt.xscale('log')
plt.xscale('linear')
plt.xlim(min_freq, max_freq)
plt.xlabel('Frequency (Hz)')
plt.ylabel('Magnitude (db)')
plt.title('Wavelet Frequency Spectrum')
plt.grid(True, which='both', linestyle='--', alpha=0.5)
plt.tight_layout()
plt.show()