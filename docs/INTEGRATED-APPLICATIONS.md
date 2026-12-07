# Full applications in Playground

The original Ganglion, Maritime Age and Chatterbox desktop applications are committed inside forbanTearny. The user explicitly authorized publication of the selected application source. Original repositories remain private and unchanged.

| Application | Original revision | Imported content |
|---|---|---|
| Ganglion | f51664962ddd97de6c6596cec89b4eea5e033030 | 28 Java source and test files |
| Maritime Age | f851862d3737f5d535aac5132a50254369164ea1 | 70 Java source and test files from Habitation |
| Chatterbox | 5808ecf948683b6f65b8dc8b4074eb99fd03c4ea | 209 desktop/Oxygen source, CSS, prompt and web files |

Each imported file was checked against the upstream Git blob identity before its commit was published. The selected source does not include the Android app, Chatterbox's separate tests, dependency bundles, vaults, user worlds or local configuration.

Run the existing Playground in IDEA and click any of the three tiles. The launcher compiles the committed application source under applications/<repository>, using the merged local forbanTearny/lib and cached isolated JVM build outputs under java/out/integrated-apps. No first-launch source copying, Git publishing, library download or ant execution is required. A local JDK can be selected for each app on launch failure; use a compatible JavaFX SDK/JDK for Chatterbox. Ganglion still uses its existing forbanTearny Python worker for applicable nodes.

When a sibling application directory exists, it is used as the working directory to retain its existing world/configuration data; otherwise the consolidated application directory is used. Chatterbox's Oxygen development backend receives the committed application assets directory explicitly. Existing data and external resources have not been migrated; preserve old sibling directories and any needed speech assets until their runtime paths are verified. Child JVMs isolate the graphics runtimes and application lifecycles. No changes to the ant board or budget.

The source transfer is complete. Supervisor fixture java/tests/IntegratedApplicationsTest.java exercises committed source selection, cache, real synthetic main launch and library path isolation; full application compilation and Windows GUI/native execution remain unverified.

Consolidation I01/I02: Ganglion's isolated compiler explicitly includes the canonical java/src/capabilities/NativeFileChannel.java and BodyIpc.java; its former private copies and duplicate BodyIpcTest are removed. Both source trees compile independently against the same files; the shared file contents participate in the application build fingerprint. Unrelated Playground source does not enter Ganglion's compilation. The ordinary Playground IDE source root already includes the canonical files. Protocol and source implementation are unchanged, and no change to the user launch path is required.
