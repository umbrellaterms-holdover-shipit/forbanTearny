# Capability Playground — build plan

## Purpose

forbanTearny is the super repository: the place where accumulated computational capabilities become available for future work, not merely a collection of old applications. Give each meaningful capability an independently runnable Java GUI toy. The goal is exploration: make it possible to poke a capability, change its inputs, see or hear the consequences, and discover uses that the original application did not suggest.

A toy is a small working instrument, not a product. Do not design a new product around every capability. Do not make users finish a tutorial or configure a framework before playing.

## Starting point and boundaries

- GitHub main's BUILD_MANIFEST.json currently records archive Build 0022. The numbered Playground milestones below are a separate sequence, not claims about numbered ZIP builds. Reconcile with the latest locally available archive before changing release numbering; do not overwrite existing release archives or bypass WORKSPACE_SYNC.
- Existing Python code, resources, tests, dependency bundles and application entry points remain intact. Use the existing Python 3.12.10 environment and local assets, not fresh virtual environments or automatic downloads. Follow docs/RESOURCE_LAYOUT.md, docs/WORKSPACE_SYNC.md, docs/CAPABILITIES.md and docs/BACKLOG.md.
- Use one IntelliJ IDEA project opened at the repository root, with the Java module under java/, one Java source tree and one shared local library configuration. Each toy has its own main entry point and checked-in run configuration. A launcher is convenient but never mandatory.
- Use Swing and Java 17-compatible source as an initial default; the installed newer JDK can run it. Do not introduce a build system or new dependencies just to start. Reassess the minimum JDK only when a real capability requires it.
- Java-native capabilities should run natively. Python-backed toys call existing Python functions through a persistent worker using the user's existing interpreter. Do not translate working Python to Java just to make a toy.
- Publication decision (2026-12-06): the user explicitly permits their own code from private projects to become public through forbanTearny. Reuse and extract that code with source/ref attribution. This does not authorize publishing credentials, personal data, vault contents, third-party assets or code without redistribution rights; inspect each transfer.
- Prefer flat, readable code, ordinary functions, direct controls, minimal configuration. No abstraction layer without a concrete consumer. No automatic paid requests, downloads, directory-wide indexing, recording, or destructive writes.
- Existing application repositories remain independently useful; import/extract reusable machinery rather than deleting or merging whole projects indiscriminately.

## Layout (proposed)

```text
java/
  src/
    Playground.java
    toys/               one main entry point per toy
    capabilities/       small native reusable implementations
    shared/             common UI and worker utilities only as needed
  tests/
  Playground.iml       Java module configuration
.idea/                  root portable project configuration
.run/                   shared IntelliJ run configurations
src/
  forbantearny/
    playground/         interactive shell, capability adapters, worker
  ...                  existing Python packages
docs/
  PLAYGROUND-PLAN.md
  PLAYGROUND-CATALOG.md
  PLAYGROUND-PROGRESS.md
```

Keep generated data under configured ignored storage, except the local ignored telemetry files. Do not put a new Python environment inside java/. Resolve the interpreter from explicit local configuration or existing unambiguous repository virtualenv discovery; report missing/ambiguous environments without falling back to a random system interpreter. Reuse installed dependencies, including optional packages only when present.

## The CLI and bridge

The CLI is a real interactive shell, started with an IDEA Python run configuration or a tiny Windows launcher, also runnable as `python -m forbantearny.playground`. No argparse, no mandatory command-line flags, no per-command interpreter restart. Existing unrelated legacy CLIs are not rewritten for this milestone.

Example session (illustrative syntax):
```
forban > capabilities
forban > use keflex
keflex > load "poem.txt"
keflex > ingest "water"
keflex > random 5
keflex > help
keflex > back
forban > exit
```

- Discoverable command tree, contextual help, positional values and quoted text/paths, useful errors, aliases where justified, completion/history where supported without new dependencies. Preserve Windows backslashes; test spaces, quotes and Unicode. Interactive commands may ask for missing parameters instead of demanding flags. History is session-local by default; secrets and personal text are not persisted.
- Named live instances and session state, inspection, reset and close. Ctrl+C interrupts safely where supported; EOF exits. Never use eval/exec or pass untrusted text to a shell.
- A small command registry describes actual callable operations, inputs, outputs, validation, resource requirements and side-effect class. Both shell and worker call the same adapters; Java does not scrape terminal output.
- Worker mode is a separate module/entry point (no argparse). Use a versioned newline-delimited JSON request/response protocol with IDs, structured errors, capability discovery and instance handles. stdout is protocol only; diagnostics go to stderr. Binary/large audio and tensors use bounded files in configured IPC storage or a measured streaming path, not enormous JSON arrays. Reuse existing FileChannel and Ganglion worker conventions where they fit; do not force real-time streams through a slow RPC layer.
- Worker launched lazily, persistent per toy/session initially. Run requests off Swing's EDT; status, cancellation semantics, bounded queues, timeouts and clean shutdown. Distinguish cancelled, failed, and outcome-unknown calls. Never silently retry a paid or mutating operation.
- No external server required for local toys. No new dependency unless existing libraries cannot do the job and the reason is recorded.

## Completion rule for every toy

A toy is complete for its milestone when (1) its real capability is reachable through a standalone IDEA run configuration, (2) it has a useful default/example and immediate manipulable input and observable output, (3) it can reset/repeat and reports errors, (4) work does not freeze the UI, (5) it has a focused regression or documented hardware/manual check, and (6) its catalogue entry records source, dependencies, operation contract, limitations and reusable code location. Mock results must be labelled and are not evidence of live functionality. A missing model/device/private source is a recorded blocker, not permission to fabricate a substitute. Headless tests are useful but do not certify Windows GUI or hardware behavior.

## Mandatory telemetry acceptance checklist

Applies to **every new instrument, extension to an existing instrument, and CLI capability**, including standalone IDEA launches, launcher-launched toys, native Java toys, Python-backed toys, and work developed by parallel agents. Telemetry is part of the deliverable, not a later integration task.

- [ ] Register a stable, unique instrument ID in `java/src/shared/UsageTelemetry.java` (IDS). Retain that ID when the display title changes. Use the shared `Theme.frame` registration and `PythonToy`/worker instrumentation where applicable. Do not accept "unclassified" as the identity of a known instrument.
- [ ] Include fixed, allowlisted identifiers for all meaningful new controls and operations in BUTTONS and OPS. Add explicit fixed-ID instrumentation for custom canvas actions, native operations or other interaction paths not captured by the shared hooks; do not rely solely on generic click counts. Distinguish deliberate actions from timer-driven updates, initialization and polling. Record failures and elapsed operation time where meaningful.
- [ ] Ensure the normal session file records opens, closes, approximate focused/active time, meaningful interactions and operation outcomes. Standalone and launcher execution must both work; use the shared session lifecycle rather than separate loggers for each toy. Respect the opt-out flag and file-size bounds.
- [ ] Never log filenames, paths, arbitrary titles, typed text, command arguments, document contents, audio/video, raw keys, mouse coordinates, request/response payloads, credentials, or raw exception messages. Only fixed IDs, coarse counts, timings and bounded outcome categories are permitted. Treat generated telemetry as public when pushed.
- [ ] Keep session JSONL files directly under `telemetry/sessions/`, ignored by Git on the current branch. Do not include generated session files in commits. Do not create a telemetry branch, upload service, automatic Git commits, manual copying requirement, or new dependencies. Never fabricate user sessions; use disposable synthetic fixtures for tests.
- [ ] Add or extend focused regression checks for new IDs/action paths, privacy allowlists and summary ingestion. Verify an actual session when the runtime is available: open, interact, close, inspect the file, and confirm the summary distinguishes deliberate usage from background activity. Test opt-out where relevant. Report what was actually run; unavailable runtime/hardware checks remain explicitly pending.
- [ ] Before committing, update the catalogue and progress ledger with telemetry coverage, test results and remaining gaps. A missing ID, untracked meaningful interaction, or undocumented telemetry gap means the implementation is not complete. Do not mark telemetry as verified merely because the shared logger exists.

See [PLAYGROUND-TELEMETRY.md](PLAYGROUND-TELEMETRY.md) for schema, privacy rules and ingestion. Preserve the current schema or document a compatible version change.

A milestone can contain several tiny independently runnable toys. Do not substitute a generic form with a Run button for a meaningful interaction if a plot, sound, draggable graph or other direct manipulation is practical.

## Numbered Playground builds

| Build | Deliverable | Concrete toy / acceptance |
|---|---|---|
| 1 | Inventory and baseline | Create catalogue with stable capability IDs, source paths/ref, language, dependencies, current consumers, status, intended toy and tests. Review all existing shared packages and scratch families, plus accessible sibling repository trees/branches. Record missing assets, duplicates, visibility and provenance. Create progress ledger. |
| 2 | Java project and first native toy | IDEA project, independent launch configs, optional launcher, basic reusable Swing helpers. File Byte Explorer: load explicit file, inspect byte distribution and offsets; runnable without Python. |
| 3 | Interactive Python shell | Stateful command registry and shell, help, quoting, discovery, named instances, reset/exit. Demonstrate genuine shared config/resource inventory and one small existing capability. Tests for Windows paths and invalid input. |
| 4 | Persistent Java/Python bridge | Discover existing interpreter, launch worker lazily, protocol handshake and errors, request IDs, state handles, timeouts/shutdown. Java Resource Inspector and IPC demonstration; exercise actual Python calls and failure cases. |
| 5 | Keflex | Load a file or local sample, ingest input, step, show generated values/bit distribution and reset. Preserve actual Python semantics; explicit clock-offset control. Record native variants and compatibility differences. |
| 6 | Genetics | Breed two byte strands with selectable soil/mask, mutate, inspect changes, save explicit offspring. Separate mutation/crossover controls and repeatable fixtures. |
| 7 | Randomness and distributions | Compare standard randomness and selected file-derived generators; histogram, correlation/sequence visualization, adjustable sampling. No claims of cryptographic suitability. |
| 8 | Audio basics | Independent WAV/PCM inspector, gain/channel/resampling toys and device capture/playback toy. Local explicit playback/record controls and headless synthetic fixtures. |
| 9 | Oscillators and mixing | Tone generator, stereo pan and layered oscillator mixer; immediate audible changes, waveform/meters, preserve phase and ramp behavior. |
| 10 | Audio analysis and composition | FFT, wavelets, pitch/period and sample composition toys from available code; Sidewinder/centroid visualizer where source is cleared. |
| 11 | Speech | Independent synthesis, recognition and streaming speech toys; selectable existing engines, local model inventory, no model downloads, record/play explicit. |
| 12 | Language primitives | Tokenizer comparison, sentence splitting and linguistic analysis toys. Show exact token spans/outputs; support local text and existing NLP models. |
| 13 | Invented words | Word Garden with accept/reject, seed editing, candidate history and reset. Do not confuse spelling learning with acoustic learning. |
| 14 | Search | Ranked BM25 and Boolean search toys, index inspection and query comparison on an explicitly selected corpus. Display term postings and ranking changes. |
| 15 | Archive and provenance | Conversation import, active path inspection, chunking, deduplication, quote anchoring and code-window extraction toys. Local synthetic fixtures; preserve original files. |
| 16 | Analytics and conversion | Lexical/role/output statistics, code signals, document/spreadsheet/PDF conversion toys, preview results and select output destinations. Record unavailable external tools. |
| 17 | Logic | Meaning Interrogator assertion playground: add/remove statements, see entailment/refutation and contradiction cores. Rule/template and validation toys from existing machinery. |
| 18 | Flowtext | Small graphical DAG builder with named ports, reusable nested graphs, execution trace and provenance. Exercise existing executor, reject recursion. |
| 19 | Inference | Prompt/model comparison, request construction, dry-run/cost inspection and concurrency toys. Explicit live-send approval and bounded cost/requests; keep unknown usage visible. |
| 20 | Lexical learning | Dumb Machine word/query learning, sparse observation and active acquisition toys; inspect unknown versus observed versus inferred, use offline oracle fixtures first. |
| 21 | Grammar and representations | Membership/latent model, nearest-word/query and grammar induction toys. Recover genuine missing schema/fixtures from permitted originals before integration. |
| 22 | Graphs | Graph layout and traversal, backlink/neighborhood and document graph toys. Compare algorithms, drag nodes, observe changes; no LLM required. |
| 23 | Spatial sound | Explore a field of clips/voices, movement, attenuation, mixing, caching. Use synthetic/local assets first; import cleared reusable implementations when available. |
| 24 | Signal routing | Patchable sources, processors and monitoring, mixer/device selection, routing cycle checks and workspace persistence. Reuse available Overtone and Python audio code. |
| 25 | Neural computation | Node graph execution with tensor shape inspection and callable functions, existing Python/Keras integration where installed and authorized. Simple audio/synthetic inputs and observable outputs. |
| 26 | Evolution | Generate, mutate, breed and audition computational graphs; local learning/reward controls, persistent populations where source is cleared. Separate native and Python variants. |
| 27 | Vision and interaction | Webcam/head yaw/gesture mapping toys and diagnostic plots, with explicit camera permission and start/stop. Head tracking is not eye tracking. Inspect remote control capability separately. |
| 28 | World generation | File-driven procedural landscapes, map growth, material appearance and mesh generation toys. Start with 2D/CPU previews, use existing graphics libraries only when necessary. |
| 29 | Physical simulation | Independent material bonding, mass/buoyancy, fluids, wind and rigid-body demos as individual toys; distinguish simplified approximations from the game implementations. |
| 30 | Agent navigation | Local exploration, trail/novelty, evidence gathering and question generation toys; use offline deterministic fixtures and inspect traversal. |
| 31 | Agent execution | Bounded actions, scheduler, request journal, resumable activities and evidence receipts. Do not make an autonomous paid loop the default; use offline simulations. |
| 32 | Code and mutation | Java/Python AST exploration, callers, repository overlay/diff preview and recoverable multi-file patching toys. Explicit root selection and apply confirmation; scratch copies by default. |
| 33 | Persistence and distributed work | Filesystem IPC stress toy, request mailbox, checkpoint and revision/conflict/replica toy. Use local disposable directories first, no Drive or remote writes without explicit action. |
| 34 | Model training | Dataset preview, preference collection, training/quantization configuration and local inference toys, using existing implementations. Actual training is explicit and resource-aware; no automatic downloads. |
| 35 | Music and acoustics | Bell synthesis, musical structures, planetary harmony and instrument/voice experiments. Audition and manipulate existing algorithms independently. |
| 36 | Remaining experiments | Walk through all unresolved catalogue rows, including simulation, imaging, math, rules, language, world and data utilities; create a tiny toy per real capability, or record a precise blocker/non-capability rationale. |
| 37 | Cross-capability play | Combine selected toys via deliberate shared operation contracts (e.g. Keflex -> tone, search -> graph, speech -> audio analysis). Demonstrate composition without making toys depend on one another. |
| 38 | Catalogue and release audit | Check that every discovered capability has an independently runnable toy or explicit blocker; clean-run IDEA checks, shell/worker regressions, dependency/resource audit, privacy/license review and release provenance. No claim of universal completeness until unresolved rows are enumerated. |

The milestone table is a roadmap, not an exhaustive enumeration of individual toys. Build 1 expands it at capability granularity; discovery continues throughout. Do not defer easy, exciting toy work until every historical experiment is perfectly classified. If a build is blocked, record the reason, implement what can run without violating constraints, and proceed to independent work.

## Source map to begin Build 1

- `src/forbantearny/`: config, resource discovery, IPC, audio, speech, LLM, language, search, conversations, analytics, spreadsheets, code inspection.
- `src/waves/chaos/`: Keflex, gametes, evolution and pruning; `src/waves/sound/` and `scratch/gensound/`: signal experiments.
- `src/flowtext/`: DAGs, DSL, storage and archive search. `src/meaning_interrogator/`: assertion models and solver. `src/dumbmachine_learning/`: sparse observations and active acquisition.
- `src/apexdev/`: document conversion, repository overlay, anchors, noticing, rules, inference tooling. `src/character_lab/`: local/Drive mailbox. `src/wander/`: generated exploratory pages.
- `src/bell_lab/`, `src/planetary_harmony/`, `src/pastoral_sim/`, `src/haartly/`, `src/m0_analyzer/`, `apps/model_training/`, `apps/ganglion/`, `scratch/`: discover individually, preserve provenance and runtime requirements.
- Public sibling repositories: forgeAlka, dumbmachine, Overtone, florian-diblet, emdgaze, keflerGids, flibbityGibbit (web export; original source may be absent). Compare before copying; existing consolidated forbanTearny modules take precedence where equivalent.
- Other accessible repositories/branches: Chatterbox main and oxygen-refactor, Agora experiment, Ganglion, MaritimeAge prototype-06-habitation. Treat Agora as its own project. User-owned implementation may now be transferred into the public repo; inspect rights and sensitive content first.

## Experience-led development (revision after Build 10)

The purpose of the collection is to give the user interesting things to play with and to discover reusable capabilities through play. It is not to maximize engagement, time spent, number of clicks, or development throughput. The numbered roadmap is a capability-coverage map, not a mandatory single-file queue. Preserve its existing IDs and completed history; do not renumber it or abandon unexplored capabilities merely because some current toys are popular.

### Three ongoing workstreams

| Workstream | Responsibility | When to select work |
|---|---|---|
| Stabilization | Repair compilation, launch, responsiveness, persistence, device and worker lifecycle, telemetry correctness, and regressions. | A known defect prevents meaningful play or trustworthy observation; shared failures take precedence over adding dependent features. |
| Cultivation | Develop existing instruments, extract compelling mechanics, improve initial experience, and combine capabilities in new ways. | Explicit user feedback, actual usage evidence, or a clearly stated exploratory hypothesis. |
| Exploration | Continue the numbered catalogue roadmap and invent unusual standalone or cross-capability toys. | At least one useful, independent exploration task remains eligible in each planning cycle, even when other instruments dominate usage. |

These are responsibilities, not mandatory branches or separate agents. Parallel contributors may work on independent components; check the latest main and reconcile shared changes without overwriting concurrent work. Keep the user's ordinary checkout workflow intact. Do not require additional setup, separate telemetry branches, or new services.

### Evidence and selection

At the start of a development cycle, inspect the current repository head, progress ledger, outstanding defects, user instructions, available feedback, and newly committed `telemetry/sessions/*.jsonl`. Use the existing summary module and inspect original records where the aggregate obscures sequence or version. Deduplicate session IDs and distinguish incomplete, missing, opted-out, and malformed data. A missing session is unknown, not zero usage; no launch is not necessarily disinterest. Do not make up feedback or infer user intent solely from telemetry.

Use explicit user direction first; investigate reproducible defects before optimizing the affected experience. Separate actual observations, interpretations, and proposed interventions. Repeated use can justify deepening a mechanic, but may also reflect a difficult task or repeated failures. Early exits may indicate friction or successful short tasks. Low-use instruments may be useful occasionally or not yet discovered. Background activity is not evidence of deliberate engagement. Preserve low-frequency utility and surprising experiments. Do not add forced surveys, streaks, notifications, manipulative retention devices, or mandatory evaluation tasks.

The user's existing feedback collection system should be reused, not replaced by a competing feedback store. Its location and schema were not found in the current main tree at the time of this revision. Locate and verify the actual source before integrating; keep feedback content out of public telemetry and do not copy private text into public commits. If it is unavailable, use explicit instructions already present in the task and mark other feedback unavailable. No additional labor required from the user merely to unblock analytics.

### Development decisions and review

For meaningful changes, record a short entry in the progress ledger or linked decision ledger: stable instrument/capability ID, observed evidence and source reference (or explicitly exploratory motivation), uncertainty, hypothesis, change, source revision, verification, and intended observation. Later compare relevant sessions and feedback against the hypothesis, considering exposure, version, small samples, elapsed time and confounders. Prefer several dimensions of evidence over a scalar popularity score. Keep useful unsuccessful experiments and reversible decisions documented. No automatic deletion or culling based on telemetry.

At each status update distinguish implemented, verified, observed in use, and blocked. A committed app is not automatically runnable; an app never observed is not automatically unused. Feedback and telemetry refine the roadmap rather than replacing the user's authority.

### Immediate checkpoint after Build 10

1. Stabilization: inventory shared compile/runtime defects and reproduce what is possible using existing tools. Verify the Java 17 source tree, Python regression suite, IDEA run configs, worker handshake, lifecycle, and representative native/Python instruments. Prioritize common blocking defects and telemetry integrity. Record actual results, unavailable checkout/dependencies, and Windows/hardware checks separately. No automatic downloads. A blocked full test does not justify claiming success or freezing unrelated work indefinitely.
2. Observation infrastructure: add privacy-bounded code/build revision attribution to new session headers (commit when known, clean/dirty/unknown status, no changed paths or diff; no expensive git operation on the UI thread). Keep schema-1 compatibility; unknown older revisions remain unknown. Validate actual session writing, summarization and normal Git inclusion; locate the existing feedback source and connect it only once verified. No observed sessions on main at this checkpoint, so there is no evidence-based usage ranking yet.
3. Cultivation: preserve current File Creature and Text Repository work; prioritize explicit feedback and demonstrable friction as it becomes available. Record the rationale for meaningful changes.
4. Exploration: Build 11 Speech remains next in the numbered capability lane, with microphone support, local models, telemetry and focused checks. Builds 12–38 remain eligible according to dependencies and user direction. Do not demand that the user play all 18 instruments before continuing.

Workstreams can proceed independently when safe. Re-evaluate priorities against actual new evidence rather than automatically doing another numbered build. Do not postpone the shared stabilization and observation checkpoint until Build 38.

## Development cadence

Use flat milestone numbers for capability exploration; select work across the three ongoing workstreams above. Do not renumber completed milestones. Every completed build commits working source, focused tests, updated capability catalogue and progress ledger with exact checks performed, results, blockers, remaining manual checks and next milestone. Preserve existing archive/changelog rules; a documentation-only plan commit is not a numbered archive release. Do not invent version numbers, successful runs or integration results. No dependencies downloaded in CI or local scripts without explicit approval; use already available runtime or report the limitation.

Priority order: explicit user direction and meaningful play; repair blocking friction; cultivate existing instruments where evidence or a clear hypothesis warrants it; preserve continued independent exploration. The point is to make the next project cheaper and the present experiment more interesting.

### Cross-cutting audio input requirement (2026-12-06)

Every sound instrument must support microphone input using the shared opt-in capture lifecycle, alongside file/synthetic inputs where applicable. For analysis provide live rolling views and freeze; for synthesis provide meaningful microphone-derived control or mix input; for speech provide capture and streaming where supported. Device selection, explicit start/stop, bounded memory, cleanup on disconnect/close, no implicit mic-to-speaker monitoring, no downloads.

### Cross-cutting telemetry requirement

The mandatory telemetry acceptance checklist above applies to every build and parallel workstream. It is a completion gate, not optional polish.

### Worker-ant execution

The experience-led workstreams now have a committed job board at jobs/board.json. See [WORKER-ANTS.md](WORKER-ANTS.md) for the phased implementation, existing source machinery, model tiers, mechanical tools, and review boundary. Planner sets jobs, ants execute bounded work, integrator verifies candidate changes. Preserve the numbered capability roadmap. Initial mechanical workers are local-only; paid/model code execution is not yet implemented.

### Mandatory error telemetry

Every new or modified instrument, CLI and worker error path must include structured error telemetry when observable: stable operation ID, exception category, repository source location where available, background flag and occurrence count. Use UsageTelemetry/ErrorDetails and Python error_details. Never publish raw exception messages, external paths, user input or locals. Surface asynchronous status failures as well as thrown exceptions. Preserve bounds, opt-out, and older schema compatibility; add privacy and failure-path checks. Committed error groups are evidence for worker-ant repair jobs; do not require manual error transcription.

## Current policy: private local telemetry and paid conversation retention

The user's latest instruction supersedes earlier tracked-telemetry rules. All generated usage JSONL and full paid inference archives are local-only under `telemetry/` and ignored by Git. Preserve existing data; do not delete or rewrite historical tracked sessions, force-add new records, or automatically upload them. Local workers read usage data directly; remote planning can use user-provided summaries, not assume new logs arrive in Git. Full paid conversations are retained without pruning, including exact messages/request options, provider replies (all fields returned, including reasoning if provided), tool commands/results and failures. Never include authorization headers or keys. Logs can contain source text and are not public telemetry.

### Shared credential acceptance

All new OpenRouter-powered instruments must resolve credentials using PlaygroundCredentials (Java) or read_api_key (Python) rather than their own key entry/storage. Common Settings in the shared header is the only interactive credential entry. Keep credential files ignored and separate from telemetry, and do not transmit them in model context or include raw values in diagnostic logs. Track only fixed settings action IDs and safe error metadata.

## Ant work packages

The worker-ant board at [jobs/board.json](../jobs/board.json) is the executable projection of this development plan, not a separate product roadmap. The planner decomposes actual milestone acceptance into bounded implementable jobs, commits plan and board together, and preserves the numbered build sequence. Independent milestones may advance in parallel. The native scheduler reads the local board; it does not infer tasks from Markdown or autonomously invent product priorities. Every active job carries a plan_ref to this section and has a matching work-package row below. Job receipt keys ignore provenance-only changes.

| Work package (job ID) | Plan authority | Concrete deliverable |
|---|---|---|
| `genefall-2-paired-episode-helper` | Genefall Build 2 acceptance | Deliver exact paired episode comparison Java source and regression without inference |
| `audit-idea` | Shared completion rule / stabilization | Mechanical IDEA entry-point check |
| `audit-telemetry` | Mandatory telemetry / observation checkpoint | Mechanical local usage/error counts |
| `audit-java` | Stabilization checkpoint | Mechanical full Java compile |
| `revision-attribution` | Observation checkpoint | Java revision metadata and regression |
| `review-error-groups` | Mandatory error telemetry | Native safe error aggregation and regression |
| `build-11-local-synthesis` | 11 · Speech | Implement the first native speech synthesis capability from Playground Build 11 |
| `build-12-token-spans` | 12 · Language primitives | Implement reusable native Java language primitives for the planned tokenizer-comparison and sentence-splitting instruments |
| `build-14-boolean-search` | 14 · Search | Implement the Boolean query parser and evaluator required by Playground Build 14, independent of the existing BM25 index |
| `build-15-quote-anchors` | 15 · Archive and provenance | Implement a native quote anchoring and code-window capability for Playground Build 15 |
| `build-22-graph-traversal` | 22 · Graphs | Implement the reusable graph traversal machinery required by Playground Build 22 |

| `c01-corpus-benchmark-delivery` | C01 · Corpus performance | Deliver standalone synthetic index/search/concurrency benchmark source via zero-inference mechanical execution; local run evidence separate |

| `reviewed-corpus-benchmark-baseline` | C01/C03 delivery verification | Execute reviewed committed synthetic fixture; local actual output and exit |
| `reviewed-quote-anchors-baseline` | C01/C03 delivery verification | Execute reviewed committed synthetic fixture; local actual output and exit |
| `reviewed-error-summary-baseline` | C01/C03 delivery verification | Execute reviewed committed synthetic fixture; local actual output and exit |
| `repair-quote-anchor-contract` | C03/C14 reviewed repair | Correct delivered production contract and behavioral regression together |
| `repair-error-summary-contract` | C03/C14 reviewed repair | Correct delivered production contract and behavioral regression together |

| `c01-corpus-cancellation-fixture` | C01 | Add a synthetic cancellation and concurrent-reader regression for NativeCorpus. |
| `c01-corpus-ranking-fixture` | C01 | Protect exact current BM25 and phrase/provenance semantics before optimization. |
| `c01-benchmark-measurement-quality` | C01 | Improve existing benchmark instrumentation without changing the corpus engine. |
| `c01-corpus-query-io` | C01 | Optimize a measured/structurally evidenced NativeCorpus query I/O bottleneck, preserving all results and disk compatibility. |
| `c01-corpus-index-io` | C01 | Improve corpus indexing I/O after query optimization without reimporting old data. |
| `supervisor-corpus-index-io` | C01 | Reduce actual warm unchanged-rescan manifest I/O while preserving corpus results and atomic replacement. |
| `supervisor-byte-entropy` | Independent capability | Add exact Shannon entropy and a bounded sliding-window entropy profile for File Byte Explorer, so structured and noisy regions can be distinguished. Public static double entropy(byte[],int from,int to), and double[] entropyProfile(byte[],int window,int hop), complete windows only; empty span entropy 0, positive window/hop, range validated. Do not modify input. |
| `supervisor-graph-identity` | Independent capability | Repair graph traversal for arbitrary document identifiers: distinct edges must never collide because identifiers contain arrow delimiters; undirected self-loops appear once; duplicate actual edges remain rejected. Preserve stable BFS/DFS and exact shortest paths. |
| `supervisor-unicode-language` | Independent capability | Make whitespace tokenization genuinely Unicode-aware, preserving exact original UTF-16 spans including nonbreaking spaces and line separators. Preserve word/punctuation and sentence behavior. |
| `supervisor-fft-convolution` | Independent capability | Add reusable linear convolution for sample composition and signal experiments: public static double[] convolve(double[] a,double[] b). Use existing FFT for nontrivial lengths, exact linear rather than circular shape, empty input returns empty, finite input and allocation bounds; preserve inputs. |
| `supervisor-genetic-reset` | Independent capability | Add reversible offspring experimentation via public void resetMutations(): undo all mutations since the last breed, preserve original crossover and mask, clear changed bit count; repeated resets idempotent. Do not change breeding or saving semantics. |
| `supervisor-randomness-lags` | Independent capability | Extend randomness comparison with actual autocorrelation profiles at lags 1 through min(16,count-1), in each existing summary under lag_correlations (List<Double>, null for zero variance). Pearson correlations of paired subsequences, first agrees with lag1. Validate count 1–4096 and bins 1–128 before allocation. Preserve existing summary fields and reproducible sequences. |
| `supervisor-embedding-neighbors` | Independent capability | Expose actual nearest-neighbor ordering for every phrase in the existing embedding result. Add neighbors as a List<List<Integer>> of zero-based indices excluding self, ascending original-space distances, tie by index. Reject unknown metric rather than silently using Euclidean; retain existing euclidean/cosine geometry semantics and projection. |
| `supervisor-quote-snapshot` | Independent capability | Make returned quote matches immutable snapshots while preserving exact overlapping match offsets and CRLF context. Repair mutable result construction, without changing matching semantics. |
| `supervisor-sparse-large-counts` | Independent capability | Correct experiment utility arithmetic for large evidence partitions: no integer overflow, reject negative counts consistently, keep finite mathematically correct results and deterministic tie ordering. |
| `supervisor-word-feedback` | Independent capability | Make learned Word Garden transition models deeply immutable and preserve positive feedback weights without integer overflow. Preserve original spelling mechanics, weighted draws and negative feedback semantics. |
| `supervisor-experiment-observations` | Independent capability | Ensure experiment steps are unique observable evidence acquisitions: reject duplicate IDs and null oracle judgments without recording or incrementing a step; expose immutable point-in-time observation snapshots rather than live views; preserve selection algorithm. |
| `supervisor-neighborhood-links` | Independent capability | Repair document neighborhoods with repeated Markdown links: retain each provenance-bearing link observation, deduplicate graph edges by endpoint pair, preserve unresolved status, and return immutable edge/unresolved snapshots. Bound graph construction without fabricating links. |
| `backlog-sound-envelope` | Resonance | SoundEnvelope: double[] apply(double[] x,int attack,int release): inclusive linear attack and release fades, multiply if overlapping; zero length disables fade; one sample fade is zero. Validate lengths, preserve x. |
| `backlog-sound-delay` | Resonance | SoundDelay: double[] echo(double[] x,int delay,double gain,int repeats): additive linear echoes with gain^k, length n+delay*repeats, empty returns empty; delay>0, abs(gain)<=1, repeats 0..32, output <=1048576. |
| `backlog-sound-crossfade` | Resonance | SoundCrossfade: double[] join(double[] a,double[] b,int overlap): concatenate when overlap zero, average when one, otherwise blend endpoints 0 and 1 inclusive. Validate overlap and cap output 1048576. |
| `backlog-sound-dynamics` | Resonance | SoundDynamics: double[] compress(double[] x,double threshold,double ratio): symmetric static hard knee, magnitudes above threshold become threshold+(magnitude-threshold)/ratio. Threshold positive, ratio>=1. |
| `backlog-sound-loop` | Resonance | SoundLoop: double[] repeat(double[] x,int offset,int length): circular sample playback from floorMod(offset,n), exact length 0..1048576, empty input only for length zero. |
| `backlog-sound-period` | Resonance | SoundPeriod: int strongestLag(double[] x,int min,int max): highest Pearson correlation of paired subsequences, skip zero variance, ties within 1e-12 favor lower lag, -1 if none; 1<=min<=max<n, at most 4096 samples. |
| `backlog-sound-onsets` | Resonance | SoundOnsets: int[] detect(double[] x,int window,double threshold,int minGap): nonoverlapping complete RMS windows, positive increase >=threshold from preceding window (initial zero); index at window start; suppress events less than minGap from last accepted. Positive window/threshold, nonnegative gap. |
| `backlog-sound-pan` | Resonance | SoundSpatialPan: double[][] pan(double[] mono,double pan,double gain): equal-power stereo gain cos((pan+1)*pi/4), sin((pan+1)*pi/4), output [left,right]. pan [-1,1], gain>=0. |
| `backlog-genome-runs` | Germarium | GenomeRuns: int[][] runs(byte[] x): maximal equal-byte spans in order, rows [startInclusive,endExclusive,unsignedByte], empty yields empty, cap input 1MiB. |
| `backlog-genome-distance` | Germarium | GenomeBitDistance: long distance(byte[] a,byte[] b): bitwise Hamming distance with zero-padded tails. double normalized(byte[] a,byte[] b): divide by 8*max length, both empty zero. |
| `backlog-genome-rotation` | Germarium | GenomeRotation: byte[] rotate(byte[] x,int bits): circular left rotation across whole array in MSB-first bit order, negative right, empty returns empty. |
| `backlog-genome-splice` | Germarium | GenomeSplice: byte[] splice(byte[] x,int from,int to,byte[] replacement): replace half-open range including insert/delete, validate bounds and cap result 16MiB. |
| `backlog-genome-mask` | Germarium | GenomeMaskBlend: byte[] blend(byte[] a,byte[] b,byte[] mask): max parent length, missing bytes zero, cyclic nonempty mask, set bit chooses a else b. |
| `backlog-genome-motifs` | Germarium | GenomeMotifs: int[] locate(byte[] genome,byte[] motif,int limit): exact overlapping match offsets ascending, limit 0..65536, nonempty motif, use linear pattern matching. |
| `backlog-genome-bitplanes` | Germarium | GenomeBitPlanes: int[][] planes(byte[] x,int width): eight rows of width counts per bit (row 0 LSB); index modulo width chooses column, width 1..4096. |
| `backlog-genome-diversity` | Germarium | GenomeDiversity: double[] meanDistances(byte[][] genomes): each genome mean normalized zero-padded bit distance to others, singleton zero, empty empty, cap population 128 and input 16MiB. |
| `backlog-passage-context` | Text Repository | PassageContext: int[] expand(String text,int from,int to,int radius): expand half-open UTF-16 range by at most radius Unicode code points on either side, never split surrogate pairs, validate boundaries, return [start,end]. |
| `backlog-passage-ngrams` | Text Repository | PassageNgrams: Map<String,Integer> count(List<String> tokens,int n): count contiguous n-grams joined by one space in first occurrence order, n 1..8, no empty/whitespace-bearing tokens, immutable, cap 65536 tokens. |
| `backlog-passage-concordance` | Text Repository | PassageConcordance: int[][] find(String text,String literal,int radius,int limit): exact case-sensitive overlapping matches, rows [matchStart,matchEnd,contextStart,contextEnd] radius UTF-16 units clamped to text; limit 0..65536, literal nonempty. |
| `backlog-passage-lines` | Text Repository | PassageLineMap: int[] location(String text,int offset): 1-based line and UTF-16 column; CRLF one newline, standalone CR/LF newline, offset between CR and LF at end of preceding line; validate offset. |
| `backlog-passage-overlap` | Text Repository | PassageOverlap: double jaccard(List<String> a,List<String> b): case-sensitive set intersection/union, both empty=1. List<String> shared(List<String> a,List<String> b): unique intersection in first occurrence order of a, immutable, reject null tokens. |
| `backlog-passage-selection` | Text Repository | PassageSelection: int[] select(double[] scores,double[][] similarities,int count,double penalty): greedy largest score minus penalty*max similarity to selected, initially no penalty, ties lower index; square similarities [0,1], count 0..n, penalty nonnegative, no repeats. |
| `backlog-passage-fusion` | Text Repository | PassageRankFusion: List<String> fuse(List<List<String>> rankings,int k,int limit): reciprocal rank fusion sum 1/(k+rank), one-based original rank, first occurrence per ranking only; score descending then lexicographic ID; k>=1, limit>=0, immutable. |
| `backlog-passage-ranges` | Text Repository | PassageRanges: int[][] merge(int[][] ranges,int gap): merge overlapping or at most gap-separated half-open nonempty nonnegative ranges, unsorted input allowed, sorted output, gap>=0, overflow-safe comparison. |
| `backlog-graph-components` | Graph exploration | PlayGraphComponents: List<List<Integer>> components(int nodes,int[][] edges): undirected components including isolated nodes, sorted ascending members and groups by smallest member; duplicates/self-loops allowed, validate endpoints, cap nodes 65536. |
| `backlog-graph-walk` | Graph exploration | PlayGraphWalk: int[] shortest(int nodes,int[][] edges,double[] weights,int start,int target): directed nonnegative weighted shortest path inclusive, empty unreachable, start==target singleton; parallel edges, finite weights, stable ties. |
| `backlog-graph-frontier` | Graph exploration | PlayGraphFrontier: int[] within(int nodes,int[][] edges,int start,int depth): directed BFS reachable up to depth inclusive, ordered by hop then ascending node ID, start included, no duplicates, validate inputs. |
| `backlog-evidence-entropy` | Experiment Garden | PlayEvidenceEntropy: double entropy(long[] counts): Shannon bits, zero counts ignored, total zero=0, reject negatives, overflow-safe. double gain(long[] parent,long[][] partitions): parent entropy minus weighted child entropy, require exact per-class conservation. |
| `backlog-thought-novelty` | Thought exploration | PlayNoveltyArchive: int[] rank(double[][] vectors,double[][] archive,int k): rank by descending Euclidean distance to nearest archive vector, tie ascending index; empty archive all tie, k 0..n, equal finite dimensions. |
| `backlog-population-selection` | Genefall | PlayPopulationSelection: int[] elite(double[] fitness,int count): highest fitness descending, ties lower index, no repetitions, count 0..length. int tournament(double[] fitness,int[] candidates): highest among nonempty valid candidates, ties lower index. |
| `backlog-muscle-signal` | Genefall | PlayMuscleSignal: double tension(double rest,double actual,double activation,double stiffness,double maxForce): pull only, effective rest=rest*(1-clamp(activation,0,1)); tension=min(maxForce,max(0,actual-effectiveRest)*stiffness). Nonnegative lengths/stiffness/cap. |
| `backlog-sensor-history` | Genefall | PlaySensorHistory: double[][] windows(double[] x,int width,int hop): complete chronological overlapping windows, positive width/hop, cap output values 1048576, no input/row aliasing. |
| `instrument-waveform-peaks` | Resonance waveform viewport | InstrumentWavePeaks: double[][] peaks(double[] x,int columns): divide samples into columns by integer boundaries floor(i*n/columns), return [min,max] per nonempty column, empty columns [0,0], columns 1..4096, finite samples. |
| `instrument-waveform-normalize` | Resonance clip gain | InstrumentNormalize: double[] scale(double[] x,double peak): scale by peak/max absolute amplitude, silent stays silent, peak finite 0..1; preserve sign, finite input. |
| `instrument-waveform-rms` | Resonance energy display | InstrumentRmsTrace: double[] trace(double[] x,int window,int hop): RMS of complete windows at 0,hop,...; finite samples, positive window/hop, cap output at 1048576. |
| `instrument-waveform-zero-cross` | Resonance sample edit snapping | InstrumentZeroCross: int nearest(double[] x,int index,int radius): nearest boundary i in [1,n-1] where x[i-1]<0 and x[i]>=0 or x[i-1]>0 and x[i]<=0, within radius of index, lower i wins ties, return -1 if none; finite input. |
| `instrument-waveform-scrub` | Resonance variable-speed clip audition | InstrumentScrub: double[] render(double[] x,double start,double step,int count): linear interpolated samples at start+i*step, outside [0,n-1] zero, supports negative step, count 0..1048576, finite input/positions. |
| `instrument-waveform-mix` | Resonance multitrack preview | InstrumentClipMix: double[] mix(double[][] clips,int[] offsets,double[] gains,int length): add each clip*gain at possibly negative offset, discard outside output; finite values, equal track counts, length 0..1048576. |
| `instrument-waveform-gate` | Resonance input monitoring | InstrumentNoiseGate: double[] gate(double[] x,double threshold,int hold): output original samples when abs>=threshold, plus next hold samples after most recent above-threshold; otherwise zero. Threshold positive finite, hold nonnegative, no mutation. |
| `instrument-spectrum-bands` | Resonance spectrum controls | InstrumentSpectrumBands: double[] bands(double[] magnitude,int[] boundaries): RMS per adjacent half-open bin interval, strictly increasing boundaries inside [0,n], at least two; finite nonnegative magnitudes. |
| `instrument-sound-tempo` | Resonance rhythm editing | InstrumentBeatIntervals: int[] intervals(int[] onsets): successive strictly positive differences, empty/singleton empty; nonnegative strictly increasing positions; no mutation. |
| `instrument-sound-seam` | Resonance loop seam audition | InstrumentLoopSeam: double error(double[] x,int from,int to,int width): compare last width samples before to with first width after from using RMS difference; valid half-open range and 1<=width<=to-from; finite input. |
| `instrument-genome-matrix` | Germarium specimen comparison | InstrumentGenomeMatrix: double[][] distances(byte[][] x): symmetric normalized zero-padded bit distance matrix, diagonal zero, cap 128 genomes and 16MiB aggregate. |
| `instrument-genome-heatmap` | Germarium byte mosaic | InstrumentGenomeHeatmap: int[][] cells(byte[] x,int width,int height,int offset): rows of unsigned bytes in row-major order, absent cells -1, nonnegative offset, positive dims product<=1048576. |
| `instrument-genome-difference` | Germarium parent/child diff viewer | InstrumentGenomeDifference: int[] changed(byte[] a,byte[] b,int limit): ascending indices where bytes differ or one parent lacks byte; limit 0..65536, preserve both. |
| `instrument-genome-histogram` | Germarium selection inspection | InstrumentGenomeHistogram: long[] counts(byte[] x,int from,int to): 256 unsigned byte counts in half-open selection, validate bounds. |
| `instrument-genome-bit-edit` | Germarium direct manipulation | InstrumentGenomeBitEdit: byte[] toggle(byte[] x,long[] positions): toggle each MSB-first bit position in order, duplicate toggles cancel, reject out-of-range before returning, preserve x. |
| `instrument-genome-tile` | Germarium repeated pattern visualization | InstrumentGenomeTile: byte[] tile(byte[] x,int offset,int length): repeat from floorMod offset, length 0..1048576, empty only if zero length. |
| `instrument-genome-complement` | Germarium reversible mutation tool | InstrumentGenomeComplement: byte[] invert(byte[] x,int from,int to): bitwise complement half-open byte selection only, validate bounds, return copy. |
| `instrument-genome-transitions` | Germarium adjacency visualization | InstrumentGenomeTransitions: long[][] counts(byte[] x,int bins): consecutive unsigned-byte pair counts after quantization floor(unsigned*bins/256); bins 1..256. |
| `instrument-genome-sample` | Germarium bounded preview | InstrumentGenomeSample: byte[] sample(byte[] x,int count): sample count<=n evenly using floor(i*(n-1)/(count-1)), endpoints included for count>=2; count 1 first byte; count 0 empty. |
| `instrument-genome-crossover` | Germarium two-parent editing | InstrumentGenomeCrossover: byte[] cross(byte[] a,byte[] b,int split): prefix from a then suffix from b at same index, output max length, missing bytes zero, split 0..max length. |
| `instrument-passage-highlight` | Corpus evidence highlight rendering | InstrumentHighlightRuns: int[][] runs(int length,int[][] ranges): sorted disjoint [start,end,coverage] spans covering entire [0,length), including zero coverage, merge adjacent equal coverage, validate ranges, allow overlap. |
| `instrument-passage-wrap` | Corpus reader text layout | InstrumentPassageWrap: int[] starts(String text,int width): start offsets of fixed-width code-point rows, no splitting surrogate pairs, newline starts next row and is not counted; empty text returns [0]; width positive. |
| `instrument-passage-token-spans` | Corpus reader selection | InstrumentTokenSpans: int[][] spans(String text): maximal Unicode letter/digit runs including combining marks continuing a run, UTF-16 offsets, punctuation/whitespace separators; leading combining marks not token starts. |
| `instrument-passage-window` | Corpus evidence clipping | InstrumentPassageWindow: String excerpt(String text,int from,int to,int max): exact half-open UTF-16 substring, if exceeds max code points truncate at code-point boundary and append ellipsis, max positive counts source code points not ellipsis, validate bounds and surrogate boundaries. |
| `instrument-passage-common` | Corpus comparison sidebar | InstrumentCommonTerms: List<String> common(List<String> a,List<String> b,int limit): shared distinct terms sorted by descending min frequency in both, then lexical; immutable, limit nonnegative. |
| `instrument-passage-score` | Corpus ranking visualization | InstrumentScoreBars: double[] relative(double[] scores): min-max normalize to [0,1], constant finite scores return all zero, empty empty, preserve input. |
| `instrument-passage-navigation` | Corpus next/previous match | InstrumentOccurrenceNav: int next(int[] sorted,int cursor,boolean forward): strictly after/before cursor, circular wrap, empty -1; input strictly increasing nonnegative offsets. |
| `instrument-passage-dedup` | Corpus search result diversity | InstrumentPassageDedup: int[] first(List<String> sources,List<String> bodies,int limit): return earliest row for each exact pair of source and body, preserve order, limit nonnegative, equal lengths, no delimiter collision. |
| `instrument-passage-nearby` | Corpus clustered search highlights | InstrumentNearbyHits: int[] cluster(int[] sorted,int gap): assign zero-based cluster IDs to sorted nonnegative positions, start new cluster if difference>gap, allow equal positions, gap nonnegative. |
| `instrument-passage-coverage` | Corpus evidence coverage meter | InstrumentEvidenceCoverage: double fraction(int length,int[][] ranges): fraction of text covered by union of valid half-open ranges, length zero returns zero; use overflow-safe union, input unchanged. |
| `instrument-graph-ring` | Document neighborhood radial layout | InstrumentGraphRing: double[][] layout(int[] depths,double spacing): place nodes on depth rings radius depth*spacing, evenly spaced angles starting at 0 in input order within each ring; depth zero at origin; spacing finite positive. |
| `instrument-graph-edge-weights` | Document neighborhood repeated-link display | InstrumentEdgeWeights: int[][] counts(int[][] edges): aggregate directed endpoint pairs into [from,to,count], sort lexicographically by endpoints; nonnegative nodes, preserve input. |
| `instrument-graph-nearest` | Document neighborhood pointer hit testing | InstrumentGraphHit: int nearest(double[][] xy,double x,double y,double radius): closest 2D point within inclusive radius, ties lower index, -1 none; finite coordinates/radius nonnegative. |
| `instrument-graph-degree` | Document neighborhood inspection | InstrumentGraphDegree: int[][] degrees(int n,int[][] edges): each row [in,out] counts unique directed edges, self-edge contributes one each, validate endpoints, cap n 65536. |
| `instrument-graph-path-cost` | Graph route inspection | InstrumentPathCost: double cost(int[] path,int[][] edges,double[] weights): sum cheapest parallel directed edge for every adjacent path pair; absent pair returns positive infinity; empty/singleton zero; weights finite nonnegative. |
| `instrument-graph-projection` | Graph fit-to-view | InstrumentGraphViewport: double[][] fit(double[][] xy,double width,double height,double padding): preserve aspect ratio, center bounding box in viewport, scale to fit within padding; singleton/identical at center; finite values, positive viewport and padding valid. |
| `instrument-graph-selection` | Graph induced selection display | InstrumentGraphSelection: int[][] induced(int[] nodes,int[][] edges): retain edges with both endpoints selected, preserve original endpoints and edge order, deduplicate exact directed edges by first occurrence. |
| `instrument-body-sensor-scale` | Genefall observation normalization | InstrumentSensorScale: double[] normalize(double[] x,double[] low,double[] high): map each to [-1,1] by affine scale and clamp, low<high, equal finite arrays, preserve input. |
| `instrument-body-joint-range` | Genefall joint target controls | InstrumentJointRange: double target(double signal,double lo,double hi): clamp finite signal [-1,1], map to closed angle range lo<=hi, finite parameters. |
| `instrument-body-velocity` | Genefall sensor deltas | InstrumentSensorVelocity: double[] velocity(double[] previous,double[] current,double dt): finite difference per component, equal dimensions, finite dt positive, preserve inputs. |
| `instrument-body-energy` | Genefall episode work accounting | InstrumentMuscleWork: double work(double[] force,double[] distance): sum abs(force_i*distance_i), equal finite arrays, nonnegative forces, no mutation. |
| `instrument-body-episode` | Genefall trial visualization | InstrumentEpisodeSummary: double[] summary(double[] scores): [minimum,mean,maximum] for nonempty finite scores, empty returns [0,0,0], no mutation. |
| `instrument-body-limb-map` | Genefall body sensor/channel mapping | InstrumentLimbChannels: int[] resolve(List<String> available,List<String> requested): map requested exact names to unique available index or -1, reject duplicate available names, preserve requested order. |
| `instrument-experiment-confusion` | Experiment Garden judgment comparison | InstrumentConfusionCounts: long[][] counts(int[] expected,int[] predicted,int classes): matrix rows expected columns predicted; valid classes 1..256, equal lengths, validate labels. |
| `instrument-experiment-learning` | Experiment Garden progress graph | InstrumentLearningTrace: double[] running(double[] values,int window): trailing mean at each sample, partial windows at beginning, finite values, positive window. |
| `instrument-experiment-prior` | Experiment Garden simple belief display | InstrumentEvidencePosterior: double mean(long success,long failure,double alpha,double beta): beta posterior mean (success+alpha)/(success+failure+alpha+beta), nonnegative counts, finite positive priors, overflow safe. |
| `instrument-thought-distance` | Thought exploration novelty display | InstrumentThoughtNovelty: double[] distances(double[][] candidates,double[][] archive): nearest Euclidean distance per candidate, empty archive return zero, finite equal-dimensional rows, no mutation. |
| `instrument-thought-trails` | Thought exploration revisit avoidance | InstrumentThoughtTrail: int[] unseen(List<String> trail,List<String> candidates,int limit): indices of first occurrence of each candidate not previously in trail, stable order, limit nonnegative, exact strings. |
| `discovery-ripple-pond` | New playable toy | Ripple Pond: Clickable water canvas with a central initial disturbance, damping control, step wave simulation and reset. |
| `discovery-rule-tapestry` | New playable toy | Rule Tapestry: Elementary cellular automaton tapestry, editable seed, rule slider 0–255; Step appends a row and Reset restores starter. |
| `discovery-magnetic-ink` | New playable toy | Magnetic Ink: Drag signed poles, adjust strength and Step moves a bounded set of ink particles along the field; starter has two poles. |
| `discovery-gravity-orchard` | New playable toy | Gravity Orchard: Drag attractors, scatter particles, Step advances their velocities and positions; show their trails, start with moving particles. |
| `discovery-sand-table` | New playable toy | Sand Table: Editable sand/wall/empty canvas, brush selector, initial falling grain, Step moves sand visibly. |
| `discovery-moss-window` | New playable toy | Moss Window: Life-like colored terrarium, click planting, adjustable birth/survival masks, starter blinker, Step evolves. |
| `discovery-path-loom` | New playable toy | Path Loom: Paint walls, move endpoints; Step searches or reveals next part of a real route, start with a reachable goal. |
| `discovery-paper-river` | New playable toy | Paper River: Editable colored height map, raise/lower brush, pick a source, Step traces a droplet downhill; starter slopes. |
| `discovery-crystal-table` | New playable toy | Crystal Table: Click to plant different colors, Step grows one layer, start with two separated species. |
| `discovery-ink-diffusion` | New playable toy | Ink Diffusion: Pigment canvas, click brush, adjustable diffusion rate, starter ink blot, Step diffuses. |
| `discovery-orbit-clock` | New playable toy | Orbit Clock: Three adjustable epicycles with visible pen trace; Step advances phase and adds a point, starter has nontrivial orbit. |
| `discovery-folded-light` | New playable toy | Folded Light: Kaleidoscope canvas with direct drag drawing, selectable mirror count, Step rotates the actual drawing, starter has visible mark. |
| `discovery-bead-abacus` | New playable toy | Bead Abacus: Clickable base-N abacus, base selector, Step increments with visible carry; initial least-significant digit 3 in base 4. |
| `discovery-strange-atlas` | New playable toy | Strange Atlas: Logistic trajectory canvas, sliders for r and seed, show two nearby trajectories; Step extends both. |
| `discovery-little-language` | New playable toy | Little Language: Editable axiom and rules, colorful string or turtle display, Step rewrites simultaneously. Start with A→AB,B→A. |
| `discovery-word-constellations` | New playable toy | Word Constellations: Editable word list, click focus word; radial positions by distinct-letter similarity, Step changes focus, starter five words. |
| `discovery-phrase-press` | New playable toy | Phrase Press: Two editable phrases, output colored by provenance, Step rotates second phrase before weaving, starter nonempty distinct phrases. |
| `discovery-string-orchard` | New playable toy | String Orchard: Editable parents, split control, Step breeds and adds actual child lineage; colorful ancestry cards, starter distinct strings. |
| `discovery-color-mill` | New playable toy | Color Mill: Two color controls, blend slider and large painted swatch strip. Step moves interpolation along palette; starter distinct colors. |
| `discovery-tile-weaver` | New playable toy | Tile Weaver: Editable tile grid with palette; Step rotates rows alternately left and right, show evolving mosaic. Starter nonuniform. |
| `discovery-signal-garden` | New playable toy | Signal Garden: Mouse-editable sample canvas, adjustable smoothing window, show original and filtered curves, Step replaces current signal with smoothed one; initial spike. |
| `discovery-echo-mirror` | New playable toy | Echo Mirror: Draw pulse samples, adjust delay and decay, Step mixes one delayed copy into a fixed display buffer, initial pulse. Visual only; no device dependency. |
| `discovery-tiny-compass` | New playable toy | Tiny Compass: A turtle canvas with step length and turn controls, Step advances and leaves a trail, starter path and heading. |
| `discovery-domino-garden` | New playable toy | Domino Garden: Editable grid of upright and fallen dominoes, click to topple, Step propagates adjacent topples synchronously; starter chain. |
| `c02-latest-work-queue` | C02 | Implement a reusable cancellable latest-request-wins background queue for text UI consumers. |
| `c02-index-session-lifecycle` | C02 | Give NativeCorpusSession precise progress, cancellation and lifetime behavior. |
| `c04-body-protocol-v2` | C04 | Implement a versioned body-control wire codec independent of the running v1 BodyIpc. |
| `c04-body-episode-state` | C04 | Implement body episode/control-state rules for the proposed v2 protocol. |
| `c04-body-ipc-v1-regression` | C04 | Exercise current BodyIpc client/server on disposable local queues. |
| `c05-passage-material` | C05 | Introduce a bounded immutable provenance-bearing passage value with exact original text and derived byte material. |
| `c05-genome-tone` | C05 | Implement a playable deterministic genome-to-tone operation using real native synthesis. |
| `c05-signal-value` | C05 | Implement a bounded immutable tensor/sample value for cross-capability operations, without a new framework. |
| `c06-genome-neighborhood` | C06 | Build deterministic genome-driven lexical neighborhood exploration over the shared corpus. |
| `c06-specimen-lineage` | C06 | Implement bounded document/genome specimen ancestry and reversible navigation. |
| `c07-sound-terrarium-core` | C07 | Port actual sound-creature ecology from the archived Python Sound Terrarium into native Java. |
| `c07-acoustic-field` | C07 | Implement bounded stereo distance/pan mixing for nearby sound creatures. |
| `c07-clip-lineage` | C07 | Expose immutable captured sound specimens and actual clip inheritance recipes. |
| `c08-genome-specimen-store` | C08 | Save and reopen the actual genome lineage collection via explicit local paths. |
| `c08-sound-world-store` | C08 | Save/reopen a sound terrarium snapshot with clips and lineage. |
| `c09-association-collisions` | C09 | Recover the association/collision prompt machinery as an inspectable offline request builder and lineage contract. |
| `c09-novelty-ledger` | C09 | Implement local novelty and ancestry tracking for thought breeding. |
| `c09-offline-thought-exploration` | C09 | Compose document neighborhoods, source-backed association fragments and novelty into an offline exploration operation. |
| `c10-episode-population` | C10 | Build a pure population/episode ledger for accepted versus candidate body/brain pairs. |
| `c10-body-session-directory` | C10 | Implement bounded registry of independent body sessions for future external controller multiplexing. |
| `c11-acoustic-observation` | C11 | Turn actual audio clips into bounded controller observations and controllable synthesis inputs. |
| `c11-acoustic-controller` | C11 | Connect acoustic observations and per-creature controller actions through an explicit testable interface. |
| `c12-operation-contract` | C12 | Define only the typed operation descriptors and value contracts consumed by the upcoming patch graph. |
| `c12-patch-executor` | C12 | Implement a small typed patch executor using Flowtext's named port and ordered-contribution semantics. |
| `c12-patch-recipes` | C12 | Deliver real built-in recipes and persistence for the patch graph. |
| `c13-word-learning` | C13 | Port the original Word Garden selection mechanic, not a generic random-word generator. |
| `c13-language-inspection` | C13 | Assemble token and sentence spans into a comparison model for a real language instrument. |
| `c14-corpus-boolean-adapter` | C14 | Bridge the existing Boolean evaluator to explicitly selected actual corpus passages without inventing a second index. |
| `c14-anchored-passage` | C14 | Compose quote anchoring and shared corpus provenance into a usable exact evidence object. |
| `c14-document-neighborhood` | C14 | Build graph neighborhoods of actual linked document references and lexical search results. |
| `c15-sparse-evidence` | C15 | Recover Dumb Machine's known/unknown evidence partition and active experiment scoring as a tiny native capability. |
| `c15-experiment-game` | C15 | Implement offline experiment selection and observable learning steps over sparse evidence. |
| `c15-assertion-sandbox` | C15 | Expose a strictly limited offline propositional assertion experiment inspired by Meaning Interrogator. |
| `c02-corpus-ui-queue` | C02 | Integrate latest-work cancellation into existing Corpus Playground. |
| `c02-germarium-library-queue` | C02 | Make Germarium's existing reading room use cancellable latest-work requests. |
| `c02-embedding-query-queue` | C02 | Keep Keflex Embedding Lab responsive during corpus word sampling. |
| `c06-germarium-lineage-ui` | C06 | Extend actual Germarium with seeded passage exploration and reversible specimen lineage. |
| `c07-resonance-terrarium-ui` | C07/C08 | Integrate actual Sound Terrarium into Resonance, preserving analysis and audio controls. |
| `c09-thought-breeder-ui` | C09 | Add source-backed offline thought breeding to Germarium, not a separate monolith. |
| `c11-acoustic-ecology-ui` | C11 | Extend Resonance terrarium with visible acoustic observation and controller response. |
| `c12-patch-laboratory-ui` | C12 | Deliver standalone native visual patch laboratory using real patch recipes. |
| `c13-language-garden-ui` | C13 | Deliver standalone language garden with real invented-word feedback and span inspection. |
| `c14-corpus-evidence-ui` | C14 | Extend Corpus Playground with Boolean comparison, quote anchors and interactive document neighborhoods. |
| `c15-experiment-garden-ui` | C15 | Make sparse learning and assertion reasoning playable in a standalone instrument. |

| `c03-dashboard-metrics` | C03 · Monitoring dashboard | C03 dashboard: Build immutable presentation model from real colony snapshots. |
| `c03-dashboard-dials` | C03 · Monitoring dashboard | C03 dashboard: Implement KPI cards, radial gauges, budget stack and job-state donut. |
| `c03-dashboard-trends` | C03 · Monitoring dashboard | C03 dashboard: Build observed session-history sparklines. |
| `c03-dashboard-activity` | C03 · Monitoring dashboard | C03 dashboard: Build active-ant panel, activity timeline and attention widget. |
| `c03-dashboard-workgraph` | C03 · Monitoring dashboard | C03 dashboard: Replace tangled radial display with grouped real dependencies. |
| `c03-dashboard-job-inspector` | C03 · Monitoring dashboard | C03 dashboard: Build searchable sortable jobs and plain-language inspector. |
| `c03-dashboard-shell-integration` | C03 · Monitoring dashboard | C03 dashboard: Assemble approved dashboard in existing Ant Colony window. |

| `kanban-first-model` | Priority Kanban workspace | Priority Kanban workspace: Deliver reusable local Kanban document model and editing operations. |
| `kanban-first-store` | Priority Kanban workspace | Priority Kanban workspace: Implement versioned local Kanban persistence. |
| `kanban-first-canvas` | Priority Kanban workspace | Priority Kanban workspace: Build Trello-style grid with definable swimlanes and drag-and-drop. |
| `kanban-first-card-editor` | Priority Kanban workspace | Priority Kanban workspace: Implement card details editor. |
| `kanban-first-assemble` | Priority Kanban workspace | Priority Kanban workspace: Deliver runnable Kanban workspace before dashboard. |

| `review-signal-value-bounds` | Reviewed repair | Correct reviewed SignalValue shape arithmetic and explicit audio semantics. |
| `review-genome-lineage-identity` | Reviewed repair | Correct reviewed GenomeLineage identity, deduplication and immutable collection semantics. |
| `review-body-session-lifecycle` | Reviewed repair | Correct reviewed body session registry lifecycle and concurrent allocation. |

| `kanban-first-repair-model` | Review repair | Replace inert KanbanBoard with the actual editable model required by Trello-style workspace. |
| `kanban-first-repair-grid` | Review repair | Make the existing Kanban UI invoke real model editing operations. |
| `kanban-first-repair-store` | Review repair | Ensure Kanban persistence uses real public model snapshots rather than invented/reflection storage. |
| `kanban-first-repair-editor` | Review repair | Wire card details to the authoritative editable board. |
| `review-latest-work-bounded` | Review repair | Correct NativeLatestWork queue bounds and stale dispatch race. |
| `review-genome-tone-recipe` | Review repair | Make GenomeTone recipes genuinely immutable and bounded. |
| `review-acoustic-observation-bounds` | Review repair | Make acoustic observations finite and bounded for all permitted clip inputs. |

| `c03-dashboard-slot-labels` | C03 · Minor dashboard usability | Clarify inference slot waiting versus work-slice turn counters in the new colony activity monitor. |

| `review-thought-collisions-contract` | Review repair | Repair the recovered offline ThoughtCollisions prompt and candidate parser contract. |
| `review-corpus-ranking-oracle` | Review repair | Make the ranking fixture actually verify search semantics rather than merely calculate unused expected values. |
| `review-corpus-benchmark-phases` | Review repair | Separate real uncontended and concurrent indexing measurements and bound benchmark resource cleanup. |

### Development work, not colony busywork

The five new milestone work packages above implement actual reusable capabilities and regression sources. These are first increments, not completed numbered builds: later instrument assembly must provide standalone themed GUI/IDEA launch, meaningful interaction, telemetry and catalogue coverage under the original completion rule. Build 11 still needs recognition and streaming; Build 12 still needs a tokenizer/sentence instrument and optional model support; Build 14 still needs the existing BM25/Boolean comparison UI and postings; Build 15 still needs archive and code-window interaction; Build 22 still needs graph layout and draggable visualization. Keep these remaining acceptance items on the plan. No artificial research job should replace an implementable milestone merely because an LLM is available.

Previous feedback-discovery, speech-planning, telemetry-review and documentation-only jobs are retired from the active board; all local attempts and conversations remain intact. The known unresolved feedback integration remains in the observation checkpoint. Reissue only when it has a concrete task and evidence. New capability jobs are independent of one another and can stage in parallel; final compilation and guarded integration remain mandatory. Do not require a separate audit receipt to admit independent code work; the actual candidate and combined working tree must still compile. When a milestone is blocked, move to an independent plan work package instead of looping on the same audit. The planner reviews actual local results when available and commits the next packages, rather than making the user manage individual ants.

## In-flight review and delivery-first sequence

See [IN-FLIGHT-REVIEW.md](IN-FLIGHT-REVIEW.md) for current source revisions and allocation. Preserve existing active paid job definitions and their receipts; local outcomes remain unknown. Do not expand the paid queue merely because the current one has stalled. First obtain real staged and checkout-delivery evidence; the new deterministic Genefall comparison package demonstrates actual code movement through the same compiler/integration path with zero model calls. It is a partial acceptance component, not evidence of training improvement.

Priority sequence:
1. Stabilize delivery: distinguish paid requests, staged files, verified candidates and actual checkout matches; diagnose blocked receipts before paid retries. No automatic commit/push. Preserve all paid archives.
2. Close Genefall 2.1: contact sensing, isolated fixed-step training, actual paired comparison, recovery and measured frame time. Existing owner handles live native loop; independent helper may run in colony. Persistence before ecology.
3. Finish current numbered 11/12/14/15/22 packages into playable native instruments. When the real APIs are visible at a committed revision (or verified local snapshot chaining exists), delegate UI implementation, regression, run config and stable telemetry, with one shared launcher/telemetry integration owner. Do not mark algorithm-only packages complete.
4. Cultivate native repository/search and usage/error integration. Native migration is implementation complete for existing desktop toys, not acceptance complete.
5. Next extraction packages after delivery evidence: Overtone routing (24), Ganglion temporal Repeat (25/37), Agora parse-only source windows (32), Chatterbox durable execution/evidence (19/30/31/33). Reuse existing code, no competing app or runtime sibling dependency. Commit explicit work packages with source references when ready. Keep other numbered milestones intact.

### Delivery recovery checkpoint

Use the current board's pinned existing candidate recovery instructions before paying for more implementation. Graph traversal exact recovered code passed 23 standalone fixture checks; no new paid call for that work. Repair token spans, Boolean search and speech from saved source. Distinguish compiled delivery from complete instrument acceptance. Required deliverables and write scope are executable constraints. No new paid packages until applied changes observed.

### Persistent colony implementation sequence

Phase 1: persistent objectives and resumable work slices, scoped evolving local snapshots, mechanical/inference concurrency separation and targeted compile feedback. Implemented in native colony. Phase 2: use shared compiler diagnostics to create repair tasks, conflict-aware continuation with current dependency evidence, reusable semantic rename/move/reference tools and durable objective completion evidence. Phase 3: prove actual successive plan-derived source deliveries and assemble the playable instruments. Preserve all prior paid source, receipts and conversations. Do not expand the board until delivery reliability is demonstrated.

## Cultivation and composition execution plan (2026-12-06)

User requested a build plan following the development-openings review. This is the next execution order, not a renumbering or retirement of the 38 capability milestones above. C01–C16 are flat cultivation increments; each has an observable deliverable and a completion gate. Pull Build 37 forward instead of waiting for every standalone capability. Preserve the original backlog, independent run configurations, separate sibling repositories and local-only data. The plan is authorized for implementation, not an authorization to spend on new paid jobs. Existing paid board entries remain unchanged pending real local delivery evidence. Direct development may proceed on independent source; when delegating, add exact work-package rows and matching board entries atomically under the existing rules.

### Phase A — Make the existing world responsive

| Increment | Scope / primary ownership | Deliverable and acceptance |
|---|---|---|
| C01 | Corpus performance; NativeCorpus, NativeCorpusSession, CorpusRouting, corpus tests | Instrument cold/warm query, indexing throughput, cancellation, memory and concurrent UI/heartbeat latency on a deterministic generated corpus. Existing routing filters and result cache are baseline, not new work. Optimize measured bottlenecks (segment opens, term document-frequency traversal, catalog rebuilds, I/O) and keep BM25 ordering, phrase matching and provenance equivalent. Target at least 2x cold search and index throughput where baseline permits, <100 ms p95 synthetic EDT heartbeat while indexing; publish real baseline/after and unmet targets. No requirement to reimport existing archives. |
| C02 | Native desktop integration; shared owner | Ensure C01 applies to Corpus, Germarium and Embedding Lab; independent cancellable queues, stale-result discard, visible progress and pause, bounded shared index/cache. Repair known compilation/startup failures from actual diagnostics. Test simultaneous import/search in two consumers, rapid query edits, reopening an existing index. Keep local originals intact. |
| C03 | Ant delivery; AntColony, AntContinuation, AntDelivery, AntWorkspace | Prove one actual zero-inference scoped source delivery and one resumed saved candidate through compiler verification, journal and checkout hash match. Distinguish queued, working, awaiting budget, blocked, verified, applied and behaviorally accepted. Preserve local receipts and archives. Repair compiler diagnostic-driven dependency handling; no new paid retries or queue expansion until local evidence. Existing board is executable authority. |
| C04 | Genefall/Ganglion integration; respective repo owners | Exercise current v1 BodyIpc in both actual apps. Add versioned episode/reset, fitness and anatomical channel identity messages, negotiation and stale-session rejection; leave old v1 behavior explicit. Ganglion owns graph/learning, Genefall owns bodies/physics/fitness. Verify same-seed paired trials, continuous muscle control, disconnection and safe zero outputs; don't claim gait improvement without data. |

### Phase B — Early Build 37, compose real capabilities

| Increment | Scope / primary ownership | Deliverable and acceptance |
|---|---|---|
| C05 | Native capability contracts | Extract only interfaces with immediate consumers: immutable text passage + provenance, byte/genome input, bounded audio clip and tensor sample, typed operation descriptor. Reuse NativeCorpus, NativeAudio, NativeKeflex, NativeFileChannel. Local calls directly; IPC only across process boundary. Demonstrate passage -> genome -> tone, with replayable inputs, explicit errors and resource bounds. No plugin framework, mandatory server or generic DSL. |
| C06 | Germarium cultivation | Grow document neighborhoods from genomes using repeatable sampling and lexical retrieval; provenance shows actual passage parents, seed, transformation and why a result appeared. Add pin/breed/branch/back controls, undo and local specimen collection. No fabricated semantic similarity; compare exact query versus seeded navigation. Immediate offline example; existing reading room remains functional. |
| C07 | Resonance / Sound Terrarium | Port the actual clip-creature movement, collision-entry reproduction, speed mutation and crossfade from scratch/gensound/sound_terrarium.py. Reuse existing native audio and capture. Navigate and listen to an evolving field, capture a specimen, audition lineage, breed, export WAV. Bound population and audio memory; tests for deterministic birth, ancestry, clipping, explicit monitoring and cleanup. Keep Resonance analysis panels useful on selected creatures. |
| C08 | Local persistence and sharing | Save/reopen specimen collections, parent provenance, small operation recipes and sound worlds; explicit local exports/imports, atomic writes, versioned format and recovery. Reuse resource layout and keep user data ignored. Prove C06/C07 round trips and no source mutation. No cloud sync dependency. |

### Phase C — Make the combinations intellectually and physically alive

| Increment | Scope / primary ownership | Deliverable and acceptance |
|---|---|---|
| C09 | Thought Breeder (Germarium) | Reuse scratch/thought/novel_thought_pipeline.py association and collision prompts with exact source excerpts, both-parent influence and saved lineage. Offline candidate association by lexical mechanisms; optional explicitly requested bounded OpenRouter call through shared credentials, local full archives. Pin, reject, branch or breed offspring; dedupe exact repeats and show previously visited ancestry. Never present ungrounded synthesized text as a source quote. Offline fixture proves replay; paid path requires explicit user action, not automatic inference. |
| C10 | Genefall ecology | Extend C04 protocol to multiple isolated body sessions and morphology/brain inheritance coordination (stable anatomy identifiers, graph checkpoint, episode lineage). Save/reload accepted body+external controller reference; run bounded population experiments with real sensor/fitness observations. Keep physics loop nonblocking; preserve separate apps; actual paired acceptance, no fabricated evolution. |
| C11 | Acoustic ecology / Ganglion | Connect sound features and controllable synthesis to an external Ganglion graph using bounded streaming contracts. Let a creature respond to captured sound or another creature, with controllable perception/action mapping, lineage and explicit recording/playback. Offline test with synthetic signals; distinguish replay, learned behavior and random motion. |
| C12 | Universal laboratory (Flowtext) | Reuse named ports, ordered contribution provenance, nested graph interfaces and recursion checks from src/flowtext/dags. Implement small native patch canvas for real text, genome, audio and tensor operations from C05; three bundled working patches; manual stepping, inspect outputs, replay/save. Reuse Overtone routing and Ganglion where genuinely required; do not replace those projects or build another IDE. |

### Phase D — Recover valuable old machinery in useful combinations

| Increment | Scope / primary ownership | Deliverable and acceptance |
|---|---|---|
| C13 | Language garden; Builds 11/12/13 | Assemble delivered language primitives and available local speech into an editable word garden: tokenize, invent, accept/reject, listen/record where installed. Preserve exact spans and distinguish orthographic from acoustic learning; offline text mode always works. Restore optional local speech recognition/streaming as assets allow; record blockers rather than download models. |
| C14 | Search/provenance/graphs; Builds 14/15/22 | Complete existing Boolean, quote-anchor and graph traversal increments into a shared corpus workspace with BM25 vs Boolean comparison, source spans, links/backlinks, draggable graph neighborhood and no mandatory LLM. Reuse already delivered native helpers rather than regenerate. Distinguish ambiguous anchors and branch inference; verify fixtures and index performance after integration. |
| C15 | Experimental reasoning; Builds 17/20/21 | Expose Dumb Machine's sparse known/unknown distinctions and experiment selection, plus Meaning Interrogator's assertions and contradiction cores. Start with independent deterministic oracle/logic fixtures; recover actual missing schema/assets from permitted originals before legacy integration. If unavailable, show precise blocker; do not fabricate original artifacts. Use results in C12 only once the interface is real. |
| C16 | Release / integration checkpoint | Demonstrate three complete workflows (document breeding, acoustic ecology, patchable operations), Genefall–Ganglion episode exchange, actual ant delivery and concurrent corpus use. Standalone IDEA launches, regression evidence, privacy/license audit, measured performance, catalog and progress ledger. Preserve previous toys in drawer. Reassess remaining original milestones using user feedback and actual use, not manufactured popularity. |

### Parallel execution and integration gates

Three independent tracks: (A) foundations C01–C03, with one owner of corpus and shared infrastructure; (B) physical/ecological C04/C10/C11, with a separate owner per sibling repo; (C) creative composition C05–C09/C12–C15, with C05 contract agreed before dependent code. C01 and C04 may proceed in parallel; C07 may begin against existing audio APIs while corpus work continues. C06 requires C02/C05; C08 follows the relevant specimen formats; C09 requires C06/C08; C10 requires C04; C11 requires C04/C07/C08; C12 requires C05 and at least two demonstrated operations. C13–C15 can advance independently when recovered source is available. C16 integrates all accepted work; do not block an independent working increment on an unrelated missing asset.

No parallel edits to the same shared file: launcher, Theme, telemetry registrations, contract changes and catalogue/ledger integration have one owner at a time. Keep Java 17 compatible, IntelliJ-first, no new downloads, explicit hardware access, no default paid inference. Every build must satisfy the existing instrument completion/telemetry requirements. Run targeted regression and a combined compile where available, record actual commands/results; mark source-only if runtime unverified. Keep archive numbering separate and do not issue empty releases. Each completed increment should produce something demonstrably usable or remove a measurable obstacle; the user should not be assigned repetitive evaluation labor.

First execution target: C01, begin with a real benchmark fixture and baseline, then one measured optimization in the same increment. In parallel only if ownership and source availability permit, advance C04 or C07. Do not turn this plan into sixteen simultaneous paid assignments.

### C01 colony management gate

First assign `c01-corpus-benchmark-delivery` as an exact deterministic delivery, not a paid research job. Do not enqueue the optimization until the actual local receipt/checkout and benchmark output establish a baseline. If the existing worker cannot execute the benchmark, record that limitation and add a trusted narrowly allowlisted fixture runner in a later implementation package, not arbitrary model shell access. Do not alter current paid attempts, upload local logs, or require repeated manual evaluations. The planner receives committed source via ordinary Git and user-provided summary evidence; no Kit Bridge dependency. A planner commit does not wake or execute the local colony.

### Colony review of Ant commit 3

Committed source f66dd7da2aefb96904360f3e549571bbc80a7e5d delivers the exact C01 benchmark and two partial native helpers. Retire their original three delivery assignments from active scheduling (keep historical rows and all receipts); no repurchase. Reissue only the specific quote-anchor and safe-error-summary repairs above. Require actual changes in both deliverables; mere file presence is insufficient. Keep all unrelated paid definitions intact. A reviewed-test job is zero-inference execution of explicit committed revision and exact Git blob pins, never staged or arbitrary code. Planner must review the source dependency closure before adding pins. Fixed profiles, no external jars or ambient sourcepath, bounded output/time/heap, minimal environment and temporary working directory. This is NOT a security sandbox. Wake authorizes explicitly listed reviewed synthetic fixtures; no model-chosen execution. Actual output stays in local Selected job receipt. No Kit Bridge, automatic Git writes or upload of logs. C01 optimization awaits baseline. New repair results require review and new pins before behavioral acceptance. Ant code and plans/board only in planner changes; product implementation belongs to ants.

### Expanded colony development pipeline

User explicitly requested substantially more real assignments after actual source delivery. This supersedes the previous restriction against expanding the board; no additional spending authority beyond the user-selected Wake budget is granted. Preserve all existing job definitions, local receipts and paid archives. The added work packages are executable plan projections for C01–C15, with independent native foundations, real fixture code and dependent user-facing integration. Jobs retain narrow exact write scope, explicit actual changed deliverables, and dependency edges for shared writers. UI packages serialize UsageTelemetry and launcher ownership; their core capabilities can be delivered independently. Dependencies currently gate on delivered/compiled receipt, NOT behavioral acceptance; planner reviews and pins resulting fixture source before execution. No automatic arbitrary generated-code execution. C01 performance optimization specifically waits for pinned benchmark pass; only fixed numeric synthetic receipt metrics may enter the dependent worker context. No claims of measured improvement until after actual runs. Scratch experiment sources may be read only within explicit job scope; no scratch mutation. Genefall/Ganglion v2 work here is local protocol, state and fixtures only; cross-repository counterpart and live tests remain planner coordination, not hidden claims of compatibility. C09 paid runtime integration, C04/C10 live native physics/Ganglion integration, remaining full milestone acceptance, hardware tests, catalogue/progress integration and C16 release are not silently completed by these jobs. Retain previous toy entry points, no downloads, no new infrastructure framework. Review pushed code in batches and reassign corrections rather than forcing user to direct each ant. No Kit Bridge.

### C03 — Widget-and-dial colony monitoring dashboard (user-approved mockup)

Replace dominant tangled radial field with compact grouped work graph. Approved visual direction: dark navy desktop workbench, compact control row, KPI cards, circular utilization gauges, budget segments, job-state donut, active work slices, grouped real dependencies, event timeline, attention widget, observed trend sparklines, filterable jobs and plain-language selected-job inspector. Prioritize 'Are they working?', 'What have they delivered?', 'What is holding them up?', 'How much is this costing?'. No fictional worker identity, throughput, progress %, time or success rate from the illustrative mockup. Differentiate receipt state from active phase, actual paid costs from reservations, compile from test, staged from matching checkout, applied from committed. Unknown evidence stays unknown. Local bounded in-memory history, no uploads/Kit Bridge.

Seven executable packages: metrics first, five parallel display modules, shell integration after all five. Preserve all existing jobs. Helpers in toys consume snapshot only. Host grants exact named shell job a narrow exception for AntColonyPlayground.java with exact write scope including fixture; all other protected infrastructure remains protected. Preserve existing controls and authorization/close semantics. Planner reviews resulting shell diff and Windows behavior; no staged generated-code execution. This commit only plans work and grants scoped permission, not dashboard implementation.

### Immediate user priority — editable Kanban workspace (before dashboard)

Build a local Trello-style task workspace first: multiple boards, definable ordered columns and collapsible horizontal swimlanes, card drag/reorder, Markdown descriptions, labels, checklists, comments, optional task dependencies, search and local persistence. Task is not an ant assignment: no automatic dispatch/inference, no mutation of jobs/board.json. Five packages: model first; store/grid/editor in parallel; assembly after all three. Standalone IDEA Kanban run configuration first, launcher/colony link later after shared UI writers. Existing assignments and receipts unchanged. Scheduler prioritizes eligible kanban-first work for new paid admission while ready/running and inference available; never interrupt running work; free mechanical jobs continue; fall back if prerequisites fail or allowance unavailable. No spending increase. User priority supersedes dashboard-first ordering. Compile/delivery is not behavioral acceptance; review and pin fixtures after push. No Kit Bridge or automatic Git actions.

### Work-conserving admission correction

User observed 75 instructions and only two active work slices despite remaining allowance. Priority is not exclusivity: remove blanket non-Kanban admission suppression, retain Kanban first in board order and precedence among waiting inference requests. Unrelated eligible work fills unused capacity. Serialize overlapping declared writers at admission rather than consuming conflicting inference. Raise separate work-slice guard from 128 to 512 (explicit Resume unfinished resets this guard); existing 128 paid request limit and budget remain unchanged. Snapshot exposes ready, dependency-wait, unfinished, writer-wait, attempted, completed, active and request/slice usage, plus actual per-job dependency reasons. UI exposes these counts, not speculative progress. Existing job definitions, receipts and paid logs unchanged. Actual local receipt states remain unavailable to planner; no claim this fixes every reason for low utilization. Standalone AntAdmissionTest covers pure admission classification and writer overlap; runtime scheduling/Windows acceptance outstanding. No Kit Bridge or product code changes.

### Colony management reporting channel (explicit user authorization)

The user asked for automatic planner-facing management feedback without Kit Bridge. Native colony publishes one bounded, Git-trackable jobs/colony-management.json during authorized runs (at most one normal export every 15 seconds, plus final drain). Include normal push; never Git add/commit/push automatically. It is a public operational projection, not the raw usage/conversation telemetry. Fixed counts, board job IDs, declared repository-relative source names, categorized compiler diagnostics and line numbers, verified-test outcomes and numeric reviewed corpus benchmark output, scheduling counts, local delivery evidence, current/historical observed per-job ledger totals and recent attempt history. No arbitrary strings from receipts, source snippets, user paths, credentials, comments, prompts or responses. Local .worker-ants and telemetry stay ignored, complete archives unchanged. Honor .telemetry-off; prior exported snapshot remains unchanged. Bound scan counts/bytes/report size, flag partial/unreadable scans, no invented costs for old attempts without attribution. Local reports update on supervisor thread, never EDT; no extra inference, upload or server. AntManagementReportTest is a synthetic privacy/accounting regression; do not claim Windows/runtime verification until run. Planner reads this file on subsequent pushed-repo review.

### Colony conversation audit — prompt integrity repair

User-provided conversation archive establishes that some requests omitted the entire objective because preloaded evidence and the job definition shared a 14,000-character truncation budget. Separate authoritative assignment from latest evidence; reject oversized instructions before paid inference; preserve complete task across context compaction and restoration. AntPromptIntegrityTest is a focused synthetic regression. The archive also shows request-limit sleeping and output exhaustion; address these independently after inspecting actual runtime evidence, rather than silently increasing the paid allowance or changing model configuration. No private archive data committed.

### Ant Commit 10 review

Management report received at 1690bee9d2b07868c61dc97439aabbd7ab5e8ad6: 20 active slices, 14 thinking, 32 dependency-wait, zero ready idle, 17 applied, five passed checks. This is a historical report not live access. Six delivered files for SignalValue, GenomeLineage and BodySessionDirectory compile per receipts, but source review found overflow/semantic issues, ambiguous identity/dedup and live-list exposure, and session state/lifecycle/concurrency issues. Three scoped repair jobs above; retain original definitions/receipts and keep downstream compatibility. Reviewed test launcher now enables Java assertions (-ea), because delivered tests use assert. Fix management numeric metric key parser to permit digits (p50/p95) within existing explicit allowlist. No new test pass claims; source and report review only. Existing pinned failed baseline remains historical evidence, not proof repaired code fails. No product code edited by planner, no paid cap change.

### Remove arbitrary inference request ceiling

User explicitly requested removal of the 128 paid-request ceiling after reports repeatedly showed unused budget. Admission now depends on the existing monetary reservation calculation and credentials, not cumulative request count. Dashboard displays total requests without a denominator; new management reports omit request_cap, but historical request_limit classification is retained. Existing concurrency, per-slice progress protections and 512-slice safety guard remain. No board assignments or product code changed. Synthetic accounting regression checks >128 requests and preservation of the spending guard; runtime verification pending.

### Ant Commit 11 behavioral review

Latest report from 62de8fa6eb63705e9eaa3685acb90482762162cd reports 22 applied, five passed checks, 20 active and 30 dependency waiting. KanbanBoard and KanbanGrid compile but do not fulfill editing acceptance: model lacks mutation APIs and explicit placement; UI infers placement from IDs and add/rename/drop/move report success without mutation. Priority repair chain above waits for already-running store/editor to finish before changing common model, then repairs grid/store/editor in parallel; assembly (still queued at report) now depends on actual repair delivery. Do not change the existing running jobs or discard saved attempts. Additional scoped corrections for unbounded cancelled-task queue, mutable GenomeTone recipe, and unbounded/nonfinite acoustic observations. No planner product edits or claims of behavioral passes. A reviewed-test execution failure on immutable source pins remains a recorded failure, not a reason to rerun identical tests on every Wake; retry blocked or compile-failed checks where environment may have changed, and use a new pinned test job for corrected source. Historical baseline retained.

### Minor dashboard usability: inference slot labels

User noticed a misleading waiting-slot event showing 2/4 while configured concurrency was 16. The fraction is a work-slice turn, not a slot limit. Add a small presentation-only package after activity monitor delivery, before dashboard shell integration. Keep the original event record and scheduler unchanged; label slice turns separately from configured capacity and actual observed occupancy (when measurable). No additional inference budget authorization. No change to running activity or metrics job definitions; only the previously queued integration dependency changes. Behavioral checks pending.

### Conversation audit 2: command compatibility and Kanban dependency correction

135 additional attempt files (348 requests, 347 responses, nine applied) show all 220 post-prompt-fix requests have valid complete assignment JSON. Sixteen unknown ordinary-tool failures used exact supported mutation names as top-level tools. Normalize only create/replace/replace-all/move/copy to ordinary single-action envelopes; apply existing validation, scope and guards unchanged, including in batches. Original provider output remains archived. No new mutation authority. Kanban card editor compilation failed because Card lacks required accessors; model repair must not depend on successful store/editor completion. Gate those original objectives on model repair using new admission_after scheduling-only edges excluded from instruction identity to preserve paid checkpoints; combined dependency graph is acyclic. After originals finish, corresponding repair jobs may proceed. Existing assembly gate retained. No product files changed, no paid limits increased. AntCommandCompatibilityTest added; execution pending. Other compiler failures remain unresolved.

### Ant Commit 12–13 review and directed interventions

At source 6cc0b748673255c7e3832402673a5dcd2348380d, report observed 358 paid requests in one Wake, $0.444372 confirmed and $0.080 reserved, 27 applied and 17 active. Request ceiling removal verified by the observed count, not by executing a local test. Report is a snapshot and some applied files were not in this specific pushed diff. Kanban persistence is compiled but mutates unmodifiable lists and uses reflection; existing model/store repair covers this, so do not add redundant jobs. Three reviewed repairs above address ThoughtCollisions null parser, ranking fixture's unused oracle/incorrect source-vs-locator comparison, and benchmark's mislabeled concurrent measurement plus executor cleanup. Index optimization waits for ranking and benchmark repairs through admission-only edges; do not interrupt running query optimization. Dashboard metrics (91 calls, no staged files) and Boolean search (113 calls, repeated test signature failures) receive short bounded planner_hint instructions in the complete authoritative job prompt without invalidating existing paid checkpoint identity. Hints may clarify the existing objective but never widen scope or change acceptance; the planner controls board. No paid cap change or product source edits by planner. Report allowlist includes the additional benchmark metric keys for future reviewed fixtures; no new results claimed. Runtime verification outstanding.

### Delivery throughput: simplify the existing ant loop

User requested all diagnosed throughput fixes, not new management systems. Configurable four-default compiler slots parallelize private snapshots, preserve serialized final integration and short snapshot/apply locks. Reuse same-slice verification, avoid durable fsync for ephemeral copies, longer up-to-12-request slices constrained by board max_calls, edit-first guidance and no-edit yield suppression for code, focused compiler source context and bounded well-formed evidence. Existing spending, scoped mutation, saved candidates, journal, exact checks and final compilation retained. Board definitions unchanged. No product changes or claim of measured throughput improvement until run. Regression fixture pending execution.

### Independent product work replenishment

Twelve independently writable capability assignments with fixed supervisor fixtures. No shared launcher or telemetry file writes, no new prerequisites, no new management assignments. Existing user-facing instruments remain intact; the new entropy, convolution, genetic-reset, autocorrelation and neighbor operations are reusable capability groundwork, not claims that the GUI exposes them yet. Tests for new APIs use reflection so an as-yet missing method does not break unrelated whole-tree compilation. Existing work and receipts remain unchanged. Candidate execution uses the existing explicit authorization; no new dependencies or paid calls in tests.


### Sustained product-development reserve

The 2026-12-07T08:24Z management snapshot showed 71 applied, zero ready, two of sixteen inference slots occupied, and nine dependency-wait jobs. Add 32 independent no-prerequisite native product contracts above. All have distinct write scopes and pinned planner-owned tests; existing jobs and receipts remain unchanged. No shared launcher edits, new dependencies or spending authorization. These operations support later playable integration; do not claim instrument or physics integration yet. Replenish before ready work falls below configured capacity, using the exported report. Actual fixture runs, local admission and runtime integration remain unverified.

### Value-led completion priority (2026-12-07)

The management report at 08:58 UTC records 79 applied assignments, five passed checks, one failed check, one candidate, nine queued and seven running. This is historical local delivery evidence, not an assertion of current state or product readiness. Many reusable capabilities exist, but actual instruments lag behind. The next development phase is to convert already purchased code into playable experiences, not to optimize assignment counts or spend for its own sake.

1. Finish Kanban grid repair and assemble the runnable workspace; finish the already-running Colony dashboard shell. Verify actual editing, persistence, close behavior and truthful presentation.
2. Finish the corpus I/O acceptance and embedding queue. Complete Germarium lineage and passage exploration, Resonance Sound Terrarium, and the thought breeder/acoustic ecology. Preserve the existing dependency and shared-file ownership contracts.
3. Complete Patch Laboratory, Language Garden, corpus evidence interface and Experiment Garden. Each must have its own working entry point or a meaningful integration in the existing instrument, with an obvious first interaction and observable results. Prefer completing the existing work over inventing new backends.
4. Supervisor authors behavioral acceptance tests; ants implement the behavior. Distinguish compilation, actual test execution, and interactive use. Before spending on a repair, inspect the source and current receipt, define a concrete failure, and reuse existing paid checkpoints. Do not rerun an unchanged failed pinned fixture or call a compiler pass behavioral acceptance.
5. Keep the 32 independent capability assignments as a ready reserve for otherwise idle workers, not the first priority. New capabilities should have a named near-term consumer, and completion is measured by useful interactions and tested behavior. Do not add more speculative machinery solely to maintain utilization.

Operational priority: the existing Kanban preference and the explicit planner_priority flag give the named integration/acceptance jobs first admission and precedence when waiting for inference. Independent reserve work may use spare capacity; no new dependency barriers, interruption of running requests, or change to any objective, acceptance, write scope, paid receipt identity or spending controls. The planner_priority field is scheduling-only metadata, not part of instruction identity. Board order provides an additional tie-breaker. Existing budgets, provider settings, concurrency and user authorization remain exactly as before; spending decisions stay with the user and supervising conversation.

The planner remains responsible for inspecting actual code, composing coherent experiences, and evaluating the usefulness of completed increments. AntAdmissionTest extends the existing synthetic fixture for priority and receipt identity. Local Java execution and live scheduling verification are pending.


### Instrument-facing independent reserve

At 09:19:40 UTC the management report showed 112 applied, seven running, nine dependency-blocked, zero ready; six of sixteen inference slots occupied. Add 48 independently writable, narrow native contracts oriented toward specific existing instrument interactions (waveform manipulation and displays, genome editing and inspection, passage/evidence presentation, graph navigation, bodily controls, experiment and thought feedback). Keep the promoted integration work ahead of the reserve and all existing paid checkpoints untouched. No change to budget controls, inference settings, concurrency, dependencies or spending authorization. These are concrete interaction primitives, not claims that UI controls have been wired. Supervisor fixtures are pinned, reflection-based and isolated per profile; local compile and behavioral execution remain unverified. Reuse the implementations in the named instruments rather than creating redundant standalone toys.


### Discovery wave: new experiences before unrequested polish

User explicitly asks for new toys, not repeated polish of instruments with no feedback. Give ants 24 independent whole-toy assignments with supervisor-owned behavioral and actual headless Step/Reset interaction fixtures. Each toy owns one source file and no shared files; new discovery jobs have planner priority. The existing Playground launcher remains the only launcher; register each toy in its main grid as soon as its class is present, using an explicit fixed class-name list so pending implementations never prevent the project compiling. Standalone IDEA run configurations may use each toy's main. Supervisor owns shared registrations and catalogue. No automatic new model calls, downloads, new dependencies or changes to spending controls. Do not interpret missing usage as approval or rejection; further polish needs user feedback, measured defect or explicit request. A toy counts as delivered only after real interaction tests and compilation; graphical appearance still needs local review.

## Convergence: assimilate sibling projects

The user authorized consolidation of the local sibling checkouts Ganglion, MaritimeAge and Chatterbox into forbanTearny. The existing Playground remains the only launcher; preserve independently runnable applications and original repositories. Discover actual local committed HEAD revisions rather than assuming GitHub main is current. Prefer reuse of source and ordinary mechanical transfers to regenerating functionality; never copy credentials, user documents, vault data, proprietary assets or unreviewed dependency bundles. No new dependencies, downloads, automatic commits or budget changes.

First execute these zero-inference packages, with independent exact sibling names and private inventory receipts. Next review the source inventories and dependency closures, select reviewed Git commit/path/blob pins, then import self-contained Java source via existing deterministic remodel staging; compile and apply only through the existing authorization and journal guards. When an original has dependencies or a colliding package/class, explicitly scope an adaptation job to the relevant source and real consumers rather than mechanically copying it into a broken build. Any additional context supplied to the model must be reviewed source only, and remains subject to the existing source disclosure authorization. The initial implementation inventories committed Java/Python source only and exact content duplicates, not semantic equivalence, dependencies, resources or dirty/untracked source. Original sibling files are never modified. Inventory results stay in each local attempt folder; actual import jobs require planner-reviewed explicit pins. Preserve separate project functionality, and do not claim an app is consolidated until its actual launch and regression checks pass.

### Ant work packages

| Job | Lane | Deliverable |
|---|---|---|
| `convergence-inventory-ganglion` | Convergence / source discovery | Inventory committed sibling source, record exact Git blob identities and exact duplicates without inference. |
| `convergence-inventory-maritimeage` | Convergence / source discovery | Inventory committed sibling source, record exact Git blob identities and exact duplicates without inference. |
| `convergence-inventory-chatterbox` | Convergence / source discovery | Inventory committed sibling source, record exact Git blob identities and exact duplicates without inference. |

## Remote colony: hotspot-conserving execution (2026-12-07)

User requests server execution because model traffic is consuming hotspot data. Reuse the Chatterbox Oxygen design at oxygen-refactor 5808ecf948683b6f65b8dc8b4074eb99fd03c4ea: headless owner, explicit command admission, instance binding, bounded JDK HTTP transport, conditional status polling, and separate durable execution state from synchronization. Do not embed an independent scheduler/inference gateway or require a Chatterbox vault to run development ants. Keep all code reads, writes, compiler runs, source context, provider requests/responses, and full archives on the server. Existing AntColony/AntInference own scheduling and accounting. Local desktop remains optionally offline; no automatic remote fallback.

Initial implementation: AntColonyServer (loopback only, explicit token, never wakes on start), AntColonyRemote (adapted Oxygen HTTP client pattern), and AntColonyServerTest (synthetic loopback, no provider calls). Remote status is a compact allowlisted projection with ETag/304; explicit commands use the current instance and idempotency key. Receipts in this slice are memory-only: server restart changes instance and rejects stale commands; durable command reconciliation is outstanding. No public HTTP binding, arbitrary remote shell, remote filesystem access, automatic source transfer, remote key transfer or spending changes. Authentication uses a separate control token and encrypted SSH forwarding or reviewed TLS reverse proxy. Server-local Git and provider credentials must be set independently.

Next delivery order:
1. Wire the existing Ant Colony window to explicit remote connection and compact status, optional slow polling, preserving local operation and no automatic wake on connection/disconnection.
2. Server checkout preparation: fetch forbanTearny and authorized sibling repos directly from Git on the server, with explicit selected refs, source-only checkout where practical, no LFS downloads by default. Linux headless compile and reviewed fixture execution with the installed JDK. Do not clone large asset trees to the laptop or move private local archives without explicit choice.
3. Implement server-owned durable command receipts and restart/reconciliation, using Oxygen's exact-body/key pattern, and enforce single execution owner across local/server. Disconnecting a client must not drain the server; server termination requires explicit drain/checkpoint.
4. Sync verified code via ordinary Git with explicit reviewed commit/push on server, lightweight changed-file inventory and on-demand receipt details. Do not copy the complete conversation history or raw diagnostics by default. Preserve old local receipts; local and remote paid ledgers must not be treated as a single fresh allowance or silently replayed.
5. Deploy only with user authorization; reuse Oxygen's service and lifecycle design, not separate live infrastructure by default. Measure laptop network bytes on status polling, commands, Git pulls and artifact retrieval separately; compare with local inference, no estimated savings represented as measured. Cloud hosting costs separate from inference. Local full compilation, actual loopback test, remote UI, Linux server, SSH/TLS deployment and live execution not yet verified.

Remote UI first slice: AntRemotePanel is reachable from Remote… in the existing Ant Colony window. It offers explicit connect/refresh, optional ten-second polling off by default, server Wake/pause/resume/drain/retry/parallelism, and same-command retry after ambiguous transport failure. Closing the remote dialog does not stop server work; local Wake is blocked while the remote dialog is open. Cross-machine single-owner enforcement and durable pending-command recovery are still outstanding; drain and reconcile the old owner before moving execution. Server entry point is capabilities.AntColonyServer from the repository root using an installed JDK and the normal compiled project classes. FORBAN_CONTROL_TOKEN is a separate 64-lowercase-hex token set locally on the host; FORBAN_CONTROL_PORT defaults to 8741. Use authenticated SSH local forwarding to 127.0.0.1:8741 on the host; no public cleartext listener. Neither client nor server auto-wakes. Source/dependency checkout, Linux compile, actual loopback fixture and UI checks, service setup and hosting are still pending. No cloud provisioning or live requests performed.

## Direct full-application integration (2026-12-07)

User directs the supervising conversation to implement consolidation directly, not delegate to ants for now; full original applications must launch from the existing Playground, not only extracted capabilities. User will merge installed library directories into forbanTearny/lib. This is the current priority over the Convergence ant work and remote colony work. Existing receipts/board definitions stay intact, no new jobs or spending. First integration uses isolated child JVMs and locally adopts actual Java source into applications/<repository> on first tile click, with shared library lookup, source-keyed build cache and original working directories to preserve existing state/assets. See docs/INTEGRATED-APPLICATIONS.md for exact entry points, scope, local testing and outstanding migration. Next verify the three actual Windows launches and resolve observed build/runtime conflicts, then extract reusable shared interfaces without replacing the apps. No automatic downloads, source publication or application data migration.

### Direct source transfer completed

User explicitly approved publishing the three applications' source in forbanTearny. Imported Ganglion (28 Java source/test files), Maritime Age Habitation (70 Java source/test files), and Chatterbox Oxygen desktop/backend (209 source/resource files). Each selected Git blob identity verified before publishing. Source pins and launch policy in docs/INTEGRATED-APPLICATIONS.md. Supersedes first-launch local adoption: committed applications/ is the only build source; no source copy or push by the user. Original sibling directories remain optional working data locations, not build inputs. Chatterbox tests/Android and non-source dependency bundles/data not imported. Full Windows/native launch verification still outstanding. No ant jobs added.

### Two development heads

The user separates integration/deduplication from making playable experiments. Consolidation now follows [INTEGRATION-PLAN.md](INTEGRATION-PLAN.md); this Playground plan remains the Play feature backlog. Consolidation owns canonical shared implementations, build boundaries and regression-preserving migrations. Play owns experiences and can build against existing APIs without waiting. Preserve the existing launcher and original app behavior. Direct implementation by the supervising conversations, not new ant assignments, until the user changes that direction. No budget or deployment changes. The next Consolidation cycle is common build wiring and exact Ganglion/Playground IPC duplicate elimination.


### Atlas macro direction

User approved shifting from feature accumulation to material exploration. Preserve the advanced Laboratory; build the Cabinet (explicit persistent material, names, origins and descendants), Prism (synchronized manifestations and direct byte interactions), then Expedition (low-friction discoveries). Favor tangible consequences and persistence over additional lens count. Keep material local, bounded, explicit to collect; no automatic external transmission. Next verify compilation and interactions and extend exact sculpted-form persistence and shared material handoff without creating a second launcher.


## Macro review and living documentation (2026-12-07)

The [macro improvement roadmap](IMPROVEMENT-ROADMAP.md) records M01–M14, including Cabinet integrity, hidden Atlas work, task lifecycle, launch cache, colony delivery, material exchange, verification, Ganglion graph exploration, workspace/discovery and new domains of play. These are cross-cutting proposed packages, not new numbered builds or ant assignments. Preserve the two-head ownership above: Play owns experience and instrument behavior, Consolidation owns shared implementation and integration. Prioritize data integrity and responsiveness before expanding lens count or creating variants. The [documentation map](DOCUMENTATION.md) and [developer guide](DEVELOPMENT-GUIDE.md) describe the maintained current contracts. No new paid work, budget, archive numbering or board changes.


## Playground Builder (2026-12-08)

See [BUILDER-PLAN.md](BUILDER-PLAN.md) for the new user-directed B01–B10 workstream: visual intent construction, real Java generation/compilation, reusable capabilities including LWJGL, and individual nodepoint observability from B01. Begin B01–B03 as a playable vertical slice. This does not reset existing milestones or authorize paid ant assignments. Existing native apps remain native; generated experimental applications run independently. Arbitrary app deconstruction is out of scope.
