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

## Cycle 2 — Shared Keflex core (2026-12-07)

Delivered at 414a68fc134d75964f9436243d58aa5c06b28664: three previously separate bounded 1..53-bit circular little-endian reader loops now use capabilities.KeflexBits (Ganglion Engine.Keflex, Maritime Genome.Keflex, and Playground FileCreature.Bits, also consumed by GenefallBrain.Draw). Ganglion and NativeKeflex share the array rotated-XOR ingestion algorithm, retaining their existing limits and byte/text encoding policy. Shared sources are explicit compiler inputs for both imported apps and participate in cache invalidation. No new dependencies or changes to GUI, file formats, original material ownership or saved-state semantics. The wide BigInteger reader (1..256 bits), Maritime streaming ingest/crossover with trailing-zero mass semantics, and each application's own genome lifecycle remain separate intentionally.

Evidence: GitHub Actions https://github.com/umbrellaterms-holdover-shipit/forbanTearny/actions/runs/47917889235 succeeded. Full Ganglion compilation, targeted Playground classes and six test programs passed: IntegratedApplicationsTest, SharedKeflexTest, BodyIpcTest, BodyIpcLifecycleTest, SharedIpcProcessTest, GanglionTest. SharedKeflexTest compares 57,024 bounded draws per implementation against bit-by-bit reference over lengths 1..32, all offsets and widths 1..53, tests cursor restoration, zero-padded rotated XOR, NativeKeflex Unicode ingestion retaining buffered bits and 256-bit draws, empty material, 64-bit file offsets and actual RandomAccessFile reads. Ganglion's original ingest/snapshot and graph tests pass. Maritime's real Genome.Reader now implements the shared byte-reader contract; actual full Maritime compilation and runtime with local native dependencies remain unverified. Production Maritime source was inspected for direct field accesses before replacing its private cursor implementation; no full native or Windows UI run is claimed.

I03 partial: bounded reader and array ingestion merged; next compare mask crossover and mutation/lineage variants and preserve file-backed/mass behavior. Continue incremental shared source selection; no new ant work or paid inference from the apps.

## Cycle 3 — Shared genetic operations (2026-12-07)

Delivered at 2cdf24ef43734abda85fa013de30945d18716019: GenomeMaskBlend now owns byte mask arithmetic, generated-mask array crossover and streaming cyclic-soil crossover. Real consumers: NativeGenetics, FilePond, Genefall.Pool, GermariumPlayground, Maritime Genome.cross. FilePond now delegates rotated-XOR ingestion to KeflexBits; NativeGenetics, GenefallBrain, Genefall.Pool and Germarium use existing FileCreature.flip. Preserve each consumer's RNG draw sequence, mask policy, output length, mutation selection and storage/lineage rules. Maritime still streams through its own readers and trims to the last nonzero byte; no additional genome-size memory allocation. No changes to lineage identities or saved files.

Evidence: GitHub Actions run 47918686506 succeeded; expanded run 47918895684 compiled all Ganglion sources and targeted Playground/Genefall classes and passed SharedGeneticsTest (16,777,216 byte combinations, cyclic soil/offset/trim reference tests, actual NativeGenetics and FilePond), existing supervisor genetics contract, FileCreatureTest, GenefallTest, GenefallBrainTest, SharedKeflexTest, IntegratedApplicationsTest, three IPC tests and GanglionTest. The expanded test compiler initially lacked PondAudio, fixed at 9175900003c8106407fb9c4153a8ad49387eb4ad. Full Maritime native compilation and Germarium Swing integration remain unverified. File-backed ingest, other variant crossover policies, and lineage storage remain separate rather than forcing equivalent behavior. No new dependencies or ant changes.

I03 core migration delivered; proceed to I04 with Ganglion LinearLayer and GenefallBrain/GenefallGraph dense/convolution kernels, using independent numerical reference tests and preserving different weight layouts, shape and activation rules. Remaining specialized genetic variants may be revisited where substantive duplication is demonstrated.
