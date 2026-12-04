"""Local speech recognition and synthesis; models load only on explicit calls."""
from .local import speak, transcribe, clear_model_cache, open_vosk, feed_vosk, finish_vosk

__all__ = ['speak', 'transcribe', 'clear_model_cache', 'open_vosk', 'feed_vosk', 'finish_vosk']
