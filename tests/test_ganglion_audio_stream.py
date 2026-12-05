import importlib.util
from pathlib import Path
import wave
import pytest

path = Path(__file__).resolve().parents[1] / "apps" / "ganglion" / "audio_stream.py"
spec = importlib.util.spec_from_file_location("ganglion_audio_stream", path)
decoder = importlib.util.module_from_spec(spec)
spec.loader.exec_module(decoder)

def test_stream_blocks(tmp_path):
    pytest.importorskip("soundfile")
    p = tmp_path / "test.wav"
    with wave.open(str(p), "wb") as f:
        f.setnchannels(2)
        f.setsampwidth(2)
        f.setframerate(44100)
        f.writeframes(b"\x00\x20\x00\xe0" * 20000)
    rate, first, stream = decoder.open_decoder(str(p))
    try:
        assert rate == 44100
        assert len(first) <= decoder.BLOCK * 2
        assert first == bytes(len(first))
        assert len(first) + sum(map(len, stream)) == 40000
    finally:
        stream.close()
