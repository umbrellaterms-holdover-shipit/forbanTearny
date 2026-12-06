# forbanTearny Java Playground

Open the java/ directory in IntelliJ IDEA as one project. Select your already installed JDK (17 or newer) in Project Structure. Choose Playground, File Byte Explorer, or Byte Material Test from the run dropdown. No libraries, package manager, Python interpreter or network needed for Build 2.

File Byte Explorer starts with a synthetic 4096-byte sample made of repeated words, sequential bytes and zeros. Open an explicitly selected file up to 16 MiB, drag the offset slider, change the window length and toggle window versus whole-file histogram. Hover the plot for exact counts. The lower pane displays hexadecimal offsets, bytes and printable ASCII. Sample resets the toy. Files are read locally, never executed or changed. The histogram counts unsigned byte values; ASCII is a preview, not Unicode decoding.

Reusable operations live in src/capabilities/ByteMaterial.java. Each toy has its own main class; the launcher is optional. Run Byte Material Test in IDEA for the core regression. Linux verification: javac --release 17 -d out src/capabilities/*.java src/toys/*.java src/Playground.java tests/*.java then java -cp out ByteMaterialTest. Windows GUI and IDEA configuration require local confirmation. No release ZIP created.

## Build 4 — Python-backed toys

Run Resource Inspector or FileChannel Playground independently or from Playground. Click Connect: the worker discovers a single existing virtual environment immediately under the repo root (pyvenv.cfg), or uses FORBANTEARNY_PYTHON. If discovery is ambiguous or absent, Choose Python and select the existing environment's Scripts/python.exe, then Connect. The process starts from the repository root with src on PYTHONPATH; no installation, activation, downloads or system-Python fallback. Each toy owns one persistent process; close the window or Disconnect to stop it. The native byte explorer still requires no Python.

Resource Inspector displays resolved resource paths and model presence/missing files, refresh and choose another inspection root. It does not load models, reveal key contents or create directories. FileChannel Playground sends a UTF-8 message through the actual shared FileChannel, showing empty/published/claimed/acknowledged slot counts. Each roundtrip creates a disposable local temporary directory; forced termination may leave temporary files. The demo uses one process for the producer and consumer; cross-process stress is a later build. Message limit 4096 UTF-8 bytes.

Run Python Worker Test with the existing environment discovered or FORBANTEARNY_PYTHON explicitly set. Also run `python -m unittest discover -s tests -p "test_playground_*.py"` from the repository root with the existing environment. See docs/PLAYGROUND-WORKER.md.
