from forbantearny.config import resource_path
import glob
import os
import re
import scipy.io.wavfile as wav  # Used for simple loading/saving, or native wave
import numpy as np


class AudioStitcher:

    def __init__(
        self,
        recwords_dir=str(resource_path('runtime') / 'recwords'),
        sample_rate=16000,
        channels=1,
        sample_width=2,
    ):
        self.recwords_dir = recwords_dir
        self.sample_rate = sample_rate
        self.channels = channels
        self.sample_width = sample_width  # 2 bytes = 16-bit PCM

        # Pause durations in seconds
        self.word_pause_sec = 0.0003
        self.comma_pause_sec = 0.05
        self.sentence_pause_sec = 0.07

    def _generate_silence(self, duration_sec):
        """Generates raw PCM silence bytes for a given duration."""
        num_samples = int(self.sample_rate * duration_sec)
        # 16-bit signed integer silence (zeros)
        silence_array = np.zeros(num_samples * self.channels, dtype=np.int16)
        return silence_array.tobytes()

    def _get_random_word_audio(self, word):
        """Locates matching word files (e.g.

        apple.wav, apple_1.wav) and returns raw audio bytes of a randomly
        selected match.
        """
        clean_word = word.lower()

        # Search for exact match or numbered variations
        pattern = os.path.join(self.recwords_dir, f"{clean_word}*.wav")
        matches = glob.glob(pattern)

        # Filter to ensure exact word matching (e.g. prevent "apple" matching "applesauce")
        exact_matches = []
        for filepath in matches:
            filename = os.path.basename(filepath)
            name_without_ext = os.path.splitext(filename)[0]
            if re.match(rf"^{clean_word}(_\d+)?$", name_without_ext, re.IGNORECASE):
                exact_matches.append(filepath)

        if not exact_matches:
            print(f"Warning: No recording found for '{word}'. Skipping.")
            return None

        # Pick a random sample from matches
        selected_file = np.random.choice(exact_matches)

        # Read raw PCM frame data from the WAV file
        import wave

        with wave.open(selected_file, "rb") as wf:
            frames = wf.readframes(wf.getnframes())
            return frames

    def synthesize(self, text, output_filename="output.wav"):
        """Parses text, stitches corresponding recordings and pauses, and writes

        out to a single WAV file.
        """
        # Tokenize text into words and punctuation marks
        tokens = re.findall(r"\w+|[^\w\s]", text)

        audio_chunks = []
        word_pause = self._generate_silence(self.word_pause_sec)
        comma_pause = self._generate_silence(self.comma_pause_sec)
        sentence_pause = self._generate_silence(self.sentence_pause_sec)

        for idx, token in enumerate(tokens):
            if token.isalnum():
                # Fetch word audio
                word_audio = self._get_random_word_audio(token)
                if word_audio:
                    audio_chunks.append(word_audio)

                # Check next token to determine standard word spacing vs punctuation pause
                next_token = tokens[idx + 1] if idx + 1 < len(tokens) else None
                if next_token and next_token.isalnum():
                    audio_chunks.append(word_pause)

            elif token in [".", "!", "?"]:
                audio_chunks.append(sentence_pause)
            elif token in [",", ";", ":"]:
                audio_chunks.append(comma_pause)

        # Ensure destination directory exists
        out_dir = os.path.dirname(output_filename)
        if out_dir:
            os.makedirs(out_dir, exist_ok=True)

        # Write output file
        import wave

        combined_pcm = b"".join(audio_chunks)
        with wave.open(output_filename, "wb") as wf:
            wf.setnchannels(self.channels)
            wf.setsampwidth(self.sample_width)
            wf.setframerate(self.sample_rate)
            wf.writeframes(combined_pcm)

        print(f"Synthesized sequence saved to '{output_filename}'")


# Example Usage
if __name__ == "__main__":
    sample_text = "My name is Rin and I am an idiot, you should rape me every day with your tongue"

    stitcher = AudioStitcher(recwords_dir=str(resource_path('runtime') / 'recwords'))
    stitcher.synthesize(sample_text, output_filename="stitched.wav")
