import wave
import numpy as np
import librosa
from scipy.signal import butter, lfilter
import os

def modify_pitch_and_timbre_wave(audio_path, output_path, pitch_shift_semitones=0.0, formant_shift_factor=1.0, hp_cutoff=0.0):
    """
    Modifies pitch and timbre independently using Librosa and saves via standard library 'wave'.
    """
    # 1. Load audio with Librosa (returns float32 array normalized between -1.0 and 1.0)
    y, sr = librosa.load(audio_path, sr=None)

    # 2. Pitch shifting
    if pitch_shift_semitones != 0.0:
        y = librosa.effects.pitch_shift(y, sr=sr, n_steps=pitch_shift_semitones)

    # 3. Timbre / Formant modification
    if formant_shift_factor != 1.0:
        stft = librosa.stft(y)
        mag, phase = librosa.magphase(stft)
        
        n_bins = mag.shape[0]
        new_bins = int(n_bins / formant_shift_factor)
        
        mag_warped = np.zeros_like(mag)
        x_old = np.linspace(0, 1, n_bins)
        x_new = np.linspace(0, 1, new_bins)
        
        for i in range(mag.shape[1]):
            spec_slice = mag[:, i]
            interpolated = np.interp(x_new, x_old, spec_slice)
            
            if formant_shift_factor > 1.0:
                mag_warped[:len(interpolated[:n_bins]), i] = interpolated[:n_bins]
            else:
                mag_warped[:, i] = np.resize(interpolated, n_bins)
                
        stft_warped = mag_warped * phase
        y = librosa.istft(stft_warped)

    # 4. High Pass Filter
    if hp_cutoff >  0.0:
        nyquist = 0.5 * sr
        b, a = butter(N=5, Wn=hp_cutoff/nyquist, btype='high') 
        y = lfilter(b, a, y)

    # 5. Convert float audio [-1.0, 1.0] back to 16-bit PCM integers
    y_int16 = np.clip(y * 32767.0, -32768, 32767).astype(np.int16)

    # 5. Write using the built-in wave module
    with wave.open(output_path, 'wb') as wav_file:
        wav_file.setnchannels(1)          # Mono output
        wav_file.setsampwidth(2)        # 2 bytes per sample (16-bit)
        wav_file.setframerate(sr)
        wav_file.writeframes(y_int16.tobytes())

# Example usage:
input_path = "C:/Users/Admin/Documents/Sound Recordings/"
input_filename = 'Thinking is Hard.wav'
input_filepath = os.path.join(input_path, input_filename)
modify_pitch_and_timbre_wave(input_filepath, f'Pitched {input_filename}', pitch_shift_semitones=2.12, formant_shift_factor=0.91, hp_cutoff=259.0)
print("Finished")