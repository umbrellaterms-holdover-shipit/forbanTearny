"""Callable capability operations, independent of the terminal and future worker."""
from collections import Counter
from pathlib import Path
import re

MAX_BYTES = 16 * 1024 * 1024
RESOURCE_NAMES = ("assets", "models", "data", "runtime", "ipc", "workspace", "cache", "secrets")
NAME = re.compile(r"[A-Za-z0-9][A-Za-z0-9_.-]{0,63}")


def config_root(state):
    from forbantearny.config import project_root
    return str(project_root(state.get("root")))


def set_root(state, path):
    from forbantearny.config import project_root
    root = project_root(path)
    if not root.is_dir():
        raise ValueError("Root must be an existing directory")
    state["root"] = str(root)
    return str(root)


def resource_paths(state):
    from forbantearny.config import resource_path
    return {name: str(resource_path(name, root=state.get("root"))) for name in RESOURCE_NAMES}


def model_inventory(state):
    from forbantearny.resources import model_inventory as inventory
    return inventory(root=state.get("root"))


def sample_bytes(state):
    data = b"A small machine made of words and numbers.\n"
    state["data"] = (data * 100)[:2048] + bytes(range(256)) * 4 + bytes(1024)
    state["source"] = "built-in sample"
    return byte_info(state)


def load_bytes(state, path):
    with Path(path).expanduser().open("rb") as file:
        data = file.read(MAX_BYTES + 1)
    if len(data) > MAX_BYTES:
        raise ValueError("File exceeds 16 MiB limit")
    state.update(data=data, source=str(path))
    return byte_info(state)


def byte_info(state):
    return {"source": state["source"], "bytes": len(state["data"])}


def byte_histogram(state, offset=0, length=None):
    data = state["data"]
    offset = int(offset)
    length = len(data) - offset if length is None else int(length)
    if not 0 <= offset <= len(data) or not 0 <= length <= len(data) - offset:
        raise ValueError("Range outside the loaded bytes")
    counts = Counter(data[offset:offset + length])
    return {"offset": offset, "length": length,
            "counts": {f"{value:02X}": counts[value] for value in sorted(counts)}}


def byte_peek(state, offset=0, length=32):
    data = state["data"]
    offset, length = int(offset), int(length)
    if not 0 <= offset <= len(data) or not 0 <= length <= 4096:
        raise ValueError("Invalid offset or length (maximum preview: 4096)")
    chunk = data[offset:offset + length]
    return {"offset": offset, "length": len(chunk), "hex": chunk.hex(" "),
            "ascii": "".join(chr(v) if 32 <= v < 127 else "." for v in chunk)}


def tokenize(state, text):
    from forbantearny.language import search_tokens, index_tokens, corpus_tokens
    return {"search": list(search_tokens(text)), "index": list(index_tokens(text)),
            "corpus": list(corpus_tokens(text))}


def byte_state():
    state = {}
    sample_bytes(state)
    return state


# Operation metadata is the single source for help, validation and dispatch.
# A trailing ? denotes an optional positional parameter. Conversion occurs in
# the operation, so the same functions accept JSON numbers or shell strings.
def operation(fn, params, description, effect="read", result="JSON"):
    return {"fn": fn, "params": params, "description": description,
            "effect": effect, "result": result}


def ipc_roundtrip(state, text):
    from tempfile import TemporaryDirectory
    from forbantearny.ipc import FileChannel
    if not isinstance(text, str):
        raise ValueError("Message must be text")
    payload = text.encode("utf-8")
    if len(payload) > 4096:
        raise ValueError("Message exceeds 4096 UTF-8 bytes")
    with TemporaryDirectory(prefix="forban-ipc-") as root:
        channel = FileChannel("toy", root=root, slots=2, block_size=4096)
        before = channel.inspect()
        channel.write(payload, timeout=0)
        published = channel.inspect()
        block = channel.read(timeout=0)
        claimed = channel.inspect()
        received = block.data.decode("utf-8")
        block.ack()
        return {"before": before, "published": published, "claimed": claimed,
                "after": channel.inspect(), "received": received, "bytes": len(payload)}


from . import keflex_adapter as keflex
from . import genetics_adapter as genetics
from . import randomness_adapter as randomness
from . import audio_adapter as audio


from . import tone_adapter as tones


from . import signal_adapter as signal


from . import corpus_adapter as corpus

from . import ant_adapter as ants


CAPABILITIES = {
    "ant-colony": {"description": "Local repository worker ants with mechanical tools and budgeted inference",
                   "factory": ants.create, "cleanup": ants.cleanup, "requires": "Git; optional javac and existing OpenRouter key", "operations": {
                       "ant-info": operation(ants.info, (), "Read colony activity and job receipts"),
                       "ant-start": operation(ants.start, ("limit?", "model?", "budget?", "apply?", "javac?"), "Explicitly arm a bounded local colony run", "paid-network/local-write"),
                       "ant-limit": operation(ants.limit, ("value",), "Set maximum concurrent jobs (1–16)", "session"),
                       "ant-pause": operation(ants.pause, (), "Pause new jobs and further model calls", "session"),
                       "ant-resume": operation(ants.resume, (), "Resume", "session"),
                       "ant-stop": operation(ants.stop, (), "Drain running jobs", "session"),
                       "ant-refresh": operation(ants.refresh, (), "Reread local job board"),
                   }},
    "corpus": {"description": "Shared persistent local text discovery and full-text search",
               "factory": corpus.create, "cleanup": corpus.cleanup, "requires": "stdlib SQLite FTS5",
               "operations": {
                   "scan": operation(corpus.start, ("root",), "Index an explicitly chosen file or folder", "local-write"),
                   "progress": operation(corpus.progress, (), "Read current scan progress"),
                   "stop": operation(corpus.stop, (), "Cancel after the current passage", "session"),
                   "forget": operation(corpus.forget, ("root",), "Remove indexed copies belonging to a root, not original files", "local-write"),
                   "stats": operation(corpus.stats, (), "Inspect shared index and source roots"),
                   "search": operation(corpus.search, ("query?", "limit?"), "Search indexed passages"),
                   "passage": operation(corpus.passage, ("id",), "Read a matching passage with provenance"),
                   "words": operation(corpus.words, ("query?", "count?"), "Sample words from all text or matching passages"),
               }},
    "signal": {"description": "FFT, pitch, Morlet wavelets and angular centroid",
               "factory": signal.create, "requires": "existing NumPy; PyWavelets for CWT", "operations": {
                   "sample": operation(signal.sample, ("kind?",), "Load tone, chirp, pulse or silence", "session"),
                   "load": operation(signal.load, ("path",), "Load bounded PCM16 WAV", "local-read"),
                   "info": operation(signal.source_info, (), "Inspect source"),
                   "spectrum": operation(signal.spectrum, ("start?", "frames?", "channel?", "max_hz?"), "Hann FFT and autocorrelation pitch"),
                   "wavelets": operation(signal.wavelets, ("start?", "frames?", "channel?", "min_hz?", "max_hz?"), "Morlet time-frequency image"),
                   "centroid": operation(signal.centroid, ("start?", "frames?", "hop?", "count?", "mass?", "inertia?", "channel?"), "Angular moment trajectory"),
               }},
    "composition": {"description": "Equal-power sample crossfade",
                    "factory": signal.composition, "requires": "existing NumPy; optional SciPy and sounddevice", "operations": {
                        "info": operation(signal.comp_info, (), "Inspect clips and result"),
                        "sample": operation(signal.comp_sample, (), "Restore sample pair", "session"),
                        "load": operation(signal.comp_load, ("role", "path"), "Load clip a or b", "local-read"),
                        "join": operation(signal.join, ("overlap?", "conversion?"), "Equal-power crossfade; strict or explicit mono conversion", "session"),
                        "audition": operation(signal.audition, ("device?", "volume?"), "Play bounded preview", "hardware-output"),
                        "save": operation(signal.save, ("path",), "Save new WAV", "local-write"),
                    }},
    "oscillator": {"description": "Stereo sine waves, constant-power pan and integer-cycle loops",
                   "factory": tones.oscillator, "requires": "existing NumPy; sounddevice only for audition", "operations": {
                       "render": operation(tones.render, ("left?", "right?", "pan?", "amplitude?", "seconds?", "loop?"), "Render phase-continuous or loop block", "session"),
                       "info": operation(tones.oscillator_info, (), "Inspect last render"),
                       "rewind": operation(tones.rewind, (), "Reset phase", "session"),
                       "audition": operation(tones.audition, ("device?", "volume?"), "Play last render explicitly", "hardware-output"),
                       "save": operation(tones.save, ("path",), "Save a new PCM16 WAV", "local-write"),
                   }},
    "tone-mixer": {"description": "Layered oscillators, phase and target ramps",
                   "factory": tones.mixer, "cleanup": tones.stop, "requires": "existing NumPy; sounddevice for live output", "operations": {
                       "put": operation(tones.put, ("id", "frequency", "pan?", "amplitude?"), "Add or change one oscillator", "session"),
                       "remove": operation(tones.remove, ("id",), "Remove oscillator with next-block release", "session"),
                       "replace": operation(tones.replace, ("rows",), "Replace targets from JSON array (worker)", "session"),
                       "info": operation(tones.mixer_info, (), "Inspect targets, phase and live status"),
                       "step": operation(tones.step, ("milliseconds?",), "Render next offline block", "session"),
                       "reset-phase": operation(tones.reset_phase, (), "Reset offline phase", "session"),
                       "preview": operation(tones.mix_preview, ("seconds?", "device?", "volume?"), "Audition finite mix", "hardware-output"),
                       "start": operation(tones.start, ("device?", "volume?"), "Start live monitor for up to 60 seconds", "hardware-output"),
                       "monitor": operation(tones.monitor, ("volume",), "Set live volume, 0–0.5", "session"),
                       "stop": operation(tones.stop, (), "Stop live output", "hardware-output"),
                   }},

    "audio": {"description": "PCM16 WAV inspection, transformations and explicit audio devices",
              "factory": audio.create, "requires": "existing NumPy, SciPy for resampling; sounddevice for hardware", "operations": {
                  "sample": operation(audio.sample, (), "Load a synthetic stereo fixture", "session"),
                  "load": operation(audio.load, ("path",), "Read bounded PCM16 WAV", "local-read"),
                  "info": operation(audio.info, ("start?", "duration?"), "Inspect source/current audio and envelope"),
                  "transform": operation(audio.transform, ("factor?", "layout?", "target?"), "Gain, keep/mono, original or target rate", "session"),
                  "devices": operation(audio.devices, (), "List available local audio devices"),
                  "record": operation(audio.record, ("seconds?", "rate?", "channels?", "device?"), "Explicit bounded recording", "hardware-input"),
                  "play": operation(audio.play, ("device?", "volume?", "start?"), "Play up to ten seconds at monitor volume", "hardware-output"),
                  "save": operation(audio.save, ("path",), "Exclusively create a PCM16 WAV", "local-write"),
              }},
    "randomness": {"description": "Compare file-derived and standard random streams",
                   "factory": randomness.create, "requires": "existing NumPy for Keflex", "operations": {
                       "info": operation(randomness.info, (), "Inspect source"),
                       "load": operation(randomness.load, ("path",), "Read explicit genome file up to 256 MiB", "local-read"),
                       "sample": operation(randomness.sample, ("kind?",), "Choose text, zero, ramp or alternating", "session"),
                       "compare": operation(randomness.compare, ("count?", "bins?", "seed?", "offset?", "text?"), "Compare fresh streams and lag diagnostics"),
                   }},
    "genetics": {"description": "File crossover, inheritance masks and bit mutation",
                 "factory": genetics.create, "requires": "existing NumPy", "operations": {
                     "load": operation(genetics.load, ("role", "path"), "Load a, b or mask up to 256 MiB each", "local-read"),
                     "sample": operation(genetics.sample, (), "Restore sample parents", "session"),
                     "info": operation(genetics.info, ("offset?",), "Inspect 64 bytes of each strand"),
                     "breed": operation(genetics.breed, ("mode?", "seed?", "share?"), "Use file or seeded random mask", "session"),
                     "mutate": operation(genetics.mutate, ("count?", "seed?"), "Flip distinct seeded bit positions", "session"),
                     "save": operation(genetics.save, ("path",), "Exclusively create a .bin file", "local-write"),
                 }},
    "keflex": {"description": "Real file-derived Keflex byte stream and ingestion",
               "factory": keflex.create, "requires": "existing NumPy", "operations": {
                   "sample": operation(keflex.sample, ("offset?",), "Load built-in text; offset integer or clock", "session"),
                   "load": operation(keflex.load, ("path", "offset?"), "Load 1 byte to 256 MiB; offset integer or clock", "local-read"),
                   "info": operation(keflex.info, (), "Inspect genome, byte pointer and buffer"),
                   "ingest": operation(keflex.ingest, ("text",), "Ingest text through original Keflex", "session"),
                   "embeddings": operation(keflex.embeddings, ("text", "count?", "offset?", "metric?"), "Compare independent line embeddings and project their distances"),
                   "random": operation(keflex.random_values, ("count?",), "Draw 1–2048 random floats", "session"),
                   "bits": operation(keflex.bits, ("count?",), "Read 1–256 bits", "session"),
                   "rewind": operation(keflex.rewind, (), "Restore original material and initial offset", "session"),
               }},
    "ipc": {"description": "Explicit local FileChannel round trip",
            "factory": dict, "requires": "stdlib; temporary local directory", "operations": {
                "roundtrip": operation(ipc_roundtrip, ("text",), "Publish, claim and acknowledge UTF-8 bytes", "temporary-write"),
            }},
    "config": {"description": "Inspect project and local resource paths",
               "factory": dict, "requires": "stdlib", "operations": {
                   "root": operation(config_root, (), "Show effective project root"),
                   "set-root": operation(set_root, ("path",), "Set this instance's project root", "session"),
                   "paths": operation(resource_paths, (), "Resolve configured resource paths"),
                   "models": operation(model_inventory, (), "Check local model presence; no model loading"),
               }},
    "bytes": {"description": "Inspect local file bytes and distributions",
              "factory": byte_state, "requires": "stdlib; explicit file for load", "operations": {
                  "sample": operation(sample_bytes, (), "Load the synthetic sample", "session"),
                  "load": operation(load_bytes, ("path",), "Read a local file, at most 16 MiB", "local-read"),
                  "info": operation(byte_info, (), "Show source and size"),
                  "histogram": operation(byte_histogram, ("offset?", "length?"), "Count byte values in a range"),
                  "peek": operation(byte_peek, ("offset?", "length?"), "Preview hex and printable ASCII"),
              }},
    "language": {"description": "Compare existing tokenization policies",
                 "factory": dict, "requires": "existing forbantearny.language", "operations": {
                     "tokens": operation(tokenize, ("text",), "Compare search, index and corpus tokens"),
                 }},
}


from . import mic_adapter as mic


MIC_OPERATIONS = {
    "mic-devices": operation(mic.devices, (), "List local input devices"),
    "mic-start": operation(mic.start, ("device?", "rate?", "channels?"), "Start explicit rolling input", "hardware-input"),
    "mic-stop": operation(mic.stop, (), "Stop input, retain last clip", "hardware-input"),
    "mic-info": operation(mic.info, (), "Inspect input state"),
    "mic-preview": operation(mic.preview, ("seconds?",), "Inspect recent waveform and pitch"),
}
MIC_USE = operation(mic.use, ("seconds?", "role?"), "Freeze captured audio as source", "session")
MIC_ANALYZE = operation(mic.analyze, ("kind",), "Analyze live input with instrument-specific parameters")
MIC_MIX = operation(mic.mix, ("seconds?", "mic_gain?"), "Mix captured mic with tone targets", "session")
MIC_MIX_PLAY = operation(mic.mix_play, ("device?", "volume?"), "Audition frozen mic mix", "hardware-output")


def operations_for(capability):
    operations = dict(CAPABILITIES[capability]["operations"])
    operations.update({"corpus-search": operation(corpus.search, ("query?", "limit?"), "Search the shared local text repository"),
                       "corpus-passage": operation(corpus.passage, ("id",), "Read an indexed passage"),
                       "corpus-words": operation(corpus.words, ("query?", "count?"), "Sample words from the shared corpus")})
    if capability in mic.GROUPS:
        operations.update(MIC_OPERATIONS)
        if capability in ("audio","signal","composition"):
            operations["mic-use"] = MIC_USE
        if capability in ("audio","signal"):
            operations["mic-analyze"] = MIC_ANALYZE
        if capability == "tone-mixer":
            operations.update({"mic-mix":MIC_MIX,"mic-mix-play":MIC_MIX_PLAY})
    return operations


def describe(capability=None):
    names = CAPABILITIES if capability is None else {capability: CAPABILITIES[capability]}
    return {name: {"description": spec["description"], "requires": spec["requires"],
                   "operations": {op: {k: v for k, v in meta.items() if k != "fn"}
                                  for op, meta in operations_for(name).items()}}
            for name, spec in names.items()}


def new_instance(session, capability, name):
    if capability not in CAPABILITIES:
        raise ValueError(f"Unknown capability: {capability}")
    if not isinstance(name, str) or not NAME.fullmatch(name):
        raise ValueError("Use a name of 1–64 letters, digits, dots, underscores or hyphens")
    if name in session:
        raise ValueError(f"Instance already exists: {name}")
    if len(session) >= 32:
        raise ValueError("Session limit: 32 instances")
    session[name] = {"capability": capability, "state": CAPABILITIES[capability]["factory"]()}
    return session[name]


def cleanup_instance(instance):
    if "microphone" in instance:
        instance["microphone"].stop()
        del instance["microphone"]
    cleanup = CAPABILITIES[instance["capability"]].get("cleanup")
    if cleanup:
        cleanup(instance["state"])


def close_instance(session, name):
    cleanup_instance(session[name])
    del session[name]


def close_all(session):
    for name in list(session):
        close_instance(session, name)


def reset_instance(session, name):
    instance = session[name]
    cleanup_instance(instance)
    instance["state"] = CAPABILITIES[instance["capability"]]["factory"]()


def invoke(session, name, op, args):
    if name not in session:
        raise ValueError(f"Unknown instance: {name}")
    instance = session[name]
    operations = operations_for(instance["capability"])
    if op not in operations:
        raise ValueError(f"Unknown operation: {op}")
    meta = operations[op]
    if op == "mic-analyze":
        if not args or len(args) > 8:
            raise ValueError("Expected analysis kind and parameters")
        return meta["fn"](instance,*args)
    required = sum(not p.endswith("?") for p in meta["params"])
    if not required <= len(args) <= len(meta["params"]):
        raise ValueError("Usage: " + " ".join((op, *meta["params"])))
    return meta["fn"](instance if op.startswith("mic-") else instance["state"], *args)
