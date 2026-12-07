# Consolidation progress

## Cycle 1 — Shared compilation and exact IPC deduplication (2026-12-07)

Baseline: b308f9a66dc39bdb3ca5b73652b682b45ed42a3b.

Delivered:
- 9ae7ba695b0b5a4b559cef39c383614bcee053bb: Ganglion's actual build consumes canonical java/src/capabilities/NativeFileChannel.java and BodyIpc.java. Both are already compiled by the existing Playground module. Explicit per-app shared source list, no extra module, shared file content in fingerprint, unrelated sources excluded. Removed duplicate copies and duplicate BodyIpcTest (three exact groups, 3 redundant files).
- 1dc176a13d73cc5574c7de20997aa0aa954e7a8d: independent-JVM IPC regression, shared cache invalidation tests, corrected old asynchronous lifecycle fixture to submit requests before polling, GitHub CI.
- f5958e7f0ed2f1aa0fd60bda826b096309845170: updated stale Ganglion palette test to match already-present Body Sensors, Muscle Output and Concatenate. No production graph behavior changed.
- de3d121a8355d0cc1df6c86d3e6c0c20bb06bec3: build documentation.

Evidence: full Git tree at 1dc176a1 contained zero exact duplicate Java blob groups (previously three). Canonical IPC production blobs unchanged. GitHub Actions run https://github.com/umbrellaterms-holdover-shipit/forbanTearny/actions/runs/47916907397 completed successfully at f5958e7: Java 17 target compilation of entire Ganglion source and targeted Playground IPC/build sources, IntegratedApplicationsTest, BodyIpcTest, BodyIpcLifecycleTest, SharedIpcProcessTest (two independently compiled JVMs), and GanglionTest. First run's obsolete palette expectation was fixed, not skipped.

I02 known exact groups complete. I01 shared-source boundary delivered for Ganglion; wider native library/resource audit and complete Playground/Maritime/Chatterbox compilation and Windows GUI execution still unverified. No change to launch instructions, protocols, budget, ant board or app data.

Next: I03 compare bit stream and ingest golden vectors. Ganglion and Maritime both use a bounded little-endian 1..53-bit cursor; NativeKeflex has a wider BigInteger path and explicit text encoding; GenefallBrain.Draw delegates to FileCreature.Bits. Preserve file-backed streaming, empty Maritime genomes, offsets, buffered bits on ingest, and snapshot semantics. Start with the matching low-level cursor operation and avoid replacing app-specific state.
