# Development backlog (Build 0017)

Goal: reduce production code while retaining independently usable capabilities. Historical builds preserve retired implementations. Keep the full dependency bundle and offline assets strategy. These are candidates, not instructions to implement every idea immediately.

## Confirmed defects and consolidation opportunities

| Priority | Code | Observation and consequence | Proposed change / validation |
|---|---|---|---|
| High | `src/apexdev/` | Previous-generation package still contains 93 Python files / 7,461 physical lines after Build 0013. | Inventory public imports and entry points; move useful functions into independent capabilities, migrate consumers and tests, then delete old modules. Start with search/index adapters or other independently useful subsystems. |
| High | `forbantearny.config._is_project` | A generic config.toml is accepted as a project marker, so unrelated working directories can redirect resource discovery. | Require explicit identity marker; test unrelated config and nested actual checkout. |
| High | `forbantearny.ipc.FileChannel` | Participants can disagree on capacity and size; inspection and reads then disagree. | Define atomic on-disk protocol agreement and reject mismatch; test concurrent first open and migration. |
| High | `scratch/imagination/imagination2.py` | Rule extraction may combine constraints from different solvers and silently drop unsupported expressions (audit finding). | Reproduce with two solvers and unsupported constraint; reject invalid rule sets rather than changing semantics. |
| Medium | `scratch/language/workov.py` | Transition math is coupled to HTML ingestion. | Extract generic transition operations, preserve sampling semantics and compare distributions; separate ingestion from model. |
| Medium | `apps/emdremember/recorder.py`, `listener.py` | One-slot ordered stream has explicit backpressure but no crash recovery, session ID, or automatic resume. | Only add sequence/session metadata if continuous real audio shows need; test process stop and recovery on NTFS. |
| Medium | `apps/emdremember/ui.py`, `word_sayer.py` | UI still opens fullscreen on import; repeated system speech retains original replay behavior. | Guard UI entry point, separate playback policy; validate desired repeat semantics before changing them. |
| Medium | `wander/llm.py`, `meaning_interrogator/llm.py` | Shared transport exists but consumers still have separate clients. | Migrate one at a time; preserve request and failure semantics, compare offline payloads. |

## Experimental hypotheses (not yet tested)

- `apps/creatures/voice_creature1.py`: learned reward substitutes for known reward; isolate voicebox, perception and physiology; compare direct reward against predictor using matched seeds and measurements.
- `scratch/thought/novel_thought_pipeline.py`: generation and evaluation may be confounded by the same model; compare against direct generation and separate API failure from negative results. No paid calls during builds.
- `forbantearny.language.words` / Word Garden: spelling transition feedback cannot localize pronunciation difficulty; investigate paired acoustic recordings and a controlled baseline rather than assuming accepted words are acoustically learned.

## Priority blocker: recover non-Python assets

The user confirms the original repositories still contain these assets. They are recoverable, not integrated; source repository locations/access are not yet established. Recover exact originals with provenance, not substitutes.

Build 0005 and Build 0006 both produce 7 failures and 5 setup errors in the selected 23 legacy tests, all due to missing `tests/fixtures/sample_conversation.json` or `src/dumbmachine_learning/db/schema.sql`. The original `python-code(3).zip` inspected during Build 0006 contains only Python files; neither asset exists there or in the unified/combined source ZIPs. Do not invent the original schema or fixtures. Ask the user to export required non-Python resources from the original repositories; audit other referenced templates, configs, static assets and data files. Restore verified resources before asserting legacy applications work.

## Runtime validation and desirable enhancements

- Windows 3.12/NTFS, physical sounddevice input/output, real Vosk/Whisper/Kokoro and trained spaCy inference are not verified. Run device and model tests on an equipped machine; do not conflate mocks with end-to-end inference.
- Model inventory detects file presence only; verify compatibility and downloader overrides. Piper remains optional future work.
- Preserve full dependency installation; no lean-core packaging initiative. Full installation and legacy application suite remain unverified.

## Completed in Build 0008

- Retired both broken Syren files and duplicate ApexDev microphone sweep/EMDRemember files. Rewrote recorder, listener and sweep using the shared library. Kept the distinct UI and Windows system-voice playback in apps/emdremember; no historical ZIP changed.
- Shared streaming audio and persistent Vosk recognition are implemented; actual device/model validation outstanding.
- Initial configuration, resource discovery, IPC, audio, speech, LLM, tokenizers and Word Garden implemented in builds 0001–0007; see catalogue for boundaries.

## Build 0009 follow-up

- Completed: remaining eleven `src/apexdev/gensound` copies removed after byte comparison and repository reference scan. ApexDev now has 101 files / 7,671 lines. The application copies retain the distinct experiments.
- Completed: `gensound1.py` and `gensound2.py` use shared stereo tone, phase, pan and streaming output functions; tests cover phase, loop math, wrapping and mocked output.
- Completed (0010): consolidated the duplicate loop recorder classes into `apps/gensound/gensound3.py`; both presets remain selectable. Exact phase-period calculation replaces approximate phase matching. Export is a phase-aligned generated excerpt, not guaranteed seamless when pan changes.
- High: `apps/gensound/gensound5.py` and `gensound6.py` each define oscillator, mixer and exporter; test oscillator waveform/phase, mix and loop export equivalence before sharing functions; preserve unique JSON/control behavior.
- Medium: `pan_stereo` and tone stage transitions change amplitude abruptly, so phase continuity alone does not guarantee click-free playback. Evaluate ramping on synthetic steps and real hardware before deciding whether needed.
- Medium: `play_chunks` uses a blocking output stream; real latency and underflow under load are unknown. Compare hardware behavior against archived callback demos, including external live control if desired.
- Next ApexDev target: inspect search/index or media/doc conversion consumers; remove compatibility layers only after migrating callers and tests.

## Build 0010 follow-up

- Medium: `apps/gensound/gensound3.py:excerpt` repeats a moving-pan excerpt; phase alignment alone does not ensure a perceptually seamless boundary. Measure seam amplitude and slope under changing pan, compare fixed-pan or crossfade approaches, and decide whether preserving the original spatial trajectory matters more than seamlessness.
- Medium: `apps/gensound/gensound3.py:main` captures generated samples before output, not hardware-confirmed samples; clipping/underflow and interruption may change what was heard. Test hardware and clarify whether a playback audit or generated-wave export is desired.
- Medium: `phase_period` for arbitrary decimal frequencies can be very long; test noninteger frequencies and large export requests, establish bounded storage limits if needed.
- Next: Gensound 5–6 oscillator/mixer extraction or a bounded ApexDev subsystem; no ApexDev code changed in this build.

## Build 0011 follow-up

- Completed: Gensound 5/6 duplicate oscillator/mixer/export classes replaced by shared `mix_tones`, existing playback and WAV. Both applications remain runnable with distinct control policies; misleading moving-mix loop export retired. See AUDIO.md for behavior changes.
- High (confirmed static defect): `apps/gensound/controller1.py:EnvironmentListener.start` opens float32 input but decodes trigger samples as int16. This distorts RMS and trigger behavior; migrate to shared `record_chunks`, compute RMS on float samples, test a known silence/tone input before real hardware. Also align runtime config path and replace lock-file writes with atomic complete snapshot publication where practical.
- Medium: `gensound6.read_targets` polls best-effort file snapshots and retains last valid state on missing/malformed files. Test lock recovery, stale state after controller failure and atomic replacement on Windows; consider explicit expiry only if the experiment needs it.
- Medium: `mix_tones` sums without headroom, and new/removed targets ramp over one block. Compare clipped versus normalized mix and measure transient/latency on hardware; keep policies caller-controlled.
- Medium: `gensound6.main` optional session recording is unbounded in memory. Investigate streaming export if long sessions become useful; default recording is off.
- Next: resume ApexDev deconstruction (inventory independent search/index or document/media modules and migrate actual callers), and simplify controller1 in a bounded follow-up.

## Build 0012 follow-up

- Completed: retire `apexdev.search` and `apexdev.indexes.tokenizer`; generic ranking/parser in `forbantearny.search`, adapters in `apexdev.conversations.search`; migrate CLI, knot generator, inverted index and tests. Remaining ApexDev 96 files / 7,548 lines.
- Completed (0013; previously high): `apexdev.indexes.inverted.InvertedIndex.add_message` does not remove old term postings when replacing a message ID. Query for an obsolete term can return the replacement message. Replaced with shared SearchIndex postings; regression tests cover replacement/deletion and distinct tokenizer policies.
- Medium (confirmed source limitation): `forbantearny.search.parse_query` produces required/excluded/phrase lists but `SearchIndex.search` accepts only raw text and ignores these constraints. Signed phrases lose their sign in parser. Decide whether query operators are useful; add explicit semantics and tests only if required.
- Completed (0013): `SearchIndex.search` now visits term postings instead of scanning all documents for every query token. Exact score/rank parity tested; real-corpus performance still unmeasured.
- Next: migrate conversation data model and remaining indexes or audit document/media conversion for redundancy. Missing original conversation fixture still blocks fixture-dependent legacy tests.

## Build 0013 follow-up

- Completed: unified Boolean and BM25 index storage; retired `apexdev.indexes.inverted`, `postings`, `term_dictionary`, migrated CLI and fixture-dependent test imports. Replacement no longer retains stale postings.
- Medium: `SearchIndex._refresh_avg_len` sums all lengths after each addition/removal; bulk ingestion is potentially quadratic. Measure index build and query time on a real corpus; maintain running total only if justified. Ordered postings also increase index memory; compare actual usage and assess persistent partitioning before implementing it.
- Medium: `SearchIndex.to_dict` omits tokenizer policy and postings. If persisted/reloaded indexes are needed, define a versioned representation and test roundtrip, tokenizer agreement and corruption handling; current output is a summary, not a complete persistence protocol.
- High: conversation loader/model and conversation-specific adapters remain tied to ApexDev. Inventory actual consumers and migrate as a cohesive unit; test synthetic records without disguising missing original fixtures. Other conversation index modules are not equivalent to term postings and remain untouched.

## Build 0014 follow-up

- Completed: migrate the conversation records, loaders, branch selection, chunks, sentence records and search adapters to `forbantearny.conversations`; retire all six old conversation files and two old core files, migrate imports. Synthetic parity checked across flat and mapping exports. The old core artifact and normalization files remain separate.
- High: `forbantearny.conversations.infer_active_path` uses deepest leaf and ordinal rather than an explicitly selected export node; cycles and very deep parent chains are not handled. Validate against original branched exports, decide on explicit current-node selection and detect invalid graphs before changing semantics.
- Medium: `forbantearny.conversations.split_by_tokens` counts whitespace-separated words, not model tokens; overlap or oversized messages can exceed the requested budget, and initial start ordinal is hardcoded to zero. Test those cases and define desired chunk limits/ordinals before redesign.
- Medium: `forbantearny.conversations.load_conversations` drops non-text-only mapping nodes, which can disconnect parent chains; dump/reload may nest metadata rather than preserve it losslessly. Test real export variants and decide on normalized schema versus lossless representation.
- Next: migrate preprocessing and conversation analytics/noticing operations in bounded groups; compare generic normalization helpers before retaining or merging. Seven selected legacy tests still fail solely because the original fixture is missing; new synthetic tests do not replace the missing original.

## Build 0015 follow-up

- Completed: retired all `apexdev.analytics` and `apexdev.preprocessing` files, `apexdev.core.normalizer`, and two code inspection files; independent analytics, text normalization and code inspection shared modules; conversation transforms use existing records, cloning and one result type. Synthetic parity and CLI smoke checks passed.
- Resolved DATA-001 (Build 0017): full-content hash; per-conversation record-identity deduplication; opt-in deduplication and normalization. Prefix, branch, cross-conversation, conflicting-ID and CLI regressions passed. Loader text projection and ambiguous duplicate IDs remain separate concerns.
- Medium (experimental hypothesis): `forbantearny.analytics.message_payload` labels a weighted combination of word counts, unique word fraction and punctuation as semantic payload. It has no validated relationship to meaning. Compare against length-only and diversity-only baselines on human-judged samples before treating it as a measurement.
- Medium (confirmed implementation limitation): `forbantearny.analytics.conversation_output_trend` inserts zero for other roles and averages across all turns; this can confound response length with role frequency. `daily_role_tokens` uses Unix-day indices rather than calendar labels. Test uneven role sequences, missing timestamps and explicit time-zone policy; distinguish words from actual model tokens.
- High (missing source): `apexdev.cli.cmd_output_trends_*` refers to absent `apexdev.analytics.output_trends_export` (extract_metrics/make_charts/make_peaks/make_peak_pdf_key/make_bundle). Already absent in parent, not deleted this build. Recover actual implementation or explicitly retire unsupported commands; do not invent historical behavior.
- Medium: `forbantearny.code_inspection.detect_code_signal` uses regex and keyword heuristics, not syntax parsing; false positives and nested fences possible. Evaluate on annotated text/code examples, including fenced/inline/shell overlaps, before adding complexity.
- Next: inspect document/media utilities or LLM adapters for bounded further ApexDev removal. Remaining noticing and index experiments should be separated from application infrastructure after behavior is established. Missing original fixtures remain unresolved.

## Build 0016 follow-up

- Completed: retire four Markdown/spreadsheet legacy modules; reuse one generic row-based workbook writer and sheet-to-CSV writer; migrate consumers/tests. Exported values and text compared with parent. Readers now close handles explicitly.
- High (confirmed static defect): `forbantearny.spreadsheets.xlsx_to_csvs` sanitizes worksheet names without collision detection (e.g. `A B` and `A_B` both become `A_B.csv`), silently replacing prior output. Test colliding names and choose a non-overwriting naming policy before changing outputs.
- Medium (confirmed behavior): `csv_to_xlsx` preserves openpyxl's interpretation of strings starting with `=` as formulas, rather than literal CSV text. Decide on explicit formula/literal policy and test untrusted spreadsheet content before changing behavior.
- Medium: `forbantearny.language.text.heading_outline` includes heading-looking lines inside fenced code, while `markdown_word_count` strips simple triple-backtick blocks. Test nested fences, tilde fences and frontmatter; use a parser if precision is necessary.
- Medium: `write_workbook` inherits openpyxl sheet naming limits, invalid characters and empty-workbook failures. Define desired names/empty input semantics and test before changing.
- High (remaining migration): `apexdev.documents.conversion`, `docx_tools`, `pdf_tools`, `slides_tools`, `pandoc_tools`, `equation_docs`, `tex_tools` have distinct format behavior. Migrate in bounded groups using existing conversion suite and synthetic text/layout comparisons; retain useful direct converters. Media utilities remain untouched.

## Current priorities (revised roadmap, Build 0017)

- SEARCH-001 (high, confirmed): mutable indexed documents can diverge from postings, and excluded query terms are counted positively. Reproduce mutation and negation, then fix consistency and enforce or explicitly reject unsupported constraints.
- IPC-001 (high, confirmed): enforce participant agreement and explicit producer termination semantics.
- CONFIG-001 (high, confirmed): require project identity rather than arbitrary config.toml.
- SHEET-001 (high, confirmed): prevent sanitized CSV output collisions.
- LLM-001 (high, confirmed in audit): protect model attribution, reject unsupported content instead of discarding it, handle string-valued error bodies.
- DATA-002 (high, separate existing limitation): loader drops non-text mapping nodes and may nest metadata on roundtrip. Preserve raw export information and tree relationships; test actual original fixture after recovery. Conflicting records sharing an ID remain visible rather than being silently deleted; downstream branch/index semantics need explicit treatment.
- DOCS-001: finish current-state API reference and experiment catalogue with original playful filenames; reorganize historical backlog by subsystem and stable ID.
- ASSET-001: recover `tests/fixtures/sample_conversation.json` and `src/dumbmachine_learning/db/schema.sql` from exact original repositories when provided/access established.


## Build 0018 follow-up

- ORGANIZATION-001: inspect remaining import-time side effects and cwd-relative/hardcoded asset paths in moved experiments before claiming runnable status. `scratch/speech/recsentences.py` references undefined `words` and `scratch/gaze/eyetrack1.py` requires `var/face_landmarker.task`; these are pre-existing. Exercise each family with its real resources.
- ASSETS-001: obtain local asset recovery report and exact original assets; 19 path fixes integrated but originals still absent in the source archive. Validate database initialization, frontend builds, training presets and audio harness with real originals.
- DOCS-001: add purpose, input, output and tested status to the experiment family catalogue as experiments are examined; current list is a path inventory, not a runtime certification.

## Audio follow-up after Build 0019

| ID / priority | Source | Pending work / validation |
|---|---|---|
| AUDIO-001 / medium | `scratch/gensound/pitchbench.py`, `apps/gensound/controller1.py` | Replace coupled pitch/RMS operations with shared functions where behavior is appropriate; recover original config, remove hardcoded microphone index, compare real voiced recordings. |
| AUDIO-002 / medium | `scratch/voice_learning/keratinstitch.py`, `src/waves/sound/pipeline.py`, `apps/gensound/filepitcher2.py`, `scratch/speech/filepitcher.py`, `scratch/gensound/realpitcher.py` | Migrate crossfade/speed consumers after testing semantics; consolidate remaining pitch/formant/tempo/filter/gate/trim functions individually. No speculative mass migration. |
| AUDIO-003 / medium | `scratch/visualization/crystalrectangle.py` | Confirm quarter-display normalization versus generated coordinates; fix invalid mixer targets at producer and test extreme positions. |
| AUDIO-004 / medium | `scratch/speech/photractor.py` | Investigate phonetic validity, repeated extraction filename collisions and missing output directories; shared WAV I/O. Do not assume timing/onset alignment verifies syllables. |
| AUDIO-005 / high for toy usability | `scratch/gensound/sound_terrarium.py` | Run on Windows 3.12 with pygame, sounddevice, microphone and headphones; check latency, actual playback, cleanup, capture quality and ergonomics. No broad duplex abstraction unless required. |

Array analysis, crossfade and speed transformation implemented in Build 0019; legacy migrations pending. Keep these tasks subordinate to existing roadmap integrity work and deduplicate with current feedback.

## Build 0020 operational follow-up

- ASSETS-001 remains open: type-based layout and consumer fixes are implemented; run the updated `scripts/recover_assets.py` locally, obtain its report, validate the recovered originals and resolve any collisions. Frontends under apps, fixtures under tests.
- LOCAL-001: audit and migrate data/, var/, workspace/ and .apex-ignore/ state to apex-ignore/ without breaking consumers or existing sync baseline.
- OPS-001: manage inventory/sync/submission and diagnostic utilities; establish the local change return path and real Windows hardware/model checks.
- ORG-001: organize tests by subsystem after resolving test imports and fixture paths; gradually deconstruct application packages, keeping useful code independently importable.

## Local storage follow-up (Build 0021)

- **OPS-LOCAL-002**: Remaining credential locations, standalone sync state, frontend caches, Flask instance state, user-defined YAML paths and old absolute machine-specific paths need consumer-specific migration. Do not move or delete unverified private resources.
- **OPS-SUBMIT-001**: Add a managed local source submission workflow with explicit exclusions for credentials, caches, models and private datasets. Preserve the current local sync baseline.
- **OPS-READY-001**: Add a local operational diagnostic, including dependency availability, real resource formats and opt-in hardware/model checks without paid requests or downloads.

## Build 0022: local development loop

- SYNC-001: submission staging implemented and tested with synthetic data. Validate first actual Drive Desktop packet, inspect recovered originals, and record acceptance in numbered build history. Explicit deletions only; content-level secret review remains required.
- SYNC-002: sync state and credentials still use legacy locations. Do not move until compatible migration is tested; prevent accidental overwrite of pending local changes by submitting before pulling.
- Next operational priority: standalone workspace diagnostic with offline model/device checks and resource verification; retain full dependency bundle.
