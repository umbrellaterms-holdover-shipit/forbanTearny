# forbanTearny Java Playground

Open the forbanTearny repository root in IntelliJ IDEA, not the java/ subdirectory. The root project registers java/Playground.iml, with java/src as production sources and java/tests as test sources. Select your already installed JDK (17 or newer) in File > Project Structure > Project > SDK if IDEA has not already selected one. The module inherits that SDK. Choose Playground, File Byte Explorer, or Byte Material Test from the run dropdown. No libraries, package manager, Python interpreter or network needed for Build 2.

File Byte Explorer starts with a synthetic 4096-byte sample made of repeated words, sequential bytes and zeros. Open an explicitly selected file up to 16 MiB, drag the offset slider, change the window length and toggle window versus whole-file histogram. Hover the plot for exact counts. The lower pane displays hexadecimal offsets, bytes and printable ASCII. Sample resets the toy. Files are read locally, never executed or changed. The histogram counts unsigned byte values; ASCII is a preview, not Unicode decoding.

Reusable operations live in src/capabilities/ByteMaterial.java. Each toy has its own main class; the launcher is optional. Run Byte Material Test in IDEA for the core regression. Linux verification: javac --release 17 -d out src/capabilities/*.java src/toys/*.java src/Playground.java tests/*.java then java -cp out ByteMaterialTest. Windows GUI and IDEA configuration require local confirmation. No release ZIP created.

## Build 4 — Python-backed toys

Run Resource Inspector or FileChannel Playground independently or from Playground. Click Connect: the worker discovers a single existing virtual environment immediately under the repo root (pyvenv.cfg), or uses FORBANTEARNY_PYTHON. If discovery is ambiguous or absent, Choose Python and select the existing environment's Scripts/python.exe, then Connect. The process starts from the repository root with src on PYTHONPATH; no installation, activation, downloads or system-Python fallback. Each toy owns one persistent process; close the window or Disconnect to stop it. The native byte explorer still requires no Python.

Resource Inspector displays resolved resource paths and model presence/missing files, refresh and choose another inspection root. It does not load models, reveal key contents or create directories. FileChannel Playground sends a UTF-8 message through the actual shared FileChannel, showing empty/published/claimed/acknowledged slot counts. Each roundtrip creates a disposable local temporary directory; forced termination may leave temporary files. The demo uses one process for the producer and consumer; cross-process stress is a later build. Message limit 4096 UTF-8 bytes.

Run Python Worker Test with the existing environment discovered or FORBANTEARNY_PYTHON explicitly set. Also run `python -m unittest discover -s tests -p "test_playground_*.py"` from the repository root with the existing environment. See docs/PLAYGROUND-WORKER.md.

## IDEA troubleshooting (Build 4 fix)

The repository root is now the canonical project. Close an already-open java/ subproject, pull the changes, and use File > Open on the repository root. Existing local untracked .idea/modules.xml or misc.xml can prevent Git from pulling the shared project files. If that happens, back up those conflicting files (and preserve any other existing modules) before pulling; alternatively import java/Playground.iml as a module into your existing IDEA project via File > Project Structure > Modules > + > Import Module. Do not delete your entire .idea folder or Python virtual environment.

Check File > Project Structure:
- Project: select an already installed JDK 17 or later, not a Python SDK.
- Modules: Playground, with java/src marked Sources and java/tests marked Tests; Dependencies: inherited Project SDK.
- Run > Edit Configurations: select Playground (main class Playground, module Playground), or File Byte Explorer (main class toys.FileByteExplorer, module Playground). Working directory is the repository root. Alternatively right-click the main() method in the editor and Run.

If the project opens without a module after pulling, import java/Playground.iml as above. If the green run arrow is absent, confirm that the Java plugin is enabled and the file is under the Java source root. If compilation fails, use the first actual compiler error to diagnose it; this metadata change does not establish runtime compatibility. The Byte Explorer is native and requires no Python, so it is the simplest first launch check.

The shared run configurations now live under the repository root .run/ rather than java/.run/. Local Python environment discovery still uses the repository root, with no installation or downloads. The project intentionally does not hardcode an SDK registry name or machine-specific path.

## Build 5 — Keflex Playground

Launch Keflex Playground in the root IDEA project, or from Playground. Connect to the existing Python environment with NumPy. Starts with built-in text at byte offset zero. Select a fixed byte offset or Clock offset before loading a sample or file. Ingest text, draw random() values or a chosen number of bits, inspect genome bins, SHA-256, prefix, byte pointer and buffered bits. Rewind original restores the original file bytes and exact captured starting offset, including a clock-selected offset. The clock checkbox affects the next load, not the running genome. Generic CLI reset instead returns to the default built-in sample.

This calls the existing Python Keflex (waves/chaos/keflex.py), including pickle serialization during text ingestion, rotation, XOR and buffered little-endian bit consumption. No deserialization. Does not claim equivalence with Java variants or cryptographic randomness. Read-only files up to 1 MiB; no changes to originals. Input text at most 8192 UTF-8 bytes. Histograms show actual latest batch, not cumulative randomness quality. Missing NumPy is reported by the worker, not automatically installed.

## Build 6 — Genetics and visual refresh

All five instruments use a shared dark, teal/slate Nimbus-based theme, consistent headers, spacing, tables and custom rounded action buttons in the launcher and genetics toy. Native Java UI, no new look-and-feel library. Launch from the root IDEA project. The Genetics Playground starts with sample parents and a mask. Load A, B, and soil/mask files independently (1 MiB each), breed using the original gametes.combine_gamete and zero-padding rules, or generate a repeatable random bit mask with a seed and probability of inheriting from A. Inspect 64-byte windows of parents, mask and offspring, then flip distinct bits with a seed. Mutation is a new bounded experimental policy, not the legacy population evolution script. Save explicitly to a new .bin file; never overwrite or run offspring. File mode includes mask length in padding; random mode uses the longer parent. The percentage counts mask selection bits, not necessarily distinct inherited values.

The theme is a first visual pass; Windows rendering and scaling need checking. Native file chooser and remaining existing widgets use themed Nimbus defaults. No external fonts/assets or dependencies.

## Build 7 — Randomness Laboratory

Launch Randomness Laboratory. Connect, then compare original Python Keflex and standard Python random.Random (Mersenne Twister). Select sample text, zero, ramp, alternating bytes, or an explicit file up to 1 MiB. Choose draw count (2–4096), histogram bins (4–128), MT seed and Keflex offset; optionally ingest text before drawing. Each compare starts fresh, so equal inputs reproduce outputs. The two generators' controls are not equivalent seeds. Histograms have independent vertical scales, with peak counts and a golden uniform-count reference. Sequence shows first 256 draws; lag plot shows adjacent pairs. Metrics are population SD, Pearson lag-1 correlation (undefined for constant subsequences) and exact distinct float count. These are descriptive sample diagnostics, not proof of randomness or cryptographic safety. Uses random() rather than randint(): a periodic Keflex can stall rejection sampling. The older randdist experiment inspired the comparison; agkov/agnder are language generation experiments, deferred to language milestones because they require separate inputs and import-time side effects must be isolated.

## File Creature — supplementary instrument after Build 7

Run **File Creature** from IDEA or open the seventh launcher tile. A branching synthetic sample is immediately interactive. Drop one file onto the canvas or use Open file (read-only, 16 MiB maximum; empty files rejected). Click an organ to send a pulse; inspect its four genome bytes using the field selector and flip individual bits to regrow. Start byte and organ cap are live controls. Reset genome restores the loaded bytes; no writes. The Genetics toy's explicitly exported offspring can be opened here.

The native reader uses the standalone Ganglion's Keflex bit order and wraparound, not Python's pickle-based ingestion. Four-byte records are interpreted low-bit first: 2 child bits, 6 angle bits, then low/high nibbles for length/thickness, contraction/frequency, conductivity/decay. Breadth-first development is capped at 96 organs and depth 7. Identical bytes, start and cap reproduce the same anatomy. Motion is an anchored articulated graph with bounded diffusing excitation, not a swimming/fluid simulation or a neural network. Audition pulse generates one second of oscillator audio from a copy of the current excitation state, only on request, using Java Sound; no microphone or external assets. Missing audio devices are reported. Run **File Creature Test** for native regression checks.

## Build 8 — Audio instruments

Open WAV Inspector, Audio Transform Lab or Audio Device Lab from IDEA or the launcher. All use existing Python dependencies; connect first. Sample supplies two seconds of synthetic stereo at 22.05 kHz. WAV Inspector accepts PCM16 mono/stereo WAV files (up to 16 MiB, 30 seconds and 2 million frames); zoom with start/window and Inspect. Audio Transform Lab applies gain, mono and sample-rate changes to the original every time, not cumulatively. Waveform plots show min/max envelopes, nominal ±1 amplitude and over-range markers. Device Lab scans actual devices on request, records 0.1–10 seconds, and plays at most ten seconds starting at the selected offset. Monitor defaults to 15%; check physical output volume before playback. Disconnect stops the worker and may interrupt recording/playback. Device "Configured default" follows shared audio config or sounddevice default; device scan is explicit. Save creates a new .wav, no overwrite. No model or device opens at startup. Existing sounddevice/SciPy required only for relevant operations; absence is reported rather than installing anything.

## Build 9 — Oscillator and Tone Mixer

Run Oscillator Playground or Tone Mixer. Connect to existing Python. Oscillator renders left/right sine frequencies, constant-power pan and amplitude, optional integer-cycle loop (quantized frequency), and remembers phase for normal blocks. Auto render updates visual preview only. Audition plays a finite block at 12% monitor with a short edge fade, and save exports unmodified PCM16 block to a new .wav. Mixer: edit the voice table (unique IDs, Hz 20–12000, pan/amplitude 0–1), then Apply targets; Step renders an offline phase-continuous block and shows scope. Start live explicitly for a maximum 60 seconds, apply targets while audio plays, and Stop. Monitor max 50%, starts at 12%; use low hardware volume. Live phase is separate from offline phase. Output uses configured default device; the CLI accepts an explicit device index. No automatic playback or new downloads. If the device stalls, Disconnect stops the worker. Hardware/Windows visual verification pending.

## File Creature pond redesign

File Creature now opens as a multi-creature pond, with four synthetic starters, click/drag ripples, double-click mutant hatching, random-region siblings, bit-mask hybridization, optional genome inspector and explicit pulse audition. Accepts files through 256 MiB inclusive; a short cyclic genome window of at most 384 actual bytes is read per creature, with exact source offset/wrap, no whole-file clone or persistent file handle. Source files are never written. Default random offsets, exact offset available in Genome inspector. Mutations/hybrids affect only the small expressed regions. Animated articulation, approximate anisotropic drag and a controllable environmental current are toy dynamics, not a fluid solver or neural engine. Cap 24 creatures. Regression source extended for boundary/region wrap, mutation and motion; compilation and GUI execution not yet verified.

## Build 10 — Sound analysis and composition

Spectrum and Pitch, Wavelet Laboratory, Centroid Trail, Sample Composition are standalone themed instruments. Connect to existing Python. Analysis starts with a tone, chirp, pulse or silence fixture; load PCM16 WAV as desired. Select channel and sample window; FFT is amplitude-normalized dBFS (floor -120), plotted with max-per-group bins; pitch is normalized autocorrelation with confidence, not a guaranteed fundamental. Wavelets display relative dB within one capture, not calibrated dBFS. Centroid follows the original Overtone angular first moment with selectable mass and inertia; offline trajectory from consecutive windows, not a live microphone display. Composition uses equal-power crossfade and explicit mono conversion if requested, saves a new WAV or auditions the first ten seconds at 12% monitor. No automatic playback or dependencies installed. Windows GUI and audio behavior unverified.

## Shared microphone input (Build 10 follow-up)

All dedicated sound instruments now have a common MIC panel. Connect, choose Devices if needed, select rate and channel count, and press Listen. Live view updates analysis or mic reference; Stop mic retains up to 10 seconds of input. Use mic clip freezes a source; capture A/B in Composition; Match mic pitch tunes oscillator; Mix mic + tones creates a finite stereo mix, with separate explicit audition. Live audio transform is a visualization, not speaker monitoring. For signal tools live mode uses the newest available window (ignores offline start offset), select mono for single-channel input. Switching Live view off retains the current display and capture continues until Stop mic, disconnect, close or five minutes. No audio is uploaded or written unless explicitly saved. Existing sounddevice is required, no installation attempted. If your device rejects a rate, try its supported rate; disconnect if a driver stalls. Windows/device verification remains pending.

## File Creature: continuous world and actions

File Creature: fixed 1000 × 1000 m periodic world (flat torus, not true spherical geometry), camera pan via middle/Shift-drag and wheel zoom; wrapped motion, rendering, hit testing, impulses and crossing midpoint. Direct left-drag holds a creature until release. Right-click places food; selected Eat seeks nearest food, contact consumes and briefly nourishes the creature. Make sound produces a visible call, excites nearby creatures and explicitly auditions PCM; audio device availability varies. Add random file selects an eligible direct child of a user-selected folder using reservoir sampling, remembers folder for this session, and samples a real genome region up to 256 MiB. No recursive or whole-drive scanning. Added regression source for wrap, hold/drag, actions and random selection; compilation/UI/audio not yet verified.

## Usage telemetry

All existing instruments using Theme.frame write per-session usage logs automatically to repository-root telemetry/sessions/. Launcher children share a file, standalone JVMs have separate files. Commit/push normally (no separate branch or manual file copying). Public repo; logs contain coarse usage, not file/text/audio content. See docs/PLAYGROUND-TELEMETRY.md. Opt out with .telemetry-off in the root before launch.

## File Creature visual pass

File Creature visual pass: local pond-specific typography and grouped command dock, cached periodic water texture, subtle plankton and caustics, organic tapered translucent tissue, pearl-like radial organ shading, soft halos, distinct gold food and violet calls, screen-space selected-creature card, minimap with wrapped viewport and compact controls. View culling reduces repeated offscreen creature drawing. No external art or dependencies, no simulation or generation rule changes. Visual and frame-rate behavior on Windows remains unverified.

## Required for every new or modified instrument

Follow [root AGENTS.md](../AGENTS.md) and the [mandatory telemetry acceptance checklist](../docs/PLAYGROUND-PLAN.md#mandatory-telemetry-acceptance-checklist). Register a stable instrument ID, allowlist meaningful actions and operations, cover custom interactions, distinguish background updates, and add focused checks. Include coverage and verification status in the progress ledger. Do not postpone telemetry to a separate build.

## File Creature: autonomous ingestion, spatial calls and wave field

Autonomous bite/call clocks derived from genome hue; manual Eat opens a contact-bite window, no seek force. Food and prey bytes undergo native raw-byte Keflex rotate-right/XOR, zero-padding to bounded region length; successful ingestion redevelops anatomy, removes consumed prey/pellet, and does not modify source files. Autonomous toggle, sound toggle; one bounded asynchronous stereo mixer uses wrapped distance gain, pan, low-pass, listener camera position and up to eight simultaneous calls, no microphone. Calls are generated from snapshot organs and emitted from fixed call origins. Wheel scroll pans vertically, Shift-wheel horizontally, Ctrl-wheel zooms, arrow keys pan. Autonomous wakes and call/eat waves propagate impulses, with hue-shifting layered relief ridges and corrected seam draw order. Telemetry: retained file-creature ID, explicitly registered custom frame, allowlisted button labels and native action IDs including bite/ingest/predation/call with autonomous events classified background, hatch outcomes, drag/pan/zoom/stir/food/poke and bit operations, audio queue/device outcomes. No content/coordinates in telemetry. Regression source extended; compilation, session/privacy runtime inspection, Windows UI/audio/performance not verified.

## Living launcher

Recently used instruments glow teal; the glow is stronger with more recorded visits and active minutes. Unused or dormant instruments fade toward slate-grey but remain fully runnable, visible, and in their original positions. A short history fades quickly, while long histories decay more slowly. The launcher reads the local telemetry folder, including sessions not yet committed, refreshes on focus and every 15 seconds, and works without Python inference or network. No history/opt-out gives neutral cards; legacy day-only timestamps are approximate. Usage History Test is an independent run configuration.

## Genefall — native first playable

Genefall Build 1: explicit user direction to reuse Maritime Age, not software reimplementation. Native renderer source extraction from habitation f851862d3737f5d535aac5132a50254369164ea1, existing local LWJGL/JOML jars at launch, Surface Nets and volumetric lobe/cave adaptations, session-only expanding genetic pool, varied growing trees, dropping fruit and seeds. No RL creature yet (Jolt/Ganglion extraction next). See docs/GENEFALL-PLAN.md for controls and limitations. Shared telemetry genefall ID, fixed allowlists, native deliberate/background operations; native focus/mouse look/close bridged, runtime session verification pending. No dependencies downloaded, numbered builds unchanged. Tests authored, native compilation/runtime not verified.

## Genefall local runtime correction

User explicitly directs copying code into forbanTearny, assuming the local lib directory has already been copied. Moved the extracted Maritime Age renderer sources to java/src/genefallnative; the IDEA Playground module directly references repository-root lib using the same module-library pattern as Maritime Age. Direct native invocation, no sibling detection, dependency chooser, reflection, runtime javac or custom classloader. Single-world guard retained, local compile worker updated to use lib/* and report missing required jars as blocked. Existing stable telemetry IDs/actions retained except the retired library chooser is no longer used (legacy allowlist retained for history). No binary jars committed or downloaded; local lib ignored to avoid accidental publication. Native compilation and execution remain unverified.

## Current policy: private local telemetry and paid conversation retention

The user's latest instruction supersedes earlier tracked-telemetry rules. All generated usage JSONL and full paid inference archives are local-only under `telemetry/` and ignored by Git. Preserve existing data; do not delete or rewrite historical tracked sessions, force-add new records, or automatically upload them. Local workers read usage data directly; remote planning can use user-provided summaries, not assume new logs arrive in Git. Full paid conversations are retained without pruning, including exact messages/request options, provider replies (all fields returned, including reasoning if provided), tool commands/results and failures. Never include authorization headers or keys. Logs can contain source text and are not public telemetry.

## Ant Colony

Launch directly in IDEA, no Connect or Python required. Wake starts the local job board. OpenRouter uses the existing key; Git and an installed JDK supply snapshots/compiler. See docs/WORKER-ANTS.md for the current native contract.

## Shared settings

Use **Settings** in the launcher or any themed instrument. Enter the OpenRouter API key once and click Save key. It persists locally between application launches, is Git-ignored, and is shared with the native colony and Python config. An existing OPENROUTER_API_KEY environment variable takes precedence; the old openrouter.key / config.toml key_file remains a fallback. Saved keys are not displayed or included in telemetry. Drain and Wake an already-running colony to read a changed key.

## Genefall Build 2 — First Steps integration

Connected isolated Jolt trial, default starter specimen, B grow from selected seed, V follow/free (walking cancels follow), J directional goal, T train/Y champion replay/U creature pause/I single step/O reset, 1 normal/2 accelerated/3 rendering-off accelerated, K/L local champion save/load. Player gravity/jump/sprint and world flora remain independent. Render actual bone poses and muscle activation; native bars and host labelled live sensor/region/muscle inspector. Fixed telemetry IDs, background episode events, no genetic payloads. Source-only integration: full javac/native execution, held-out learning improvement, Windows frame rate and real session logs unverified. Current limits: isolated trial uses 3×3 world chunks; no player-creature contact; no real contact sensors yet; sequential bounded ticks on render thread, no standalone headless runner; synchronous terrain meshing, no staged curriculum or full graph visual editor. Build 2 implementation checkpoint, acceptance not yet passed. No external checkout or new downloads.


## Native application launch configurations

The repository-root `.run/` directory includes standalone Application configurations for Overtone and Maritime Age using the registered `Playground` module, plus Overtone Workspace Test, Overtone Pitchbench Test and Fundamental Estimator Test. They supplement the existing Playground launcher; existing configurations are unchanged. If configurations disappear from the dropdown, reopen the repository root (not `java/`) and confirm the Java module and installed SDK in Project Structure. Do not delete local `.idea/workspace.xml`, which can contain user-only configurations. The committed XML and entry points were checked remotely; IDEA loading, compilation and Windows execution are not verified.


## Shared launch configuration discovery fix

All 50 shared configurations have moved from root `.run/*.run.xml` to IntelliJ's traditional `.idea/runConfigurations/*.xml` location, preserving their contents and names. The root project registers a module rooted in `java/`, so arbitrary project-file discovery outside that content root may be unreliable. The earlier `.run` location instructions are superseded. The `.gitignore` exceptions deliberately allow shared configuration XML only, not personal workspace.xml. No module, source or SDK settings changed. Reopen the repository root after pulling. IDEA discovery remains unverified on the user's installation.
