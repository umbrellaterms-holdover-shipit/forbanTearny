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

def main():
    out = sys.stdout.buffer
    cap = None
    try:
        import cv2
        index = int(os.environ.get("GANGLION_CAMERA_INDEX", "0"))
        cap = cv2.VideoCapture(index, cv2.CAP_DSHOW if os.name == "nt" else cv2.CAP_ANY)
        if not cap.isOpened() and os.name == "nt":
            cap.release()
            cap = cv2.VideoCapture(index)
        if not cap.isOpened():
            raise RuntimeError(f"Camera {index} could not be opened")
        cap.set(cv2.CAP_PROP_FRAME_WIDTH, 320)
        cap.set(cv2.CAP_PROP_FRAME_HEIGHT, 240)
        cap.set(cv2.CAP_PROP_FPS, FPS)
        ok, image = cap.read()
        if not ok:
            raise RuntimeError(f"Camera {index} did not deliver a frame")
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
            if not ok:
                raise RuntimeError("Camera stopped delivering frames")
    except BrokenPipeError:
        return 0
    finally:
        cap.release()

if __name__ == "__main__":
    sys.exit(main())
