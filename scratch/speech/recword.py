from forbantearny.config import resource_path
import time
import wave
import numpy as np
import pyaudio

# Audio Configuration
FORMAT = pyaudio.paInt16
CHANNELS = 1
RATE = 16000
CHUNK = 1024

# Silence & Trimming Detection Defaults
# Adjust SILENCE_THRESHOLD up if your room is noisy, down if your mic is quiet
SILENCE_THRESHOLD = 500  # Amplitude threshold
SILENCE_DURATION = 1.5  # Seconds of continuous silence to stop recording
MIN_RECORDING_SEC = 0.5  # Safety minimum before checking silence


def is_silent(data, threshold=SILENCE_THRESHOLD):
    """Check if a chunk's maximum amplitude is below the silence threshold."""
    audio_data = np.frombuffer(data, dtype=np.int16)
    return np.max(np.abs(audio_data)) < threshold


def trim_silence(audio_bytes, threshold=SILENCE_THRESHOLD):
    """Trims silence from the start and end of the audio buffer."""
    audio_data = np.frombuffer(audio_bytes, dtype=np.int16)

    # Mask of frames above threshold
    above_threshold = np.abs(audio_data) >= threshold

    # If no sound above threshold was detected, return empty/raw
    if not np.any(above_threshold):
        return audio_bytes

    start_idx = np.argmax(above_threshold)
    end_idx = len(audio_data) - np.argmax(above_threshold[::-1])

    # Slice and convert back to raw bytes
    trimmed_data = audio_data[start_idx:end_idx]
    return trimmed_data.tobytes()


def record_word(word, output_filename=None):
    if output_filename is None:
        output_filename = f"{word}.wav"

    audio = pyaudio.PyAudio()

    print(f"\n==============================")
    print(f"       WORD:  {word.upper()}")
    print(f"==============================\n")
    print("Listening... Speak now.")

    stream = audio.open(
        format=FORMAT,
        channels=CHANNELS,
        rate=RATE,
        input=True,
        frames_per_buffer=CHUNK,
        input_device_index=1
    )

    frames = []
    silent_chunks = 0
    speech_started = False
    max_silent_chunks = int((RATE / CHUNK) * SILENCE_DURATION)
    min_chunks = int((RATE / CHUNK) * MIN_RECORDING_SEC)
    total_chunks = 0

    try:
        while True:
            data = stream.read(CHUNK, exception_on_overflow=False)
            frames.append(data)
            total_chunks += 1

            silent = is_silent(data)

            # Trigger "speech started" flag once volume clears threshold
            if not silent:
                speech_started = True
                silent_chunks = 0
            elif speech_started:
                silent_chunks += 1

            # Stop condition: Speech was detected, followed by prolonged silence
            if (
                speech_started
                and silent_chunks >= max_silent_chunks
                and total_chunks >= min_chunks
            ):
                print("Silence detected. Stopping recording.")
                break

    finally:
        stream.stop_stream()
        stream.close()
        audio.terminate()

    # Combine all raw frames
    raw_audio = b"".join(frames)

    # Trim silence from start and end
    trimmed_audio = trim_silence(raw_audio)

    # Save to WAV file
    with wave.open(output_filename, "wb") as wf:
        wf.setnchannels(CHANNELS)
        wf.setsampwidth(audio.get_sample_size(FORMAT))
        wf.setframerate(RATE)
        wf.writeframes(trimmed_audio)

    print(f"Saved trimmed audio to '{output_filename}'")


if __name__ == "__main__":
    target_word = "apple"
    record_word(target_word, output_filename=f"{resource_path('runtime')}/recwords/{target_word}.wav")
