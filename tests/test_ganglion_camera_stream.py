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
