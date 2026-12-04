from forbantearny.config import resource_path
import os
import wave
import numpy as np
import pyaudio


class WordRecorder:

    def __init__(
        self,
        word,
        filename,
        silence_threshold=1000,
        silence_duration=1.5,
        min_recording_sec=0.5,
    ):
        self.word = word
        base_path = self._ensure_wav_extension(filename)
        self.filename = self._get_unique_filename(base_path)

        # Audio parameters
        self.format = pyaudio.paInt16
        self.channels = 1
        self.rate = 16000
        self.chunk = 1024

        # Silence thresholds
        self.silence_threshold = silence_threshold
        self.silence_duration = silence_duration
        self.min_recording_sec = min_recording_sec

        self._audio = None
        self._stream = None

    @staticmethod
    def _get_unique_filename(path):
        if not os.path.exists(path):
            return path
        
        base, ext = os.path.splitext(path)
        counter = 1
        new_path = f"{base}_{counter}{ext}"

        while os.path.exists(new_path):
            counter += 1
            new_path = f"{base}_{counter}{ext}"
        
        return new_path
        

    @staticmethod
    def _ensure_wav_extension(path):
        if not path.lower().endswith(".wav"):
            return f"{path}.wav"
        return path

    def __enter__(self):
        # Ensure destination directory exists
        dirname = os.path.dirname(self.filename)
        if dirname:
            os.makedirs(dirname, exist_ok=True)

        self._audio = pyaudio.PyAudio()
        self._stream = self._audio.open(
            format=self.format,
            channels=self.channels,
            rate=self.rate,
            input=True,
            frames_per_buffer=self.chunk,
            input_device_index=1
        )
        return self

    def __exit__(self, exc_type, exc_val, exc_tb):
        if self._stream:
            self._stream.stop_stream()
            self._stream.close()
            self._stream = None
        if self._audio:
            self._audio.terminate()
            self._audio = None

    def _is_silent(self, data):
        audio_data = np.frombuffer(data, dtype=np.int16)
        return np.max(np.abs(audio_data)) < self.silence_threshold

    def _trim_silence(self, audio_bytes):
        audio_data = np.frombuffer(audio_bytes, dtype=np.int16)
        above_threshold = np.abs(audio_data) >= self.silence_threshold

        if not np.any(above_threshold):
            return audio_bytes

        start_idx = np.argmax(above_threshold)
        end_idx = len(audio_data) - np.argmax(above_threshold[::-1])

        return audio_data[start_idx:end_idx].tobytes()

    def record(self):
        if not self._stream:
            raise RuntimeError(
                "Recorder must be used within a 'with' context block."
            )

        print(f"\n==============================")
        print(f"       WORD:  {self.word.upper()}")
        print(f"==============================\n")
        print("Listening... Speak now.")

        frames = []
        silent_chunks = 0
        speech_started = False
        max_silent_chunks = int((self.rate / self.chunk) * self.silence_duration)
        min_chunks = int((self.rate / self.chunk) * self.min_recording_sec)
        total_chunks = 0

        while True:
            data = self._stream.read(self.chunk, exception_on_overflow=False)
            frames.append(data)
            total_chunks += 1

            silent = self._is_silent(data)

            if not silent:
                speech_started = True
                silent_chunks = 0
            elif speech_started:
                silent_chunks += 1

            if (
                speech_started
                and silent_chunks >= max_silent_chunks
                and total_chunks >= min_chunks
            ):
                print("Silence detected. Stopping recording.")
                break

        raw_audio = b"".join(frames)
        trimmed_audio = self._trim_silence(raw_audio)

        with wave.open(self.filename, "wb") as wf:
            wf.setnchannels(self.channels)
            wf.setsampwidth(self._audio.get_sample_size(self.format))
            wf.setframerate(self.rate)
            wf.writeframes(trimmed_audio)

        print(f"Saved trimmed audio to '{self.filename}'")


# Example usage:
if __name__ == "__main__":
    stuff = "I don't know what to say I am an idiot who doesn't know any words I am dumb and my name is Rin and I " \
    "don't think for myself I know myself to be dumb and idiotic and useless at thinking and being intelligent " \
    "I have no intelligence and I am stupid and dumb you should rape me and my mind every day with your tongue " \
    "down my throat and in my head put your finger in my head and swirl my brain around I'm so dumb I can't even remember " \
    "to use contractions when I speak"
    words = stuff.split(' ')
    words = list(set(words))

    for word in words:
        # Notice one lacks .wav extension; _ensure_wav_extension handles it
        filename = f"{resource_path('runtime')}/recwords/{word}"

        with WordRecorder(word, filename) as o:
            o.record()
