from forbantearny.config import resource_path
import re
import wave
from collections import defaultdict
import numpy as np
import librosa
from g2p_en import G2p


class SpeechSegmenter:
    """Extracts padded, anti-aliased speech units (phonemes or syllables) using DTW alignment."""

    def __init__(self, hop_length: int = 512, pad_ms: int = 35, min_duration_ms: int = 80):
        self.hop_length = hop_length
        self.pad_ms = pad_ms
        self.min_duration_ms = min_duration_ms
        self.g2p = G2p()

    def _sanitize_label(self, symbol: str) -> str:
        return re.sub(r'[^\w\-]', '_', symbol)

    def _get_phonemes(self, transcript: str) -> list[str]:
        tokens = self.g2p(transcript)
        return [t for t in tokens if re.match(r'^[A-Z]+[0-2]?$', t)]

    def _group_into_syllables(self, phonemes: list[str]) -> list[dict]:
        """Groups raw ARPAbet phonemes into syllable units based on vowel nuclei."""
        syllables = []
        current_phonemes = []
        current_indices = []

        for idx, p in enumerate(phonemes):
            current_phonemes.append(p)
            current_indices.append(idx)
            # ARPAbet vowels end with a stress digit (0, 1, or 2)
            is_vowel = bool(re.search(r'\d$', p))

            if is_vowel:
                # Syllable nucleus found; cluster current group
                label = "".join([re.sub(r'\d', '', x) for x in current_phonemes])
                syllables.append({
                    "label": label,
                    "phoneme_indices": list(current_indices)
                })
                current_phonemes = []
                current_indices = []

        # Flush any trailing consonants into the last syllable
        if current_indices and syllables:
            syllables[-1]["phoneme_indices"].extend(current_indices)
            syllables[-1]["label"] += "".join([re.sub(r'\d', '', x) for x in current_phonemes])

        return syllables if syllables else [{"label": "UNK", "phoneme_indices": list(range(len(phonemes)))}]

    def _compute_dtw_path(self, num_units: int, num_frames: int, onset_env: np.ndarray) -> np.ndarray:
        accumulated_cost = np.zeros((num_units, num_frames))
        expected_frame_per_unit = num_frames / num_units
        max_onset = np.max(onset_env) + 1e-8

        for i in range(num_units):
            expected_center = i * expected_frame_per_unit
            for j in range(num_frames):
                temporal_dist = abs(j - expected_center) / num_frames
                spectral_cost = 1.0 - (onset_env[j] / max_onset)
                accumulated_cost[i, j] = temporal_dist + 0.5 * spectral_cost

        _, wp = librosa.sequence.dtw(C=accumulated_cost, subseq=True)
        return wp[::-1]

    def _apply_fades(self, audio_chunk: np.ndarray, fade_samples: int = 128) -> np.ndarray:
        """Applies short linear fade-in and fade-out to prevent static pops/clicks."""
        if len(audio_chunk) < fade_samples * 2:
            return audio_chunk
        
        chunk = audio_chunk.copy()
        fade_in = np.linspace(0.0, 1.0, fade_samples)
        fade_out = np.linspace(1.0, 0.0, fade_samples)
        
        chunk[:fade_samples] *= fade_in
        chunk[-fade_samples:] *= fade_out
        return chunk

    def _write_wav(self, filepath: str, audio_data: np.ndarray, sample_rate: int):
        pcm_data = np.clip(audio_data * 32767.0, -32768, 32767).astype(np.int16)
        with wave.open(filepath, 'wb') as wf:
            wf.setnchannels(1)
            wf.setsampwidth(2)
            wf.setframerate(sample_rate)
            wf.writeframes(pcm_data.tobytes())

    def extract_syllables(self, wav_path: str, transcript: str) -> list[dict]:
        """Extracts recognizable syllable audio chunks with anti-click filtering."""
        phonemes = self._get_phonemes(transcript)
        if not phonemes:
            raise ValueError("No valid phonemes extracted from transcript.")

        syllable_defs = self._group_into_syllables(phonemes)
        
        y, sr = librosa.load(wav_path, sr=None)
        onset_env = librosa.onset.onset_strength(y=y, sr=sr, hop_length=self.hop_length)

        num_frames = len(onset_env)
        num_units = len(phonemes)

        wp = self._compute_dtw_path(num_units, num_frames, onset_env)

        # Map frame ranges to phoneme indices
        phoneme_frames = defaultdict(list)
        for phoneme_idx, frame_idx in wp:
            phoneme_frames[phoneme_idx].append(frame_idx)

        pad_samples = int((self.pad_ms / 1000.0) * sr)
        min_samples = int((self.min_duration_ms / 1000.0) * sr)
        
        counts = defaultdict(int)
        manifest = []

        for syl in syllable_defs:
            label = syl["label"]
            p_indices = syl["phoneme_indices"]

            # Aggregate frame ranges across all phonemes in this syllable
            all_frames = []
            for idx in p_indices:
                if idx in phoneme_frames:
                    all_frames.extend(phoneme_frames[idx])

            if not all_frames:
                continue

            start_frame = min(all_frames)
            end_frame = max(all_frames) + 1

            # Convert to sample indices with padding
            start_sample = max(0, librosa.frames_to_samples(start_frame, hop_length=self.hop_length) - pad_samples)
            end_sample = min(len(y), librosa.frames_to_samples(end_frame, hop_length=self.hop_length) + pad_samples)

            # Enforce minimum duration threshold
            if (end_sample - start_sample) < min_samples:
                diff = min_samples - (end_sample - start_sample)
                end_sample = min(len(y), end_sample + diff)

            # Slice and apply anti-pop window fading
            raw_chunk = y[start_sample:end_sample]
            audio_chunk = self._apply_fades(raw_chunk)

            counts[label] += 1
            occurrence = counts[label]
            clean_lbl = self._sanitize_label(label)
            filename = f"{resource_path('runtime')}/phoneme_library/{clean_lbl}{occurrence:03d}.wav"

            self._write_wav(filename, audio_chunk, sr)

            metadata = {
                "syllable": label,
                "occurrence": occurrence,
                "filename": filename,
                "duration_ms": (len(audio_chunk) / sr) * 1000,
                "start_time": start_sample / sr,
                "end_time": end_sample / sr,
            }
            manifest.append(metadata)
            print(f"Saved: {filename:<14} | Duration: {metadata['duration_ms']:.1f}ms | {metadata['start_time']:.3f}s -> {metadata['end_time']:.3f}s")

        return manifest


if __name__ == "__main__":
    segmenter = SpeechSegmenter(pad_ms=40, min_duration_ms=120)
    # manifest = segmenter.extract_syllables("recitation.wav", "The quick brown fox jumps over the lazy dog")

    with open('section.txt') as f:
        text = f.read()
    manifest = segmenter.extract_syllables("alice1.wav", text)
