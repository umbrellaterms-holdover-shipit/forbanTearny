# Playground instrument guide

Current source baseline 9d136203, 2026-12-07 Pacific. For a complete source inventory see [PLAYGROUND-CATALOG.md](PLAYGROUND-CATALOG.md); this is a practical orientation, not a guarantee of runtime readiness.

## What to open

| Interest | Instrument | Starting action |
|---|---|---|
| Many interpretations of material | Keflex Atlas | Sample in Prism, change a bit |
| Living file-derived entities | File Creature | Select a creature, inspect its genome |
| File bytes and windows | File Byte Explorer | Open a local file or receive Shelf |
| Genetic experimentation | Germarium | Breed built-in parents, mutate offspring |
| Sound and shape | Resonance | Choose Chirp or Pulse, audition |
| Exact source text | Text Repository | Choose the relevant corpus/source and search |
| Full audio workspace | Overtone | Open original processor/mixer UI |
| Neural signals and learning | Ganglion | Build or randomize a graph; inspect activity |
| Physical world and creatures | Genefall | Enter world; use body/brain management |
| Ocean and building | Maritime Age | Launch full world application |
| Knowledge and listening | Chatterbox | Open existing vault workspace |
| Development work | Ant Colony | Inspect job evidence; do not start paid work without authorization |

All these use the existing launcher; original standalone instruments remain reachable in its footer menu. Discovery instruments are conditionally registered if their delivered class and static show method exist.

## Native instruments

**Atlas**: see [ATLAS-GUIDE.md](ATLAS-GUIDE.md) for the full guide. Cabinet, Prism, Expedition and Laboratory are distinct experiences, not separate applications.

**File Creature**: java/src/toys/FileCreaturePlayground.java. A pond of file-derived creatures, with Pause, Genome, Autonomous and Sound controls. The genome inspector permits exact-byte hatching and bit changes; material handoff is explicit. Uses a frequent Swing timer and local audio; close stops its timer and audio. Disable sound or pause for less activity. See [material contract](MATERIAL-EXCHANGE.md) for the difference between shared bytes and hatched region.

**Germarium**: java/src/toys/GermariumPlayground.java. Select Parent A/B, seed, Breed, Mutate, Feed text, Grow word field; Save offspring exports material. Reset returns child to a clone of parent A. A shared text retrieval integration has landed in recent commits; verify exact passage behavior and current UI before describing it as a complete lineage workspace. Use built-in parents before opening large personal files.

**Resonance**: java/src/toys/ResonancePlayground.java. Chirp, Pulse, Open WAV, Stereo tones. Audition at 12% or stop playback, Pin sound, Crossfade and Save WAV. The source material and pinned clip are separate values. Actual output depends on the local audio device; no microphone or recording should be initiated implicitly.

**Text Repository**: java/src/toys/CorpusPlayground.java and NativeCorpus. Local archive indexing and search plus newer live Chatterbox source integration. Local archive and running-vault query are different source modes; source switches should invalidate stale selection. Preserve exact passage anchors and provenance. Search performance and source eligibility are ongoing improvements; do not assume large archive indexing is instantaneous. Verify source, query and result before using it as evidence.

## Full applications and shared capabilities

See [INTEGRATED-APPLICATIONS.md](INTEGRATED-APPLICATIONS.md) for the installed JDK/local library requirements, isolated process lifecycle and source provenance. Overtone is a real dockable processor/mixer application, not a substitute toy. Ganglion is the real graph editor/engine, distinct from Genefall's body/brain UI. Chatterbox is the knowledge/vault application, not Agora. Maritime Age is the original world/sailing application, not Genefall.

Ganglion's graph repair and random graph generation have different goals: repair seeks valid compatible wiring, generation explores topology. Concurrent commit cefd30f9 adds stochastic GraphRewire, source-use competition, previous-wiring state and Conv2D surfaces (16x64 input packing, up to four inputs and sixteen filters). This is the existing exploration implementation to improve, not a reason to add a second one; runtime diversity, undo and performance still require verification. Its engine has separate timing from ordinary Swing display. See roadmap M08/M09 for planned measurement and evolution.

## Discoveries and original instruments

The launcher contains conditional discovery tiles across simple rules, geometry, dynamics, language and signals (e.g. Ripple Pond, Rule Tapestry, Magnetic Ink, Path Loom, Little Language, Signal Garden). Their presence depends on actual class delivery. Do not describe unavailable tiles as playable. Original instruments include Byte Explorer, Resource Inspector, FileChannel, Keflex, Genetics, Randomness, WAV and audio tools, Embedding Lab, oscillator/mixer, spectrum/pitch, wavelet, centroid and composition.

## How to evaluate a toy

Prefer an immediate local default and a single meaningful manipulation. Ask whether consequences are visible or audible, whether the interaction can be repeated without bookkeeping, and whether a discovery can be kept or transferred when appropriate. A toy is not a product that needs its own launcher, account, dashboard or mandatory setup. Record genuine feedback; lack of telemetry does not prove lack of interest. A synthetic test is not an aesthetic judgment.

## Further documentation

Per-instrument contracts and guides should expand incrementally as behavior is verified. Document exact controls, defaults, input/output, state, persistence, cancellation, limits, known failures and actual tests, not aspirational feature lists. See [DEVELOPMENT-GUIDE.md](DEVELOPMENT-GUIDE.md).
