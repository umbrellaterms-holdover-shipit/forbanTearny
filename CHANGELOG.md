# Changelog

## Build 0000

- Apply later pyproject.toml and all extra
- Use Python 3.12.10 in .python-version
- Include English model downloader and README; correct nonexistent stt/tts extras to speech

ZIP integrity and TOML parsing only; no application or Windows tests run

## Build 0001

- Add opt-in stdlib shared configuration and resource path resolution
- Add local speech/NLP inventory aligned with existing downloader filenames
- Add offline model inventory experiment and eight unit tests
- Start capability catalogue and backlog; correct stale Python target in root README

Validation: 8/8 focused tests; 563 Python files parsed with Python 3.12 grammar mode. Offline inventory experiment ran. Windows/runtime integration and full suite not tested.

## Build 0002

- Integrate original FileChannel protocol as opt-in standard-library package with configured default IPC root
- Add finite and nonblocking timeouts, validation, and non-atomic state inspection; preserve ack/skip/save
- Add three-process byte pipeline demo and eight IPC unit tests including concurrent writers/readers
- Document protocol, approximate FIFO and explicit crash recovery; update capability catalogue and backlog

Validation: 16/16 focused tests; 567 files parsed with Python 3.12 grammar. Three-process demo passed. Windows execution and full legacy suite remain untested.

## Build 0003

- Add shared audio sample/rate convention and PCM16/WAV helpers based on existing audio implementations.
- Add gain, mono conversion and lazy blocking sounddevice record/play wrappers with shared audio defaults.
- Add offline audio/IPC demo and eight focused audio tests; document API and limits. No legacy Python files changed or deleted and no dependencies added.

Validation: 24/24 focused tests passed on Linux Python 3.13.5 (eight new audio tests, sixteen previous tests). Demo transferred 44144 bytes and 11025 stereo frames at 22050 Hz and generated mono output; hardware was mocked in unit tests. Windows Python 3.12, live audio hardware, model inference, full dependency installation and legacy suite untested.

## Build 0004

- Extract local English `speak` (Kokoro ONNX) and `transcribe` (Faster-Whisper and Vosk) wrappers from existing backend calls; shared model paths and speech defaults; deferred imports and one cached model per backend.
- Add polyphase resampling to shared audio utilities; preserve float32 frame-major convention.
- Add synthetic speech recognition comparison experiment and eight focused tests. No legacy Python edits or dependency changes.

Validation: 32/32 focused tests passed on Linux Python 3.13.5. Tests used mocked speech backends and real SciPy resampling. The demo ran its missing-model diagnostic only; actual synthesis/transcription, phonemizer requirements, Windows runtime, audio hardware, legacy suite and dependency installation remain untested.

## Build 0005

- Extract ApexDev OpenRouter transport into shared standard-library library; retain compatibility wrapper and legacy credential lookup
- Add prepare (offline) and complete (explicit live request) functions, shared credential lookup and key repr suppression
- Add dry-run wire-format experiment, eight focused mock tests and documentation; other legacy clients unchanged

Validation: 40/40 focused unittest tests and 10/10 legacy ApexDev OpenRouter pytest tests passed. 580 Python files parsed with Python 3.12 grammar mode. all three wire formats printed offline; zero live API calls. Live provider, Windows, full legacy suite and hardware/model inference untested.

## Build 0006

- Extract distinct filtered search and unfiltered index tokenization/shingles from ApexDev into shared language package; preserve legacy imports
- Extract Dumb Machine lexical tokenization, sentence splitting and rendering; preserve original Token dataclass via adapter
- Add lazy local English spaCy analyze and cache controls, explicit blank:en, config default, comparison demo and eight tests
- Document inherited missing non-Python assets and baseline legacy test failures; no dependency changes

Validation: 48/48 focused unittest tests passed; selected legacy suite 11 passed, 7 failed, 5 errors; identical outcomes in unmodified Build 0005, all failures/errors caused by missing schema.sql or sample_conversation.json. 586 Python files parsed with Python 3.12 grammar mode. tokenizer comparison ran including real spaCy blank English tokenization; no network or model downloads. Windows and trained model validation pending.

## Build 0007

- Add character-transition word generation with explicit positive/negative spelling feedback and bounded novelty sampling.
- Add interactive word garden with persistent local decisions and optional WAV capture through shared audio and config; no API calls or model downloads.
- Add seven tests, including persistence across restarts and injected recording roundtrip. No legacy code deleted or dependency changes.

Validation: 55/55 focused unittest tests passed on Linux Python 3.13.5. Scripted interactive run accepted and skipped candidates, then resumed from three persisted decisions; recording tested with injected samples and real WAV I/O. No real microphone, Windows, trained model inference or legacy suite validation in this build. Known missing legacy assets remain unresolved.

## Build 0008 — consolidation phase

- Retire both Syren implementations and seven legacy ApexDev duplicate files total (including EMDRemember and mic sweep); eight production files removed across the project.
- Replace unsafe rotating-file audio transport with single-slot FileChannel, streaming sounddevice capture, shared persistent local Vosk helpers and explicit end marker. Keep system voice replay and the app UI; remove identical copies.
- Rewrite microphone sweep using the shared finite recorder. Preserve full dependency configuration.
- Production Python: 517 -> 509 files, 69,501 -> 68,734 physical lines (excluding tests, including tools); ApexDev 119 -> 112 files, 9,937 -> 9,431 lines.
- Add actionable prioritized backlog and migration guide.

Validation: baseline 55 focused tests passed; new build 60 focused tests and 10 legacy OpenRouter tests passed. 582 Python files parse with 3.12 grammar. Real filesystem IPC and mocked recognizer/audio tests passed; actual model, microphone, NTFS and full legacy application tests remain unverified.

## Build 0009 — Gensound consolidation

- Remove all eleven remaining byte-identical `src/apexdev/gensound` modules after checking in-tree references; retain their application counterparts.
- Rewrite live phase-continuous and cached-loop stereo demos (`gensound1.py`, `gensound2.py`) on shared tone synthesis, constant-power panning and blocking streaming playback. Retire unused callback classes; stage timings are now sample-count based. Fix cached playback for blocks spanning more than one loop.
- Production Python: 509 -> 499 files, 68,734 -> 66,863 physical lines (net -1,871); ApexDev 112 -> 101 files, 9,431 -> 7,671 lines. Dependencies unchanged.
- Document further Gensound and ApexDev consolidation opportunities, amplitude discontinuities and hardware validation needs.

Validation: 60 baseline focused tests passed; 66 final focused tests and 10 legacy OpenRouter pytest tests passed (Linux Python 3.13.5). 573 Python files parse with 3.12 grammar. Real NumPy tone/loop math, mocked output and existing real IPC tests passed. Physical output, Windows, real speech/model inference and full legacy suite remain untested.

## Build 0010 — stereo sweep recorder consolidation

- Consolidate Gensound 3 and 4 (358 lines) into a single 79-line script; retain both presets, shared synthesis/playback/WAV, optional repeated phase-aligned export. Remove the duplicated callback classes and old Gensound 4 entry point.
- Replace approximate phase checks with exact sample-period arithmetic, capture only the two periods needed for export, and explicitly distinguish phase alignment from seamless moving-pan audio.
- Production Python: 499 -> 498 files, 66,863 -> 66,584 physical lines (net -279); ApexDev unchanged. Dependencies unchanged.
- Add five tests for period, original mix equivalence across block sizes, excerpt/repetition, silence and real WAV export with injected playback.

Validation: 66 baseline focused tests passed; 71 final focused tests and 10 legacy OpenRouter tests passed on Linux Python 3.13.5. 573 Python files parse with 3.12 grammar. Physical playback, hardware timing, Windows, actual model inference and full legacy suite remain untested.

## Build 0011 — layered mixer consolidation

- Replace duplicated WaveOscillator, MixerEngine and LoopExporter in Gensound 5/6 with shared `mix_tones`, `play_chunks` and `write_wav`; retain both scripted choreography and external JSON control entry points. Scripts 210 + 315 -> 58 + 80 lines; 33 additional production lines in shared tone code.
- Use sample-clock scripted stages, phase-preserving state, ramping additions/removals and best-effort valid JSON snapshots without watcher threads. Export full generated session rather than a misleading approximate loop; prior normalization/tiling and helper demo retired (archived in Build 0010).
- Production Python: 498 -> 498 files, 66,584 -> 66,230 physical lines (net -354). ApexDev unchanged (101 files, 7,671 lines); dependencies byte-identical. Add six focused tests; document controller format defect and other opportunities, without unrelated feature work.

Validation: 71 baseline focused tests passed; 77 final focused tests and 10 legacy OpenRouter tests passed on Linux Python 3.13.5. 574 Python files parse with Python 3.12 grammar. NumPy oscillator math, real JSON/WAV I/O and injected playback passed. Actual hardware, Windows, live speech/model inference, full dependency installation and legacy suite remain untested.

## Build 0012

- Move independent BM25 ranking and query parsing to `forbantearny.search`; retain conversation/chunk adapters in legacy conversations module, migrate CLI and tests.
- Delete `apexdev.search` and `apexdev.indexes.tokenizer`; use shared filtered/unfiltered tokenizers directly in actual consumers.
- Production Python 498 -> 494 files, 66230 -> 66220 lines; ApexDev 101 -> 96 files, 7671 -> 7548 lines. Dependency configuration unchanged. Record follow-up defects and performance hypotheses without implementing them.

Validation: 77 baseline focused tests, 81 final focused tests, 10 legacy OpenRouter tests passed; 571 Python files parsed with 3.12 grammar. Exact synthetic corpus ranking, scores and serialized index matched old implementation; parser result matched. Linux Python 3.13.5; unrelated environment spreadsheet warmup warnings appeared but test processes exited successfully. Missing legacy fixture, full legacy suite, Windows, live models/hardware and full dependency installation unverified.

## Build 0013

- Unify Boolean and BM25 search in forbantearny.search with shared ordered postings, explicit tokenizer policy, and match(query, mode); migrate legacy CLI and tests; retire unused integer term dictionary and postings demo.
- Fix stale postings on replacement; preserve BM25 exact ranking and legacy stopword policy, make Boolean ties deterministic.
- Production Python 494 -> 491 files, 66,220 -> 66,155 lines; ApexDev 96 -> 93 files, 7,548 -> 7,461 lines. Dependencies unchanged.

Validation: 84/84 focused tests; 10/10 OpenRouter tests; same three fixture-dependent failures as baseline. Exact BM25 scores, ranking and serialized state matched across 500 queries and 100 mutation states; synthetic CLI JSON matched byte-for-byte. 568 Python files parsed with Python 3.12 grammar. Windows, real corpus performance, full legacy suite, model inference and hardware untested.

## Build 0014

- Extract conversation records, export loading and transformations into `forbantearny.conversations`; remove eight legacy modules and migrate their consumers and tests.
- Replace `load_shard` with `load_conversations(..., active_only=True)` and distinguish the message sentence heuristic from the shared corpus sentence splitter. Eliminate duplicate serialization and manual cloning. No dependency changes.
- Production 491 -> 484 files / 66,155 -> 66,123 lines; ApexDev 93 -> 85 files / 7,461 -> 7,117 lines.

Validation: 84 baseline and 87 final focused tests passed; 10 legacy OpenRouter tests passed; identical seven fixture-dependent failures baseline and final. Byte-identical synthetic comparison across flat/mapping loaders, data records, JSON dump, active branch/filter, chunks, sentences/TSV, search adapters and rankings. 562 Python files parsed with Python 3.12 grammar. Real exports, Windows, full legacy suite and physical hardware/model inference not tested.

## Build 0015

- Retire 14 ApexDev files: analytics, preprocessing, core normalizer, code signal and snippet modules; migrate actual CLI and test imports without compatibility wrappers.
- Reuse shared index tokenization, newline handling, conversation record cloning and result type; preserve distinct normalization and analytical policies. Add independently usable analytics, language text and code inspection modules, with conversation transforms in the existing conversation module.
- Production Python 484 -> 473 files, 66,123 -> 66,075 physical lines; ApexDev 85 -> 71 files, 7,117 -> 6,752 lines. Dependencies unchanged. Record prefix-hash data loss, metric validity concerns and missing optional output-trends source in backlog.

Validation: 87/87 baseline and 90/90 final focused unittest tests; 10/10 legacy OpenRouter pytest tests; identical six missing-fixture failures on parent/child. Byte-identical synthetic output comparison across metrics, text policies, deduplication, preprocessing, code signals/snippets/windows and SVG. Four CLI smoke commands passed on synthetic input. 552 Python files parsed with Python 3.12 grammar. No live API calls. Windows Python 3.12, real exports, model/hardware and full legacy suite unverified.

## Build 0016

- Retire four ApexDev Markdown/spreadsheet modules, migrate CLI, conversion registry and test imports.
- Consolidate generic workbook construction and CSV sheet writing in `forbantearny.spreadsheets`; close workbook reader handles. Move Markdown analysis to shared language text and conversation-specific exports to shared conversations.
- Remove 80 net production Python lines and three net files (215 legacy ApexDev lines and four files). Dependency bundle unchanged.
- Document worksheet filename collisions, formula interpretation, Markdown heuristic and sheet naming limitations for later work.

Validation: 90/90 focused baseline and 94/94 final; six conversion tests passed before and after, ten OpenRouter tests passed after. Synthetic Markdown/CSV/cell values and sheet names matched parent. 550 files parsed with Python 3.12 grammar. Linux Python 3.13.5 only; full legacy suite and Windows not tested.

## Build 0017

- DATA-001: eliminate prefix-only/global content deduplication and destructive preprocessing defaults. Full SHA-256 content hash; remove only same-ID matching records within one conversation, ignoring loader row ordinal. Preserve conflicts and repeated utterances; normalize only explicitly and after deduplication. CLI supports `--dedupe`/`--normalize`, retains `--no-dedupe`.
- Correct current capability catalogue and mark DATA-001 resolved; original assets are recoverable, not integrated. No experiment names or dependency settings changed.

Validation: 94 baseline focused tests, 98 final focused tests; 16 OpenRouter/conversion tests passed; four synthetic CLI flag combinations passed. No real export, full legacy suite, hardware, model inference or Windows execution.


## Build 0018

- Reorganize 114 scratch scripts into 19 families; move seven loose applications, three maintenance scripts, downloader and README, and dependency audit (127 paths total). Preserve all basenames.
- Update direct and package-mode sibling imports, root-relative references, documentation, and Word Garden test paths; carry forward 19 previously approved asset consumer path patches and include recovery script.
- Canonical ZIP directory forbanTearny/; config model location apex-ignore/models; no original assets or models bundled.

Validation: 98/98 focused baseline and final, 16/16 conversion/OpenRouter final; direct IPC, LLM wire and model inventory demos passed; 127 path moves checked; original asset recovery not performed. 552 Python files parsed using Python 3.12 grammar. No live hardware, paid API calls, model downloads or Windows execution. Production metrics: {'files': 470, 'lines': 66012, 'apexdev_files': 67, 'apexdev_lines': 6543} -> {'files': 471, 'lines': 66451, 'apexdev_files': 67, 'apexdev_lines': 6543}.

## Build 0019

- Add independent RMS, bounded normalized autocorrelation pitch estimator, equal-power crossfade, and speed transformation using shared resample. No legacy consumer or dependency changes.
- Add scratch/gensound/sound_terrarium.py with synthetic seed sounds, keyboard/voice navigation, nonblocking encounter playback, bounded breeding, microphone fragment capture, WAV export and release/reset controls.
- Document API, experiment controls and outstanding legacy migrations; preserve all Build 0018 files and reorganized paths. Add nine focused regression tests.

Validation: 107/107 focused unittest tests passed (including 9 new); 16/16 conversion/OpenRouter pytest tests passed; 120 simulated seconds with seeded RNG: 20 births, population cap 30, maximum generation 4; finite bounded clips verified. 557 Python files parsed using Python 3.12 grammar. Not tested: Windows Python 3.12; pygame GUI/mixer and physical sounddevice input/output (both packages unavailable locally); real voiced-speech pitch accuracy and latency; full legacy suite, dependency installation, recovered assets and model inference. Production metrics: {'files': 471, 'lines': 66451, 'apexdev_files': 67, 'apexdev_lines': 6543} -> {'files': 475, 'lines': 66832, 'apexdev_files': 67, 'apexdev_lines': 6543}.

## Build 0020 — type-based resources

- Organize known reusable resources by type, move complete frontend destinations and Wander templates/static under apps, fixtures under tests/fixtures. Update 18 Python consumers; retain backend import paths.
- Replace recovery-time source patching with a local hash-verified migration of known recovered files and repo-specific recovery to the new paths. Preserve conflicting files; keep frontend build metadata and lockfiles, exclude known private/local files and dependency caches.
- Preserve Build 0019 Sound Terrarium and all dependency settings. No actual original assets bundled. Existing data, runtime and synchronization directories unchanged pending consumer audit.

Validation: 113/113 focused tests (six new synthetic recovery tests), 16/16 conversion/OpenRouter tests on Linux Python 3.13.5. Windows, actual original files, frontend compilation, full legacy suite, live hardware and model inference not tested.

## Build 0021

- Consolidate shared defaults and audited root data/runtime/workspace consumers under apex-ignore; retain existing explicit overrides.
- Add standalone, conflict-preflight local migration with no prompts or backups; preserve credentials and old sync state until their consumers are migrated.
- Exclude npm dependency caches from recovery and add local ignore rules without replacing user gitignore; add seven synthetic regression tests.

Validation: 120 focused tests and 16 conversion/OpenRouter tests passed on Linux Python 3.13.5; Windows and real local migration remain untested. Source archive contains no local models, caches or recovered assets.

## Build 0022

- Manage the existing workspace sync and inventory utilities in scripts/.
- Add deterministic source-delta submission to Drive Desktop, with explicit asset/settings/deletion policy and Git ignore semantics.
- Add three-way archive acceptance and staging with hash checks, conflict rejection and Windows path collision checks. No original source or Drive builds edited by staging.
- Seven new synthetic regression tests; 127 focused unittest and 16 conversion/OpenRouter pytest tests passed. Actual user submission, Drive Desktop and Windows remain untested.
