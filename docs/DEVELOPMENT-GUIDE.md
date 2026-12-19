# Developer and operator guide

Audience: future supervising conversations, local contributors, and the person running the applications in IDEA. Current source baseline 9d136203. See [DOCUMENTATION.md](DOCUMENTATION.md) for the map.

## Start and run

Open the repository root as the existing IDEA project. Use the existing Playground run configuration or java/src/Playground.java main. Native instrument mains remain independently runnable. Original instruments are in the launcher footer menu; discovery tiles appear when their delivered class and static show method can be resolved. Do not create a second launcher.

Overtone tile directly opens a native window in the Playground JVM, compiled normally from java/src. Maritime Age and Chatterbox tiles still launch committed source under applications/ in isolated child JVMs. The merged local lib directory and installed JDKs supply dependencies; no automatic downloads. Overtone is a Java 17 source compiled with the normal module. Maritime Age needs its local LWJGL/JOML/Jolt runtime; Chatterbox needs local JavaFX/LWJGL as appropriate and a compatible JDK. Ganglion is no longer part of this repository; it runs from its standalone repository (see [GANGLION-REPATRIATION.md](GANGLION-REPATRIATION.md)). See [INTEGRATED-APPLICATIONS.md](INTEGRATED-APPLICATIONS.md) for exact launch policy. Preserve old sibling data directories. Do not assume a clean machine has every local asset.

Existing Python research uses the installed Python environment, with packaging target 3.12.10. See README and [CAPABILITIES.md](CAPABILITIES.md). Do not install every optional dependency automatically. Legacy experiments may have missing assets or path assumptions.

## Troubleshooting by failure boundary

| Symptom | First evidence |
|---|---|
| Playground cannot compile | IDEA Java module diagnostics; source roots and local libs |
| Maritime Age or Chatterbox cannot compile | java/out/integrated-apps/<app>/build.log; JDK/source/library error |
| Child exits | Per-launch run log in same app cache; actual exit code |
| Missing discovery tile | Class not delivered or missing static show; inspect source/catalogue |
| Search freezes or stale results | Source switch, query/index lifecycle, EDT timing |
| Unresponsive native button | NativeToy busy gate; distinguish dropped request from error |
| Audio silence | Selected input/output device, sample format, real hardware check |
| Colony idle with queued work | Management report admission, dependency blockers, last receipts |
| Saved specimen missing | Cabinet path, multiple writers, previous snapshot; do not overwrite/recreate blindly |

Local logs may contain private content. Read locally and summarize only permitted metadata. Do not commit raw logs.

## Make changes cumulatively

Read AGENTS, relevant plan, catalogue, latest progress and actual code. Establish source revision and ownership. Use current main and preserve concurrent work; no force pushes. Choose one concrete deliverable and existing shared implementations. Avoid changing APIs before coordinating with actual consumers. Prefer small direct Java functions and records; avoid needless framework, downloads or infrastructure. Keep user-owned work local unless explicitly authorized for publication.

A change to a capability should describe:
- Purpose and actual entry point/callers.
- Input/output units, shapes, encoding, boundaries and error behavior.
- State and lifecycle, threading and cancellation, data ownership and persistence.
- Dependencies, provenance, local assets and privacy boundary.
- Regression fixture and which checks actually ran.
- User-facing controls and immediate default, where applicable.
- Known limitations and remaining work.

Update the relevant current contract, catalogue and progress ledger; do not overwrite history. A new design can be documented before implementation, but label it proposed.

## Verification matrix

| Level | Required evidence |
|---|---|
| Source inspection | Exact revision/path and finding; no runtime claim |
| Test authored | Fixture path and assertion, not a pass |
| Compile | Actual compiler result, source set and JDK |
| Behavioral regression | Actual executed test result, input and relevant oracle |
| Integration | Real callers/protocol, combined source snapshot or child process |
| Windows/device/manual | Actual UI, native libraries, audio/graphics and observed behavior |

Ordinary Java module and isolated application roots are separate compilation units. Do not compile all imported default-package classes together. Use standalone main tests and Java 17 compatibility for Playground unless existing app contracts specify otherwise. Tests should be supervisor-authored where delegated implementation needs an independent oracle. Use synthetic data and local assets; no paid model calls merely to test.

Examples already in source: IntegratedApplicationsTest for synthetic child compilation/cache, AtlasCabinetTest and MaterialShelfTest for storage, AtlasExpeditionTest for sampling. Their existence is not a current executed-test report. Check current file and actual output before reporting pass.

## Documentation and privacy acceptance

New controls require stable allowlisted telemetry IDs and deliberate/background distinction. Keep raw usage and full paid archives under ignored telemetry, never force-add or upload automatically. Preserve historical tracked records. Only the authorized fixed colony management projection may be tracked. See [PLAYGROUND-TELEMETRY.md](PLAYGROUND-TELEMETRY.md).

No documentation should imply the user must copy source between repositories, reconfigure every app, or routinely download dependency bundles. If a step is necessary only for a special environment, say so. Use short path-relative links and exact source names. When work is blocked, document the blocker and verification gap, not an invented completion.

Maritime Age now compiles normally with Playground and directly opens its native game thread. Use the standard local lib JARs already used by Genefall. Close the active Genefall/Maritime world before opening the other; existing world saves are retained. Chatterbox is the only remaining runtime-compiled app. Native graphics failures are reported in the existing IDE console and local telemetry, not a separate build.log.
