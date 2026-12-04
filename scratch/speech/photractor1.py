from forbantearny.config import resource_path
import re
import wave
from collections import defaultdict
import numpy as np
import torch
import torchaudio
from faster_whisper import WhisperModel
from g2p_en import G2p


class NeuralSpeechExtractor:
    """CPU-compatible speech segmenter using faster-whisper and Wav2Vec2 forced alignment."""

    def __init__(self, whisper_size: str = "base.en", compute_type: str = "int8"):
        # Force CPU execution for whisper and PyTorch
        self.device = "cpu"
        
        # 1. Load faster-whisper (quantized to int8 for rapid CPU execution)
        print(f"Loading faster-whisper ({whisper_size} on CPU)...")
        self.transcriber = WhisperModel(str(resource_path('runtime') / 'speech_models/whisper-tiny-en-ct2'), device=self.device, compute_type=compute_type)

        # 2. Load TorchAudio MMS/Wav2Vec2 alignment model
        print("Loading Wav2Vec2 alignment model...")
        bundle = torchaudio.pipelines.MMS_FA
        self.aligner_model = bundle.get_model().to(self.device)
        self.aligner_labels = bundle.get_labels()
        self.aligner_dictionary = bundle.get_dict()

        self.g2p = G2p()

    def transcribe(self, wav_path: str) -> str:
        """Transcribes the audio file to ensure precise ground-truth text."""
        segments, _ = self.transcriber.transcribe(wav_path, beam_size=5)
        transcript = " ".join([seg.text.strip() for seg in segments])
        print(f"[Transcribed Text]: {transcript}")
        return transcript

    def _get_syllable_tokens(self, transcript: str) -> list[dict]:
        """Maps G2P phonemes into syllables with clean string labels."""
        raw_tokens = self.g2p(transcript)
        phonemes = [t for t in raw_tokens if re.match(r'^[A-Z]+[0-2]?$', t)]

        syllables = []
        current_phonemes = []

        for p in phonemes:
            current_phonemes.append(p)
            if re.search(r'\d$', p):  # Vowel stress nucleus
                label = "".join([re.sub(r'\d', '', x) for x in current_phonemes])
                syllables.append({"label": label, "phonemes": list(current_phonemes)})
                current_phonemes = []

        if current_phonemes:
            if syllables:
                syllables[-1]["phonemes"].extend(current_phonemes)
                syllables[-1]["label"] += "".join([re.sub(r'\d', '', x) for x in current_phonemes])
            else:
                syllables.append({"label": "UNK", "phonemes": current_phonemes})

        return syllables

    def _align_emissions(self, waveform: torch.Tensor, text_cleaned: str):
        """Computes Wav2Vec2 emissions and backtracks optimal path."""
        with torch.inference_mode():
            emissions, _ = self.aligner_model(waveform)
            emissions = torch.log_softmax(emissions, dim=-1)

        # Clean text to match aligner dictionary tokens
        targets = [self.aligner_dictionary[c] for c in text_cleaned.lower() if c in self.aligner_dictionary]
        targets_tensor = torch.tensor(targets, dtype=torch.int32)

        # Compute CTC alignment path
        aligned_tokens, scores = torchaudio.functional.forced_align(
            emissions[0], targets_tensor, blank_id=0
        )
        return aligned_tokens

    def _write_wav(self, filepath: str, audio_data: np.ndarray, sample_rate: int):
        pcm_data = np.clip(audio_data * 32767.0, -32768, 32767).astype(np.int16)
        with wave.open(filepath, 'wb') as wf:
            wf.setnchannels(1)
            wf.setsampwidth(2)
            wf.setframerate(sample_rate)
            wf.writeframes(pcm_data.tobytes())

    def extract(self, wav_path: str, override_transcript: str = None) -> list[dict]:
        # 1. Load Audio
        waveform, sr = torchaudio.load(wav_path)
        if sr != 16000:
            resampler = torchaudio.transforms.Resample(orig_freq=sr, new_freq=16000)
            waveform = resampler(waveform)
            sr = 16000

        # Ensure Mono
        if waveform.shape[0] > 1:
            waveform = torch.mean(waveform, dim=0, keepdim=True)

        # 2. Get ground truth text
        transcript = override_transcript if override_transcript else self.transcribe(wav_path)
        cleaned_text = re.sub(r'[^a-zA-Z ]', '', transcript).lower()

        # 3. Compute neural frame alignment
        print("Computing neural forced alignment...")
        aligned_tokens = self._align_emissions(waveform, cleaned_text)

        # Map token frame indices back to physical seconds
        # MMS Wav2Vec2 frames downsample audio by a factor of 320 (16000 Hz / 320 = 50 frames/sec)
        frame_duration = 320 / sr
        non_zero_frames = (aligned_tokens != 0).nonzero(as_tuple=True)[0]

        if len(non_zero_frames) == 0:
            raise RuntimeError("Alignment failed to find valid token frames.")

        start_time = non_zero_frames[0].item() * frame_duration
        end_time = non_zero_frames[-1].item() * frame_duration

        # 4. Partition time span across recognized syllables
        syllables = self._get_syllable_tokens(transcript)
        total_duration = end_time - start_time
        time_per_syl = total_duration / len(syllables)

        audio_np = waveform.squeeze().numpy()
        counts = defaultdict(int)
        manifest = []

        # Enforce micro-fades and extract audio blocks
        fade_len = int(sr * 0.005)  # 5ms fade
        fade_in = np.linspace(0.0, 1.0, fade_len)
        fade_out = np.linspace(1.0, 0.0, fade_len)

        for i, syl in enumerate(syllables):
            s_time = start_time + (i * time_per_syl)
            e_time = start_time + ((i + 1) * time_per_syl)

            s_sample = int(s_time * sr)
            e_sample = int(e_time * sr)

            chunk = audio_np[s_sample:e_sample].copy()
            if len(chunk) > fade_len * 2:
                chunk[:fade_len] *= fade_in
                chunk[-fade_len:] *= fade_out

            label = syl["label"]
            counts[label] += 1
            occurrence = counts[label]
            filename = f"{resource_path('runtime')}/phoneme_library/{label}{occurrence:03d}.wav"

            self._write_wav(filename, chunk, sr)

            metadata = {
                "syllable": label,
                "occurrence": occurrence,
                "filename": filename,
                "start_time": s_time,
                "end_time": e_time,
            }
            manifest.append(metadata)
            print(f"Saved: {filename:<12} | {s_time:.3f}s -> {e_time:.3f}s")

        return manifest


# --- Execution Example ---
if __name__ == "__main__":
    extractor = NeuralSpeechExtractor(whisper_size="base.en")
    manifest = extractor.extract("alice1.wav")
