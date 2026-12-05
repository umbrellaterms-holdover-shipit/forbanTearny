"""Stream audio through stdout without loading the whole file or installing anything.

Ganglion supplies the source path via GANGLION_AUDIO_FILE. Header is ASCII
OK<TAB>sample_rate<LF>, followed by mono signed 16-bit little-endian PCM.
"""
import os
import shutil
import subprocess
import sys

SOURCE = os.environ.get("GANGLION_AUDIO_FILE", "")
BLOCK = 8192

def soundfile_blocks(path):
    import soundfile as sf
    import numpy as np
    with sf.SoundFile(path) as audio:
        if audio.samplerate <= 0 or audio.channels <= 0:
            raise ValueError("Invalid audio format")
        yield audio.samplerate
        while True:
            block = audio.read(BLOCK, dtype="float32", always_2d=True)
            if not len(block):
                break
            mono = np.clip(np.mean(block, axis=1), -1, 1)
            yield np.asarray(np.rint(mono * 32767), dtype="<i2").tobytes()

def ffmpeg_blocks(path):
    exe = shutil.which("ffmpeg")
    if not exe:
        raise RuntimeError("FFmpeg is not already installed or on PATH")
    proc = subprocess.Popen(
        [exe, "-nostdin", "-hide_banner", "-loglevel", "error", "-i", path,
         "-vn", "-ac", "1", "-ar", "48000", "-f", "s16le", "pipe:1"],
        stdout=subprocess.PIPE, stderr=None,
    )
    try:
        first = proc.stdout.read(BLOCK * 2)
        if not first:
            raise RuntimeError("FFmpeg could not decode audio")
        yield 48000
        yield first
        while True:
            block = proc.stdout.read(BLOCK * 2)
            if not block:
                break
            yield block
        if proc.wait() != 0:
            raise RuntimeError("FFmpeg decoding failed")
    finally:
        if proc.poll() is None:
            proc.terminate()
            try:
                proc.wait(timeout=2)
            except subprocess.TimeoutExpired:
                proc.kill()
        proc.stdout.close()

def open_decoder(path):
    errors = []
    for decoder in (soundfile_blocks, ffmpeg_blocks):
        stream = decoder(path)
        try:
            rate = next(stream)
            first = next(stream)
            return rate, first, stream
        except Exception as exc:
            stream.close()
            errors.append(f"{decoder.__name__}: {exc}")
    raise RuntimeError("; ".join(errors))

def main():
    output = sys.stdout.buffer
    try:
        rate, first, stream = open_decoder(SOURCE)
    except Exception as exc:
        message = str(exc).replace("\r", " ").replace("\n", " ").replace("\t", " ")
        output.write(("ERR\t" + message + "\n").encode("utf-8"))
        output.flush()
        return
    try:
        output.write(f"OK\t{rate}\n".encode("ascii"))
        output.write(first)
        output.flush()
        for block in stream:
            output.write(block)
            output.flush()
    except BrokenPipeError:
        pass
    finally:
        stream.close()

if __name__ == "__main__":
    main()
