import importlib.util
from pathlib import Path

spec = importlib.util.spec_from_file_location("camera_stream", Path(__file__).resolve().parents[1] / "apps/ganglion/camera_stream.py")
camera = importlib.util.module_from_spec(spec)
spec.loader.exec_module(camera)

class Image:
    size = 1

class Capture:
    def __init__(self, ok):
        self.ok = ok
        self.released = False
    def isOpened(self):
        return self.ok
    def read(self):
        return True, Image()
    def release(self):
        self.released = True

class CV:
    CAP_DSHOW, CAP_MSMF, CAP_ANY = 1, 2, 0
    def __init__(self):
        self.calls = []
    def VideoCapture(self, index, backend):
        self.calls.append((index, backend))
        return Capture(backend == self.CAP_MSMF)

def test_explicit_backend():
    cv = CV()
    cap, image = camera.open_camera(cv, 3, "MSMF")
    assert cv.calls == [(3, 2)] and image.size and not cap.released

def test_explicit_failure_does_not_try_other_backend():
    cv = CV()
    try:
        camera.open_camera(cv, 3, "DSHOW")
    except RuntimeError as exc:
        assert "Camera 3 unavailable" in str(exc)
    else:
        raise AssertionError("Expected failure")
    assert cv.calls == [(3, 1)]
