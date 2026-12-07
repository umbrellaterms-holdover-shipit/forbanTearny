# Full applications in Playground

Ganglion, Maritime Age and Chatterbox are first-class tiles in the existing Playground. This is not a set of substitute toys: each launches the original application main class with its real source. The user has asked to suspend ant-led consolidation and approved using one merged local dependency directory.

Open the normal forbanTearny IDEA project and run Playground. Existing sibling directories should be beside it:

- forbanTearny
- Ganglion
- MaritimeAge
- Chatterbox

The first click on a tile copies the selected local application's Java source into applications/<repository>/ (plus Chatterbox's CSS), then builds it locally in java/out/integrated-apps. It uses the existing local checkout, including uncommitted source edits, so no network clone, pull, archive transfer, installer or package download is needed. Existing adopted source is never refreshed or overwritten automatically. The source snapshot marker does not assert a Git revision. Inspect the adopted source before committing it; no automatic publication. Subsequent opens reuse a fingerprinted build unless source, selected JDK or library metadata changes.

All application dependencies are read from the merged forbanTearny/lib directory (flat or nested up to three levels). Ganglion uses its existing Python worker in forbanTearny when required. Maritime Age uses LWJGL/JOML/Jolt and launches MaritimeGPU. Chatterbox uses JavaFX and LWJGL, with JavaFX modules/native directories selected separately; Oxygen is used when the corresponding local source roots exist, otherwise legacy chatterbox.Main. Use compatible versions of the native bundles and a suitable installed JDK for each application. The default is Playground's running JDK; a launch failure offers a local JDK chooser and remembers that choice. Chatterbox's current JavaFX SDK may need JDK 27. The launcher never installs or fetches dependencies.

The child JVM runs in its original sibling working directory for now, retaining world data, vault configuration, prompts, web assets and other original resources without migration. The original source directories are not edited. These are separate JVMs, not embedded Swing/JavaFX/GLFW panels; closing one app doesn't close Playground. Source is consolidated locally on first launch, but full standalone resource/data migration and reusable cross-application API extraction remain separate work. Keep the sibling directories until that migration is complete.

The launch layer uses background compilation, isolated classpaths, argument files for Windows path lengths, local per-run logs, and reports actual immediate process failures. A second click while a launch is pending or its process is running does not start a second instance. Fixed launch operation IDs are recorded on the existing launcher; internal child-window activity is not yet instrumented by Playground.

Supervisor fixture: java/tests/IntegratedApplicationsTest.java tests source adoption, exclusion of non-source files, real synthetic main compilation and execution, cache reuse, JavaFX module isolation and merged native paths. It does not exercise the original application GUIs. Full checkout compilation and actual Windows/native application launch are unverified. The development container could not resolve github.com; no test run is claimed. No ant assignments, budget changes, network downloads or cloud operations were performed in this increment.
