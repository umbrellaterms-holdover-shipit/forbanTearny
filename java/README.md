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

The native reader uses Ganglion's Keflex bit order and wraparound, not Python's pickle-based ingestion. Four-byte records are interpreted low-bit first: 2 child bits, 6 angle bits, then low/high nibbles for length/thickness, contraction/frequency, conductivity/decay. Breadth-first development is capped at 96 organs and depth 7. Identical bytes, start and cap reproduce the same anatomy. Motion is an anchored articulated graph with bounded diffusing excitation, not a swimming/fluid simulation or a neural network. Audition pulse generates one second of oscillator audio from a copy of the current excitation state, only on request, using Java Sound; no microphone or external assets. Missing audio devices are reported. Run **File Creature Test** for native regression checks.
