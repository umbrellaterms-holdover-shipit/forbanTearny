# Macro improvement roadmap

Opened 2026-12-07 Pacific from repository review at 9d13620359a441800117d2f09fef8153f018556c. These are proposed direct-supervisor work packages, not claimed implementations, new ant assignments or budget changes. Preserve existing numbered milestones and [INTEGRATION-PLAN.md](INTEGRATION-PLAN.md). Status labels: OPEN (source finding or proposal), IN PROGRESS, VERIFIED (acceptance evidence), DEFERRED, SUPERSEDED. Every change records the actual verification in the progress ledger.

## Immediate priorities

| ID | Priority | Owner | Status | Work |
|---|---|---|---|---|
| M01 | P0 | Play + Consolidation | OPEN | Prevent Atlas Cabinet lost updates |
| M02 | P1 | Play | OPEN | Stop hidden Atlas computation and redundant refresh |
| M03 | P1 | Consolidation | OPEN | Native work lifecycle, cancellation and latest requests |
| M04 | P1 | Consolidation | OPEN | Bound integrated build caches and improve launch diagnostics |
| M05 | P1 | Supervisor | OPEN | Colony dependency bottlenecks and repeated failure escalation |
| M06 | P1 | Consolidation + Play | OPEN | Material exchange contract and next actual consumers |
| M07 | P1 | Consolidation | OPEN | Whole-checkout compilation and test inventory |
| M08 | P1 | Ganglion / Play | IN PROGRESS | Separate repair from randomized topology exploration |
| M09 | P2 | Ganglion / Consolidation | OPEN | Measure and reduce tick overhead |
| M10 | P2 | Consolidation | OPEN | Shared workspace, docking and persistence conventions |
| M11 | P2 | Play | OPEN | Launcher discoverability and clear unavailable instruments |
| M12 | P2 | Play | OPEN | Explore underused computational domains |
| M13 | P2 | Supervisor | OPEN | Recover existing paid candidates, finish useful deliverables |
| M14 | P1 | All | OPEN | Living technical documentation and source-to-contract index |

Priorities are an initial decision from static inspection, not measured severity in production. M01 can proceed independently. M02/M03 should coordinate but neither needs to wait for all other milestones. M04/M07 can proceed in parallel with play. M05/M13 do not imply restarting paid workers.

## M01 — Cabinet integrity

Evidence: java/src/capabilities/AtlasCabinet.java loads an in-memory map and writes a complete replacement snapshot. java/src/toys/KeflexAtlas.java has a common user-home cabinet path. Two independent windows can load the same revision and subsequently overwrite one another. Atomic rename prevents torn writes, not stale-writer loss.

Design: retain file format compatibility; use a stable separate lock file around read/validate/mutate/replace or an equivalent cross-process compare-and-swap. Re-read the latest snapshot under the lock; merge only explicit keep/remove operations, reject conflicting deletion or absent parent. Do not hold locks during UI interactions. If locking/atomic replacement fails, report a recoverable error; preserve previous material. Never silently overwrite a damaged cabinet. Move bounded I/O off EDT. Consider stable per-cabinet identity and revision only if needed.

Acceptance: two independently loaded clients keep distinct specimens and both survive reload; concurrent delete/child creation has explicit outcome; failed write leaves original readable; old format loads; caps and lineage remain enforced. Test in separate processes when practical. No real user cabinet used for tests.

## M02 — Atlas visible work

Evidence: KeflexAtlas.refresh evaluates every pane; the 33 ms creatureClock ticks all creatures, including Prism and laboratory panes regardless of visibility. install refreshes at zero before shelf offset is applied. This is a source-level cost concern, not a measured CPU benchmark.

Design: snapshot material/offset/parameters once, update atomically, separate display visibility from explicitly running feedback dependencies. Hidden tabs are dormant by default; live upstream nodes needed by visible output remain eligible. Explicit background Run must retain intended semantics. Track dirty revisions for material, lens parameters, editing, upstream output and delayed feedback generation. Pure evaluation may move off EDT with epoch checks; presentation updates stay on EDT. Cache only immutable outputs; history must not gain duplicate frames from presentation refresh. Preserve sculpture, pin, undo, clock and output behavior.

Acceptance: instrumented synthetic lens evaluator counts one update per logical input change, none for dormant independent panes, correct topological dependency and delayed cycle behavior; stale worker completion cannot replace newer view. Measure EDT latency and hidden tick counts with several panes. Windows appearance and interactive check remain separate.

## M03 — Native task lifecycle

Evidence: java/src/shared/NativeToy.java ignores use() while busy, sets disposed after close, and does not retain/cancel its SwingWorker. A shared policy should distinguish replaceable previews, ordered mutations, and noninterruptible external side effects. See [RUNTIME-LIFECYCLE.md](RUNTIME-LIFECYCLE.md).

Acceptance: burst A/B/C of replaceable requests shows C, close cancels cooperative background work without waiting on EDT, ordered saves are never silently discarded, paid requests are never silently retried, busy/cancel/error status is visible, queues and concurrency are bounded. First migrate two actual consumers; do not force audio or simulation into generic request scheduling.

## M04 — Integrated application cache and diagnosis

Evidence: java/src/shared/IntegratedApplications.java creates a directory per fingerprint and temp run log every launch; no cleanup observed. IntegratedApplicationLauncher offers JDK chooser even for compiler/missing-library failure. Child processes are independent; launcher process-local map cannot protect builds used by another launcher.

Design: maintain bounded cache metadata and leases for active child revisions, protect concurrent compile/publish, prune only recognized inactive generated artifacts under the app cache. Do not remove worlds, user resources, original repositories, paid archives or active files. Preserve latest useful failure logs. Classify missing JDK, missing source, missing library, compile failure, startup failure, running conflict and cancellation; offer appropriate action.

Acceptance: synthetic repeated revisions exercise reuse and retention, concurrent launcher fixture protects live classes, failed build preserves prior output, corrupt/incomplete cache rebuilds, JDK chooser only for relevant category, no data deletion outside cache. Initial retention counts are implementation proposals, not user-approved policy.

## M05 — Colony admission and escalation

Historical evidence: jobs/colony-management.json at 2026-12-07T21:21:56Z reported 182 jobs, 133 applied, five passed, 12 failed, 23 interrupted, nine queued dependency-blocked and zero ready. The recorded source revision predates this review. It is not a live status. c02-embedding-query-queue blocked Germarium lineage, then Resonance, Thought Breeder, Acoustic Ecology, Patch Laboratory, Language Garden, Corpus Evidence and Experiment Garden. Some of those dependencies are integration ordering rather than necessary implementation constraints. Four repeated problem jobs had about $0.58 observed confirmed ledger costs, incomplete accounting, no matching checkout delivery at report time: Kanban grid repair (28 attempts), embedding queue (18), dashboard shell (10), corpus index I/O supervisor (7).

Design: distinguish implementation contract readiness, actual source availability, and integration gate. Do not fake completion or weaken tests. A job needs only genuine prerequisites to stage independent code. Compute critical blockers and their downstream fanout; distinguish network interruption from compile failures and unknown charges. Fingerprint repeated diagnostics by check/category/source/line and relevant source hash; repeated unchanged failure escalates to supervisor rather than burning further inference. Preserve candidates and paid archives. Do not alter allowance, retry authorization or job board as part of documentation. See [COLONY-DELIVERY.md](COLONY-DELIVERY.md).

Acceptance: synthetic board with blocked integration still admits independent work; cycles and missing references have diagnostics; repeated same failure yields specific blocker; resumed job reuses existing candidate without extra paid finish call; no unauthorized retry; report separates staged, applied and behavioral verification.

## M06 — Portable material

Build on existing shelf rather than new bus. Correctness before broad propagation: document exact bytes/offset identity, consumer transformations, privacy, collision/overwrite semantics. First choose a real passage-to-Atlas consumer preserving provenance, then an Atlas-to-Ganglion conversion with explicit shape/encoding. Audio handoff must preserve sample rate and channel layout. Each consumer advertises what it accepts; conversions are visible and opt-in. No auto indexing/export/upload. See [MATERIAL-EXCHANGE.md](MATERIAL-EXCHANGE.md).

## M07 — Verification

Inventory ordinary Java module plus isolated application roots and optional Python capability tests. Do not compile all app roots together: default package names and graphics dependencies differ. Keep existing local libraries and Java release levels. Create a supervisor-owned runner or documented IDEA workflow with reproducible fixtures, revision, exit status and failure category; no new dependencies. Distinguish missing external native assets from compiler errors. Tests authored by supervisor before delegated implementation, with independent behavioral assertions.

## M08/M09 — Ganglion

GraphFixer is repair-oriented and favors compatible productive connections; diversification is constrained. Retain repair. Introduce explicit Explore Wiring that can rewire existing valid edges, respects allowed ports, avoids invalid cycles and exposes deterministic replay seed. Prefer diverse sparse topology, configurable fanout and fair source use, not mandatory connection to every Keflex. Do not add conventional activation functions as a default. Measure same graph size/input across repeated proposals; report edge overlap, fanout, connectivity and valid output rather than claim variety from seed alone. Preserve undo and graph state. Coordinate with active Ganglion workstream; do not overwrite its changes.

Engine.tick creates several per-tick graph maps, dependency sets and intermediate collections. Profile before optimizing: topology revision cache for index/dependency plan, reuse only safe immutable structures, keep dynamic state separate, test edits invalidating plan. Practical planning target: user's observed 30–50 neural nodes before tick duration exceeds about 100 ms. Record p50/p95 tick and missed audio deadlines at fixed graph/input, not invented speedup. Conv2d surface work belongs to its existing workstream.

## M10/M11 — Workspaces and discovery

Extract docking/persistence only where Atlas/Overtone semantics align. Maintain stable pane IDs, source links, split ratios, selection, controls, explicit material references. Different file formats may coexist; no implicit migration. Protect simultaneous writers, restore corrupt files safely, save only changed config. Keep an explicit difference between layout and content/snapshot. Add searchable/filterable launcher using existing entry points, distinguish runnable/pending/blocked rather than hiding all missing classes; no second launcher. Preserve usage glow, opt-out and fixed IDs.

## M12 — New domains of play

These are exploration candidates, not automatic application commitments. Start with one manipulable rule and a compelling default, with no mandatory model or setup.

- Rule Foundry: examples/counterexamples, competing inferred rules, disagreement surface. Sources: scratch/imagination, scratch/rules, existing rule/validation capability; verify solver availability before promising it.
- Thought Cartography: manipulate neighborhood definition and traverse exact passages, graph links and novelty; reuse current Chatterbox/Text Repository retrieval. Preserve quotations and provenance; do not claim semantic meaning from geometry alone.
- Language Evolution: select/modify words and grammar, observe learning through use. Reuse language/word feedback and grammar prototypes. Distinguish spelling model from acoustic learning.
- Impossible Machine: change adjacency, movement or transformation rule live; avoid assuming continuous Euclidean geometry as the only mode. Reuse existing math/world/rule experiments after source review.

Acceptance for any selected prototype: immediate response, interesting contrast, undo/reset, local defaults, no repetitive setup; actual user feedback and telemetry guide continued work. Do not build all four simultaneously merely to increase instrument count.

## M13 — Recover paid delivery

Review the latest available management projection before deciding. Historical diagnostics do not prove current main is broken. Verify actual candidate hashes and source scope, recover exact prior staged source where authorized, supervisor fixes repeated deterministic defects and runs independent acceptance. Prioritize unblockers and user-facing assembly, not repeated audits. Do not assume the remote has the local ignored archives. No new paid calls or board modifications here.

## M14 — Documentation

Maintain an architecture map, how-to guide, material and lifecycle contracts, operational colony guide, and per-instrument documentation. Each new or changed feature must update relevant contract, provenance, limits and verification. Avoid replacing source truth with speculative documentation. [README.md](../README.md) and [DOCUMENTATION.md](DOCUMENTATION.md) are navigation entrypoints.


### Concurrent Ganglion development reconciliation (2026-12-07)

While these documents were being committed, the Ganglion workstream landed cefd30f9ca376c7965dcc5a2764c7e17cb60003b (living Conv2D surfaces and stochastic graph anatomy). GraphRewire.java now provides randomized recomposition of existing nodes, competition-based source selection and locality/community biases; Ganglion.rewireGraph stores previous wiring. SignalSurface.java provides bounded 16x64 input surfaces, up to four inputs and sixteen filters; the editor renders larger Conv2D surfaces. M08 is therefore IN PROGRESS, not a request to create another rewiring implementation. Outstanding acceptance: validate multiple proposals, actual edge/fanout diversity, compatible outputs, undo, deterministic replay if useful and performance on the user's machine. Do not claim this concurrent commit was authored or tested by the documentation workstream. M09 remains open.
