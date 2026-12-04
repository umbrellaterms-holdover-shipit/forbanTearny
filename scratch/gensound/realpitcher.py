import numpy as np
import librosa
from scipy.signal import butter, lfilter
import pyaudio

# Real-time configuration parameters
CHUNK = 4096             # Number of samples per buffer
RATE = 44100             # Sampling rate (lower sample rate reduces latency and CPU load)
CHANNELS = 1             # Mono input/output
FORMAT = pyaudio.paFloat32 # Float32 makes it easy to work directly with math/librosa [-1.0, 1.0]

# Processing settings
PITCH_STEPS = 2.12       # Semitones up/down
FORMANT_FACTOR = 0.91    # Timbre shift (>1 smaller, <1 larger)
HP_CUTOFF = 259.0        # High-pass cutoff frequency in Hz

def process_chunk(audio_chunk, sr, pitch_steps, formant_factor, hp_cutoff):
    """Processes a single real-time audio buffer."""
    if len(audio_chunk) == 0:
        return audio_chunk

    # 1. Pitch shifting
    if pitch_steps != 0.0:
        audio_chunk = librosa.effects.pitch_shift(audio_chunk, sr=sr, n_steps=pitch_steps)

    # 2. Timbre / Formant modification via STFT magnitude warping
    if formant_factor != 1.0:
        stft = librosa.stft(audio_chunk, n_fft=1024, hop_length=256)
        mag, phase = librosa.magphase(stft)
        
        n_bins = mag.shape[0]
        new_bins = int(n_bins / formant_factor)
        
        mag_warped = np.zeros_like(mag)
        x_old = np.linspace(0, 1, n_bins)
        x_new = np.linspace(0, 1, new_bins)
        
        for i in range(mag.shape[1]):
            spec_slice = mag[:, i]
            interpolated = np.interp(x_new, x_old, spec_slice)
            
            if formant_factor > 1.0:
                mag_warped[:len(interpolated[:n_bins]), i] = interpolated[:n_bins]
            else:
                mag_warped[:, i] = np.resize(interpolated, n_bins)
                
        stft_warped = mag_warped * phase
        audio_chunk = librosa.istft(stft_warped, hop_length=256, length=len(audio_chunk))

    # 3. High-Pass Filter
    if hp_cutoff > 0.0:
        nyquist = 0.5 * sr
        b, a = butter(5, hp_cutoff / nyquist, btype='high')
        audio_chunk = lfilter(b, a, audio_chunk)

    return audio_chunk

# Initialize PyAudio
p = pyaudio.PyAudio()

# Open Stream (Input from Microphone, Output to Speakers/Headphones)
stream = p.open(
    format=FORMAT,
    channels=CHANNELS,
    rate=RATE,
    input=True,
    output=True,
    frames_per_buffer=CHUNK,
    input_device_index=1,
)

print("* Streaming live. Speak into your microphone. Press Ctrl+C to stop.")

try:
    while True:
        # Read raw bytes from microphone
        data_bytes = stream.read(CHUNK, exception_on_overflow=False)
        
        # Convert raw byte string to a NumPy float32 array
        audio_in = np.frombuffer(data_bytes, dtype=np.float32)
        
        # Apply processing pipeline
        audio_out = process_chunk(audio_in, RATE, PITCH_STEPS, FORMANT_FACTOR, HP_CUTOFF)
        
        # Ensure output length matches chunk size expected by the stream
        if len(audio_out) < CHUNK:
            audio_out = np.pad(audio_out, (0, CHUNK - len(audio_out)), mode='constant')
        elif len(audio_out) > CHUNK:
            audio_out = audio_out[:CHUNK]
            
        # Convert back to bytes and send to output stream
        stream.write(audio_out.astype(np.float32).tobytes())

except KeyboardInterrupt:
    print("\n* Stopping stream...")

finally:
    stream.stop_stream()
    stream.close()
    p.terminate()
