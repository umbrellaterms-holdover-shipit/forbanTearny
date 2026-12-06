"""Bounded audio instruments, using the shared PCM and device capabilities."""
from pathlib import Path
from math import gcd, isfinite

LIMIT = 16 * 1024 * 1024
MAX_SECONDS = 30
MAX_FRAMES = 2_000_000
RATES = (8000, 16000, 22050, 24000, 32000, 44100, 48000, 88200, 96000)


def integer(value, low, high, label):
    if isinstance(value, bool) or not isinstance(value, (str, int)):
        raise ValueError(f"{label} must be an integer")
    value = int(value)
    if not low <= value <= high:
        raise ValueError(f"{label} must be between {low} and {high}")
    return value


def number(value, low, high, label):
    if isinstance(value, bool):
        raise ValueError(f"Invalid {label}")
    value = float(value)
    if not isfinite(value) or not low <= value <= high:
        raise ValueError(f"{label} must be between {low} and {high}")
    return value


def install(state, samples, rate, source):
    from forbantearny.audio import as_samples
    samples = as_samples(samples)
    if not 8000 <= rate <= 192000 or samples.ndim == 2 and samples.shape[1] not in (1, 2):
        raise ValueError("Toy supports mono/stereo and 8–192 kHz")
    if len(samples) > min(MAX_FRAMES, rate * MAX_SECONDS):
        raise ValueError("Audio exceeds the toy's duration/frame limit")
    state.update(original=samples.copy(), original_rate=rate,
                 current=samples.copy(), rate=rate, source=source)
    return info(state)


def sample(state):
    import numpy as np
    rate = 22050
    t = np.arange(rate * 2, dtype=np.float64) / rate
    env = np.minimum(1, np.minimum(t * 20, (2 - t) * 20))
    # Original synthetic fixture; different channel frequencies, no device opened.
    arr = (np.column_stack((np.sin(2*np.pi*220*t), np.sin(2*np.pi*330*t))) * env[:,None] * .3).astype(np.float32)
    return install(state, arr, rate, "Synthetic stereo / 220 + 330 Hz")


def create():
    state = {}
    sample(state)
    return state


def load(state, path):
    from forbantearny.audio import from_wav_bytes
    with Path(path).expanduser().open("rb") as stream:
        data = stream.read(LIMIT + 1)
    if len(data) > LIMIT:
        raise ValueError("WAV exceeds 16 MiB")
    arr, rate = from_wav_bytes(data)
    return install(state, arr, rate, Path(path).name)


def metrics(samples, rate, start=0, duration=None):
    import numpy as np
    from forbantearny.audio import pcm16
    arr = samples if samples.ndim == 2 else samples[:,None]
    # Min/max envelopes preserve transient peaks; no full arrays cross JSON.
    begin = min(len(arr), round(start * rate))
    end = len(arr) if duration is None else min(len(arr), begin + max(1, round(duration * rate)))
    segment = arr[begin:end]
    envelope = []
    for channel in range(arr.shape[1]):
        points = []
        if len(segment):
            for chunk in np.array_split(segment[:,channel], min(256, len(segment))):
                points.append([float(chunk.min()), float(chunk.max())])
        envelope.append(points)
    peak = np.max(np.abs(arr), axis=0).tolist() if len(arr) else [0.] * arr.shape[1]
    rms = np.sqrt(np.mean(arr.astype(np.float64)**2, axis=0)).tolist() if len(arr) else [0.] * arr.shape[1]
    quant = pcm16(arr[:12])
    return {"frames": len(arr), "rate": rate, "channels": arr.shape[1],
            "seconds": len(arr)/rate, "peak": peak, "rms": rms,
            "over_range_samples": int(np.count_nonzero((arr < -1) | (arr > 32767/32768))),
            "preview_start": begin/rate, "preview_end": end/rate,
            "envelope": envelope, "first_pcm16": quant.tolist(),
            "first_float": arr[:12].tolist()}


def info(state, start=0, duration=None):
    start = number(start, 0, MAX_SECONDS, "start")
    duration = None if duration is None else number(duration, .001, MAX_SECONDS, "duration")
    return {"source": state["source"],
            "original": metrics(state["original"], state["original_rate"], start, duration),
            "current": metrics(state["current"], state["rate"], start, duration)}


def transform(state, factor=1, layout="keep", target="original"):
    from forbantearny.audio import gain, to_mono, resample
    factor = number(factor, 0, 4, "gain")
    arr, rate = gain(state["original"], state["original_rate"], factor)
    if layout == "mono":
        arr, rate = to_mono(arr, rate)
    elif layout != "keep":
        raise ValueError("Layout must be keep or mono")
    desired = rate if target == "original" else integer(target, 8000, 96000, "rate")
    if desired != rate:
        d = gcd(desired, rate)
        if max(desired//d, rate//d) > 1000:
            raise ValueError("Resampling ratio too costly for the toy")
        if (len(arr)*desired + rate - 1)//rate > MAX_FRAMES:
            raise ValueError("Resampled audio exceeds frame limit")
        arr, rate = resample(arr, rate, desired)
    state.update(current=arr, rate=rate)
    return info(state)


def devices(state):
    import sounddevice as sd
    return [{"index": i, "name": d["name"], "inputs": int(d["max_input_channels"]),
             "outputs": int(d["max_output_channels"]), "default_rate": float(d["default_samplerate"])}
            for i, d in enumerate(sd.query_devices())]


def device_index(value):
    return None if value == "default" else integer(value, 0, 65535, "device index")


def record(state, seconds=3, rate=22050, channels=1, device="default"):
    from forbantearny.audio import record as capture
    seconds = number(seconds, .1, 10, "recording duration")
    rate = integer(rate, 8000, 96000, "rate")
    channels = integer(channels, 1, 2, "channels")
    arr, rate = capture(seconds=seconds, sample_rate=rate, channels=channels, device=device_index(device))
    return install(state, arr, rate, "Device recording")


def play(state, device="default", volume=.15, start=0):
    import numpy as np
    from forbantearny.audio import play as output
    volume = number(volume, 0, 1, "monitor volume")
    rate = state["rate"]
    start = number(start, 0, MAX_SECONDS, "start")
    first = min(len(state["current"]), round(start * rate))
    arr = state["current"][first:first + 10*rate]
    if not len(arr):
        raise ValueError("No audio at this position")
    # Clip to nominal audio before monitor attenuation, never amplify monitor.
    output(np.clip(arr, -1, 1) * volume, rate, device=device_index(device))
    return {"played_seconds": len(arr)/rate, "start": first/rate, "volume": volume}


def save(state, path):
    from forbantearny.audio import wav_bytes
    path = Path(path).expanduser()
    if path.suffix.lower() != ".wav":
        raise ValueError("Choose a new .wav file")
    data = wav_bytes(state["current"], state["rate"])
    with path.open("xb") as stream:
        stream.write(data)
    return {"saved": str(path), "bytes": len(data)}
