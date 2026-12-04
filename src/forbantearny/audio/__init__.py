"""Audio samples + sample rate; importing does not open audio devices."""
from .pcm import as_samples, pcm16, from_pcm16, wav_bytes, from_wav_bytes, read_wav, write_wav, gain, to_mono, resample
from .devices import record, play, record_chunks, play_chunks
from .tones import stereo_tone, loop_tone, pan_stereo, mix_tones

from .analysis import rms, estimate_pitch
from .composition import crossfade
from .effects import shift_speed

__all__ = ['as_samples', 'pcm16', 'from_pcm16', 'wav_bytes', 'from_wav_bytes',
           'read_wav', 'write_wav', 'gain', 'to_mono', 'resample', 'record', 'play', 'record_chunks', 'play_chunks', 'stereo_tone', 'loop_tone', 'pan_stereo', 'mix_tones', 'rms', 'estimate_pitch', 'crossfade', 'shift_speed']
