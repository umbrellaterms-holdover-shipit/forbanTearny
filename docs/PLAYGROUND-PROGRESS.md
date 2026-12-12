# Playground progress

## Build 1 — initial catalogue

Status: initial baseline committed; discovery is continuous. Reviewed source trees for all 11 repositories during the capability audit and rechecked main and relevant feature branches. The catalogue contains 102 initial stable IDs, source paths, preliminary dependency/asset notes and intended toy behavior. Grouped and ambiguous experiments still require individual implementation-level inspection, exact dependency/consumer mapping and verified assets. The catalogue is not exhaustive or a runtime test report.

User decision (2026-12-06): user-owned code may be made public through forbanTearny. Third-party redistribution rights, credentials and personal data remain separate. Updated plan accordingly. No private implementation transferred yet.

Validation: catalogue row format and unique IDs checked in the authoring operation; repository tree listing reviewed. No code executed, no Windows/device verification and no ZIP build created. Existing archive Build 0022 metadata unchanged.

Next: Build 2, Java project and File Byte Explorer. Keep the inventory open and add discoveries alongside actual toys.

## Build 2 — File Byte Explorer

Status: implemented. One IDEA Java module, separate entry points for launcher and toy, plus core regression. No external dependencies. Read-only explicit file selection, bounded 16 MiB load via SwingWorker, built-in sample, adjustable byte window, whole-file or window histogram, hover counts and hexadecimal/ASCII offsets. ByteMaterial exposes read, histogram, hex and sample functions independently. The bounded whole-file histogram and window formatting run on EDT after file load; interaction performance on Windows needs checking.

Validation: reconstructed exact Java sources in Linux JDK 21 and compiled with javac --release 17. ByteMaterialTest passed (histogram, empty, partial ranges, hex/ASCII, file roundtrip, oversize rejection). GUI launched under Xvfb for four seconds without a reported exception; deliberately stopped by timeout. All four source/test Git blob hashes compared with tested local files before commit. No interactive mouse/file chooser test or Windows/IDEA run performed. No downloads, paid calls or archive changes.

Next: Build 3, interactive Python shell with discoverable command tree and real shared capability adapters.

## Build 3 — interactive Python shell

Status: implemented in src/forbantearny/playground/. Standard-library interactive command parser and loop, shared callable registry, contextual help/discovery, named instances, reset/close, Windows path handling and optional readline completion. Three groups: existing config/resource resolution and model inventory, existing language tokenizers, and bounded in-memory byte inspection. The terminal is a consumer of the registry, not its implementation. No argparse, dependency downloads, network calls, hardware initialization or archive changes.

Validation: six focused regression cases authored (parser, session lifecycle, existing config and language operations, invalid commands/completion, direct registry invocation). Source inspected and static file shape checked before commit. Tests were not executed in this turn: the execution container has no checkout and cannot resolve GitHub; Windows/IDEA and real model inventory also remain unverified. Run the command in PLAYGROUND-SHELL.md locally. No claim of a passed test suite. Standard Windows Python may lack readline; completion gracefully unavailable. Byte state is bounded per instance, not a global memory budget.

Next: Build 4, persistent Java/Python bridge. Address any regression failures first. Use the registry's describe/new_instance/invoke/reset functions directly.

## Build 4 — persistent Java/Python bridge

Status: implemented. JSON-lines worker (version, request IDs, structured errors, discovery and instance lifecycle), dependency-free Java JSON codec and persistent process client, interpreter discovery with explicit path override, 30-second request deadline, bounded frames and one active request per toy. Resource Inspector and FileChannel Playground independently runnable; launcher updated. Actual shared config/model inventory and FileChannel operations are used, not stubs. No downloads or paid calls. Disconnect kills the owned worker; outcome may be unknown and no retry occurs. GUI lifecycle and transport are local-only, not a security sandbox.

Validation: reviewed Build 3 tokenizer/config source against its regression expectations, inspected IPC contract, authored Python worker regression and Java end-to-end test. Local container git clone/ls-remote failed (GitHub DNS unavailable); no repository checkout, no compilation or runtime test run in this turn. Do not report tests as passing. Windows interpreter selection, GUI, and shutdown behavior need real execution. Existing archive metadata untouched. The GUI IPC demo uses a disposable single-process producer/consumer; multi-process stress is not implemented here.

Next: Build 5, Keflex. First execute the shell/worker tests when a checkout is available, fix any failures, then expose actual Python Keflex and its state via the worker and standalone Java toy.

## Build 4 follow-up — IDEA root project repair

User reported being unable to run Playground files from IDEA. Inspection confirmed that project metadata and shared run configurations were nested under java/ only; the repository root had no registered Java module. Move canonical project metadata and shared run configurations to repository root, retain java/Playground.iml and its source/test roots. Existing JDK is selected in IDEA, not downloaded or hardcoded. Added troubleshooting for previously opened root projects, local .idea conflicts and module import. Java/Python worker root discovery works from either root or java/ (updated diagnostic). No source changes to toy behavior. This addresses a concrete configuration problem, not a confirmed diagnosis of the user's specific error; Windows IDEA execution is still unverified. Build 5 not yet committed.

## Build 5 — Keflex Playground

Status: implemented. Independent Java toy and CLI/worker adapter calling original Python Keflex, no algorithm rewrite. Explicit fixed or clock offset, built-in text or read-only file (1 MiB cap), real text ingestion, random values and raw bits, genome histogram, last-batch output histogram, state/pointer/buffer and checksum. Rewind restores original bytes and captured offset. Existing NumPy only; no dependencies installed, paid calls, or archive changes. Root IDEA run configuration included.

Validation: inspected original Keflex and gametes source; authored four regression tests for exact little-endian bit values, direct original implementation comparison, buffered-bit preservation, clock replay and independent instances. Full repository checkout remains unavailable in execution environment (GitHub DNS failure confirmed); tests and Java compile not executed in this turn. No claim of runtime verification, including prior Build 3/4 tests and IDEA repair. Run existing environment test discovery from root, and then Keflex Playground in IDEA. Next: Build 6, genetics.

## Build 6 — Genetics and shared visual design

Status: implemented. Actual Python gametes padding/crossover; explicit bounded new random-mask and mutation controls; visual bit-strand comparison; fixed offset preview; explicit non-overwriting .bin save. Existing NumPy. Independent root IDEA run config. User requested prettier UI: shared Nimbus-based dark palette, typography, spacing, rounded actions, launcher cards and titled headers applied to all existing toys. Design defaults chosen without additional assets/dependencies. No legacy destructive evolution or generated executable execution.

Validation: reviewed gametes/evolve/prune source, authored three focused tests for exact crossover/padding, seed replay, mutation and save constraints. Source reviewed; runtime/Java compilation and visual inspection on Windows not performed in this turn. No claim of tests passing. No downloads, paid calls, or archive changes. Next Build 7: randomness and distributions; continue visual refinement as real GUI feedback arrives.

## Build 7 — Randomness Laboratory

Status: implemented. Actual Python Keflex compared with Python random.Random; built-in text, zero, ramp and alternating samples or explicit file, independently controlled starting offset/seed and optional ingestion. Fresh reproducible comparisons, bounded direct random() calls, independent histograms, temporal trace and lag plot; descriptive metrics include undefined correlation for constant samples. Themed standalone Java application and root IDEA config, launcher now six instruments. No dependency downloads or paid calls.

Validation: inspected randdist, agkov, agnder and original Keflex source; authored four focused regression cases covering constant output, replay, ingestion isolation, diagnostic values and bounds. Compilation and execution not performed; Windows visual and runtime verification remains pending. The older language generators are deferred rather than imported with their side effects. Next: Build 8, PCM/WAV, gain, resampling and audio-device toys.

## Supplement after Build 7 — File Creature

Status: added an additional standalone Playground instrument and root IDEA run configurations (app and regression). Native low-bit-first, cyclic Keflex reader adapted from Ganglion's Engine.Keflex, under the prior user authorization for user-owned code. Existing ByteMaterial and Theme reused. New bounded four-byte organ rules, breadth-first growth, byte-level inspection/mutation, repeatable offsets, interactive excitation and anchored articulated motion, explicit one-second pulse audition. Synthetic sample available immediately. Read-only local files, no new dependencies, Python changes, downloads, paid calls, or archive numbering changes. Genetics offspring can be opened by file. No full Ganglion integration, fluid swimming, live ecosystem, or Python ingest equivalence claimed; those are deferred.

Validation: regression source covers bit order/wrap, zero and constant genomes, caps, reproducibility, mutation, provenance, signal bounds and generated PCM. Source authored against the current main tree; compilation and Windows/IDEA/audio execution have not been verified in this operation. Existing numbered build sequence remains unchanged; Build 7 was integrated concurrently.

## Build 8 — PCM, audio transformations and devices

Status: implemented three standalone Java instruments using shared dark theme and actual shared Python audio functions. WAV Inspector shows source format, bounded min/max waveform envelope, peak/RMS, float and PCM16 preview via CLI, and explicit export; Audio Transform Lab compares source/current waveforms, gain, mono and polyphase resampling from immutable source; Audio Device Lab enumerates sounddevice devices and explicitly records/plays finite clips. No hardware activity on connection, no dependency downloads. Source caps: 16 MiB PCM16 WAV, mono/stereo, 8–192 kHz, 30 s / 2 million frames (whichever first); record up to 10 s; playback up to 10 s, default monitor 15%, explicit disconnect can kill worker. Extreme resampling ratios rejected; output clipped at hardware/PCM boundary. Wave envelopes limited to 256 bins/channel; no bulk sample transport.

Validation: reviewed real shared PCM and device APIs, authored four focused regression tests including mocked recording/playback, source preservation, conversion, bounds and non-overwriting export. GitHub DNS restriction reconfirmed in execution container; no complete checkout, Java compile, Python regression run, real hardware test or Windows visual verification performed. Prior Build 7 already present on main and preserved. Next Build 9: oscillators, pan and mixing.

## Build 9 — oscillators and tone mixer

Status: implemented two independent Java instruments and CLI capability groups. Oscillator uses actual stereo_tone, loop_tone and pan_stereo, adjustable left/right frequencies, phase-continuous blocks, explicit integer-cycle loops, scope and bounded audition/export. Mixer uses original mix_tones ID-keyed phase and amplitude/pan ramps, editable voices, offline stepping, finite preview and an explicit live output thread with target snapshots at block boundaries. Maximum 12 voices, 44.1 kHz, 60-second live session cap, default 12% monitor, live monitor max 50%, no hardware on startup. Live and offline phases are independent. Apply targets explicitly; live meter polling, no raw audio over JSON. Registry lifecycle now calls cleanup on reset, close and shutdown; forced Java disconnect kills process. Device errors surfaced, no auto retries.

Validation: reviewed original Gensound-derived functions and worker lifecycle; authored five regression cases for phase, pan, loops, mix removal and mocked preview/cleanup. No runtime, Java compilation, hardware or Windows GUI verification in this operation. Live output is a first bounded implementation, not a low-latency production engine; audio driver stalls may require disconnect, and output default is configured device. No dependencies installed or downloads. Next Build 10: audio analysis/composition.

## File Creature pond redesign

File Creature now opens as a multi-creature pond, with four synthetic starters, click/drag ripples, double-click mutant hatching, random-region siblings, bit-mask hybridization, optional genome inspector and explicit pulse audition. Accepts files through 256 MiB inclusive; a short cyclic genome window of at most 384 actual bytes is read per creature, with exact source offset/wrap, no whole-file clone or persistent file handle. Source files are never written. Default random offsets, exact offset available in Genome inspector. Mutations/hybrids affect only the small expressed regions. Animated articulation, approximate anisotropic drag and a controllable environmental current are toy dynamics, not a fluid solver or neural engine. Cap 24 creatures. Regression source extended for boundary/region wrap, mutation and motion; compilation and GUI execution not yet verified.

## Build 10 — signal analysis and composition

Status: implemented four independently runnable Java toys and two CLI groups. Spectrum/Pitch uses Hann FFT from audobot_fft (normalized sinusoidal amplitude instead of raw PCM magnitude) and actual shared estimate_pitch; distinguishes peak frequency from periodicity. Wavelet Laboratory uses original audobot_wavelets Morlet scale conversion with bounded FFT CWT and relative time-frequency heatmap (48 scales, max 8192 samples, 128 time bins). Centroid Trail adapts Overtone CentroidTrail.java angular mass equations (absolute, energy, signed, inertia), with offline exact full-window recomputation and final averaged radial waveform, rather than live capture/incremental optimization. Sample Composition reuses original crossfade, strict rate/channel match by default or explicit mono/resample-to-A mode, visual previews, bounded audition and exclusive WAV export. Source fixture, WAV limits and no automatic device I/O; no downloads. Legacy realpitcher voice modification remains separate from pitch estimation.

Validation: inspected original FFT/CWT, pitchbench, realpitcher, Overtone Sidewinder/CentroidTrail and shared audio functions. Five tests authored (optional wavelet test skipped if PyWavelets absent), including exact centroid impulse, pitch, crossfade and bounds. No compilation, runtime or Windows/audio verification performed in this operation. Next Build 11: local speech synthesis/recognition/streaming.

## Build 10 follow-up — shared microphone input

User requested microphone access in all sound playgrounds. Implemented per-instance rolling microphone buffer, opt-in local device selection, sample rate/channels, 10-second memory buffer, five-minute capture session, explicit stop and reset/close cleanup. WAV Inspector, Audio Transform Lab and Audio Device Lab have live waveform/transform previews and freeze-as-source; Spectrum/Pitch, Wavelets and Centroid Trail use live rolling analysis with latest window and freeze-as-source; Composition captures either clip; Oscillator uses a live waveform/pitch reference and can match detected pitch; Tone Mixer uses a live mic reference and explicit captured microphone + oscillator mix/audition (not live pass-through). Hardware stays off until Listen. No automatic monitoring, writes or upload. Existing files/synthetic sources remain available. File Creature is a creature simulation with optional pulse audition, not an audio instrument, and was not changed. Future speech instruments should use the same capture lifecycle. Three regression tests authored; no compilation, actual hardware or runtime verification in this operation. Build 11 still pending.

## File Creature: continuous world and actions

File Creature: fixed 1000 × 1000 m periodic world (flat torus, not true spherical geometry), camera pan via middle/Shift-drag and wheel zoom; wrapped motion, rendering, hit testing, impulses and crossing midpoint. Direct left-drag holds a creature until release. Right-click places food; selected Eat seeks nearest food, contact consumes and briefly nourishes the creature. Make sound produces a visible call, excites nearby creatures and explicitly auditions PCM; audio device availability varies. Add random file selects an eligible direct child of a user-selected folder using reservoir sampling, remembers folder for this session, and samples a real genome region up to 256 MiB. No recursive or whole-drive scanning. Added regression source for wrap, hold/drag, actions and random selection; compilation/UI/audio not yet verified.

## Cross-cutting — usage telemetry

Implemented per-session Java and CLI JSONL files directly in telemetry/sessions/ (normal branch and normal commit/push). No separate upload branch, file copying, or automatic Git operations. Shared Theme frame registration records existing instruments, user interaction categories, approximate active/focused/shown time, allowlisted button counts, and worker operation outcomes; known polling separated. Local-only until the user's next commit/push. No content payloads, paths, raw keys, audio or secrets. Opt-out flag and bounded file size. Offline summary module and tests authored. Compilation/runtime/Windows not verified in this operation. Build 11 pending.

## File Creature visual pass

File Creature visual pass: local pond-specific typography and grouped command dock, cached periodic water texture, subtle plankton and caustics, organic tapered translucent tissue, pearl-like radial organ shading, soft halos, distinct gold food and violet calls, screen-space selected-creature card, minimap with wrapped viewport and compact controls. View culling reduces repeated offscreen creature drawing. No external art or dependencies, no simulation or generation rule changes. Visual and frame-rate behavior on Windows remains unverified.

## Build instructions: telemetry completion gate

User requested mandatory telemetry inclusion for all contributors. Added root AGENTS.md, the acceptance checklist in PLAYGROUND-PLAN.md, and pointers in both READMEs and the telemetry specification. Applies to new and modified instruments, CLI capabilities and parallel workstreams. Documentation-only change; no runtime instrumentation or test results changed. Existing telemetry verification remains pending where previously recorded.

## File Creature: autonomous ingestion, spatial calls and wave field

Autonomous bite/call clocks derived from genome hue; manual Eat opens a contact-bite window, no seek force. Food and prey bytes undergo native raw-byte Keflex rotate-right/XOR, zero-padding to bounded region length; successful ingestion redevelops anatomy, removes consumed prey/pellet, and does not modify source files. Autonomous toggle, sound toggle; one bounded asynchronous stereo mixer uses wrapped distance gain, pan, low-pass, listener camera position and up to eight simultaneous calls, no microphone. Calls are generated from snapshot organs and emitted from fixed call origins. Wheel scroll pans vertically, Shift-wheel horizontally, Ctrl-wheel zooms, arrow keys pan. Autonomous wakes and call/eat waves propagate impulses, with hue-shifting layered relief ridges and corrected seam draw order. Telemetry: retained file-creature ID, explicitly registered custom frame, allowlisted button labels and native action IDs including bite/ingest/predation/call with autonomous events classified background, hatch outcomes, drag/pan/zoom/stir/food/poke and bit operations, audio queue/device outcomes. No content/coordinates in telemetry. Regression source extended; compilation, session/privacy runtime inspection, Windows UI/audio/performance not verified.

## File Creature compile fix

Fixed illegal forward reference in the PondAudio field initializer: callback now uses a method reference and performs the existing status/telemetry update on the EDT. Removed obsolete Clip-era import and unused flag. Reproduced the forward-reference failure and compiled the corrected minimal pattern using javac --release 17. Full checkout/compile unavailable (GitHub DNS from execution container); no Windows or audio test. Existing telemetry coverage unchanged.

## Roadmap revision after Build 10 — experience-led development

Revised the build plan and root agent instructions to maintain three ongoing workstreams: stabilization, cultivation based on evidence/explicit feedback or stated hypotheses, and independent capability exploration. Preserve numbered milestones 1–38 and completed history. Immediate checkpoint: shared build/runtime verification, telemetry integrity and code-version attribution, verified integration of existing feedback source, then ongoing cultivation and Build 11 Speech as next numbered exploration. At revision head ccc643753913, no committed session JSONL files were present and existing feedback source was not located in main; no popularity ranking or integration claim. Decisions should record evidence, hypothesis, change, revision, checks and intended observation. No forced user evaluation, usage optimization, additional branches or automated Git operations. Documentation-only revision; planned infrastructure and runtime validation not implemented or executed by this commit.

## Worker ants — initial mechanical job board

Added seven concrete jobs for stabilization, observation, feedback discovery, speech and cultivation. Three local mechanical handlers (IDEA config audit, committed telemetry counts, javac compile) with parallel bounded execution, SQLite claims and receipts. Code/research jobs explicitly await a capable worker. Reuse plan grounded in existing Chatterbox Oxygen, Agora and consolidated Python code. No live paid inference, automatic edits, pushes or server deployment. Tests authored; execution and Windows verification pending. First runner assumes stable checkout during batch, does not retry uncertain attempts. Next: verify runner, durable recovery, scoped source tools, budgeted model worker and isolated patch/review pipeline.

## Structured error telemetry

Added schema-1 compatible error events with operation, exception category, bounded repository-code stack locations, background flag and grouped counts. Captures shared Java/Python request and job failures, result callbacks, uncaught exceptions after initialization, selected native file errors, CLI failures and observed mic/mixer/corpus terminal errors. Raw messages stay local. Summary exposes error_groups; worker audit reports group/occurrence counts. Added focused tests and mandatory build instructions. Preserved two concurrently committed user session files. No full compile/runtime verification performed; abrupt termination, unobserved asynchronous failures and pre-initialization failures remain limitations.

## Cultivation: living launcher

User requested recency-based fading and cumulative-use glow with faster decay for short histories. Native UsageHistory reads local session JSONL (including uncommitted sessions), deduplicates IDs, ignores background polling for recency, caches unchanged files, and refreshes asynchronously on launcher focus/15-second timer. Stable IDs, launch counts and active time determine appearance; all 18 cards remain available in original order. Decay half-life is 25% of elapsed recorded history, clamped 15 minutes–30 days. Strength is 1 - 1/sqrt(1 + visits + active minutes/5); glow is strength × exponential freshness. Unobserved instruments dim only once actual usage exists; no data/opt-out uses neutral cards. New Java/CLI session headers add optional epoch start milliseconds, legacy timestamps estimated from file mtime and recorded UTC day/elapsed time. No new dependencies or telemetry collection beyond timestamp and structured history-load errors. Tests authored for decay, cumulative use, deduplication, partial records and background exclusion; full compilation/runtime/Windows visuals not verified in this change. Hypothesis: the collection becomes legible as a personal history without hiding unexplored capabilities. Review user feedback, not time-spent optimization.

## Genefall — native first playable

Genefall Build 1: explicit user direction to reuse Maritime Age, not software reimplementation. Native renderer source extraction from habitation f851862d3737f5d535aac5132a50254369164ea1, existing local LWJGL/JOML jars at launch, Surface Nets and volumetric lobe/cave adaptations, session-only expanding genetic pool, varied growing trees, dropping fruit and seeds. No RL creature yet (Jolt/Ganglion extraction next). See docs/GENEFALL-PLAN.md for controls and limitations. Shared telemetry genefall ID, fixed allowlists, native deliberate/background operations; native focus/mouse look/close bridged, runtime session verification pending. No dependencies downloaded, numbered builds unchanged. Tests authored, native compilation/runtime not verified.

Launch lifecycle follow-up: one native world at a time per JVM, reusable classloader across seed/world restarts to avoid duplicate LWJGL DLL loading, restart Playground before switching runtime folders. Compiled temporary classes are scheduled for deletion on JVM exit. Static inspection only; Windows/JDK/native execution and regression tests remain unverified.

## Genefall local runtime correction

User explicitly directs copying code into forbanTearny, assuming the local lib directory has already been copied. Moved the extracted Maritime Age renderer sources to java/src/genefallnative; the IDEA Playground module directly references repository-root lib using the same module-library pattern as Maritime Age. Direct native invocation, no sibling detection, dependency chooser, reflection, runtime javac or custom classloader. Single-world guard retained, local compile worker updated to use lib/* and report missing required jars as blocked. Existing stable telemetry IDs/actions retained except the retired library chooser is no longer used (legacy allowlist retained for history). No binary jars committed or downloaded; local lib ignored to avoid accidental publication. Native compilation and execution remain unverified.

## Genefall launcher compile fix

User-reported javac argument mismatch: Genefall tile had four arguments after the usage-history launcher added a stable instrument ID. Added `genefall` as the first argument, matching UsageTelemetry, and made all launcher instrument counts derive from the actual tiles. Static audit of all tile calls and unique IDs passed. Full Java/native compilation remains unverified.

## Ant Colony / local execution

Implemented independently runnable Ant Colony GUI, local persistent supervisor, board reload, configurable 1–16 concurrent operations, DeepSeek V4 Flash default through existing OpenRouter client, bounded tool loop with exact file actions and compiler checks, durable candidate and apply journals, explicit job authorization for guarded local integration, and activity visualization. No auto Git changes beyond local source-file edits, no push/branch switching, no automatic downloads. Full conversations are now retained under telemetry/conversations and all generated telemetry is ignored. Previous tracked sessions preserved (Git ignore alone does not untrack them). Local audit now reads local usage. Fixes concurrent Genefall launcher call signature. Mandatory telemetry IDs/actions/operations and error metadata added. Tests authored; actual model calls, Windows compiler, UI and runtime remain unverified. No claim of unattended service surviving process exit; minimize while running. User's latest privacy workflow supersedes earlier instructions about committing logs.

## Genefall Build 2 planning — First Steps

User requested the next playable build. Prioritize a complete locomotion experiment over a backend-only geography milestone. Plan in docs/GENEFALL-BUILD-02.md, grounded in MaritimeAge habitation Jolt04 and Ganglion main RandomGraph/GraphGrowth, LinearLayer, Engine learning and DelayMemory. Direct copied-source extraction and project-local lib only. Existing session logs contained no Genefall events; no claim of runtime verification or measured performance. Plan only; no implementation or release number changes.

## Genefall Build 2 — player locomotion requirement

User clarified they must be able to run around the world. Added required Jolt CharacterVirtual player controller extraction to Build 2 stage 2.2a, based on Maritime Age habitation Jolt04 constructor/input/extendedUpdate code. Default grounded first-person walk/sprint/jump, real terrain collisions and gravity, safe streaming/spawn, optional flight and independently paced training. Added player acceptance/telemetry requirements. Planning only, no implementation or runtime verification.

## Stabilization: native Ant Colony

User reported Python connector broken and requested no Python dependency. Replaced the GUI bridge with a native Java job supervisor, HTTP inference, persistent receipts, source workspace, guarded journals, compiler and full conversation retention. Existing telemetry ID and controls retained; background native failures and job outcomes added. Existing Python implementation preserved for archival compatibility, registry start disabled. No live paid calls or Windows verification performed. Native tests authored; local full repo checkout unavailable in development environment.

## Stabilization: shared OpenRouter configuration

Added Settings in the shared themed window header and a masked shared credential dialog. Save once, persist atomically in ignored .local-secrets/openrouter.key, with POSIX owner-only permissions where supported. Native AntInference and Python read_api_key share precedence (environment, local saved, legacy configured key file; explicit Python argument first). Ant Colony opens settings when a paid run lacks a key; no Python connector or request on save. Settings telemetry only tracks fixed operations and errors, not dialog contents. Existing active runs use their start-time credential. Tests authored; verification status recorded below.

Verification: source changes and test fixtures authored. Java/Windows UI and Python tests not executed here; no paid calls made. No real credentials read or written by this development operation.

## Genefall Build 2.2a — physical player

Extracted Maritime Age Jolt04 native loader, physics filters, mesh bodies, CharacterVirtual capsule and ground/jump/extendedUpdate mechanics into GenefallPhysics. Native player starts grounded; walk 4.5 m/s, sprint 8 m/s, jump, gravity and true mesh collision. River render faces excluded from collision. Collision readiness gates movement; creative flight returns to prior physical location or known safe recovery. R recovers. Added reusable bone/hinge/force operations for next checkpoint. Existing local Jolt 8.0.0 jars required. Telemetry adds jump/sprint/recovery fixed IDs. No native execution, full javac or frame-rate verification yet; synchronous chunk generation remains. Player and creature contexts will be separate. Partial Build 2, not a completed playable milestone.

## Genefall Build 2.3–2.5 — body, brain and isolated trials

Added deterministic connected 5–12-bone bodies, opposed tension muscles, Jolt hinge constraints and force/torque actuation. Ganglion LinearLayer dense kernel copied/adapted; RandomGraph parent/branch/width/activation selection and Engine candidate rollback adapted to bodily sensor vector and episodic policy search. Recurrent previous-output delay, joint angles/rates, IMU and muscle stretch; no contact sensor yet. Separate physics context snapshots 3×3 real terrain chunks; no player resets. Eight-second trials, directional displacement/effort score and best-policy retention, save/load codec and headless test source. Not yet connected to native interaction in this checkpoint. No proof of actual locomotion improvement or native execution; no scripted gait. Self-collision disabled initially. Fixed source provenance retained.

## Genefall Build 2 — First Steps integration

Connected isolated Jolt trial, default starter specimen, B grow from selected seed, V follow/free (walking cancels follow), J directional goal, T train/Y champion replay/U creature pause/I single step/O reset, 1 normal/2 accelerated/3 rendering-off accelerated, K/L local champion save/load. Player gravity/jump/sprint and world flora remain independent. Render actual bone poses and muscle activation; native bars and host labelled live sensor/region/muscle inspector. Fixed telemetry IDs, background episode events, no genetic payloads. Source-only integration: full javac/native execution, held-out learning improvement, Windows frame rate and real session logs unverified. Current limits: isolated trial uses 3×3 world chunks; no player-creature contact; no real contact sensors yet; sequential bounded ticks on render thread, no standalone headless runner; synchronous terrain meshing, no staged curriculum or full graph visual editor. Build 2 implementation checkpoint, acceptance not yet passed. No external checkout or new downloads.

Added independent Genefall Physics Test configuration (Jolt-only floor, fall, walk, jump, articulated rigid-body hinge and cleanup), plus Genefall Brain Test and original Genefall Test. Restored fruit and average seed count in native title. These tests are authored but not executed in this environment; Windows and learning acceptance remain open.

## Genefall physics import fix

Replaced wildcard Genefall imports in the Jolt adapter with explicit Chunk, Key, V and Face imports; resolves user-reported ambiguity with joltjni.Face. Source inspection only, full compilation remains unverified.

## Playground settings compile fix

Corrected both calls to the local Runnable `update` in PlaygroundSettings.show to `update.run()`. User reported javac cannot find method update(). Both call sites inspected; full module compilation remains unverified.

## Colony cultivation: fewer inference turns, self-correcting jobs

Added literal search, batched ordinary tool calls, hash/count-guarded replace-all, durable mutation checkpoints, compact notebook, planner-selectable max_calls and finish-time compiler repair. Distinguish tool activity and errors in telemetry. Preserve complete conversations and verification results locally. Existing integration guard still defers Java candidates when earlier local Java changes are uncommitted; safe chained integration of ant-owned changes remains outstanding. Regression cases for search, count mismatch, deterministic replacement, fingerprint changes and saved candidate authored in NativeAntTest. Full compilation/live model/Windows runtime not verified here.

## Colony stabilization after actual logs

Initial real paid workers produced zero mutations. Changed working context from latest-result-only to bounded retained conversation turns; added observation deduplication by normalized tool arguments and staged hash, progress watchdog, preloaded evidence, output-limit recovery and narrower actionable job definitions. Added a compiler discovery dropdown with custom choice, replacing the binary auto/manual control. Regression fixtures authored; provider behavior, compile and runtime unverified here. This is a bug fix, not evidence that paid workers now succeed. Existing local history and receipts retained; revised job definitions become eligible again.

## Genefall camera convention and roadmap

User reported reversed controls. Corrected right/left strafe and horizontal mouse turn against JOML's right-handed lookAt (forward +Z means right -X); forward/back and vertical mouse direction already consistent. Shared pure movement helper and regression checks at several headings, normalized diagonals and mouse turn. Refreshed roadmap to distinguish integrated First Steps from open acceptance, prioritize physical interaction/performance before persistent world and ecology. Native execution and new tests not verified here.

## Genefall stabilization — terrain snapshots and exploration controls

Adapted Maritime Age MeshPrep06 owner-snapshot/CPU-worker separation. Live owner pins bounded immutable province records before submitting at most two jobs; worker computes Surface Nets and packs indexed render data, no GL/Jolt or live world access. At most one completed terrain upload/collision installation per frame; obsolete completed jobs discarded, current collision neighborhood prioritized. Planting no longer forces synchronous meshing. Creature growth and champion load wait for cached 3×3 terrain before creating native trial, startup queues automatic specimen as background. F1 releases/recaptures cursor for host inspector; minus/equal change sensitivity, diagnostics show frame time/chunk/job counts. Regression tests for snapshot equivalence after gene pool changes, fixed native action IDs. Limitations: Jolt collision creation and initial trial topology still synchronous; no standalone training worker/contact sensors yet. No real local telemetry available remotely (private policy), no native compilation or measured FPS verified. Source-only checkpoint.

## Second archive: compiler inventory and integration repair

In the supplied logs the revision worker staged Java edits and a test but javac failed because protected credential-named source classes were excluded from the compiler snapshot. Three research reports and one explicit remodel completed; no paid code change applied. Fixed the separate compiler source inventory while preserving sensitive-path model restrictions, added combined working-tree compile plus fingerprint guard for disjoint local Java edits, and made empty-colony reasons visible. Added new actionable board definitions for revision attribution and native error summaries; prior attempts remain preserved. Regression fixture covers the actual credential-class exclusion and disjoint integration. No live inference or full checkout test executed here; success of the next paid run remains unverified.

## Plan-directed development delegation

User clarified ants are development workers and must receive jobs from the committed plans. Linked every active board job to the authoritative Playground plan work-package table. Retired obsolete research and documentation-only assignments from active scheduling, preserving local archives and receipts. Issued five independent actual native capability development packages for Builds 11 (local synthesis), 12 (token and sentence spans), 14 (Boolean query evaluator), 15 (quote anchoring), and 22 (graph traversal), each with bounded source scopes, focused regression source, and guarded compile/application authorization. The two existing code repair jobs and three mechanical checks remain. No arbitrary extra toy features added. These packages are assignments, not implemented or completed milestones. Native board provenance validation added and displayed in receipts; existing job identity remains unchanged by provenance-only metadata. Full compile/runtime/paid execution not verified in this change.

## Genefall random world seed

Launcher Random file and Random folder… reuse FilePond.randomFile's read-only bounded eligible direct-child selection. First use chooses directory; subsequent click reads another eligible file and starts a fresh session-only world, safely waiting for previous native window to close. No dependency downloads, no filenames or bytes in telemetry, fixed random-file/folder actions; folder selection session-local. Selection randomness is external file sampling, not worldgen. Existing FileCreatureTest covers eligible random-file selection. Runtime/IDE compilation unverified.

## Genefall inventory binding and creature management

User explicitly specifies E for inventory. Added E toggle (also Escape in inventory), retained Tab flight and Q seed cycle, modeless Swing seed inventory with Creature Management button, live inspector and grow/follow/train/replay/pause/step/reset/goal/speed/save/load controls. Bounded native command queue confines mutations to game thread. Cursor released while open; world continues running; focus restored on return. Dynamic seed buttons recorded through fixed select operation, fixed management/inventory/back IDs and static button labels. Shovel, material inventory and hotbar remain pending. No runtime or full compilation verification, no local telemetry access. No dependency changes.

## In-flight review and delivery diagnostics

Reviewed current forbanTearny, Genefall, native corpus/Java migration, Overtone, Ganglion, Chatterbox/Oxygen and separate Agora sources/plans. MaritimeAge latest branch lookup failed; pinned prior provenance retained. Prioritize completion and actual applied changes; do not restart paid jobs blindly. Added local candidate/checkout inspection, staged and matching counts, terminal changed paths and authorization/blocked reasons, local Git status count, and a zero-inference exact-code Genefall episode comparison work package. Existing paid job definitions preserved. No new live inference, no full compilation/runtime verification here, current local ant attempts unavailable remotely. New deterministic package is assigned, not yet applied. No Git auto commit/push.

## Genefall Homestead checkpoint

Actual dig/deposit tool uses Maritime Age Brush06 connected traversal (copied) and Ray06 ray-triangle math, authoritative genetic material stock with 512-unit stack views, mouse-wheel selection, E inventory and creature management. Sparse terrain sample overrides are remeshed with revision-stamped immutable snapshots; obsolete worker results rejected, collision and GPU replacement together on owner. Coarse 4 m terrain sample units are conserved as counts, not exact cubic volumes; not yet Maritime Age's fine rhombic construction/bonded movable assemblies. M cycles 1/8/32 brush. Existing trials retain their original terrain until regrown; player sees edited collision. Session only, no actual native test or compile here. Added core conservation/revision regression cases. No dependency change. Fixed telemetry operations, no coordinates or genetic payloads.

## Genefall Homestead — inhabited terrain

Creature Management now releases the trained champion as a real articulated body into the player's Jolt physics system, on dry loaded terrain near the player. It receives neural decisions and muscle forces during the same fixed 60 Hz world steps, including while flying; no periodic episode resets for the inhabitant. The player and inhabitant share terrain collision revisions; dedicated trial physics remains isolated. Recall removes live bones only, preserves training specimen. J directs inhabitant, follow camera and live sensor/brain/muscle inspector prefer live creature. Stream radius adds a bounded 3×3 neighborhood around inhabitant, one live creature at a time; no full ecology yet. Train here queues new isolated trial from current terrain and existing champion, then Train starts learning. Maximum training no longer disables rendering; still bounded sequential training on render thread, not independent worker. No confirmed native runtime, performance or actual learning improvement. Source-only checkpoint, local libraries unchanged. Fixed native release/recall operations; no user data in telemetry.

## Genefall Homestead — orchard cycle

Fruit now collects each contained seed, including duplicates, into counted stock. Founder starts with eight planting seeds; known Keflexes remain in a specimen library for creature development even at zero planting stock. PlantSelected consumes one only on success. Scatter plants where possible and recovers rejected seeds. Tree morphology uses six genetically chosen growth rule families (upright, drooping, spiral, spreading canopy, dense branching, mixed leader/lateral branches), variation in bark/foliage/fruit/size and sequential branch development rather than globally scaled full skeletons. Fruit remains visible and collectible; seed distribution unchanged (target slightly over four). No new assets or dependency downloads. Regression cases authored for fruit counts; source-only, native runtime and full compilation not verified. Known limits: no persistent world save, no automatic germination, no fine rhombic voxel construction, one live creature, no independent training thread, terrain collision/learning validation pending.

## Third archive: recover work instead of paying again

Seven paid jobs blocked, 78 replies, $0.0642640548. Four produced staged code. Reconstructed exact graph traversal sources from supplied successful action records and ran Java 17 compile plus 23 passing standalone checks. Token fixture imports unavailable JUnit; Boolean source uses Java 21 switch patterns; speech test missing. New pinned local recovery instructions restore only matching previously created files. Graph recovery is zero-inference; repair other candidates. Required files/write scopes, automatic verification and close-on-drain correct delivery and X behavior. New colony code full-repo compile/Windows runtime not executed here; graph fixture tested independently. No automatic Git operations.

Homestead final source audit: stable allowlists checked for duplicate entries and missing literal native operation IDs; inventory view, revision record and trial constructors inspected. Train here now targets the ground ten metres ahead rather than the flattest sampled spot, and has its own result telemetry; live creature loss beyond safe vertical bounds retains the training specimen and reports recovery. Shovel mode/material quantity visible in native title. Cached live center for flora rendering. Full compilation, Windows execution and visual/learning acceptance remain unverified.

## Genefall maintenance — reduce hot-loop work and stale jobs

No new gameplay. Reused fixed-size neural buffers and direct weight offsets with the same dense accumulation order; trial sensors/outputs and rest center reused. Kept act() copy semantics for public callers. Added independent reference evaluator parity over recurrent steps and invalid-score rollback; invalid physics episode cannot become champion. Terrain edit snapshots now copy only nine local buckets instead of scanning all world edits; surface queries reuse their column; Surface Nets reuses one eight-sample array; grounded fruit stops redundant integration. Cancel superseded terrain jobs and handle canceled futures, retain revision check. Added snapshot/conservation tests and corrected empty selected material. Native Jolt cleanup/independent training/persistence still outstanding. Full javac, tests and native performance unverified; no measured speedup claimed. No dependency changes.

## Stabilization: exhausted board recovery

User reported only Board exhausted / blocked or unapplied work remains. Confirmed terminal receipts permanently excluded jobs from admission even across Wake. Added once-per-Wake zero-inference retry, explicit bounded Retry unfinished with historical receipt preservation, per-job blocker display, and exact hash-pinned archive recovery fallback for paid creations. No new paid assignments, no automatic paid repeats. Existing supplied archive includes successful create/replace tool_result records for the graph, language, Boolean and speech candidates. Test fixtures authored for recovery with missing saved workspace, duplicate turn_result exclusion, wrong hash rejection and status eligibility. Current Windows receipts not available, exact latest blocker unknown. Full compilation/runtime verification pending.

## Genefall compile hotfix

The allocation reduction in 80f776a hoisted the mesh corner buffer `a` into method scope, conflicting with later local `boolean a` and `V a` declarations. Renamed only the reusable buffer to `cornerDensity`, preserving the allocation optimization and mesh logic. Source inspection confirms the duplicate declarations are removed; full Playground compilation not executed here.

## Genefall interface correction — native inventory and pause menu

User reported unintelligible Swing inventory/creature feed and destructive Escape. Extracted MaritimeGPU HUD shaders, texture/damage renderer, panel, slot and tool-icon drawing plus MaritimeInventory slot reconciliation/stack/cursor/quick-move mechanisms. Actual in-world HUD with 5 tool slots (only shovel and pitchfork populated), 10 supply slots, 30-slot paged inventory, counts, splits, move/swap, shift quick move, Ctrl click selection, independent tool and supply selection. E inventory; Esc pause, back/resume; native close button opens explicit discard screen; host close/restart asks confirmation. Pause stops live physics/learning/ecology, creature management runs only isolated learning. Creature page now shows actual physical poses and muscles, real neural graph activation, sensor and actuator bars, state/progress and staged controls. No save feature added; explicit unsaved warning. Full native launch and compilation unverified. Fine construction, persistence, independent training still open. No dependencies added.

Native UI follow-up: management displays the training specimen even when a separate inhabitant is released, clearly labels actual directional progress; pitchfork requires selected seed supply, inventory selection telemetry fixed. Added Genefall Inventory Test for 45-slot layout, independent tool/supply selection, splitting, place-one, cursor return, tool row restrictions, quick move and authoritative count reconciliation. Tests authored, not executed; no native compilation or visual verification.

## Genefall creature workshop — flat ground and expression

Default World now flat at y=2, no procedural forests or river meshes; existing explicitly planted starter tree remains for fruit and manual planting. Original volumetric generator remains available through explicit World(seed,false) for tests. Distributed raw-byte Keflex expression folds all genome bytes plus raw cyclic stream instead of reading only a short prefix; body count 3–18, genetic branching strategy, varying box dimensions, spacing, density, joint axes and 1–3 tension muscles per joint (first at least two). Collision-free rest placement checks, actual box visualization. Champion format bumped to reject incompatible old anatomy. Fruit uses genetically selected ribbed/tapered mesh, dimensions, segments/lobes and colors; floor corrected for height. Seed combination consumes two seed units, bitwise crossover and mutation via existing pool, mask chosen by caller, cap 512 per call; founder starts with eight. UI pending next commit. Tests authored, not executed, native verification unavailable.

## Fix historical billing lockout

User screenshot showed 7 unknown charges, 0 new thinking workers, 2 mechanically applied files, passing Java audit and graph recovery verifying. Confirmed global unknown==0 gate and permanent interrupted receipts prevented paid development. Recover costs from saved responses, isolate prior unknowns from fresh authorized run allowance, reserve an estimate for new unpriced requests, retain valid replies, and retry interrupted jobs once on positive-budget Wake. Separate visible billing and delivery summaries. Regression fixture covers archived settlement, prior uncertainty and bounded current estimates. No new paid calls or full Windows compile/run verified here. The screenshot does not establish why each old charge was unresolved or whether graph recovery eventually applied.

## Creature workshop UI

Preview uses actual body-face triangles (bones and muscle geometry, excludes world goal), camera-space projection, depth sorting and directional shading. Automatically orbits at ~0.65 rad/s, drag changes yaw/pitch and holds chosen view, Orbit button resumes; left release and focus changes clear drag. Menu redraw ~22 Hz. Native seed crafting screen follows MaritimeGPU.drawCraft three-panel pattern: available inventory and hotbar centered, recipe left, selectable parent A/B and reusable mask roles right, craft one/all. Same parent requires two units; right click clears roles; selections do not reserve/consume until craft. C opens crafting on foot or inventory button works in flight. Seed counts/pool reconcile on successful craft, output selected; 512 per action cap. Actual source, no separate dependency. Tests authored in prior commit; no full compilation, native execution, or verified motion yet.

Workshop expression audit: initial fold alone yielded only two requested bone counts across 32 single-bit variants of the founder in a source-equivalent JavaScript check. Added full-genome odd-weight bit-count developmental locus and independent branch locus; same check now yields 9 distinct requested bone counts and 5 branch strategies. This checks trait arithmetic only, not Java morphology, physics or locomotion. Champion version remains new GFL3; all previous GFL2 weights rejected.

## Brain workshop controller foundation

Added explicit bounded, editable dense-region graph specifications to GenefallBrain.Policy; retains existing genetic default and fixed sensor/recurrent input and muscle output, validates topological order and width/weight budgets. Actual trial can rebuild policy, pause and reset baseline, preserve compatible region/output weight blocks. Custom graph accompanies release, train-here and save/load (GFL4, GFL3 default topology still accepted). Tests authored for graph edits, cycles, weight retention and topology archive. UI next; no native/runtime verification yet.

## Dedicated Brain Management screen

Creature page replaced miniature graph with a brain summary and Brain Management button. Native full-window Ganglion-style workspace: exact Ganglion dark palette, cubic cable and waveform plot drawing adapted from Ganglion.java at 5ce9add, toolbar, library, movable node cards, port wiring, canvas pan/zoom/fit, signal activity tint, selected-node inspector and live output scope. Real Dense nodes can be added/grown/pruned, widths and activation edited, primary and optional secondary inputs rewired to earlier regions. Sensor input and muscle aggregator fixed and previous motor outputs provide one-tick recurrence. Edits pause/rebase learning and preserve compatible weights; run/pause/replay/save/load wired to actual trial. Full graph topology saved (layout positions currently session only); no audio/webcam/function nodes, arbitrary cycles, Conv1D/GRU or full Ganglion engine, no actual native runtime or full compilation verified. Added fixed telemetry IDs only; no graph contents logged. No new dependencies.

## Brain workshop Conv1D

User wants Dense and Conv1D only, no GRU. Added trainable causal three-tap Conv1D over control ticks, shared weights across time, resettable history, output filters and activation. Existing dense and motor output unchanged. Graph grow can mix Dense/Conv1D, palette and inspector reflect types; wiring/prune preserve taps. GFL5 saves taps and reads GFL3/GFL4. Authored temporal/reset tests; not executed. No additional dependencies.

## Body and brain co-evolution

Opt-in Body evolution on Creature Management. After six brain episodes, mutate a Keflex locus, grow a new actual body (counts, dimensions, branching, muscles), resize sensor/muscle interfaces and retain the graph. If interface dimensions match, initialize from compatible champion weights; otherwise initialize genetically. Evaluate four complete candidate episodes on the same fixed terrain/target, compare finite best return against retained parent, accept only improvement or restore parent. Score now uses absolute signed metres, not size-normalized distance, with existing effort and lateral penalties. Parent body+graph+weights retained while candidate is tested; save/release/train-here use accepted champion, not transient candidate. Accepted Keflex joins pool and specimen library without granting planting stock. Native resets and morphology search remain sequential. No guaranteed walking or improvement, no topology matching beyond same dimensions, no multi-generation population or multi-terrain validation. Existing body evolution toggle defaults off. Source-only, tests authored not executed; native physics and compile unverified.

Follow-up: body evolution defaults on for isolated learning specimens, off for released inhabitants, and can be toggled in both Creature Management and Brain Management. Editing resets the brain-episode counter. Source audit checked saved/released champion pairing and Conv1D tap retention on graph edits. No native execution or full compilation verified.

## Morphological inheritance

Added rooted anatomical correspondence (matched parent, attachment direction, joint axis, muscle lever-arm side; one-to-one). Map sensor angle/velocity, stretch and delayed motor channels, compensate reversed hinge-angle axes, preserve internal Dense and Conv1D kernels/biases, transfer corresponding actuator columns; zero unmatched input weights to avoid perturbing inherited behavior. Newly evolved actuator channels retain genetic initialization. Same anatomy preserves every parameter. Candidate trials now inherit across changed interface sizes. Bounded episode and body-attempt history retained for visualization; resume paused learning without discarding candidate. Tests cover identical and changed anatomy and temporal input remap. Anatomical matching is heuristic and not a proof of equivalent locomotion. Native execution/full compile unverified.

## Ant Colony X hotfix

Previous X behavior was still DO_NOTHING_ON_CLOSE and tied disposal to asynchronous drain/readiness. Restore normal immediate Swing disposal, stop timers, signal permanent close without waiting on locks/snapshot, keep non-daemon supervisor alive for in-flight receipts and mark incomplete work interrupted. Cover close-before-start and close-after-start with a zero-inference lifecycle fixture. Source inspection performed; full Windows GUI and regression execution not verified here.

## Evolution history screen

Creature Management now opens Evolution history: accepted specimen vs active candidate, body sizes and inherited muscles/weights, latest 96 real episode returns with invalid trials marked, latest five body experiment outcomes from bounded 32-attempt history, run/pause, speed and body toggle. Isolated training continues on this screen; Escape returns to creature management. Histories are session-local; no new files/dependencies. Native compilation and display unverified. No claimed evolutionary improvement without actual trials.

## Genefall random graph, graph growth/pruning, and signal field

Explicit user request: prominent Random Graph (fresh 256-byte Keflex per action, adjustable 1–24 nodes), Grow Graph (+3 Dense/Conv1D), Prune Graph (selected processing region or weakest by current RMS, no selection required), retain Genetic reset. Existing add Dense/Conv1D uses fresh draw source. All graph operations validate and affect actual controller; automatic anatomy candidate is canceled before a deliberate topology replacement. Prune reconnects dependent primary paths and remaps surviving output weights; new output contributions initialized to zero for preserving edits. Random creature button creates fresh Keflex, grows specimen, registers successful specimen in pool/library without inventing planting seeds; no inventory prerequisite. Explicit random operations are the exception to genome-derived entropy. Aura rendered behind all cables/cards with radial gradients, 100x prior gain and 50x prior 12-pixel padding; display alpha clamps, radius scales with graph zoom. Added focused graph/prune/specimen tests. Native compilation, appearance and actual test execution unverified. No new dependencies. Fixed telemetry IDs for random creature/graph/growth/prune/graph-size/genetic reset, no contents logged.

## Explicit physical neural graph (controller checkpoint)

User requires multiple independent sensor and muscle blocks and visible joints. Added explicit DAG engine: sensor/muscle blocks partition actual physical channels automatically, Dense/causal Conv1D with explicit cables, disconnected output zero, analog direct motor clamp, no hidden aggregate output in new specimens. Supports 128 total nodes, 100k trainable weights, cycle validation, transfer of matching input weights, GFL6 archive; legacy graphs still load. Actual Jolt hinges now represented as explicit anatomical Joint records, rendered cyan with hinge axes; signed angular rate and anchor velocity; unilateral signal-proportional active tension plus passive elasticity, no motor driving hinges. UI adaptation next. Source only, no full compilation/native physics verification.

## Explicit block workspace and Ganglion aura

Native node library now supports click-to-place or drag/drop Dense, Conv1D, Sensor and Muscle blocks, independent placement order and actual cable routing with cycle validation. Real automatically partitioned anatomical channels shown in inspector; output blocks accept up to two inputs and directly clamp signal to analog muscle activation. Delete/prune disconnects affected paths; clear either wire. Random/genetic graph defaults to two sensor and two muscle blocks; Grow Graph adds processing blocks. Legacy champions remain playable and inspectable; explicit Random Graph replacement intentionally starts fresh. Copied Ganglion SignalAura.java and adapted bounded heatmap resolution, published copies for changing physical tensors, 40 dB exposure sensitivity and wide radii. Tests authored for direct multiple I/O routing, disconnected motors, reverse node ordering, cycle rejection, continuous tension and archive. Limits 128 blocks/100k weights, 2 incoming cables per block, no instantaneous cycles, no full Ganglion engine port; native runtime/compilation unverified. No dependency changes. Telemetry fixed action IDs only.

Follow-up graph routing: both primary and secondary cables into a muscle block contribute an equal mean of their per-channel signals, rather than a long primary vector hiding the second cable. Deliberately connected new input weights retain genetic initialization; only unmatched anatomical inheritance inputs are zeroed. Fixed placement outcome telemetry. Added mixing regression. GitHub network unavailable in local container (DNS); full repository build and native play still unverified.

## Persistent colony phase 1

User approved redesign away from disposable jobs, immutable HEAD-only snapshots and inference-centric worker slots. Implemented persistent receipt pointers, checkpoint restoration, bounded work slices that yield on progress, wake resumes unfinished objectives, live scoped source capture, file-level conflict guards, separate inference slot admission, targeted compilation of independent additions, and host-managed exact replacement preconditions. Existing delivered graph/language sources no longer trigger regeneration. Regression fixture covers continuation, working memory, uncommitted source visibility and conflicts. Remaining: stronger semantic refactoring, dependency repair work generation, persistent full-build diagnostics, recovery of old receipts without checkpoints and real Windows end-to-end acceptance. Source changes/test fixtures authored; no paid run or full checkout compilation performed here.

## Ganglion graph routing foundation

Explicit graphs now accept any number of distinct incoming cables within graph/weight/channel budgets. Ordered input concatenation for Dense/Conv1D, mean of all motor input streams. Each cable may be immediate or one-control-tick delayed; immediate subgraph must remain acyclic, delayed self and feedback connections supported without GRU. Snapshot all outputs after evaluation, reset history on episode reset. Parameter transfer matches cable source and delay even across input reorder. GFL7 persists extra cables, still reads GFL3–6. UI integration follows. No new dependencies, native compilation unverified.

## Ganglion multi-cable editor

Drag from output to top input port to append live cable, lower gold port for delayed cable (including self feedback); dashed gold feedback edges, no fixed two-input limit. Paginated inspector lists input sources and per-cable delete, no silent replacement. Grow appends to motor input; prune and activation/width edits preserve all other cables. Added regression tests for three inputs, recurrent feedback/reset, parameter reorder and archive. Legacy fixed controller still inspectable and Random Graph upgrades it. Full build/native tests unverified.

Ganglion generation/layout: Random Graph connects every leaf to a muscle block, so no generated processing region or sensor is structurally orphaned. Reachability indicators flag intentionally disconnected branches, inspector explains them. Auto Arrange uses instantaneous graph depth, with sinks rightmost, delayed edges excluded from layout dependency; Fit preserves manual positions. Added generation and depth regression cases. Structural connectivity does not guarantee useful movement. Tests authored, not executed; native compilation remains unverified.

## External Ganglion controller

Creature Management now offers Connect/Disconnect Ganglion as primary brain action; original local graph editor remains explicitly legacy. Separate Ganglion repo owns actual neural graph, uses Body Sensors/Muscle Output blocks and Body graph preset. Genefall specimen sends actual sensor vectors via background BodyIpc client and applies continuous returned muscle outputs; no filesystem operations in simulation callbacks. External mode runs real time, disables local body/brain evolution, supports transfer to released inhabitant and recall using new session, disconnect relaxes active muscle signals. Save external graph in Ganglion. Only one active body per IPC root, no external fitness/episode protocol or synced morphology evolution yet. Both repos must be updated/run separately. Fixed connect/disconnect telemetry action IDs; no payloads logged. Tests authored, full native build and cross-app run unverified. No new dependencies.

## Stabilization — File Byte Explorer responsiveness

At baseline 89ffc5579bc8044f9f05698550c9ecdeb6d410e3, disk reads ran in SwingWorker but full-file histogram construction still ran in the EDT completion callback; slider changes also repeatedly formatted the hex window, including intermediate installation events and unchanged ranges. Move the full histogram into the same background file-load snapshot, suppress intermediate install events, coalesce slider drag refreshes to a 60 ms interval and refresh immediately on release; cache the rendered range until data or bounds change. Closed windows ignore late load completions. Existing stable file-bytes registration, Open file/Sample action labels, Swing input telemetry and structured file-read error reporting are unchanged; no new data collection or dependencies. Added FileByteExplorerSnapshotTest (standalone main toys.FileByteExplorerSnapshotTest) for exact byte/count correspondence and empty files. Source and fixture committed; full Java compilation, test execution, EDT interaction timing and Windows UI remain unverified because the execution container cannot clone GitHub. No claim of measured responsiveness improvement. Existing ByteMaterial capability and all ant assignment scopes remain untouched.


## Discovery wave — 24 independently runnable toys

Explicit user feedback redirects the colony from repeated polish to new playable toys. Supervisor commits pinned model/Step/Reset fixtures, fixed telemetry registrations, and a discovery list in the existing Playground grid; missing classes do not appear. Each ant owns one Java source. Actual delivery, local test execution and visual experience remain pending. No budget changes or new launcher.


## Keflex Atlas — first playable workspace

User requested Overtone-style exploration of Keflex interpretations; the stated count was illustrative, not an acceptance target. Added a native visual workspace with tab docking, explicit split controls, one shared specimen/offset, pinned comparisons, text ingestion and 36 lenses spanning bit/byte layouts, numeric decoding, distributions, paths, signal analysis, language vectors and native anatomy. Reuses KeflexBits, NativeKeflex.vector and FileCreature.grow; new transforms are not claimed to be original Keflex methods. Existing launcher plus IDEA run configuration. Bounded file IO runs in a SwingWorker. Visual calculation is synchronous and bounded; persistence of layout, full source routing, legacy graph/material interpreters and drag preview are follow-ups, not implemented. Fixed local-only telemetry IDs and bounded failure reporting. Regression fixture authored; compilation, actual telemetry session and Windows interaction not executed in this connector-only authoring operation. No ant-board changes, dependencies, paid requests or archive changes.


## Keflex Atlas — live routing and visual cultivation

User requested more development and prettier UI. Output of any lens now becomes a selectable input for other panes through explicit scalar-y Float64 LE, normalized byte or RGB encodings. DAG routes update upstream first; cycle rejected, closed upstream falls back to shared source. Pin freezes effective input, export creates new .bin, promote replaces shared specimen. Add byte step and opt-in sweep; gradients, numeric scales, hover values, aspect-correct geometry and zoom. Fixed privacy-preserving telemetry IDs. Added AtlasMaterialTest; connector-only source authoring, full compilation and Windows interaction unverified (container cannot resolve GitHub). Persistence and drag preview remain follow-ups. No ant-board changes or new dependencies.


## Keflex Atlas — workspace memory and docking preview

Persist layout only at user-home .forbantearny/atlas-layout.json using temp + replace; restore tab/split tree, proportions, IDs, encoding and acyclic source links. No specimen bytes, file paths, text or pinned state persisted; reopen with built-in material. Invalid or missing layout falls back to default; explicit Save layout plus save on normal close. Dragging tabs displays a translucent actual target rectangle. Registered fixed layout error/operation IDs. Source reviewed; compilation and interactive layout roundtrip remain unverified in this environment. No new dependencies.


## Keflex Atlas — independent specimens and clocked interpretation

User requested continued development. Added three banks with explicit B/C file loads, per-pane offset/count/text controls, clocked links including self, synchronous snapshot-before-update delay step, opt-in feedback timer and reset to selected bank. Immediate cycles remain rejected; delayed edges cut the immediate dependency graph. On invalid upstream delay output retain previous buffer. Closing source disconnects its consumers. Saved layouts remain backward compatible; restore routing and numeric settings, not private material/text or clock state. Added nine lenses (including native vector scatter and explicitly new tiny dense function), exact byte and XY encodings, safer scalar plotting for large IEEE values. Fixed telemetry action IDs; no paid inference/dependencies. Authored focused regression fixture for encoding and numerical lenses; no local full build or Windows test available (GitHub DNS unavailable in execution container).


## Keflex Atlas — editable outputs and feedback verification

Draw mode clones the current line or scalar grid as an editable specimen output; left paint/high, right erase/low for grids; interpolate line strokes and rasterize grid paths. Release updates connected lenses; edit remains fixed until Draw off or source/parameter changes. No edited material persisted automatically. Factored simultaneous delay snapshot capture into AtlasFeedback; retained failed targets and copied snapshot arrays. AtlasDrawing/AtlasFeedback and AtlasInteractionTest compiled with local JDK 21 `javac --release 17` and test passed (two-way delay swap, failed target retention, reversed line stroke, diagonal grid stroke, extreme midpoint). Full repository/UI compilation, visual interaction and telemetry session unverified. No new dependencies or paid calls.


## Keflex Atlas — launch compilation fix

User reported show-method bug. JPanel inherits instance Component.show(), so static KeflexAtlas.show() is illegal. Renamed static entry point to openWindow and updated standalone main and Playground method reference together. Reproduced original diagnostic with javac --release 17 on a minimal JPanel subclass; renamed entry point and Runnable/SwingUtilities method references compiled successfully. Full repository build and Windows launch not executed. No telemetry behavior changes.


## Keflex Atlas — Overtone workspace polish

Compared actual Overtone Chrome/Overtone source and FileCreaturePlayground. Replaced generic header and wrapping rows with local midnight chrome, serif heading and mark, compact grouped scrollable command dock, searchable lens chooser, drag-to-create palette, tab insertion/reordering and edge dock previews, flat tabs and subtle split dividers. Narrow windows keep commands reachable. Retain Settings and explicit telemetry registration; use existing atlas-add/dock/close and command operation IDs. Source authored and inspected; full compilation/interactive Windows appearance not verified. No new dependencies or shared UI defaults changed.


## Keflex Atlas — living anatomy

Replaced static tree chart for anatomy with dedicated native FileCreature.Motion canvas, textured water, gradient tissue, energy pulses, selected-organ arcs, pan/zoom/fit and pause. Inspect selected organ and hatch one-bit pinned sibling without modifying original bytes. Explicit sound shares PondAudio and closes with window; capture current pose to route/export as an XY/scalar output, reconnect via Live input. Visual motion is separate from feedback clock; standard output is rest pose, captured output freezes. Fixed telemetry IDs and canvas actions, no content logging, no new dependencies. Source authored; full app compile, interactive visuals and real audio device remain unverified.


## Keflex Atlas — two-input processors

Added AtlasMix core and per-lens Mix controls with independent live secondary input, byte mix/threshold, saturating gain, output byte length, eight binary operations plus single-input mode. Immediate cycle checks traverse both live edges; delayed primary remains a clock boundary. Mixer configuration and second source IDs persist with backward-compatible layout. Closing source falls back to bank. Authored AtlasMixTest for arithmetic, wrap, masks, interleaving, gain and graph reachability. Full compile and Windows interaction unverified; no new dependencies or paid calls.


## Keflex Atlas — material discovery and living variants

Added explicit-folder random file discovery via FilePond.randomFile/read in SwingWorker, reading only the bounded circular region. Anatomy Variants menu supports same-material siblings at another byte, exact offsets, expressed-region mutation, ingestion from banks or lens outputs, crossbreeding with other visible anatomy panes using shared GenomeMaskBlend, and publishing expressed material into any bank. Each child is a new pinned pane; parent is unchanged. Captured inspector offset now stays consistent when source changes; paused anatomy remains paused on new material. Added AtlasVariantsTest for circular region and non-destructive mutations. No new dependencies; full application compilation and Windows UI remain unverified. Fixed operation IDs, no paths or material logged.


## Keflex Atlas — visual history and live view controls

Added AtlasTrace bounded distinct-frame snapshots (64 maximum) captured at interpretation changes, not repaint; frame or center trails, decay, sensitivity, four palettes, fit/locked range, middle/shift drag pan and wheel zoom, nonmodal visual control panel. Trace samples are session-local, settings persist. Independent sweep and feedback intervals and sweep stride. Geometry history uses common bounds, not independently fitted frames. Display controls do not change encoded material. Added AtlasTraceTest for deduplication, copy, cap, decay and overflow-safe center. Full application compile, UI and telemetry session remain unverified. No new dependencies.


## Full Overtone application import
Explicit user request: move actual Overtone into Playground, not recreate its features. Imported 80367e351626fe4e41db09db2df488e3082afa60 (nine source and five test classes, README/design) after checking upstream blob identities. Existing grid and isolated Java 17 cache/launcher extended; no sibling source, merged libraries, Python or downloads required. Preserve existing ~/.overtone/workspace.xml and original repository. Added shared Overtone window/input and fixed processor add/dock/close/source and launch operation IDs, without payloads. Detailed mixer/Sidewinder action telemetry and real session checks outstanding. Added synthetic no-lib source/launch/cache fixture; original tests retained. Source-only checkpoint: compile and Windows/audio/runtime tests not executed here. No ant board or budget changes.


## Keflex Atlas — time as routable material

Added AtlasHistory with separate 2–64 distinct compatible frame recording, shape-change reset, mean, first difference between distinct frames (not physical derivative), bounding-box center history, complete recent-frame waterfall and per-value range. Output modes affect live routes, secondary mix inputs, delayed capture, material promotion and export consistently. Nonmodal actual-output inspector displays the selected numerical output and encoded size; separate history settings and reset. Configuration persists but material/history does not. New fixed telemetry IDs. Added AtlasHistoryTest for shape resets, distinct frames, output math, bounded waterfall and source preservation. Full application compilation and Windows behavior remain unverified; no new dependencies.


## Overtone automatic workspace persistence
User explicitly requires workspace retained between runs. Original implementation saved only on WINDOW_CLOSING; now checkpoint configuration after layout and every 1.5 seconds only when changed, plus final normal-close save. Restore divider ratios after layout; keep existing user-home XML and backup unreadable workspace before replacing it. Monitoring stays off at startup. Local bounded metadata writes, no polling success telemetry; fixed save/restore error IDs. Extended original WorkspacePersistenceTest for live edits, unchanged checkpoints and tab removal round trip. No new dependencies, no ant changes. Compile/runtime and actual Windows audio/session verification outstanding.


## Keflex Atlas — spatial instruments

Added four deterministic native lenses: 3D cumulative walk, spatial point constellation, square height field and cubic voxel density. AtlasSpatial generates explicit interleaved XYZ or row-major heights/density; normal output encoding, history, mixer, export and feedback routes use these numeric arrays. Dedicated CPU/Swing orthographic canvas with depth-sorted geometry, glow, orbit, pan, zoom, fit, point inspection, wireframe, volume density threshold and depth slice. Camera and filter settings are display-only and persisted with layout. Fixed atlas-space-settings, existing fit and deliberate canvas telemetry; no source values logged. Added AtlasSpatialTest for decoding, shape bounds, rotation norm and lens integration. Full app build and Windows visuals not executed; no new dependencies or inference.


## Keflex Atlas — sculptable spatial material

Added AtlasSculpt local editor with bounded 24-stroke undo/redo and source isolation. Spatial walk/cloud points can move in the camera plane using inverse rotation with fixed editing bounds. Terrain raise/lower brush uses radial falloff; voxel slice inset permits painting empty cells and erasing occupied cells at an explicit layer. Clear field and density/brush controls; alternate gestures preserve camera manipulation. Sculpt mode freezes source, commits edited numeric output to history/routing on stroke completion, and reconnects when disabled. Edits remain session-local unless exported. Fixed sculpt operation IDs and existing canvas input telemetry. Added AtlasSculptTest for coordinate movement, history, source isolation, terrain and voxel math; full desktop compilation/interactive behavior unverified. No dependencies added.


## Keflex Atlas — Cabinet and Prism

User approved macro view: stop growing the lens list and emphasize experiences. Added bounded immutable local AtlasCabinet with explicit keep, named specimens and offsets, parent IDs for actual reopened material lineage, atomic saves, malformed-file read-only handling, local export and leaf removal. Default Prism is a dedicated four-manifestation view using existing native models (creature, 3D path, RGB, byte waveform), synchronized byte controls, organ source-byte selection, direct bit mutation and sound. Existing Laboratory remains switchable with original layout. Cabinet can keep encoded lens output but full editable view/geometry state not yet retained. Fixed telemetry IDs and added AtlasCabinetTest; full app build, Windows appearance, telemetry session unverified. No new dependencies or paid requests.


## Keflex Atlas — Expedition

Added dedicated Expedition experience with six actual native interpretation previews, including interactive spatial walk and terrain. Samples bounded circular byte regions from current material, selected Cabinet specimen, or an explicitly chosen local folder (existing FilePond reader). Optional single-bit neighbor mutations, seeded sampling, actual distinct byte/entropy descriptions; no claim of aesthetic ranking. Explore or opt-in 5-second Wander; hold individual cards, one-click keep exact region and known lineage, open in Prism. Worker cancellation on leaving/closing and timer stops when hidden. No automatic file scan, network, inference, or persistence of unkept discoveries. Added AtlasExpeditionTest; fixed deliberate/automated telemetry IDs. Full application compilation/desktop verification outstanding.


## Playground — portable material shelf

Added explicit non-consuming local MaterialShelf: bounded immutable bytes/name/origin/offset, SHA-256 identity over exact bytes+offset, verified read, atomic single-slot replacement. Separate from queue IPC because several instruments may revisit the same value. Atlas shares current/Cabinet/output/discovery and receives in Prism; File Creature hatches the selected circular region and shares a selected genome; File Byte Explorer opens shared bytes at the recorded offset and publishes its visible byte window. No automatic publication, network, or source path telemetry. Shelf persists locally across JVM launches, replaces one slot on explicit publish; Cabinet remains the collection. Added MaterialShelfTest and fixed read/publish operation IDs. Full app builds/runtime remain unverified. Other imported applications not yet connected.


## Macro review and documentation expansion (2026-12-07)

Status: documentation only. Source review pinned to main 9d13620359a441800117d2f09fef8153f018556c; colony management report dated 21:21:56 UTC (older source). Added DOCUMENTATION, ARCHITECTURE, DEVELOPMENT-GUIDE, IMPROVEMENT-ROADMAP (M01–M14), RUNTIME-LIFECYCLE, MATERIAL-EXCHANGE and COLONY-DELIVERY pages. Updated existing plans and policy references; corrected outdated tracked-telemetry language. Documented source-level Cabinet stale-writer risk, hidden Atlas computation, NativeToy busy/drop/cancellation behavior, integrated cache and diagnostics, historical colony blocked fanout, and Ganglion repair/optimization opportunities. No implementation, compilation, paid requests, job-board changes, archive numbering, deployment or local-state changes in this slice. Next direct work: M01 and M02, coordinate M03/M07; check current source and preserve parallel development.


Documentation follow-up: added ATLAS-GUIDE and INSTRUMENT-GUIDE and indexed them. Concurrent Ganglion commit cefd30f9 added stochastic graph rewiring and Conv2D surfaces; reconciled M08 to IN PROGRESS and updated instrument guide. No code changes by this documentation workstream, no tests executed.


## Overtone — material exchange

Added explicit shelf sonification and validated WAV import, plus selected-source/mix PCM16 WAV publication. Raw byte mapping starts at saved offset; 8/24/48 kHz, 480k sample cap. WAV source cached by identity in local Overtone directory so persistent workspace points to a stable asset, not mutable shelf. Reads/writes on SwingWorker; existing read/publish telemetry, no automatic export or monitor playback. Shared source list updated with two canonical dependencies and integration fixture extended. Added MaterialAudioTest. Full application and Windows audio verification outstanding. Ganglion/Maritime conversions not yet implemented.



## Current architecture: native Overtone and Ganglion
User explicitly rejected the runtime compiler / child JVM integration for Overtone and Ganglion. The complete existing Java source moved to `java/src/overtone` and `java/src/ganglion` and the original regression fixtures to matching `java/tests` packages. The ordinary Playground module compiles them; tiles directly invoke public openWindow() methods in the same JVM, no reflection, classloader, source discovery, separate JDK, child compiler, cache or sibling checkout. The old source directories and child enum entries are removed. Shared material shelf, neural/PCM/IPC capabilities and telemetry are ordinary imports; no manual dependency lists. Existing Overtone user-home workspace and Ganglion recovery/preferences retain their paths; Ganglion discovers the actual Playground root for optional existing Python-backed nodes. Each native app has one live window, independent close, and uses the common Swing theme without resetting other windows' global defaults. Overtone original dark custom painting remains; appearance under Nimbus needs visual verification. Ganglion window ID now resolves to ganglion; shared error diagnostics recognize both packages. Maritime Age and Chatterbox retain their current child launchers for now (not converted in this change). NativeApplicationTest references both actual native entry points and same classloader; original regression fixtures relocated. Compilation, Windows audio, and GUI lifecycle tests not executed in this environment.

## Native Maritime Age (current implementation)
User requested the same ordinary-module integration as Overtone and Ganglion. All 40 Java sources and 31 regression fixtures moved from applications/MaritimeAge into java/src/maritime and java/tests/maritime; the old source directories are removed and the provenance marker is retained. The existing Playground tile directly calls maritime.MaritimeGPU.openWindow(JFrame), with the standard IDEA classpath and local lib JARs. No runtime compiler, separate JDK, child JVM, cache, source linking or downloads. A dedicated native game thread owns GLFW/GL, never blocks the Swing event thread; existing world chooser and filesystem survey are retained. Existing LOCALAPPDATA/MaritimeAge/habitation (or existing override) world metadata, locks, save slots and sources remain unchanged. World selection refreshes Build03 paths and catalogue/cache and per-world audio/control/region settings paths; interrupted geology tasks drain before the next world can start. Shared NativeGraphics ownership prevents Maritime and Genefall running simultaneously because GLFW is process-global; shared JoltRuntime loads local 8.0.0 ReleaseSp native library and registers the factory once per JVM. Each game still owns its own physics systems. No new libraries. Existing legacy prototype no longer exits the entire JVM on window close. Native input/focus, launch and close-save telemetry uses existing local-only IDs and added fixed error IDs; no coordinates or source paths in telemetry. More granular gameplay action attribution remains outstanding. NativeApplicationTest and NativeGraphicsTest cover direct classloader wiring and exclusive ownership; Windows graphics, repeated world switching and actual saves remain unverified, as does whole-module compilation (execution environment cannot resolve GitHub and lacks merged local lib). Chatterbox alone retains the prior isolated launcher. No board or budget changes.


## Builder B01 — compiler and live trace, initial slice (2026-12-08)

Implemented direct supervisor work, no ant jobs. Native Playground tile, editable Java example, installed JDK compiler, fresh build directories and last-good run, child JVM, port/edge aggregation over token-qualified stdout and bounded receiver/log; real produced/sent/accepted/failed/idle counters, glow and cancel. Runtime trace is ephemeral and separate from usage telemetry. BuilderSmoke authored. Verification: reconstructed the six exact committed backend/test source blobs locally, matched their Git blob SHA values against b499115, compiled with JDK 21 javac --release 17 and ran BuilderSmoke successfully with LC_ALL=C.UTF-8. Initial execution in the container's non-Unicode locale failed to create the Unicode temporary directory; UTF-8 locale rerun passed, including actual independent child compilation/execution, malformed source preservation, 100,000-event aggregation, idle/failure/fan-out, wrong-token rejection and cancellation. Full Playground compilation, Swing viewer and Windows UI remain unverified. B01 remains partial: structured diagnostic/source mapping, build cache/retention, explicit JDK selection, high-rate/disconnect and instrumentation-off benchmarks, actual GUI checks, improved launch and exit diagnostics. No paid calls, no changes to ant board.


### B01 second increment — compiler diagnostics, cache and port inspection

Added exact source/classpath content fingerprints, matching local java/javac selection, last-successful-build reuse, stale dependency detection at launch, parsed javac line/column diagnostics and editor navigation, separate build/run controls, tracing opt-out, discovered-port table with counts and approximate inter-snapshot rates, click-to-inspect on the example graph, frozen display without pausing child computation, and history eviction counters. Runtime traces still use a session-token-qualified stdout stream; fixed graph layout remains a demonstration. Cache is in-session only; old build directory retention and dependency snapshot isolation remain open. `B01Checks` tests fingerprinting and javac diagnostic parsing; exact test execution evidence to be recorded separately. Extended `BuilderSmoke` checks reuse and structured diagnostics; not yet run against this revision. Full GUI and Windows testing remain open. No ants or paid calls.

Verification supplement: Linux JDK 21, javac --release 17: B01Checks passed against exact Git-blob-matched BuildFingerprint, CompilerDiagnostics and test source from 1631933. Exact JavaBuild source (blob d5cea48) was also compiled and passed a local explicit-JDK integration fixture: actual compilation, same-input reuse, child output, malformed-source diagnostics, preserved prior output, stale dependency rejection and changed-dependency rebuild. That fixture used a local minimal CompilerDiscovery substitute (valid check and test JDK), not the full Playground; committed as LocalBuildCheck with Windows executable suffix handling, also added to B01Checks. The Windows-adjusted test variants, extended BuilderSmoke, actual GUI and whole-project compilation are not yet verified. No claims of dependency pinning or production overhead measurement.


## Builder B02 / B03 — first visual design slice (2026-12-08)

Implemented immutable typed project, stable IDs, bounded undo/redo, versioned local JSON and atomic save, validation (types, single input, acyclic graph, required input before build), deterministic direct Java generator with Swing listener methods and real NativeTones.mix output. Existing Builder now defaults to design mode with palette, drag/drop, layout canvas, move/resize, property edits, wiring view and independent port/edge activity from the compiled child. Trace example remains separately available. Generated Java is read-only in design mode; last-good build is only runnable against the matching visual design. Added ProjectDesignTest for persistence, validation, generation, compile and optional GUI trace smoke. Source committed; tests not executed in this increment. Full B02/B03 acceptance remains open: project directory and handwritten-source ownership, source maps beyond line navigation, crash recovery, responsive containers, selection/grouping, richer palette and Windows UI validation. No ants, new dependencies or paid calls.

Visual slice follow-up: clear stale trace observations when a design changes, keep compiled and preview z-order aligned, add project rename and selection telemetry, give the layout more room with a collapsible source pane. Not yet runtime-tested.

Verification supplement: reconstructed BuilderProject (blob 53825242) and ProjectHistory (5e9f1dcf) exactly in local container, checked Git hashes against 8fa8848, compiled with javac --release 17 and ran a focused model fixture successfully: sample completeness, rename/move identity, undo/redo, type mismatch, duplicate incoming connection, missing required input, cycle rejection and cascading connection removal. ProjectDesignTest, persistence/generator/GUI integration and full module compilation remain unexecuted; direct GitHub retrieval from the local container failed DNS. No claim that the visual editor or generated application has run yet.


### Builder B02/B03 next increment — project folders and reusable fragments

Added button, constant, clock, offset and explicit handwritten Java transform capabilities; timer stops on close. Layout marquee and Shift selection, wiring Shift selection, duplicate/save/insert fragment with internal wiring and fresh IDs, bulk delete. Fragments are expanded copies, not yet nested live module instances. ProjectFolder separates design/generated/src/resources/tests/build, guards generated source by content hash, compiles handwritten source alongside generated code, rejects symlinks and collisions; no automatic execution on open. Custom node requires real UserFunctions.transform implementation, no stub. Project-folder runs rebuild from current source rather than launch a stale last build. No assets copied or resource classpath support yet. Existing JSON design files retained. Source changes committed; new integration tests authored, not executed yet. Full B02/B03/B06 acceptance still open. No ant work.

Follow-up: multiselect group movement uses one clamped translation and one undo gesture; keyboard undo/redo/duplicate/delete avoid text fields. Added independent Builder CI workflow compiling real Builder sources and NativeTones via sourcepath, running existing backend/design/project tests, and virtual-display child test if available. CI results not yet observed; local container cannot resolve GitHub. No full Playground or Windows verification.


### Builder capability registry slice

Previous f2647d1 CI run 48220999139 succeeded: actual Builder sources compiled, all five regression mains passed; ProjectDesignTest passed under Xvfb with generated Swing child and trace. New searchable curated capability cards, real NativeKeflex ingest/draw, PCM RMS and NativeSignal pitch nodes. Pitch/RMS run on EDT on bounded demo inputs; heavier work needs worker scheduling. CapabilityRegistryTest added. New revision not yet verified. No ants.


Module slice: persisted nested organizational groups, group/ungroup with undo, copied group IDs and crossing-edge boundary trace registrations; Modules view exposes independent boundary counts/glow and navigation to constituent nodes. Groups are not yet standalone encapsulated reusable modules with user-named public ports; internal Java stays direct. ModuleTest added to CI including virtual display trace check. New revision unverified at authoring; Windows UI not tested. No ants.

CI 48221795745 failed because the focused compile omitted NativeKeflex (referenced by generated Java rather than by the generator's own imports). Added explicit NativeKeflex source to the CI compile and conditional generated import. Await new run before claiming verification.


### Builder B04 — function laboratory, initial slice

Previous corrected revision 840648d, workflow 48222038779, completed successfully. Added ExperimentCatalog, ExperimentOperations, ExperimentSession and ExperimentPanel: nine curated real native function/class recipes, explicit field descriptions, isolated compiled harness, persistent state per child, reset/cancel, bounded input/output and response timeout, result text/plot and measured operation duration. No device, file ingestion, network or inference side effects. Palette Experiment opens the bench, selecting a matching recipe where available. Added ExperimentTest to CI for actual child invocation, state persistence, reset, all recipes and invalid input. No arbitrary reflection, saved fixtures, general object inspector or full class inventory yet. New revision not yet verified. No ants.

Added explicit local experiment fixtures (up to 32 calls from a fresh state), recording entered values and actual results/errors without timings; replay in fresh compiled child and report first differing step. No automatic persistence/upload, save refuses overwrite; history beyond cap cannot be exported as complete. Replay uses exact JSON value equality (not tolerance); native numerical changes may legitimately fail. Added round-trip and replay tests. New revision unverified at authoring.


### Builder B05 timing and wiring lenses

Prior fixture revision f78cfef passed Builder workflow 48429780031. Added actual generated per-node completion durations (inclusive of synchronous downstream calls; completion includes failed attempts, not just success), trace timing counters, graph completion nodepoints, last/max duration columns, bounded immutable activity-history capture and replay/step/scrub in the existing graph and port table. Replay uses receiver observation timestamps, not individual event or exact causal ordering; prior evictions and gaps shown, no payloads, does not suspend execution. Added numeric/PCM/clock-descendant/interaction-descendant/state/presentation graph lenses over existing typed links, adjustable afterglow. Lenses filter visibility, do not introduce new scheduler semantics. New TracePlaybackTest added. Full asynchronous scheduling, value sampling, intent layer and Windows interaction verification remain open. Latest revision not yet verified at authoring; no ants.


### B05 bounded scheduling increment

Previous 4aa90b9 Builder CI 48433088685 completed successfully. Added per-node bounded serial FIFO DispatchQueue, two shared daemon worker threads in generated application, explicit numeric Worker and Delay nodes, off-EDT oscillator/Keflex/PCM/custom operations and queued EDT presentation updates. Drop-newest overload; separate queued, dropped, processed and queue-wait timing ports; group input boundary traces moved to actual processing. Delay is minimum per dequeue, serial, not hard real time. Queue capacity 16 (delay 8); one scheduled task per mailbox, in-flight work may complete on close but further publication suppressed; queues close and workers interrupt on window close. Instantaneous cycles still rejected, including delayed feedback until multi-input/clock feedback semantics are designed. SchedulingTest covers FIFO/overflow/close, trace metrics, real generated child delay and UI acceptance under virtual display. New revision unverified at authoring. Windows and audio real-time verification pending. No ants.


### B07 first native graphics slice

Previous c5295ec Builder workflow 48434824914 passed, including scheduling tests and generated delayed Swing child. Added shared SceneMesh (colored cube) and NativeScene real GLFW/OpenGL 3.3 lifecycle using shared NativeGraphics ownership and shader approach from Maritime GraphicsTest; new native scene palette node and 3D example. Generated child uses GLFW on main thread and Swing controls on EDT; volatile input angular velocity in mrad/s, output rendered frame count, independent update/draw/swap timing ports (CPU submission, not GPU timing), close either window to end both. Existing local LWJGL/JOML classpath and matching native jars required; NativeClasspath rejects missing or ambiguous jars, no downloads. One scene per design, separate GLFW window not embedded. No Jolt, camera controls, world generation or existing Maritime renderer extraction yet. GraphicsDesignTest covers headless model/generator/mesh contracts; optional -Dbuilder.native.test=true enables compiled child test with actual installed libraries and display, not available in focused CI. Native source compilation and Windows driver execution unverified at authoring; no ants.

Native lifecycle follow-up: generated shutdown is idempotent and explicitly invoked on EDT before closing the trace when GLFW returns; does not depend on deferred WINDOW_CLOSED ordering. GL cleanup nests finally blocks so window destruction/termination still occur after a cleanup exception. Native runtime remains unverified.


### User-directed Builder UX correction

User screenshot and feedback: fixed-grid graph clipped, oversized button rows, unreadable Nimbus tabs, dominant empty trace table, unclear port interactions; explicitly wants Ganglion-like workspace. Replaced fixed graph with free-positioned camera canvas, fit, cursor-centered wheel zoom, middle/empty-space pan, Shift click/marquee, drag node groups, drag output to input (also click-click), pending cable and cancellation, full curve hit testing and context menu, drag palette onto graph. Compact menus, dark local tabs, default Wiring view, hidden optional source/runtime drawer, dedicated port inspector shows static purpose before runtime and counts once observed. Existing compiler/data model retained. Graph coordinates are independent view state, not yet persisted or part of design undo; user layout positions unchanged. No new dependencies. Actual Windows experience unverified; regression test authored separately. No ants.

UX follow-up: initial auto-fit tracks canvas resize until user navigates; click nodepoint selects its component and shows its static/runtime meaning, palette button inserts into the current graph. GraphInteractionTest dispatches real Swing mouse events for pre-run inspector, cable drag, node movement without modifying application layout, middle-button pan and locked live inspector. Xvfb workflow extended. Verification pending.


## Overtone — Pitchbench processors

Native XY Trajectory and Harmonic Balance are available in + Processor. Both accept the existing mono source routes (microphone, WAV, mix/amplifier output or material shelf). Shared PitchbenchAnalysis reuses NativeFft with the original Hamming window, 4096 samples; default pitch is explicitly the strongest nonzero FFT bin, not an inferred fundamental. RMS and harmonics use normalized PCM; 8 harmonic spokes normalized to the strongest, missing above-Nyquist harmonics zero, no peak for silence. XY independently chooses any available scalar metric (including individual harmonic magnitudes, time and rolling variability); 10–500 frame history, recent-bound axes, age-colored connected samples, invalid values break the path. Live observations approximately 30 Hz with bounded catch-up; static WAVs sampled across the clip for XY and final window for radial. No playback added. Workspace XML saves XY axis IDs and history length. Native same-JVM processor, no dependencies or Python. EDT work bounded to four 4096-point FFTs per view per refresh; actual laptop performance pending. Stable existing Overtone instrument/add/source/dock/close telemetry plus allowlisted overtone-xy-axis/history actions (no axis values, audio, or polling events). PitchbenchTest authored for synthetic FFT/RMS/ratios/silence, source sampling and workspace persistence. Compilation, Windows devices, UI and actual telemetry session not executed here.


## Harmonic Balance — six-anchor spectral memory

User-directed revision supersedes the original instantaneous eight-spoke radial view (XY metrics remain unchanged). Six f0-relative anchors, 24 intervals per adjacent harmonic pair (121 sampled spectrum points total, H1–H6), open seam H6→H1 rather than fabricating intervening frequencies. Magnitudes linearly sample the existing windowed FFT; oversampling is display interpolation, not independent resolution. Each frame normalized by strongest contour magnitude. Shared NativeSignal.pitch normalized autocorrelation estimates f0 (65–1500 Hz, rejects weak periodicity), rather than treating dominant bin as fundamental; no artificial f0 for silence/unvoiced material. No pitch smoothing or polyphonic separation yet. Six radial 64-bin recency-weighted occupancy heatmaps, 10–500 frames, adjustable persistent history. Invalid observations age the heatmap without inventing values; WAV samples across clip. New fixed telemetry action overtone-harmonic-history; no signal values recorded. Existing source routing and native module unchanged. Authored missing-fundamental, heat decay and persistence regressions; compilation, real audio, telemetry and performance remain unverified in connector-only environment.


## Overtone — joint fundamental inference

Harmonic Balance now uses reusable capabilities.FundamentalEstimator instead of the earlier single autocorrelation estimate. 40–2000 Hz search (also limited to at least three observed periods and below Nyquist); FFT-based normalized autocorrelation and cumulative mean normalized difference produce candidates, then up to 16 strong interpolated spectral peaks score harmonic alignment and penalize unnecessarily high harmonic orders. Missing fundamentals allowed, weak/noisy/nonperiodic signals rejected. Short recent prior (<120 ms) is only a 0.01 tie preference, never held through an unvoiced observation, reset or source change; no interpolation between notes. Bounded spectral refinement only near the temporal estimate. UI reports heuristic pitch quality rather than a calibrated probability. Existing XY peak-frequency semantics preserved. No new controls/telemetry IDs; existing fixed action coverage retained. New standalone synthetic fixtures for missing first/second harmonic, dominant upper partial, off-bin frequency, noise, DC, range, and octave transitions. Full compilation, actual voice/music, and real-time performance not verified by connector authoring; polyphonic inference remains out of scope.


## Overtone — resilient automatic workspace persistence

User reports configuration lost across runs. Existing native autosave was timer/normal-close dependent and discarded valid processor data on a malformed dock tree. Preserve ~/.overtone/workspace.xml and version. Start checkpoint immediately after visible layout, poll configuration every 250 ms (write only on change), debounce explicit actions, and flush before JFrame.dispose including programmatic disposal. XML writes sync and replace atomically where supported; rotate last valid snapshot to workspace.previous.xml. Validate processor membership before writing; malformed docking layout restores otherwise valid processors/routes/settings as tabs; damaged primary preserved and previous snapshot retried if full restore fails. Visible save status with path tooltip; existing fixed failure telemetry reused. Monitoring stays off on reopen to avoid feedback. Regression fixture extended for previous checkpoint and malformed layout. Actual Windows failure cause not confirmed without local file/log; compile and restart tests not executed here. Forced termination can still lose edits since the most recent checkpoint.


## Overtone — continuous spectral analyzer and rolling history

User reported whole history periodically cleared and almost no pitch on speech. Live catch-up previously cleared the deque whenever more than four hops behind, including normal GUI stalls. Keep sample grid, skip only excess/unavailable windows and evict oldest frames individually at capacity; real source changes still reset, XY breaks lines over missed intervals. FundamentalEstimator.analyze is a separate continuous mode (strict estimate API retained): relaxed temporal candidate gates, bounded spectral proposals when evidence is weak, and a low-evidence reference rather than a blank graph. Every valid PCM frame yields an f0-relative contour; silence uses zero magnitudes and zero evidence, does not vote into heat history; weak nonquiet spectra do vote. Recent reliable f0 preferred as continuity reference, quality shown rather than used as display gate. No new telemetry IDs. Tests added for rolling overflow, catch-up, noise, quiet reference and noisy voiced signal. Java compilation and real microphone performance not verified here.


## Overtone — 32k analyzer histories and spectral occupancy palette

XY Trajectory and Harmonic Balance share AnalyzerHistory.MAX_FRAMES=32768 in their frame spinner and workspace restore clamp. Sidewinder's seconds-based persistence is unchanged, but the centroid trail also enforces the common 32768-point safety ceiling. Live histories remain rolling; static WAV analysis still samples the selected number of available observations across the clip. Incremental removable variance and exact integer occupancy moments replace per-observation history scans and per-paint heat replay; the original direct calculations remain reference fixtures. Heat colors use a common hottest-bin reference across all six bars (not per spoke), purple through blue/cyan/green/yellow/orange to red; untouched bins retain the background and quiet intervals fade brightness using recent active weight. XY batches all retained segments by age and requests at most 10 Hz redraws above 4096 observations without reducing acquisition cadence. Existing history action telemetry and workspace keys reused; no additional payloads/dependencies. Tests authored for 32k rollover and heat/variance parity, palette and persisted limits. Compilation, GUI appearance and laptop performance remain unverified until local execution.


## Overtone — optional live contour

Harmonic Balance now offers a Live contour checkbox (default on), hiding only the instantaneous spectral line and its harmonic markers. Heatmap accumulation, rolling history, pitch readout and source analysis remain active and unchanged. Workspace XML persists the per-processor harmonicContour flag, defaulting to true for older saves. Fixed overtone-harmonic-contour telemetry counts deliberate toggles only. PitchbenchTest covers toggle/history preservation and saved visibility. Compilation and UI execution not verified here.
