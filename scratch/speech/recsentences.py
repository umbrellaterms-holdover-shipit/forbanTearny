from forbantearny.config import resource_path
if __package__:
    from .recwords2 import WordRecorder
else:
    from recwords2 import WordRecorder


if __name__ == "__main__":
    sentences = [
        "I don't need to think",
        "I don't need to plan",
        "I can focus on myself",
        "I can focus on not focusing on anything",
        "I can focus on happiness",
        "I can focus on peace",
        "I can let go of anxiety",
        "I can let go of stress",
        "My work is done",
        "My work is finished"
    ]

    for word in words:
        # Notice one lacks .wav extension; _ensure_wav_extension handles it
        filename = f"{resource_path('runtime')}/recwords/{word}"

        with WordRecorder(word, filename,silence_threshold=1000, silence_duration=1.5, min_recording_sec=0.5,) as o:
            o.record()
