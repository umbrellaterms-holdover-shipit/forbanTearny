# Full applications in Playground

The original Ganglion, Maritime Age and Chatterbox desktop applications are committed inside forbanTearny. The user explicitly authorized publication of the selected application source. Original repositories remain private and unchanged.

| Application | Original revision | Imported content |
|---|---|---|
| Ganglion | f51664962ddd97de6c6596cec89b4eea5e033030 | 28 Java source and test files |
| Maritime Age | f851862d3737f5d535aac5132a50254369164ea1 | 70 Java source and test files from Habitation |
| Chatterbox | 5808ecf948683b6f65b8dc8b4074eb99fd03c4ea | 209 desktop/Oxygen source, CSS, prompt and web files |

Each imported file was checked against the upstream Git blob identity before its commit was published. The selected source does not include the Android app, Chatterbox's separate tests, dependency bundles, vaults, user worlds or local configuration.

Run the existing Playground in IDEA and click the desired application tile (including Overtone, described below). The launcher compiles the committed application source under applications/<repository>, using the merged local forbanTearny/lib and cached isolated JVM build outputs under java/out/integrated-apps. No first-launch source copying, Git publishing, library download or ant execution is required. A local JDK can be selected for each app on launch failure; use a compatible JavaFX SDK/JDK for Chatterbox. Ganglion still uses its existing forbanTearny Python worker for applicable nodes.

When a sibling application directory exists, it is used as the working directory to retain its existing world/configuration data; otherwise the consolidated application directory is used. Chatterbox's Oxygen development backend receives the committed application assets directory explicitly. Existing data and external resources have not been migrated; preserve old sibling directories and any needed speech assets until their runtime paths are verified. Child JVMs isolate the graphics runtimes and application lifecycles. No changes to the ant board or budget.

The source transfer is complete. Supervisor fixture java/tests/IntegratedApplicationsTest.java exercises committed source selection, cache, real synthetic main launch and library path isolation; full application compilation and Windows GUI/native execution remain unverified.

Consolidation I01/I02: Ganglion's isolated compiler explicitly includes the canonical java/src/capabilities/NativeFileChannel.java and BodyIpc.java; its former private copies and duplicate BodyIpcTest are removed. Both source trees compile independently against the same files; the shared file contents participate in the application build fingerprint. Unrelated Playground source does not enter Ganglion's compilation. The ordinary Playground IDE source root already includes the canonical files. Protocol and source implementation are unchanged, and no change to the user launch path is required.

## Overtone
Imported public Overtone revision `80367e351626fe4e41db09db2df488e3082afa60`: nine Java sources, five original Java regression fixtures, README and mixer design. Source blob identities checked before adding shared telemetry integration in Overtone.java. Click Overtone in the existing grid; it compiles with Java 17, without external JARs or Python, in its own cached child JVM. Its working directory is the Playground root for local telemetry; existing workspace stays at ~/.overtone/workspace.xml. Do not launch standalone Overtone simultaneously if both would save that same workspace. The original repo is unchanged. No assets or user data imported. Launcher and child window telemetry use stable overtone IDs; processor add/dock/close/source changes are fixed operations, other controls receive generic input counts, not audio, source labels or paths. Detailed mixer and Sidewinder action attribution and real Windows/audio validation remain open. IntegratedApplicationsTest extends the synthetic child compile/cache test. Tests authored, not executed here.

Overtone workspace persistence update: existing user-home XML format retained. Checkpoint at startup after layout, then every 1.5 seconds only if configuration changed, plus normal close. Restore divider locations after the window is laid out; unreadable original XML is backed up before new state can replace it (saving disabled if backup fails). Atomic local metadata writes on EDT; no audio or telemetry payload in workspace checkpoints, no periodic success telemetry, fixed structured failure operations only. WorkspacePersistenceTest extends live-session checkpoints; Windows/real session checks outstanding.


## Current build and lifecycle notes (2026-12-07)

The isolated launcher implementation is java/src/shared/IntegratedApplications.java and IntegratedApplicationLauncher.java. Explicit shared source lists cover actual dependencies of each child. Overtone uses the Playground working directory; other apps use existing sibling data directories where present, otherwise the committed application directory. Chatterbox's selected CSS resources enter the compiled cache; its assets directory is separately supplied. The fingerprint includes app, JDK, actual source/resource bytes and runtime JAR metadata. Cache hits require the main class to exist. New builds compile to temporary output, check source fingerprint again before publication, and launch an independent child. Build and run logs are generated under java/out/integrated-apps/<app>. Closing the launcher does not imply stopping existing children.

Known limitations from static inspection: cache revision/log retention and cross-launcher locking are not implemented in the reviewed source; launch errors generally offer a JDK chooser even if unrelated to JDK. See [roadmap M04](IMPROVEMENT-ROADMAP.md#m04--integrated-application-cache-and-diagnosis) and [runtime lifecycle](RUNTIME-LIFECYCLE.md). No new Windows run results are claimed.
