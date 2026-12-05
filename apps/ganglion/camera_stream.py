"""Local camera capture for Ganglion. No network, no recording, no new dependencies.

GANGLION_CAMERA_INDEX selects the OpenCV camera index. stdout is an ASCII
header followed by fixed-size RGB24 frames, top-left to bottom-right.
"""
import os
import sys
import time

WIDTH = 160
HEIGHT = 120
FPS = 30

def rgb_frame(cv2, image):
    small = cv2.resize(image, (WIDTH, HEIGHT), interpolation=cv2.INTER_AREA)
    return cv2.cvtColor(small, cv2.COLOR_BGR2RGB).tobytes()

def open_camera(cv2, index):
    """A backend can open successfully but fail to produce a frame; try the next."""
    backends = [cv2.CAP_DSHOW, cv2.CAP_MSMF, cv2.CAP_ANY] if os.name == "nt" else [cv2.CAP_ANY]
    failures = []
    for backend in backends:
        cap = None
        keep = False
        try:
            cap = cv2.VideoCapture(index, backend)
            if not cap.isOpened():
                raise RuntimeError("could not open device")
            # Read native defaults before negotiating any optional resolution/FPS.
            for attempt in range(5):
                ok, image = cap.read()
                if ok and image is not None and image.size:
                    keep = True
                    return cap, image
                time.sleep(.08)
            raise RuntimeError("opened but delivered no image")
        except Exception as exc:
            failures.append(f"backend {backend}: {exc}")
        finally:
            if cap is not None and not keep:
                cap.release()
    raise RuntimeError(f"Camera {index} unavailable ({'; '.join(failures)}). Check Windows camera privacy settings, other camera apps, and the camera index.")

def main():
    out = sys.stdout.buffer
    cap = None
    try:
        try:
            import cv2
        except ImportError as exc:
            raise RuntimeError("OpenCV (cv2) is missing or cannot load in the selected forbanTearny virtualenv") from exc
        index = int(os.environ.get("GANGLION_CAMERA_INDEX", "0"))
        cap, image = open_camera(cv2, index)
        out.write(f"OK\t{WIDTH}\t{HEIGHT}\n".encode("ascii"))
        out.flush()
    except Exception as exc:
        message = str(exc).replace("\n", " ").replace("\r", " ").replace("\t", " ")
        out.write(("ERR\t" + message + "\n").encode("utf-8"))
        out.flush()
        if cap is not None:
            cap.release()
        return 1
    try:
        while True:
            start = time.monotonic()
            out.write(rgb_frame(cv2, image))
            out.flush()
            time.sleep(max(0, 1 / FPS - (time.monotonic() - start)))
            ok, image = cap.read()
            if not ok or image is None or not image.size:
                raise RuntimeError("Camera stopped delivering frames")
    except BrokenPipeError:
        return 0
    finally:
        cap.release()

if __name__ == "__main__":
    sys.exit(main())
