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

def open_camera(cv2, index, requested="AUTO"):
    """A backend can open successfully but fail to produce a frame; try the next."""
    backends = [cv2.CAP_DSHOW, cv2.CAP_MSMF, cv2.CAP_ANY] if os.name == "nt" else [cv2.CAP_ANY]
    if requested != "AUTO":
        names = {"DSHOW": cv2.CAP_DSHOW, "MSMF": cv2.CAP_MSMF, "ANY": cv2.CAP_ANY}
        if requested not in names:
            raise ValueError("Unknown camera backend: " + requested)
        backends = [names[requested]]
    failures = []
    for backend in backends:
        cap = None
        keep = False
        try:
            print(f"Opening camera {index}, OpenCV backend {backend}", file=sys.stderr, flush=True)
            cap = cv2.VideoCapture(index, backend)
            if not cap.isOpened():
                raise RuntimeError("could not open device")
            print("Device opened; waiting for first image", file=sys.stderr, flush=True)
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
        requested = os.environ.get("GANGLION_CAMERA_BACKEND", "AUTO")
        print(f"Python {sys.executable}; OpenCV {cv2.__version__}; camera {index}; {requested}", file=sys.stderr, flush=True)
        cap, image = open_camera(cv2, index, requested)
        # Validate conversion before announcing success.
        first = rgb_frame(cv2, image)
        out.write(f"OK\t{WIDTH}\t{HEIGHT}\n".encode("ascii"))
        out.write(first)
        out.flush()
    except Exception as exc:
        message = str(exc).replace("\n", " ").replace("\r", " ").replace("\t", " ")
        out.write(("ERR\t" + message + "\n").encode("utf-8"))
        out.flush()
        if cap is not None:
            cap.release()
        return 1
    try:
        failures = 0
        while True:
            start = time.monotonic()
            ok, image = cap.read()
            if not ok or image is None or not image.size:
                failures += 1
                if failures >= 10:
                    raise RuntimeError("Camera stopped delivering frames (10 failed reads)")
                time.sleep(.08)
                continue
            failures = 0
            out.write(rgb_frame(cv2, image))
            out.flush()
            time.sleep(max(0, 1 / FPS - (time.monotonic() - start)))
    except BrokenPipeError:
        return 0
    finally:
        cap.release()

if __name__ == "__main__":
    sys.exit(main())
