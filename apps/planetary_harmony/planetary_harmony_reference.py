"""Planetary harmony: tropical geocentric zodiac longitudes -> chromatic notes.
Dependencies: pyswisseph, installed libfluidsynth, any GM SoundFont (.sf2).
Set SOUNDFONT environment variable to your own .sf2 path if needed.
"""
import os, ctypes as C, wave, math
import swisseph as swe

SOUNDFONT = os.environ.get('SOUNDFONT', '/usr/share/sounds/sf2/TimGM6mb.sf2')
OUTPUT = os.environ.get('OUTPUT', 'planetary_harmony.wav')
RATE = 22050
SECONDS = 80
YEARS = 8
PLANETS = [
    ('Mercury', swe.MERCURY, 0,  72,  9, 38), # celesta
    ('Venus',   swe.VENUS,   1,  60, 46, 45), # harp
    ('Mars',    swe.MARS,    2,  48, 60, 40), # French horn
    ('Jupiter', swe.JUPITER, 3,  48, 42, 46), # cello
    ('Saturn',  swe.SATURN,  4,  36, 19, 36), # church organ
    ('Uranus',  swe.URANUS,  5,  60, 89, 37), # warm pad
    ('Neptune', swe.NEPTUNE, 6,  48, 90, 33), # polysynth pad
]

lib = C.CDLL('libfluidsynth.so.3')
def bind(name, restype, args):
    f = getattr(lib, name); f.restype = restype; f.argtypes = args; return f
P=C.c_void_p; I=C.c_int
new_settings=bind('new_fluid_settings',P,[])
setnum=bind('fluid_settings_setnum',I,[P,C.c_char_p,C.c_double])
setint=bind('fluid_settings_setint',I,[P,C.c_char_p,I])
new_synth=bind('new_fluid_synth',P,[P])
load=bind('fluid_synth_sfload',I,[P,C.c_char_p,I])
program=bind('fluid_synth_program_change',I,[P,I,I])
on=bind('fluid_synth_noteon',I,[P,I,I,I])
off=bind('fluid_synth_noteoff',I,[P,I,I])
write=bind('fluid_synth_write_s16',I,[P,I,P,I,I,P,I,I])
alloff=bind('fluid_synth_all_sounds_off',I,[P,I])
settings=new_settings()
setnum(settings,b'synth.sample-rate',RATE)
setnum(settings,b'synth.gain',0.38)
setint(settings,b'synth.reverb.active',1)
setint(settings,b'synth.polyphony',128)
synth=new_synth(settings)
if load(synth, SOUNDFONT.encode(),1)<0: raise RuntimeError('Could not load SoundFont: '+SOUNDFONT)
for name,p,ch,base,patch,vel in PLANETS:
    program(synth,ch,patch)

j0=swe.julday(2026,10,21,12)
sample_step=0.20
last_notes={}
with wave.open(OUTPUT,'wb') as wav:
    wav.setnchannels(2); wav.setsampwidth(2); wav.setframerate(RATE)
    nsteps=math.ceil(SECONDS/sample_step)
    for step in range(nsteps):
        t=step*sample_step
        jd=j0 + (t/SECONDS)*YEARS*365.2425
        for name,p,ch,base,patch,vel in PLANETS:
            longitude=swe.calc_ut(jd,p,swe.FLG_MOSEPH)[0][0]
            semitone=int(longitude // 30) # Aries C, Taurus C#, ... Pisces B
            note=base+semitone
            if last_notes.get(ch)!=note:
                if ch in last_notes: off(synth,ch,last_notes[ch])
                on(synth,ch,note,vel)
                last_notes[ch]=note
        frames=min(round(RATE*sample_step),round(RATE*SECONDS)-round(t*RATE))
        left=(C.c_short*frames)();right=(C.c_short*frames)()
        write(synth,frames,left,0,1,right,0,1)
        interleaved=(C.c_short*(frames*2))()
        interleaved[0::2]=left[:];interleaved[1::2]=right[:]
        wav.writeframesraw(C.string_at(interleaved,C.sizeof(interleaved)))
    for ch,note in last_notes.items(): off(synth,ch,note)
print('Wrote',OUTPUT)
