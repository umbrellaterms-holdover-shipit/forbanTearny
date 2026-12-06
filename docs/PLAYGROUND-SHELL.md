# Interactive Playground shell (Build 3)

From the existing forbanTearny checkout, select the existing Python virtual environment in IDEA, and run module `forbantearny.playground` with the repository root as working directory. Or use that already activated environment:

```powershell
python -m forbantearny.playground
```

If the package is not already installed, use `$env:PYTHONPATH = "src"` from the repository root instead of reinstalling dependencies. No argparse, new environment, download or network call.

```
forban > capabilities
forban > use bytes sample
sample > info
sample > peek 0 64
sample > histogram 0 128
sample > use bytes other
other > load "C:\My Folder\poem.txt"
other > switch sample
sample > instances
sample > reset
sample > back
forban > use config
config > paths
config > models
config > use language
language > tokens "The river flows."
language > exit
```

Quotes preserve spaces; backslashes stay literal. Double a matching quote inside a quoted value to include it. `help` is contextual; `help bytes` works from the root. `use` creates or switches, `switch` selects, `back` keeps state, `close` discards it. Up to 32 instances; byte files are capped at 16 MiB each. For real-world large files close unused instances. All state is memory-only. No commands execute files or reveal API keys. Model checks only inspect availability. Tab completion is available where stdlib readline exists (typically not standard Windows Python); no new dependency is required. No history file. Ctrl+C is cooperative, not a guarantee of interruption for future native calls.

The registry has callable operations, parameter/effect metadata, and instance lifecycle independent of terminal parsing. Build 4 can use this directly for JSON requests, without scraping stdout. Build 3 initially exposes three capability groups; Build 4 adds IPC. The entire catalogue is not yet exposed. Java worker and richer shell controls follow.

Tests: with existing environment and package available, `python -m unittest discover -s tests -p test_playground_shell.py`. For Windows manually try the example, a path with spaces/backslashes, Ctrl+C and EOF. No actual model/device usage is required.

Build 4 adds `use ipc` then `roundtrip "hello"` for a real disposable FileChannel roundtrip. The Java worker shares this registry. See PLAYGROUND-WORKER.md.

Build 5 adds the actual Keflex. Example:

```
forban > use keflex
keflex > sample 0
keflex > info
keflex > ingest "water"
keflex > random 12
keflex > bits 32
keflex > rewind
keflex > load "C:\My Folder\poem.txt" clock
```

Clock mode selects the starting byte using the original constructor; rewind repeats that captured offset and restores the original material. No automatic file changes or downloads.

Build 6: `use genetics`, `breed file`, `breed random 42 70`, `info 0`, `mutate 12 42`, `save "offspring.bin"`. Use `load a PATH`, `load b PATH` and `load mask PATH` for explicit inputs. Saving requires a new .bin path; no overwrite.

Build 7: `use randomness`, `sample zero`, `compare 128 16 42 0`, `sample ramp`, `compare 1024 32 42 3 "water"`. Results include bounded raw draws, histogram counts and descriptive metrics from each fresh generator.

Build 8: `use audio`, `sample`, `info 0.5 0.05`, `transform 1.5 mono 44100`, `save "new.wav"`. Explicit hardware commands: `devices`, `record 3 22050 1 default`, `play default 0.15 0`. No recording or playback without a command.

Build 9: `use oscillator`, `render 220 330 0.5 0.25 1 no`, `audition default 0.12`, `rewind`. Seamless block: `render 223 337 0.5 0.25 0.1 yes`. Mixer: `use tone-mixer`, `put c 440 0.5 0.15`, `step 50`, `preview 1`, `start default 0.12`, `put c 660 0.8 0.1`, `remove c`, `monitor 0.1`, `stop`. Live output explicitly starts and stops after at most 60 seconds under normal device operation. Close/reset cleans up; disconnect if device stalls. No sound starts on connection.

Build 10: `use signal`, `sample chirp`, `spectrum 0 8192 mono 2000`, `wavelets 0 4096 mono 40 1200`, `centroid 0 512 128 100 absolute 0 mono`. Wavelets require existing PyWavelets; no installation. Composition: `use composition`, `load a PATH`, `load b PATH`, `join 150 strict` or `join 150 mono`, `audition`, `save "new.wav"`. All hardware actions explicit.

Microphone follow-up: in `audio`, `signal`, `composition`, `oscillator` or `tone-mixer` use `mic-devices`, `mic-start default 44100 1`, `mic-preview 2`, `mic-stop`. Audio/signal/composition accept `mic-use 2 a` (composition also b); signal live analysis example `mic-analyze spectrum 4096 mono 2000`; audio live analysis `mic-analyze audio 1 keep original 2`. Mixer accepts `mic-mix 2 0.25` and `mic-mix-play`. Capture is bounded to 10 seconds of rolling memory, no automatic playback or saving.
