"""Bounded, offline sound analysis; no devices opened by importing this module."""
from pathlib import Path
from .audio_adapter import integer, number, metrics, LIMIT

RATE = 22050
MAX_WINDOW = 32768


def fixture(kind="tone"):
    import numpy as np
    t = np.arange(RATE*2)/RATE
    if kind == "tone":
        x = .35*np.sin(2*np.pi*220*t)
    elif kind == "chirp":
        x = .35*np.sin(2*np.pi*(80*t+180*t*t))
    elif kind == "pulse":
        x = .35*np.sin(2*np.pi*220*t)*(np.sin(2*np.pi*2*t)>0)
    elif kind == "silence":
        x = np.zeros_like(t)
    else:
        raise ValueError("Choose tone, chirp, pulse or silence")
    return x.astype(np.float32), RATE, "Synthetic "+kind


def read(path):
    from forbantearny.audio import from_wav_bytes
    with Path(path).expanduser().open("rb") as f:
        data = f.read(LIMIT+1)
    if len(data)>LIMIT:
        raise ValueError("WAV exceeds 16 MiB")
    x,rate=from_wav_bytes(data)
    if not 8000<=rate<=192000 or len(x)>min(2_000_000,rate*30) or not len(x):
        raise ValueError("Choose nonempty WAV, 8–192 kHz, ≤30 seconds and ≤2M frames")
    if x.ndim==2 and x.shape[1] not in (1,2):
        raise ValueError("Choose mono or stereo PCM16 WAV")
    return x,rate,Path(path).name


def create():
    return {"clip":fixture()}


def source_info(state):
    x,r,name=state["clip"]
    return {"name":name,"rate":r,"frames":len(x),"seconds":len(x)/r}


def sample(state, kind="tone"):
    state["clip"]=fixture(kind)
    return source_info(state)


def load(state,path):
    state["clip"]=read(path)
    return source_info(state)


def window(state,start,frames,channel):
    from forbantearny.audio import to_mono
    x,r,_=state["clip"]
    begin=round(number(start,0,30,"start")*r)
    n=integer(frames,16,MAX_WINDOW,"frames")
    if channel=="mono":
        x,_=to_mono(x,r)
    elif channel in ("left","right"):
        if x.ndim==1:
            if channel=="right":
                raise ValueError("No right channel in mono file")
        else:
            x=x[:,0 if channel=="left" else 1]
    else:
        raise ValueError("Choose mono, left or right")
    segment=x[begin:begin+n].reshape(-1)
    if len(segment)<16:
        raise ValueError("Choose a window with at least 16 available samples")
    return segment,r,begin


def spectrum(state,start=0,frames=8192,channel="mono",max_hz=2000):
    import numpy as np
    from forbantearny.audio import estimate_pitch,rms
    x,r,begin=window(state,start,frames,channel)
    ceiling=min(number(max_hz,20,96000,"maximum Hz"),r/2)
    # Same Hann-windowed real FFT as audobot_fft; normalize to sinusoidal
    # amplitude, not its legacy unscaled raw PCM magnitude.
    w=np.hanning(len(x))
    mag=2*np.abs(np.fft.rfft(x*w))/w.sum()
    mag[0]*=.5
    if len(x)%2==0:
        mag[-1]*=.5
    hz=np.fft.rfftfreq(len(x),1/r)
    limit=int(np.searchsorted(hz,ceiling,side="right"))
    groups=np.array_split(np.arange(limit),min(512,limit))
    peaks=[int(g[np.argmax(mag[g])]) for g in groups]
    values=[[float(hz[i]),float(20*np.log10(max(1e-6,mag[i])))] for i in peaks]
    k=int(np.argmax(mag[1:])+1)
    pitch,confidence=estimate_pitch(x,r,min_hz=65,max_hz=min(1500,r/2-1))
    return {"source":source_info(state),"start":begin/r,"frames":len(x),"max_hz":ceiling,
            "bin_hz":r/len(x),"fft_peak_hz":float(hz[k]) if mag[k]>1e-6 else None,
            "pitch_hz":pitch,"periodicity":confidence,"rms":rms(x),"spectrum":values}


def wavelets(state,start=0,frames=4096,channel="mono",min_hz=40,max_hz=1200):
    import numpy as np
    import pywt
    x,r,begin=window(state,start,integer(frames,16,8192,"frames"),channel)
    lo=number(min_hz,20,10000,"minimum Hz")
    hi=min(number(max_hz,21,20000,"maximum Hz"),r*.45)
    if lo>=hi:
        raise ValueError("Frequency range must increase and stay below Nyquist")
    name="cmor1.5-1.0"
    frequencies=np.geomspace(lo,hi,48)
    scales=pywt.central_frequency(name)*r/frequencies
    # Original CWT scale conversion, bounded FFT implementation; show temporal
    # variation rather than only the legacy mean magnitude spectrum.
    coefficients, actual=pywt.cwt(x,scales,name,sampling_period=1/r,method="fft")
    magnitude=np.abs(coefficients)
    chunks=np.array_split(magnitude,min(128,len(x)),axis=1)
    image=np.stack([c.max(axis=1) for c in chunks],axis=1)
    db=20*np.log10(np.maximum(image,1e-8))
    peak=float(db.max())
    return {"source":source_info(state),"start":begin/r,"seconds":len(x)/r,
            "frequencies":actual.tolist(),"relative_db":np.maximum(-60,db-peak).tolist(),
            "peak_db":peak,"wavelet":name}


def centroid(state,start=0,frames=512,hop=128,count=100,mass="absolute",inertia=0,channel="mono"):
    import numpy as np
    from forbantearny.audio import to_mono
    x,r,_=state["clip"]
    n=integer(frames,16,8192,"frames")
    hop=integer(hop,1,8192,"hop")
    count=integer(count,1,256,"count")
    inertia=number(inertia,0,10,"inertia seconds")
    if mass not in ("absolute","energy","signed"):
        raise ValueError("Unknown mass")
    # Channel selection identical to spectrum; get full bounded source.
    if channel=="mono":
        x,_=to_mono(x,r)
    elif channel=="left":
        x=x if x.ndim==1 else x[:,0]
    elif channel=="right" and x.ndim==2:
        x=x[:,1]
    else:
        raise ValueError("Unavailable channel")
    begin=round(number(start,0,30,"start")*r)
    angle=np.arange(n)*2*np.pi/n
    sn,cs=np.sin(angle),np.cos(angle)
    points=[]
    last=None
    for i in range(count):
        at=begin+i*hop
        a=x[at:at+n].astype(np.float64)
        if len(a)!=n:
            break
        w=a*a if mass=="energy" else a if mass=="signed" else np.abs(a)
        total=np.abs(w).sum()
        # Overtone CentroidTrail: x=im/mass, y=-re/mass, exact full-window
        # calculation rather than its incremental optimization.
        px,py=(float(w@sn/total),float(-w@cs/total)) if total>1e-10 else (0.,0.)
        norm=np.hypot(px,py)
        if norm>1:
            px,py=px/norm,py/norm
        if points and inertia:
            alpha=-np.expm1(-hop/r/inertia)
            px=points[-1][0]+alpha*(px-points[-1][0])
            py=points[-1][1]+alpha*(py-points[-1][1])
        points.append([float(px),float(py)])
        last=a
    if last is None:
        raise ValueError("No complete window at that offset")
    wave=[float(a.mean()) for a in np.array_split(last,min(256,n))]
    return {"source":source_info(state),"points":points,"wave":wave,
            "frames":n,"hop":hop,"mass":mass,"start":begin/r,"count":len(points)}


def composition():
    return {"a":fixture("tone"),"b":fixture("chirp"),"result":None,"overlap":0}


def comp_info(state):
    a,ar,an=state["a"]
    b,br,bn=state["b"]
    def view(x,r,name):
        return {"name":name,"audio":metrics(x,r)}
    result=state["result"]
    return {"a":view(a,ar,an),"b":view(b,br,bn),"overlap_ms":state["overlap"],
            "result":None if result is None else view(result[0],result[1],"Crossfade")}


def comp_load(state,role,path):
    if role not in ("a","b"):
        raise ValueError("Choose a or b")
    state[role]=read(path)
    state.update(result=None,overlap=0)
    return comp_info(state)


def comp_sample(state):
    state.update(composition())
    return comp_info(state)


def join(state,overlap=150,conversion="strict"):
    from forbantearny.audio import crossfade,to_mono,resample
    from math import gcd
    a,ar,_=state["a"]
    b,br,_=state["b"]
    ms=number(overlap,0,5000,"overlap milliseconds")
    if conversion=="mono":
        a,ar=to_mono(a,ar)
        b,br=to_mono(b,br)
        d=gcd(ar,br)
        if max(ar//d,br//d)>1000 or len(b)*ar/br>2_000_000:
            raise ValueError("Conversion exceeds bounded resampling cost")
        b,br=resample(b,br,ar)
    elif conversion!="strict":
        raise ValueError("Choose strict or mono")
    if len(a)+len(b)>4_000_000:
        raise ValueError("Combined clip too large")
    result,rate=crossfade(a,ar,b,br,ms)
    state.update(result=(result,rate),overlap=1000*(len(a)+len(b)-len(result))/rate)
    return comp_info(state)


def audition(state,device="default",volume=.12):
    import numpy as np
    from forbantearny.audio import play
    from .audio_adapter import device_index
    if state["result"] is None:
        raise ValueError("Join clips first")
    x,r=state["result"]
    v=number(volume,0,.5,"volume")
    play(np.clip(x[:10*r],-1,1)*v,r,device=device_index(device))
    return {"seconds":min(len(x)/r,10)}


def save(state,path):
    from forbantearny.audio import wav_bytes
    if state["result"] is None:
        raise ValueError("Join clips first")
    target=Path(path).expanduser()
    if target.suffix.lower()!=".wav":
        raise ValueError("Choose new .wav file")
    with target.open("xb") as f:
        f.write(wav_bytes(*state["result"]))
    return {"saved":str(target)}
