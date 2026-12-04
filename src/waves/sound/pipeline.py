import os
import wave
import glob
import yaml
import numpy as np
import librosa
from scipy.signal import butter, lfilter

# ==========================================
# Audio DSP Primitives
# ==========================================

def trim_silence(y, sr, top_db=60, frame_length=2048, hop_length=512):
    y_trimmed, _ = librosa.effects.trim(y, top_db=top_db, frame_length=frame_length, hop_length=hop_length)
    return y_trimmed, sr

def shift_pitch(y, sr, semitones=0.0):
    if semitones == 0.0:
        return y, sr
    return librosa.effects.pitch_shift(y, sr=sr, n_steps=semitones), sr

def shift_formants(y, sr, factor=1.0):
    if factor == 1.0:
        return y, sr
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
    return librosa.istft(stft_warped), sr

def high_pass_filter(y, sr, cutoff_hz=0.0, order=5):
    if cutoff_hz <= 0.0:
        return y, sr
    nyquist = 0.5 * sr
    b, a = butter(N=order, Wn=cutoff_hz / nyquist, btype='high')
    return lfilter(b, a, y), sr

def low_pass_filter(y, sr, cutoff_hz=20000.0, order=5):
    nyquist = 0.5 * sr
    if cutoff_hz >= nyquist:
        return y, sr
    b, a = butter(N=order, Wn=cutoff_hz / nyquist, btype='low')
    return lfilter(b, a, y), sr

def noise_gate(y, sr, threshold_db=-40.0, frame_length=2048, hop_length=512):
    rms = librosa.feature.rms(y=y, frame_length=frame_length, hop_length=hop_length)[0]
    threshold_amp = 10 ** (threshold_db / 20.0)
    mask = (rms >= threshold_amp).astype(np.float32)
    mask_interp = np.interp(np.arange(len(y)), np.arange(len(mask)) * hop_length, mask)
    return y * mask_interp, sr

def shift_tempo(y, sr, rate=1.0):
    if rate == 1.0:
        return y, sr
    return librosa.effects.time_stretch(y, rate=rate), sr

def shift_speed(y, sr, rate=1.0):
    if rate == 1.0:
        return y, sr
    return librosa.resample(y, orig_sr=sr, target_sr=int(sr * rate)), sr


EFFECT_REGISTRY = {
    "trim_silence": (trim_silence, "top_db"),
    "pitch_shift": (shift_pitch, "semitones"),
    "formant_shift": (shift_formants, "factor"),
    "high_pass_filter": (high_pass_filter, "cutoff_hz"),
    "low_pass_filter": (low_pass_filter, "cutoff_hz"),
    "noise_gate": (noise_gate, "threshold_db"),
    "tempo_shift": (shift_tempo, "rate"),
    "speed_shift": (shift_speed, "rate"),
}

# ==========================================
# AudioPipeline & AudioManager
# ==========================================

class AudioPipeline:
    def __init__(self, stages_config):
        self.pipeline_steps = []
        self._parse_stages(stages_config or {})

    def _parse_stages(self, stages_config):
        for stage_name, operations in stages_config.items():
            if not isinstance(operations, dict):
                continue
            for op_name, params in operations.items():
                if op_name not in EFFECT_REGISTRY:
                    raise ValueError(f"Unknown effect operation: '{op_name}' in {stage_name}")
                
                func, primary_param = EFFECT_REGISTRY[op_name]
                
                if isinstance(params, dict):
                    kwargs = params
                elif params is not None:
                    kwargs = {primary_param: params}
                else:
                    kwargs = {}
                
                self.pipeline_steps.append((op_name, func, kwargs))

    def process(self, y, sr):
        """Executes processing stages sequentially on in-memory audio data."""
        for op_name, func, kwargs in self.pipeline_steps:
            y, sr = func(y, sr, **kwargs)
        return y, sr


class AudioManager:
    def __init__(self, config_source):
        if isinstance(config_source, str):
            with open(config_source, 'r') as f:
                self.config = yaml.safe_load(f)
        else:
            self.config = config_source

        self.sources = self.config.get("sources", {})
        self.outputs = self.config.get("outputs", {})
        self.voices = self.config.get("voices", {})

    def get_pipeline(self, voice_name):
        """Instantiates an AudioPipeline for a given voice configuration key."""
        if voice_name not in self.voices:
            raise KeyError(f"Voice '{voice_name}' not defined in configuration.")
        
        voice_cfg = self.voices[voice_name]
        return AudioPipeline(voice_cfg.get("stages", {}))

    def _resolve_output_dir(self, voice_name):
        """Resolves target directory, appending voice folder subpath if requested."""
        voice_cfg = self.voices[voice_name]
        out_info = voice_cfg.get("output", {})

        if out_info.get("path"):
            base_out_dir = out_info["path"]
        else:
            out_key = out_info.get("name", "repo")
            if out_key not in self.outputs:
                raise KeyError(f"Output key '{out_key}' not found in outputs configuration.")
            base_out_dir = self.outputs[out_key]["path"]

        if out_info.get("voice_folder", False):
            out_dir = os.path.join(base_out_dir, voice_name)
        else:
            out_dir = base_out_dir

        os.makedirs(out_dir, exist_ok=True)
        return out_dir

    def process_file(self, voice_name, input_path, output_filename=None):
        """Processes a single audio file through the pipeline."""
        pipeline = self.get_pipeline(voice_name)
        out_dir = self._resolve_output_dir(voice_name)

        if output_filename is None:
            output_filename = os.path.basename(input_path)

        output_path = os.path.join(out_dir, output_filename)

        y, sr = librosa.load(input_path, sr=None)
        y_out, sr_out = pipeline.process(y, sr)

        y_int16 = np.clip(y_out * 32767.0, -32768, 32767).astype(np.int16)
        with wave.open(output_path, 'wb') as wav_file:
            wav_file.setnchannels(1)
            wav_file.setsampwidth(2)
            wav_file.setframerate(sr_out)
            wav_file.writeframes(y_int16.tobytes())

        return output_path

    def process_source(self, voice_name, source_key="repo", file_extensions=("*.wav", "*.flac", "*.mp3")):
        """Processes all matching audio files within a configured source folder in bulk."""
        if source_key not in self.sources:
            raise KeyError(f"Source key '{source_key}' not found in sources configuration.")

        source_dir = self.sources[source_key]["path"]
        if not os.path.exists(source_dir):
            raise FileNotFoundError(f"Source path does not exist: {source_dir}")

        audio_files = []
        for ext in file_extensions:
            audio_files.extend(glob.glob(os.path.join(source_dir, ext)))

        processed_paths = []
        for file_path in audio_files:
            out_path = self.process_file(voice_name, file_path)
            processed_paths.append(out_path)

        return processed_paths

if __name__ == "__main__":
    print("Beginning audio processing")
    manager = AudioManager("config/pitcher.yaml")

    # 1. Process an entire source folder in bulk using 'robot1' voice settings
    # Output files will be placed in: C:/Users/Admin/code/verbyNicks/var/sounds/output/robot1/

    processed_files = manager.process_source(
        voice_name="robot1", 
        source_key="repo"
    )

    processed_files = manager.process_source(
        voice_name="robot2", 
        source_key="repo"
    )
    
    print(f"Bulk processed {len(processed_files)} files.")

    # 2. Process a single specific file explicitly
    # single_out = manager.process_file(
    #     voice_name="robot1", 
    #     input_path="C:/Users/Admin/Documents/Sound Recordings/Recording5.wav"
    # )
    # print(f"Processed single file: {single_out}")
