"""Oscillator and mix instruments backed by the existing Gensound primitives."""
from threading import Event, Lock, Thread
from .error_details import diagnostic
from time import monotonic
from pathlib import Path
from .audio_adapter import number, integer, metrics, device_index

RATE = 44100
BLOCK = 1024
MAX_VOICES = 12


def oscillator():
    return {"phase": (0., 0.), "samples": None, "settings": None}


def render(state, left=220, right=330, pan=.5, amplitude=.25, seconds=1, loop="no"):
    from forbantearny.audio import stereo_tone, loop_tone, pan_stereo, gain
    import numpy as np
    left, right = [number(x, 20, 12000, "frequency") for x in (left, right)]
    pan = number(pan, 0, 1, "pan")
    amplitude = number(amplitude, 0, 1, "amplitude")
    frames = round(number(seconds, .05, 5, "seconds")*RATE)
    if loop not in ("yes", "no"):
        raise ValueError("loop must be yes or no")
    if loop == "yes":
        raw = loop_tone(frames, RATE, (left, right))
        effective = [round(f*frames/RATE)*RATE/frames for f in (left,right)]
        # Integer-cycle blocks end at phase zero; loop mode is an explicit reset.
        state["phase"] = (0., 0.)
    else:
        raw, phase = stereo_tone(frames, RATE, (left,right), state["phase"])
        state["phase"] = tuple(float(p) for p in phase)
        effective = [left,right]
    out, _ = gain(pan_stereo(raw, pan), RATE, amplitude)
    state.update(samples=out, settings={"requested":[left,right],"effective":effective,
                                      "pan":pan,"amplitude":amplitude,"loop":loop})
    return oscillator_info(state)


def oscillator_info(state):
    if state["samples"] is None:
        return {"phase":list(state["phase"]), "settings":None, "audio":None}
    return {"phase":list(state["phase"]), "settings":state["settings"],
            "audio":metrics(state["samples"], RATE, 0, .025)}


def rewind(state):
    state.update(phase=(0.,0.), samples=None, settings=None)
    return oscillator_info(state)


def _audition(samples, device, volume):
    import numpy as np
    from forbantearny.audio import play
    volume = number(volume, 0, 1, "monitor")
    out = np.clip(samples, -1, 1).copy()
    # Short fade for finite auditions only; does not alter rendered or exported samples.
    n = min(len(out)//2, round(RATE*.012))
    if n:
        ramp = np.linspace(0,1,n,dtype=np.float32)[:,None]
        out[:n] *= ramp
        out[-n:] *= ramp[::-1]
    play(out*volume, RATE, device=device_index(device))
    return {"seconds":len(out)/RATE, "monitor":volume}


def audition(state, device="default", volume=.12):
    if state["samples"] is None:
        raise ValueError("Render a block first")
    return _audition(state["samples"], device, volume)


def save(state, path):
    from forbantearny.audio import wav_bytes
    if state["samples"] is None:
        raise ValueError("Render a block first")
    target = Path(path).expanduser()
    if target.suffix.lower() != ".wav":
        raise ValueError("Choose a new .wav file")
    with target.open("xb") as stream:
        stream.write(wav_bytes(state["samples"],RATE))
    return {"saved":str(target)}


def mixer():
    return {"targets":{"a":(220.,.25,.25),"b":(330.,.75,.20)},
            "previous":{}, "samples":None, "lock":Lock(),
            "thread":None,"stop":None,"live":"stopped","error":None,"diagnostic":None,
            "live_peak":[0.,0.],"blocks":0,"volume":.12}


def _voice(name, frequency, pan, amplitude):
    import re
    if not isinstance(name,str) or not re.fullmatch(r"[A-Za-z0-9_-]{1,24}",name):
        raise ValueError("Voice ID must be 1–24 letters, digits, underscores or hyphens")
    return (number(frequency,20,12000,"frequency"),number(pan,0,1,"pan"),
            number(amplitude,0,1,"amplitude"))


def put(state, name, frequency, pan=.5, amplitude=.25):
    voice = _voice(name,frequency,pan,amplitude)
    with state["lock"]:
        if name not in state["targets"] and len(state["targets"]) >= MAX_VOICES:
            raise ValueError("Maximum 12 voices")
        state["targets"][name] = voice
    return mixer_info(state)


def remove(state, name):
    with state["lock"]:
        if name not in state["targets"]:
            raise ValueError("Unknown voice")
        del state["targets"][name]
    return mixer_info(state)


def replace(state, rows):
    if not isinstance(rows,list) or len(rows)>MAX_VOICES:
        raise ValueError("Expected up to 12 voice rows")
    targets = {}
    for row in rows:
        if not isinstance(row,list) or len(row)!=4:
            raise ValueError("Expected [id, frequency, pan, amplitude]")
        name = row[0]
        voice = _voice(name,*row[1:])
        if name in targets:
            raise ValueError("Duplicate voice ID")
        targets[name] = voice
    with state["lock"]:
        state["targets"] = targets
    return mixer_info(state)


def mixer_info(state):
    with state["lock"]:
        targets = {k:list(v) for k,v in state["targets"].items()}
        result = {"targets":targets, "live":state["live"],"error":state["error"],"diagnostic":state["diagnostic"],
                  "live_peak":list(state["live_peak"]),"blocks":state["blocks"],
                  "volume":state["volume"]}
    result["phase_state"] = {k:list(v) for k,v in state["previous"].items()}
    result["audio"] = None if state["samples"] is None else metrics(state["samples"], RATE,0,.025)
    return result


def step(state, milliseconds=50):
    from forbantearny.audio import mix_tones
    frames = round(integer(milliseconds, 5, 500, "milliseconds")*RATE/1000)
    with state["lock"]:
        targets = dict(state["targets"])
    state["samples"], state["previous"] = mix_tones(frames,RATE,targets,state["previous"])
    return mixer_info(state)


def reset_phase(state):
    state.update(previous={},samples=None)
    return mixer_info(state)


def mix_preview(state, seconds=1, device="default", volume=.12):
    """Finite preview with one attack block and a release block."""
    from forbantearny.audio import mix_tones
    import numpy as np
    frames = round(number(seconds,.1,5,"seconds")*RATE)
    with state["lock"]:
        if state["live"] in ("starting","playing","stopping"):
            raise ValueError("Stop the live mixer first")
        targets = dict(state["targets"])
    attack = min(BLOCK, frames//3)
    a, prev = mix_tones(attack,RATE,targets)
    b, prev = mix_tones(frames-2*attack,RATE,targets,prev)
    c, _ = mix_tones(attack,RATE,{},prev)
    return _audition(np.concatenate((a,b,c)),device,volume)


def _live_run(state, stop, device):
    # Control and audio use separate threads. Copy targets at block boundaries,
    # never hold the lock across an audio device operation.
    try:
        import numpy as np
        import sounddevice as sd
        from forbantearny.audio import mix_tones
        from forbantearny.config import load_config
        if device is None:
            device = load_config().get("audio",{}).get("output_device")
        if stop.is_set():
            return
        with sd.OutputStream(samplerate=RATE,channels=2,dtype="float32",
                             blocksize=BLOCK,device=device) as stream:
            with state["lock"]:
                state["live"] = "playing" if not stop.is_set() else "stopping"
            previous = {}
            volume = 0.
            deadline = monotonic()+60
            while not stop.is_set() and monotonic()<deadline:
                with state["lock"]:
                    targets = dict(state["targets"])
                    volume = state["volume"]
                samples, previous = mix_tones(BLOCK,RATE,targets,previous)
                if stream.write(np.ascontiguousarray(np.clip(samples,-1,1)*volume)):
                    raise RuntimeError("Audio output underflow")
                with state["lock"]:
                    state["live_peak"] = np.max(np.abs(samples),axis=0).tolist()
                    state["blocks"] += 1
            tail, _ = mix_tones(BLOCK,RATE,{},previous)
            stream.write(np.ascontiguousarray(np.clip(tail,-1,1)*volume if previous else tail))
    except Exception as exc:
        with state["lock"]:
            state["error"] = str(exc)[:1000]
            state["diagnostic"] = diagnostic(exc)
    finally:
        with state["lock"]:
            state["live"] = "stopped"
            state["live_peak"] = [0.,0.]


def start(state, device="default", volume=.12):
    volume = number(volume,0,.5,"live monitor")
    device = device_index(device)
    with state["lock"]:
        if state["thread"] is not None and state["thread"].is_alive():
            raise ValueError("A live stream is already active")
        stop = Event()
        state.update(stop=stop, live="starting", error=None, diagnostic=None, blocks=0, volume=volume)
        thread = Thread(target=_live_run,args=(state,stop,device),daemon=True,name="tone-monitor")
        state["thread"] = thread
        thread.start()
    return mixer_info(state)


def stop(state):
    with state["lock"]:
        thread = state["thread"]
        event = state["stop"]
        if thread is not None and thread.is_alive():
            state["live"] = "stopping"
            event.set()
    if thread is not None:
        thread.join(timeout=2)
        if thread.is_alive():
            raise RuntimeError("Device has not stopped; disconnect worker if necessary")
    return mixer_info(state)


def monitor(state, volume):
    volume = number(volume,0,.5,"live monitor")
    with state["lock"]:
        state["volume"] = volume
    return mixer_info(state)
