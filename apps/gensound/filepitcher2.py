import wave
import numpy as np
import librosa
from scipy.signal import butter, lfilter

def load_audio(audio_path):
    """Loads WAV audio into a float32 numpy array and sample rate."""
    return librosa.load(audio_path, sr=None)

def save_audio_wave(output_path, y, sr):
    """Converts normalized float audio [-1.0, 1.0] to 16-bit PCM and writes to WAV."""
    y_int16 = np.clip(y * 32767.0, -32768, 32767).astype(np.int16)
    with wave.open(output_path, 'wb') as wav_file:
        wav_file.setnchannels(1)      # Mono output
        wav_file.setsampwidth(2)    # 16-bit PCM
        wav_file.setframerate(sr)
        wav_file.writeframes(y_int16.tobytes())

def shift_pitch(y, sr, semitones):
    """Shifts pitch without altering tempo."""
    if semitones == 0.0:
        return y
    return librosa.effects.pitch_shift(y, sr=sr, n_steps=semitones)

def shift_formants(y, factor):
    """Modifies vocal timbre/formants using spectral envelope stretching."""
    if factor == 1.0:
        return y
    
    stft = librosa.stft(y)
    mag, phase = librosa.magphase(stft)
    
    n_bins = mag.shape[0]
    new_bins = int(n_bins / factor)
    
    mag_warped = np.zeros_like(mag)
    x_old = np.linspace(0, 1, n_bins)
    x_new = np.linspace(0, 1, new_bins)
    
    for i in range(mag.shape[1]):
        spec_slice = mag[:, i]
        interpolated = np.interp(x_new, x_old, spec_slice)
        
        if factor > 1.0:
            mag_warped[:len(interpolated[:n_bins]), i] = interpolated[:n_bins]
        else:
            mag_warped[:, i] = np.resize(interpolated, n_bins)
            
    stft_warped = mag_warped * phase
    return librosa.istft(stft_warped)

def high_pass_filter(y, sr, cutoff_hz, order=5):
    """Attenuates frequencies below cutoff_hz."""
    if cutoff_hz <= 0.0:
        return y
    nyquist = 0.5 * sr
    b, a = butter(N=order, Wn=cutoff_hz / nyquist, btype='high')
    return lfilter(b, a, y)

def low_pass_filter(y, sr, cutoff_hz, order=5):
    """Attenuates frequencies above cutoff_hz."""
    nyquist = 0.5 * sr
    if cutoff_hz >= nyquist:
        return y
    b, a = butter(N=order, Wn=cutoff_hz / nyquist, btype='low')
    return lfilter(b, a, y)

def noise_gate(y, threshold_db=-40.0, frame_length=2048, hop_length=512):
    """Mutes audio frames where the RMS level falls below threshold_db."""
    rms = librosa.feature.rms(y=y, frame_length=frame_length, hop_length=hop_length)[0]
    threshold_amp = 10 ** (threshold_db / 20.0)
    
    # Generate smoothed gain envelope to avoid digital clicks
    mask = (rms >= threshold_amp).astype(np.float32)
    mask_interp = np.interp(
        np.arange(len(y)), 
        np.arange(len(mask)) * hop_length, 
        mask
    )
    return y * mask_interp

def shift_tempo(y, rate):
    """Stretches or compresses time (tempo) without affecting pitch."""
    if rate == 1.0:
        return y
    return librosa.effects.time_stretch(y, rate=rate)

def shift_speed(y, sr, rate):
    """Changes playback speed, altering both tempo and pitch simultaneously."""
    if rate == 1.0:
        return y
    # Resampling changes sample count; playing back at original sr alters pitch & tempo together
    return librosa.resample(y, orig_sr=sr, target_sr=int(sr * rate))

def trim_silence(y, top_db=60, frame_length=2048, hop_length=512):
    """
    Trims leading and trailing silence from the audio signal.
    
    Parameters:
    - top_db: The threshold (in decibels) below the peak to consider as silence.
            Lower values trim less (stricter silence), higher values trim more.
    """
    y_trimmed, _ = librosa.effects.trim(
        y, 
        top_db=top_db, 
        frame_length=frame_length, 
        hop_length=hop_length
    )
    return y_trimmed



# Pipeline Processing Example
if __name__ == "__main__":
    audio_file = "Recording5.wav"
    output_file = "processed_output.wav"
    
    # 1. Load Audio
    y, sr = load_audio(audio_file)
    
    # 2. Chain operations in sequence
    y = noise_gate(y, threshold_db=-35.0)
    y = shift_pitch(y, sr, semitones=2.12)
    y = shift_formants(y, factor=0.91)
    y = high_pass_filter(y, sr, cutoff_hz=259.0)
    y = low_pass_filter(y, sr, cutoff_hz=8000.0)
    y = shift_tempo(y, rate=1.1)    # 10% faster (pitch-preserved)
    y = shift_speed(y, sr, rate=0.95) # 5% slower (pitch drops accordingly)
    
    # 3. Export
    save_audio_wave(output_file, y, sr)
    print("Processing complete.")
