# forbanTearny architecture

Baseline: main at 9d13620359a441800117d2f09fef8153f018556c (2026-12-07 Pacific). This is an orientation to the current source, not a claim that all applications compile or run. Proposed changes are in [IMPROVEMENT-ROADMAP.md](IMPROVEMENT-ROADMAP.md). Existing numbered plans remain authoritative for their milestones.

## What this repository is

A cumulative personal computational environment: reusable algorithms, small manipulable instruments, full applications, and historical research. An experiment should leave behind reusable machinery when another real consumer exists. An instrument should let the user touch inputs and observe consequences immediately. A full application may have its own runtime and UI. None requires a new launcher or a mandatory server.

## Source map

| Location | Responsibility |
|---|---|
| java/src/Playground.java | Existing primary Swing launcher, tiles, discovery reflection and original-instrument menu |
| java/src/toys/ | Native interactive instrument entry points, presentation and interaction |
| java/src/capabilities/ | Reusable native computation, protocols and value contracts; prefer pure/testable operations |
| java/src/shared/ | Common UI, asynchronous work, diagnostics, settings, telemetry and integrated-app launch |
| java/tests/ | Standalone regression fixtures; Java 17 source unless an existing application requires otherwise |
| java/src/overtone | Full audio workspace, processors and mixer |
| java/src/ganglion | Neural graph engine/editor, learning, graph repair and audio/body I/O |
| java/src/maritime | World, procedural terrain, physical matter and sailing |
| applications/Chatterbox/oxygen and desktop | Durable knowledge backend and desktop client; distinct from Agora |
| src/forbantearny/ | Shared Python capabilities and interactive shell/worker adapters |
| apps/, scratch/, tests/, scripts/ | Legacy applications, experiments, Python regression and maintenance |
| jobs/board.json | Executable subset of committed development plan |
| jobs/colony-management.json | Allowlisted, potentially stale projection of local colony evidence |
| docs/ | Contracts, provenance, build plans, historical progress and operational guides |

Maritime Age and Chatterbox use committed sources under applications; Overtone and Ganglion are ordinary packages in java/src. Old sibling directories may still supply working data. See [INTEGRATED-APPLICATIONS.md](INTEGRATED-APPLICATIONS.md) for provenance and paths.

## Runtime boundaries

    IDEA / Playground (Swing JVM)
      native toys and shared capabilities
      |
      +-- native Swing window: Overtone
      +-- native Swing window: Ganglion
      +-- native graphics thread: Maritime Age (shared GLFW/Jolt lifecycle)
      +-- isolated child JVM: Chatterbox (JavaFX/Oxygen)
      +-- optional existing Python worker for capabilities that still need it

IntegratedApplicationLauncher owns child launch UI and in-process launch tracking. IntegratedApplications resolves installed JDK, committed sources, explicit common-source list, local jars and cached compilation. A child owns its own lifecycle; closing the launcher is not a blanket stop command. The compiler cache is fingerprinted by app, JDK, source/resource contents and jar path/size/mtime. It currently has no retention policy in the inspected implementation. Child JVM separation is intentional; it avoids coupling incompatible graphics runtimes.

RepositoryRoot.find walks upward from the working directory, looking for java/src/Playground.java and pyproject.toml. Opening the root in IDEA is the supported default. Do not add mandatory CLI flags, an additional launcher, new package manager or automatic dependency downloads.

## Data and computation boundaries

A byte value, an interpretation and a live process are different things. A file can be viewed as Keflex material; its display is not necessarily reversible to original bytes. A neural tensor, an audio block, a passage with provenance, a 3D geometry and a graph checkpoint each carry distinct semantics. Convert explicitly; do not force everything into a universal serialized object or hide sample rate, shape, offsets or units.

MaterialShelf is a retained one-slot exchange, not a message queue. NativeFileChannel and BodyIpc are acknowledged transport and body-specific protocol respectively. BodyProtocolV2 is distinct from v1; migration requires tests on both sides. Audio real-time streams must not become a sequence of large file-shelf writes. Search passage identity must not be replaced by text alone. See [MATERIAL-EXCHANGE.md](MATERIAL-EXCHANGE.md).

## Shared implementation rules

- Canonicalize only proven equivalent semantics. Compare bit order, offsets, random state, numerical boundaries, units and error handling before merging similarly named algorithms.
- A shared capability is genuinely shared when actual consumers call it. Keep useful variants and document the reason.
- Prefer additive changes and narrow data contracts; do not centralize merely for aesthetics.
- Separate UI rendering, expensive work, persistent writes and real-time loops. Swing UI changes belong on the EDT; filesystem scans and expensive work do not.
- Keep private material, credentials, worlds, vaults and raw telemetry out of Git. No automatic network, paid requests or scans. Full paid archives remain local and unpruned.

## Finding the right owner

Consolidation owns canonical implementations, build wiring and regression-preserving migrations ([INTEGRATION-PLAN.md](INTEGRATION-PLAN.md)). Play owns interaction and experience design ([PLAYGROUND-PLAN.md](PLAYGROUND-PLAN.md)). Both can use current APIs. The macro roadmap links their cross-cutting issues and does not replace either plan. Direct supervising development is the current direction; do not add paid ant jobs without a separate decision and matching plan reference.

## Evidence and maintenance

Document source path and entry point, caller, data contract, limits, persistence, lifecycle and actual verification when changing a capability. Record new stable telemetry IDs and privacy boundaries. Source inspection, test authored, test executed, and actual Windows/device verification are distinct. Keep the progress ledger historical; amend current documentation instead of rewriting historical records. See [DEVELOPMENT-GUIDE.md](DEVELOPMENT-GUIDE.md).

Native Overtone/Ganglion entry points are overtone.Overtone.openWindow and ganglion.Ganglion.openWindow. Their original sources and tests are now in the ordinary Playground module; no child compiler/cache. See current integration note.

Maritime Age now joins Overtone and Ganglion in java/src; only Chatterbox is a child JVM. Shared NativeGraphics prevents simultaneous Genefall and Maritime Age worlds, and JoltRuntime owns one factory per JVM. See current integration notes.
