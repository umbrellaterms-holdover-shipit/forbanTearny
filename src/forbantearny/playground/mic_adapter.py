"""Opt-in rolling microphone input shared by the audio Playground instruments."""
from collections import deque
from threading import Lock, Event, Thread
from time import monotonic
from . import audio_adapter as audio, signal_adapter as signal
from .error_details import diagnostic

MAX_SECONDS = 10
SESSION_SECONDS = 300
GROUPS = frozenset(("audio","signal","composition","oscillator","tone-mixer"))


class Microphone:
    def __init__(self):
        self.lock = Lock()
        self.blocks = deque()
        self.frames = 0
        self.rate = 44100
        self.channels = 1
        self.thread = None
        self.stop_event = Event()
        self.status = "stopped"
        self.error = None
        self.diagnostic = None
        self.overflows = 0
        self.total = 0

    def append(self, samples, overflow=False):
        import numpy as np
        samples = np.asarray(samples,dtype=np.float32).copy()
        if samples.ndim != 2 or samples.shape[1] != self.channels:
            raise ValueError("Microphone channel mismatch")
        if not np.isfinite(samples).all():
            raise ValueError("Nonfinite microphone samples")
        with self.lock:
            if overflow:
                # Never silently join across a discontinuity.
                self.blocks.clear()
                self.frames = 0
                self.overflows += 1
            self.blocks.append(samples)
            self.frames += len(samples)
            self.total += len(samples)
            limit = self.rate*MAX_SECONDS
            while self.frames > limit:
                excess = self.frames-limit
                first = self.blocks.popleft()
                if len(first)>excess:
                    self.blocks.appendleft(first[excess:].copy())
                    self.frames -= excess
                else:
                    self.frames -= len(first)

    def snapshot(self, seconds=2):
        import numpy as np
        seconds = audio.number(seconds,.01,MAX_SECONDS,"capture seconds")
        with self.lock:
            blocks = list(self.blocks)
            rate,channels = self.rate,self.channels
        if not blocks:
            return np.empty((0,channels),dtype=np.float32),rate
        n = max(1,round(seconds*rate))
        chosen = []
        for block in reversed(blocks):
            chosen.append(block[-n:])
            n -= len(chosen[-1])
            if n<=0:
                break
        x = np.concatenate(chosen[::-1],axis=0)
        return (x[:,0] if channels==1 else x),rate

    def info(self):
        with self.lock:
            return {"status":self.status,"error":self.error,"diagnostic":self.diagnostic,"rate":self.rate,
                    "channels":self.channels,"seconds":self.frames/self.rate,
                    "frames":self.frames,"total":self.total,"overflows":self.overflows}

    def _run(self, device):
        try:
            import sounddevice as sd
            from forbantearny.config import load_config
            if device is None:
                device=load_config().get("audio",{}).get("input_device")
            if self.stop_event.is_set():
                return
            with sd.InputStream(samplerate=self.rate,channels=self.channels,
                                dtype="float32",blocksize=1024,device=device) as stream:
                with self.lock:
                    self.status="listening"
                deadline=monotonic()+SESSION_SECONDS
                while not self.stop_event.is_set() and monotonic()<deadline:
                    samples,overflow=stream.read(1024)
                    self.append(samples,overflow)
        except Exception as exc:
            with self.lock:
                self.error=str(exc)[:1000]
                self.diagnostic=diagnostic(exc)
        finally:
            with self.lock:
                self.status="stopped"

    def start(self, device="default", rate=44100, channels=1):
        device=audio.device_index(device)
        rate=audio.integer(rate,8000,96000,"rate")
        channels=audio.integer(channels,1,2,"channels")
        with self.lock:
            if self.thread is not None and self.thread.is_alive():
                raise ValueError("Stop the active microphone first")
            self.blocks.clear()
            self.frames=self.total=self.overflows=0
            self.rate,self.channels=rate,channels
            self.status,self.error="starting",None
            self.diagnostic=None
            self.stop_event=Event()
            self.thread=Thread(target=self._run,args=(device,),daemon=True,name="playground-microphone")
            self.thread.start()
        return self.info()

    def stop(self):
        self.stop_event.set()
        if self.thread is not None:
            self.thread.join(timeout=2)
            if self.thread.is_alive():
                raise RuntimeError("Microphone driver has not stopped; disconnect the worker")
        return self.info()


def get(instance):
    if "microphone" not in instance:
        instance["microphone"]=Microphone()
    return instance["microphone"]


def devices(instance):
    return [d for d in audio.devices({}) if d["inputs"]>0]


def start(instance,device="default",rate=44100,channels=1):
    return get(instance).start(device,rate,channels)


def stop(instance):
    return get(instance).stop()


def info(instance):
    return get(instance).info()


def _clip(instance,seconds):
    x,r=get(instance).snapshot(seconds)
    if len(x)<16:
        raise ValueError("Waiting for microphone samples")
    return x,r


def preview(instance,seconds=2):
    m=get(instance)
    x,r=m.snapshot(seconds)
    result={"mic":m.info(),"audio":None,"pitch_hz":None,"periodicity":0.}
    if len(x)>=16:
        from forbantearny.audio import estimate_pitch
        result["audio"]=audio.metrics(x,r,max(0,len(x)/r-.025),.025)
        hz,confidence=estimate_pitch(x[-min(len(x),r//2):],r,min_hz=65,max_hz=1500)
        result.update(pitch_hz=hz,periodicity=confidence)
    return result


def use(instance,seconds=2,role="a"):
    """Freeze current buffer into the existing input model; no disk write."""
    x,r=_clip(instance,seconds)
    cap,state=instance["capability"],instance["state"]
    if cap=="audio":
        return audio.install(state,x,r,"Microphone capture")
    if cap=="signal":
        state["clip"]=(x,r,"Microphone capture")
        return signal.source_info(state)
    if cap=="composition":
        if role not in ("a","b"):
            raise ValueError("Choose a or b")
        state[role]=(x,r,"Microphone "+role.upper())
        state.update(result=None,overlap=0)
        return signal.comp_info(state)
    raise ValueError("Use mic-preview for pitch reference or mic-mix for the mixer")


def analyze(instance, kind, *args):
    """Analyze the latest available input without replacing the saved clip."""
    m=get(instance)
    x,r=m.snapshot(MAX_SECONDS)
    if len(x)<16:
        return {"mic":m.info(),"view":None}
    state=instance["state"]
    cap=instance["capability"]
    if cap=="signal":
        if kind not in ("spectrum","wavelets","centroid"):
            raise ValueError("Unknown live analysis")
        if kind=="centroid":
            frames,hop,count,mass,inertia,channel=args
            n=audio.integer(frames,16,8192,"frames")
            h=audio.integer(hop,1,8192,"hop")
            c=audio.integer(count,1,256,"count")
            need=n+h*(c-1)
        else:
            frames,channel,*rest=args
            need=audio.integer(frames,16,32768,"frames")
        if len(x)<min(need,16 if kind!="centroid" else n):
            return {"mic":m.info(),"view":None}
        scratch={"clip":(x[-need:],r,"Live microphone")}
        view=getattr(signal,kind)(scratch,0,*args)
    elif cap=="audio" and kind=="audio":
        factor,layout,target,seconds=args
        n=max(16,round(audio.number(seconds,.01,10,"seconds")*r))
        scratch={}
        audio.install(scratch,x[-n:],r,"Live microphone")
        view=audio.transform(scratch,factor,layout,target)
    else:
        raise ValueError("Unsupported live analysis")
    return {"mic":m.info(),"view":view}


def mix(instance,seconds=2,mic_gain=.25):
    """Mix a frozen microphone clip with oscillator targets, not live feedback."""
    import numpy as np
    from forbantearny.audio import to_mono,resample,mix_tones
    from .tone_adapter import RATE,BLOCK
    if instance["capability"]!="tone-mixer":
        raise ValueError("Mixer required")
    x,r=_clip(instance,seconds)
    x,r=to_mono(x,r)
    x,r=resample(x,r,RATE)
    factor=audio.number(mic_gain,0,1,"mic gain")
    state=instance["state"]
    with state["lock"]:
        targets=dict(state["targets"])
    pieces=[]
    prev={}
    for at in range(0,len(x),BLOCK):
        part=x[at:at+BLOCK]
        tones,prev=mix_tones(len(part),RATE,targets,prev)
        pieces.append((tones+part[:,None]*factor/np.sqrt(2)).astype(np.float32))
    state["mic_mix"]=np.concatenate(pieces)
    return {"mic":get(instance).info(),"audio":audio.metrics(state["mic_mix"],RATE,0,.025)}


def mix_play(instance,device="default",volume=.12):
    from .tone_adapter import _audition
    x=instance["state"].get("mic_mix")
    if x is None:
        raise ValueError("Create a microphone mix first")
    return _audition(x,device,volume)
