# Consolidation development head

Approved direction: two distinct development heads, Consolidation (shared implementation, fewer duplicates, integration) and Play (new and improved user-facing experiences). This is the roadmap for Consolidation only. Baseline main 3d93b976805a01cefc106b07250b37e425c9d7b7; actual desktop launches assumed working for planning per user, not verified. The full applications remain first-class Playground experiences. No delegation to ants for now; no new inference, cloud or dependency work merely to execute this roadmap.

## Mission and boundaries

One implementation per genuinely shared capability, many ways to experience it. Move reusable code once, then change real callers. Prefer small direct methods and data records, existing packages and file formats; do not introduce an abstraction framework, plugin framework, service bus, separate launcher, mandatory server, dependency manager or rewrite merely to make code look uniform. Keep variant algorithms when their observable semantics differ, and document those differences. Java native first, preserve genuinely useful Python research and specialized optional backends. One merged local lib directory, use installed JDKs; no automatic downloads. Existing Swing, JavaFX, GLFW process isolation is not duplication and is not a target for elimination.

Consolidation owns canonical capability implementations, source/build wiring, compatibility tests and migration notes. Play owns new toys, interaction design, mechanics and creative feature experiments. Play may use current APIs without waiting for future abstractions. Consolidation migrates existing callers without redesigning their interfaces; shared signatures need coordination, additive changes first. Work in independently mergeable slices against current main; if using parallel branches, fetch and reconcile exact common changes before integration, no force pushes. Do not claim a new capability is shared until two actual consumers use it. Do not count a wrapper delegating to an identical private copy as duplicate elimination. No new user chores, no required source copies, no manual editing of local paths, no mandatory paid operations.

## Baseline inventory

Git tree has 113 Java capability files, 35 toy/UI files, 284 imported Java source/test files (Chatterbox 186, Maritime Age 70, Ganglion 28), and 340 Python modules under src. Exact Java duplicate groups by blob identity:
- applications/Ganglion/src/capabilities/BodyIpc.java and java/src/capabilities/BodyIpc.java
- applications/Ganglion/src/capabilities/NativeFileChannel.java and java/src/capabilities/NativeFileChannel.java
- applications/Ganglion/tests/capabilities/BodyIpcTest.java and java/tests/capabilities/BodyIpcTest.java
Other same-purpose implementations are candidates, not proven duplicates. In particular NativeKeflex supports text ingestion/pickle-compatible strand encoding and BigInteger bit draws; Ganglion Engine.Keflex ingests float bytes and supports live state snapshots; Maritime Genome.Keflex streams file-backed material and has long offsets. GenefallBrain.Draw and older Python Keflex variants also need semantic comparison. Do not replace one with another based on a name match.

## Ordered work packages

### I01 — Common source/build boundary
- Inventory production roots, package names, actual imports, app entrypoints, fixture roots and JDK/classpath constraints. Keep Swing/JavaFX/GLFW JVM isolation. Extend existing IntegratedApplications build selection to include explicitly declared canonical shared source or small common class output; no copying source into applications and no dependency on sibling repositories for compilation.
- Keep the existing IDEA Playground entry point. Shared source paths contribute to build fingerprint, compile only required closure, avoid duplicate package/class definitions. Existing shared lib remains local. Audit Chatterbox resource paths, world/vault working-directory compatibility and native library selection; original data remains in place, no implicit migration.
- Supervisor fixture: a change to one canonical Java source invalidates both consuming applications' cached builds, unrelated source does not force all rebuilds; synthetic application runs without sibling checkout; existing launcher fixture passes. Establish baseline targeted build results and distinguish missing local native dependencies from code errors. Windows GUI verification remains separate.

### I02 — Exact duplicates
- Canonicalize NativeFileChannel and BodyIpc v1 in java/src/capabilities (or a deliberately chosen common source root if I01 demonstrates necessity). Compile Ganglion against same source; delete the two redundant imported source copies only after real consumers and cross-process fixtures pass. Retain one canonical BodyIpcTest with coverage from both contexts.
- Preserve slot layout, packet format, session namespace, sequence, bounds, timeouts, and stale-slot behavior. Do not conflate v1 with BodyProtocolV2. Inventory further exact duplicates on each slice; only remove after identifying all callers.
- Done: no duplicate Java blobs in the three known groups, existing Genefall/Ganglion v1 interoperates, IPC tests run on canonical source. Record actual removed copies.

### I03 — Keflex and genome core
- Compare NativeKeflex, Engine.Keflex, Genome.Keflex, GenefallBrain.Draw and Python reference: bit ordering, offsets, rotation, byte ingestion, padding, state/checkpoint, random conversion, EOF, caps, streaming/file ownership. Freeze golden vectors for each behavior before moving code.
- Extract common byte access/bit stream primitives and exact algorithm variants only where supported by evidence. Keep file-backed genome support and bounded memory; do not read entire Maritime materials into RAM by default. Preserve text versus float-byte ingestion and any variant that genuinely differs. Retain existing user-visible controls, mass semantics and seed/replay compatibility.
- Consolidate identical crossover/mutation/lineage primitives across NativeGenetics, Maritime Genome and Germarium/Genefall when contracts align; separate presentation/storage from arithmetic. Canonical tests demonstrate at least two actual applications use the same implementation, existing golden outputs remain unchanged, and large file paths remain streaming.

### I04 — Ganglion as shared graph machinery
- Inventory Engine, LinearLayer, GraphFixer, GraphGrowth, GraphPrune, GraphArchive, GenefallBrain/GenefallGraph and related graph fixtures. Extract pure tensor operations, dense/conv kernels, graph validation/grow/prune, state snapshots and reward/parameter mutation only as equivalence is established. Keep app-specific audio timing, episode evaluation, and graph editor UX separate. Prefer Ganglion's real native implementation over approximating it anew; expose narrow callable functions rather than requiring GUI or Python process.
- Preserve saved graphs, IDs, node shapes, arbitrary sensor/muscle ports, checkpoint compatibility, and optional Python backend where actually needed. Integrate BodyProtocolV2 only with both sides and compatibility tests, not by replacing v1 blindly.
- NativePatchGraph/NativeOperation execute finite typed DAG recipes; Ganglion evaluates live recurrent/time-varying graphs; do not merge the schedulers simply because both are graphs. Reuse compatible operations/value conversion instead.
- Done: actual Ganglion and Genefall callers share at least one substantive kernel and graph operation; compare identical seeded evaluation, weight/shape behavior, growth/prune and episode state; no GUI regressions knowingly introduced.

### I05 — Audio and signal
- Audit NativeAudio, NativeMicrophone, NativeTones, NativeSignal, NativeFft, NativeComposition, Ganglion AudioFile/AudioOutput/ActivityMixer/MixerOutputs, Maritime audio and Chatterbox VoiceMixer. Extract compatible PCM conversion, WAV parsing, resampling, filters, ramps, mixing and signal features. Keep hardware/device adapters separate where Java Sound, OpenAL or native formats differ; do not unify audio clocks or force a new backend.
- Preserve sample rates, channels, buffering, latency, output selection and explicit playback. Reference vectors, clipping/phase/continuity, sample-clock and device-independent fixture tests; at least two real audio consumers. Hardware checks separate.

### I06 — Corpus and knowledge
- Compare NativeCorpus, NativeCorpusSession, PassageMaterial/AnchoredPassage/NativeQuoteAnchors, Chatterbox Vault, document graph, index/query/provenance mechanisms, and Python corpus. Identify canonical text/tokenization/score/anchor primitives while preserving each index's semantics; avoid rebuilding another complete index just for a new application.
- Reuse an actual corpus query interface and immutable source/revision identity across two apps before moving persistence. Chatterbox's vault and mutation journal remain authoritative for edits; Playground's search/index stays read-only where required. Preserve citations, backlinks, passage boundaries, lazy/cancellable access and offline behavior.
- Done: cross-application query/selection fixture with exact provenance, index I/O and latency compared to baseline; no unintended vault mutation, full corpus reload or cloud fallback. Do not claim two indexes are duplicates until measured.

### I07 — Physical simulation and geometry
- Audit Genefall native terrain/physics and Maritime GPU, geometry, Surface Nets, render mesh and Jolt integration. Share vector/geometry, spatial hashing, mesh preparation and compatible physics primitives before considering world-model unification. Preserve differing voxel/world coordinates, terrain resolution, mass conventions, saves and input feel. Share camera/physics conversions only with explicit units.
- Done: real consumers in two worlds, fixture mesh/coordinate/collision comparisons; no forced world migration, no visual redesign.

### I08 — Persistence and IPC
- Inventory shared.Json and chatterbox.Json; compare parsing edge cases, number/string rules, bounds, write behavior before any consolidation. Reuse atomic publication, content fingerprints, session identity and safe local paths where contracts align. Existing revision manifests, file IPC and journal machinery first. Distinct domain schemas and ownership remain distinct.
- One owner per mutable state; use explicit compatibility readers for old formats. No deleting original saves, vaults or archives, no automatic syncing. Fixtures for crash/retry, exact revision checks and old files. Simplify actual callers and remove obsolete copies only after migration.

### I09 — Inference and agent infrastructure (deferred while ants paused)
- Compare AntInference, AntColony, remote transport with Oxygen InferenceGateway/InferenceJournal, ActivityScheduler and client. Reuse HTTP, request accounting, receipts, bounded context and durable recovery primitives if semantics align. Keep coding ants and knowledge agents distinct activities. Do not introduce a second paid gateway or change user-set budgets, nor run paid calls or provision servers for testing. Fake provider tests, ownership/reconnect/idempotency, offline path. Only resume this milestone when user returns to agent/server development.

### I10 — Continuous Python dependency reduction
- For each preceding package, list the actual Python call paths still used by Java UI. Eliminate when native implementation preserves behavior and performance. Leave specialized ML, conversion/research and independently useful scripts intact. Never remove a Python path merely to improve a count; no automatic environment creation/install. Keep explicit optional paths with errors and reference fixtures. Inventory each remaining bridge and why it remains.

## Cycle, measures and definition of done

Each cycle: inspect actual current files and callers; compare behaviors and write/retain supervisor tests; select existing canonical implementation; migrate a small consumer group; compile/run relevant tests where possible; remove verified redundant code; update progress with commit, actual evidence, known gaps and next concrete action. Compare full baseline only when feasible; no fictitious verification. Use GitHub-side tests for pure-Java work where available, and reuse installed runtime for platform checks. Do not block Play on an unrelated refactor.

Track:
- exact duplicate groups and removed copies (before/after, by Git blob or audited content);
- shared implementations with two or more actual callers across applications;
- redundant algorithms retired only with equivalence evidence;
- dependencies/bridges, cold and warm build time, relevant runtime I/O or latency;
- existing entrypoints/fixtures preserved, unverified platform checks and known incompatibilities.

Success is less code and fewer places to fix the same behavior, while preserving all the playable applications. Not arbitrary file-count or line-count targets, not a unified GUI, not an endlessly expanding platform layer.

Next cycle: I01 + first I02 slice (canonical NativeFileChannel and BodyIpc). I03 is next after the shared build path is credible. The user can keep the other development head focused on new experiences throughout.


## Macro review cross-cutting work (2026-12-07)

[IMPROVEMENT-ROADMAP.md](IMPROVEMENT-ROADMAP.md) adds cross-cutting IDs without replacing I-series packages. Coordinate M01 (Cabinet integrity), M03 (native tasks), M04 (integrated cache/diagnosis), M06 (material exchange), M07 (verification), M09 (Ganglion tick performance), M10 (workspace/docking) and M14 (documentation). Keep process isolation, exact behavior and two real consumers as the canonicalization threshold. See [runtime lifecycle](RUNTIME-LIFECYCLE.md), [material exchange](MATERIAL-EXCHANGE.md) and [architecture](ARCHITECTURE.md). These proposed improvements are not implemented by this documentation change; continue existing integration work without resetting progress or assigning new ants.
