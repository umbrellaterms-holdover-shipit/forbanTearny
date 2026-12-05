import importlib.util
from pathlib import Path
import pytest

def test_camera_frame_rgb():
    cv2 = pytest.importorskip("cv2")
    np = pytest.importorskip("numpy")
    path = Path(__file__).resolve().parents[1] / "apps/ganglion/camera_stream.py"
    spec = importlib.util.spec_from_file_location("camera_stream", path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    frame = np.zeros((2, 2, 3), dtype=np.uint8)
    frame[:] = [7, 19, 231]
    result = module.rgb_frame(cv2, frame)
    assert len(result) == module.WIDTH * module.HEIGHT * 3
    assert result[:3] == bytes([231, 19, 7])


def test_camera_falls_back_when_opened_device_has_no_frames(monkeypatch):
    import types
    path = Path(__file__).resolve().parents[1] / "apps/ganglion/camera_stream.py"
    spec = importlib.util.spec_from_file_location("camera_stream_fallback", path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    monkeypatch.setattr(module.os, "name", "nt")
    monkeypatch.setattr(module.time, "sleep", lambda _: None)
    captures = []
    class Capture:
        def __init__(self, index, backend):
            self.backend = backend
            self.released = False
            captures.append(self)
        def isOpened(self):
            return True
        def read(self):
            return (False, None) if self.backend == 1 else (True, types.SimpleNamespace(size=3))
        def release(self):
            self.released = True
    cv = types.SimpleNamespace(CAP_DSHOW=1, CAP_MSMF=2, CAP_ANY=0, VideoCapture=Capture)
    cap, frame = module.open_camera(cv, 0)
    assert cap.backend == 2 and frame.size == 3
    assert captures[0].released and not cap.released
