# Playground capability catalogue

Build 1 baseline, 2026-12-06. 102 stable initial capability IDs; grouped candidate rows are explicitly to be split during implementation. This is a source inventory, not a claim of runtime readiness. Source paths are relative to the prefix key; unqualified subsequent filenames in a cell are siblings of the preceding path. Dependencies are preliminary; inspect imports and assets at extraction. Each row is pending unless a progress entry says otherwise. Test default: deterministic local fixture and input/output assertion; interactive or hardware checks must be recorded separately. Existing consumers are the source applications/packages named in the source column; cross-consumer dependency mapping remains incremental.

## Source key

- F: forbanTearny main at b7b42d13704477298bdc1b2e27cd7879a3330780; paths are under src/ unless explicitly apps/, scratch/, scripts/, tests/ or src/.
- FA: forgeAlka main, O: Overtone main, G: Ganglion main, E: emdgaze main, FD: florian-diblet main, KG: keflerGids main, FL: flibbityGibbit main.
- C: Chatterbox main (02087046), A: distinct Agora project, Chatterbox agora branch (3397d109), X: Chatterbox oxygen-refactor (5808ecf9), paths relative to oxygen/src/chatterbox/ unless otherwise indicated.
- M: MaritimeAge prototype-06-habitation (f851862d). Other trees reviewed: dumbmachine main, MaritimeAge main. See PLAYGROUND-PLAN.md for URLs/repo names. Tree presence does not establish code behavior; source-specific claims derive from selected documentation and prior source inspection, with remaining candidates marked for review.

## Inventory

| ID | Build | Source | Dependencies / resources | Capability | Toy / acceptance |
|---|---|---|---|---|---|
| config | 1,3 | F:forbantearny/config.py | stdlib | Root and resource resolution | Inspect paths, precedence, explicit root |
| resources | 4 | F:forbantearny/resources.py | local files; optional models | Model availability | Inspect installed engines and missing paths |
| file-bytes | 2 | F:files/hasher.py; waves/chaos/gametes.py | JDK | Byte material inspection | File byte histogram, selection and offsets |
| ipc | 4,33 | F:forbantearny/ipc/channel.py | stdlib; local storage | Bounded acknowledged byte transport | Send/read/ack/skip and queue state |
| keflex | 5 | F:waves/chaos/keflex.py; G:src/Engine.java; A:src/chatterbox/AgoraDice.java | numpy; Java variants | Stateful byte randomness | Load, ingest, draw, reset |
| gametes | 6 | F:waves/chaos/gametes.py | numpy | Byte strands and padding/XOR | Inspect parents, mask and offspring |
| mutation | 6 | F:waves/chaos/evolve.py; prune.py | numpy | Genome evolution and pruning | Mutate and inspect bit changes |
| distribution | 7 | F:visualization/randdist.py; waves/chaos/agkov.py; agnder.py | numpy | Random sequence/distribution experiments | Compare generator outputs |
| pcm | 8 | F:forbantearny/audio/pcm.py | numpy | PCM/WAV roundtrip | Sample and format inspector |
| audio-gain | 8 | F:forbantearny/audio/effects.py | numpy | Gain, mono, resampling | Sliders and waveform |
| audio-devices | 8 | F:forbantearny/audio/devices.py | sounddevice; device | Record/play and chunk streams | Explicit capture and playback |
| tones | 9 | F:forbantearny/audio/tones.py | numpy; audio output | Oscillators and stereo pans | Frequency/pan controls |
| tone-mix | 9 | F:forbantearny/audio/tones.py | numpy | Phase-continuous layered mix | Add/remove oscillators |
| audio-analysis | 10 | F:forbantearny/audio/analysis.py; scratch/gensound/audobot_fft.py; audobot_wavelets.py | numpy/scipy/PyWavelets | Spectral and wavelet analysis | Live or synthetic signal plots |
| sample-compose | 10 | F:forbantearny/audio/composition.py | numpy | Audio sample composition | Select, combine, audition |
| pitch | 10 | F:scratch/gensound/pitchbench.py; realpitcher.py | inspect imports | Pitch estimation/experiments | Compare estimators |
| centroid | 10 | O:src/Sidewinder.java; CentroidTrail.java | JDK | Angular waveform and mass moment | Trajectory and window controls |
| speech-synth | 11 | F:forbantearny/speech/local.py; C:src/chatterbox/Speech.java | Kokoro/Piper assets | Local TTS | Text, voice, listen |
| speech-recog | 11 | F:forbantearny/speech/local.py | Vosk/Whisper assets | Speech to text | Audio to transcript |
| speech-stream | 11 | F:apps/emdremember/listener.py; recorder.py | Vosk; audio device | Streaming recognition | Explicit live capture and partial results |
| tokenizers | 12 | F:forbantearny/language/search.py; corpus.py; text.py | stdlib | Legacy token policies | Compare exact outputs |
| sentences | 12 | F:forbantearny/language/text.py | stdlib | Sentence splitting | Edit text, inspect boundaries |
| nlp | 12 | F:forbantearny/language/nlp.py | spaCy optional | Linguistic analysis | Select local model, inspect |
| word-garden | 13 | F:forbantearny/language/words.py; scratch/language/word_garden.py | stdlib; optional audio | Feedback word generation | Accept/reject and edit seeds |
| rank-search | 14 | F:forbantearny/search.py | stdlib | BM25 scoring | Query and score comparison |
| boolean-search | 14 | F:forbantearny/search.py | stdlib | Boolean postings | AND/OR and term inspection |
| archive-import | 15 | F:forbantearny/conversations.py; C:src/chatterbox/Imports.java | local exports | Conversation normalization | Synthetic/selected export preview |
| active-path | 15 | F:forbantearny/conversations.py | stdlib | Branch inference | Inspect selected path |
| chunking | 15 | F:forbantearny/conversations.py | stdlib | Chunk overlap and preprocessing | Adjust boundaries |
| dedupe | 15 | F:forbantearny/analytics.py; FA:src/apexdev/preprocessing/dedupe.py | inspect imports | Duplicate filtering | Compare retained items |
| quote-anchor | 15 | F:apexdev/indexes/quote_anchors.py; X:EvidencePassage.java | inspect imports | Source anchor and revisions | Select source and quote |
| code-windows | 15 | F:forbantearny/code_inspection.py | inspect imports | Code snippets/windows | Highlight selected source |
| lexical-metrics | 16 | F:forbantearny/analytics.py | inspect imports | Word/role/output measures | Plots and filters |
| code-signals | 16 | F:forbantearny/code_inspection.py; apexdev/code_inspection/task_classifier.py | inspect imports | Detect code/task signals | Compare classified snippets |
| doc-convert | 16 | F:apexdev/documents/conversion.py; docx_tools.py; pdf_tools.py; slides_tools.py; tex_tools.py; pandoc_tools.py | format libraries; optional pandoc | Document conversion | Preview and explicit export per format |
| sheet-export | 16 | F:forbantearny/spreadsheets.py | openpyxl | Spreadsheet/CSV export | Data preview and save |
| logic | 17 | F:meaning_interrogator/solver.py | Z3 | Entailment and contradiction cores | Edit assertions and inspect result |
| rules | 17 | F:apexdev/rules/rule_engine.py; validators.py | inspect imports | Rules and validation | Editable inputs and results |
| templates | 17 | F:apexdev/rules/template_engine.py; renderers.py | inspect imports | Template rendering | Live preview |
| dag | 18 | F:flowtext/dags/executor.py; interfaces.py | Flask; local registry | Named ports and nested graphs | Drag nodes and run locally |
| dsl | 18 | F:flowtext/dsl/compiler.py | inspect imports | DSL compilation | Edit and view compiled graph |
| llm-wire | 19 | F:forbantearny/llm/openrouter.py | stdlib; key only for live | Request construction and streaming | Dry run and explicit send |
| llm-cost | 19 | F:apexdev/llm/costs.py; rates.py; model_catalog.py; preflight.py | local rate snapshots | Preflight and estimation | Compare models and input budgets |
| llm-batch | 19 | X:InferenceGateway.java; InferenceJournal.java | JDK; mock provider | Concurrency and journal | Synthetic dispatch, replay and cost |
| lex-observation | 20 | F:dumbmachine_learning/db/database.py; corpus/ingest.py | SQLite; original schema | Sparse evidence | Inspect observed/unknown pairs |
| lex-query | 20 | F:dumbmachine_learning/queries/generation.py; selector.py | SQLite; inspect imports | Query generation and selection | Explore query candidates |
| active-learn | 20 | F:dumbmachine_learning/acquisition.py; active_sweep.py; learning/game.py | SQLite; offline oracle | Active information acquisition | Step/resume games |
| lex-latent | 21 | F:dumbmachine_learning/representation/latent.py; membership.py; signatures.py | numpy; schema | Sparse latent beliefs | Inspect predictions and known observations |
| grammar | 21 | F:dumbmachine_learning/grammar.py | schema; inspect imports | Grammar induction and constraints | Inspect substitution slots |
| learning-eval | 21 | F:dumbmachine_learning/evaluation/ | schema; inspect imports | Holdouts and learning curves | Plot fixtures |
| graph-force | 22 | C:src/chatterbox/GraphForces.java; GraphPositions.java | JDK | Force layout | Drag nodes and tune forces |
| document-graph | 22 | C:src/chatterbox/DocumentGraph.java; Vault.java | JDK; local fixtures | Links/backlinks | Select note and neighborhood |
| graph-traverse | 22 | F:apexdev/indexes/traversal.py; spines.py | inspect imports | Index traversal | Walk selected links |
| spatial-field | 23 | C:src/chatterbox/FieldGeometry.java; FieldMix.java; SoundField.java | JavaFX/OpenAL or cleared core | Spatial sound geometry and mix | Move through local clips |
| voice-cache | 23 | X:VoiceCache.java; VoiceArtifact.java; VoiceMixer.java | JDK; local fixtures | Cached speech and mix | Inspect and audition cached assets |
| audio-routing | 24 | O:src/AudioSources.java; AmplifierPanel.java; MixerPanel.java | JDK; optional devices | Live patching and gain/mix | Wire sources and meters |
| workspace | 24 | O:src/WorkspaceState.java; Overtone.java; C:src/chatterbox/WorkspacePane.java | Swing/JavaFX | Docking and persistence | Split, drag, restore |
| tensor-graph | 25 | G:src/Engine.java; LinearLayer.java; F:apps/ganglion/worker.py | JDK; optional Keras | Tensor evaluation | Build and inspect signal graph |
| callable-graph | 25 | G:src/Engine.java; AdaptiveLearning.java | JDK; optional Keras | Graph-as-function roles | Apply to sample input |
| neural-sources | 25 | G:src/AudioFile.java; RawFile.java; Webcam.java; Microphones.java | JDK; existing decoders/device | Streaming inputs | Select source and inspect |
| random-graph | 26 | G:src/RandomGraph.java; GraphGrowth.java; GraphPrune.java | JDK | Architecture generation | Generate and edit |
| adaptive-learning | 26 | G:src/AdaptiveLearning.java | JDK; optional Keras | Reward-based local mutation | Observe acceptance and score |
| population | 26 | G:README.md; src/GraphArchive.java | inspect implementation | Evolutionary garden/checkpoints | Audition, breed, select |
| gaze | 27 | E:src/gaze.js; tracking.js; F:scratch/gaze/emdgaze.py | local MediaPipe/OpenCV model; camera | Head yaw mapping | Calibrate and inspect |
| remote-control | 27 | E:src/remote.js; controller-data.js | browser WebRTC | Peer settings transport | Local mock / pair explicitly |
| world-growth | 28 | M:src/Geography06.java; World06.java; F:scratch/worlds/mapgrower.py | JDK or numpy | Procedural regions | Seed and grow |
| surface-mesh | 28 | M:src/Surface06.java; MeshPrep06.java; RhombicMesh.java | JDK; optional LWJGL | Surface geometry | Inspect generated mesh |
| material-look | 28 | M:src/Material04.java; Texture06.java; Genome.java | JDK | File-derived appearance | Pick bytes and render |
| matter-mass | 29 | M:src/Mass06.java; Scale06.java | JDK | Mass/scale rules | Compare equal volumes |
| bonding | 29 | M:src/Connections05.java; Cells06.java | JDK | Connected material | Add/remove bonds |
| physics | 29 | M:src/Jolt04.java; Physics04.java | local Jolt/LWJGL | Rigid bodies | Small scene |
| fluid | 29 | M:src/Fluid05.java | inspect imports | Fluid and buoyancy | Move objects |
| wind | 29 | M:src/Wind05.java; WindAnalysis06.java; Sailing05.java; WindAudio05.java | JDK; optional audio | Wind/sail/acoustic behavior | Field sliders |
| agent-walk | 30 | C:src/chatterbox/AntColony.java; X:SpatialAnts.java; A:src/chatterbox/AgoraPilgrimage.java | JDK; offline fixture | Navigation and trails | Step and inspect route |
| novelty | 30 | C:src/chatterbox/DiscoveryService.java; X:ColonyAttention.java; F:apexdev/noticing/engine.py | offline fixture | Novelty/attention mechanisms | Compare repeat avoidance |
| question-gen | 30 | F:apexdev/knots/generator.py; wander/generator.py; C:src/chatterbox/Engine.java | offline fixture; optional LLM | Question/exploration generation | Show input and outputs |
| agent-evidence | 31 | X:AgentActivities.java; Deliberation.java; EvidencePassage.java | JDK; mock model | Bounded actions/evidence | Step through actions |
| agent-scheduler | 31 | X:ActivityScheduler.java; UnattendedBudget.java; ExecutionPlacement.java | JDK | Scheduling and placement | Simulated jobs and budget |
| agent-revision | 31 | X:ChallengeReview.java; Precipitation.java; GuidebookAbsorption.java; QueenExperiments.java | offline fixture | Review/consolidation/genomes | Inspect proposals |
| ast | 32 | A:src/chatterbox/AgoraSyntax.java; AgoraCode.java | JDK; optional Python | Source syntax and calls | Click source and inspect AST |
| overlay | 32 | F:apexdev/repo_overlay.py | stdlib; temp files | Preview and backup overlay | Select disposable tree |
| patch | 32 | A:src/chatterbox/AgoraMutation.java; X:MutationService.java | JDK; temp files | Reviewed journaled mutation | Preview/apply/rollback |
| mailbox | 33 | F:character_lab/mailbox.py | stdlib; optional Drive client | Local/remote request correspondence | Local send/receive |
| replica | 33 | X:ReplicaCoordinator.java; ReplicaProtocol.java; ReplicaConflictResolution.java; RevisionManifest.java | JDK; local fixtures | Revision and conflict handling | Two local replicas |
| checkpoint | 33 | X:AntCheckpoint.java; X:../deployment/checkpoint_store.py; G:src/GraphArchive.java | JDK/Python; local fixtures | Durable state/checkpoint | Save/restore compare |
| training-data | 34 | F:apps/model_training/preprocess.py; FD:src/preprocess.py | existing dependencies | Dataset preparation | Preview extracted rows |
| train | 34 | F:apps/model_training/train.py; FD:src/train.py | local ML runtime/weights | Training and preferences | Inspect config; explicit execution |
| quantize | 34 | F:apps/model_training/convert_hf_to_gguf.py; src/conversion/ | existing converters/weights | GGUF conversion | Inspect architecture and output |
| local-infer | 34 | F:apps/model_training/infer.py; FD:src/infer.py | local model/llama runtime | Local inference/preference log | Choose completions |
| bell | 35 | F:bell_lab/synthesis.py; generator.py | numpy; audio | Bell synthesis | Adjust partials |
| planet-music | 35 | F:planetary_harmony/astronomy.py; music.py; renderer.py | inspect imports | Astronomical music | Select bodies and audition |
| voice-creatures | 35 | F:apps/creatures/; scratch/voice_learning/; scratch/violint/ | inspect imports; audio | Voice/instrument experiments | Inspect each family and audition |
| music | 35 | F:scratch/music/ | inspect imports | Composition experiments | Inspect each script and audition |
| pastoral | 36 | F:pastoral_sim/simulation.py; policies.py | inspect imports | Simulation policies | Step and compare |
| haartly | 36 | F:haartly/ | inspect imports | Audio/UI research family | Inspect operations before toy |
| m0 | 36 | F:m0_analyzer/ | inspect imports | Analysis/recording family | Inspect operations before toy |
| imagery | 36 | F:scratch/imagery/ | local model/assets if applicable | Image experiment family | Inspect and separate real operations |
| imagination | 36 | F:scratch/imagination/; scratch/rules/ | inspect imports; Z3 where used | Rule/world experiments | Inspect solver constraints |
| math | 36 | F:scratch/math/ | inspect imports | Math experiments | Identify and expose each operation |
| data | 36 | F:scratch/data/; scratch/bible/ | inspect imports; local data | Data transformation experiments | Use synthetic/cleared data |
| legacy-interact | 36 | F:apps/emdremember/; KG:src/EMDRemember/ui.py; F:scratch/fcces/ | inspect imports | Interaction experiments | Inspect controls and isolate machinery |
| godot-export | 36 | FL:index.js | original source absent | Generated Godot export only | Identify original source; no authored toy yet |

## Outstanding discovery and risks

- The package families and scratch families in docs/EXPERIMENTS.md have been mapped at family granularity; individual scripts with ambiguous purpose must be inspected and split into rows before calling the catalogue exhaustive. Include frontend and non-Python resources, and distinguish generated/vendor code from authored capabilities. Remaining work includes exact import graphs, test fixtures and matching overlapping behavior.
- Known missing original resources: Dumb Machine SQL schema and conversation fixtures (see BACKLOG.md; recheck current checkout before recovery). Do not fabricate originals. Model inventory is presence-only; no hardware/real model test here.
- Python/Java Keflex have different serialization assumptions. Preserve variants and establish explicit test vectors rather than forcing equivalence. Audio PCM and tensor contracts also differ.
- Source publication is authorized for user's own code; verify third-party rights and sensitive content before copying. No external source copied in Build 1.
- No new dependencies, paid calls, models or archive releases in this inventory.

## Implemented toy ledger

- file-bytes — Build 2: `java/src/capabilities/ByteMaterial.java`, `java/src/toys/FileByteExplorer.java`. Native JDK 17+, no external dependencies. Inputs: selected file or built-in sample, range/window; outputs: unsigned byte counts and hex/ASCII preview. Tested with `java/tests/ByteMaterialTest.java`; see progress for GUI limitations. Current consumer: standalone toy and optional Playground launcher. Read limit 16 MiB; no changes to source file. Not a replacement for existing genome hashing or ingestion.

- config/resources, file-bytes, tokenizers — Build 3: interactive Python access via `src/forbantearny/playground/registry.py` and `shell.py`. Existing config/model-inventory/language functions are called directly. Byte adapter is a separate bounded Python implementation for the CLI, not a port of Keflex. Named instances persist for the session only. Focused tests authored; execution pending (see progress). GUI Resource Inspector is still Build 4.

- config/resources and ipc — Build 4: standalone `java/src/toys/ResourceInspector.java` and `IpcPlayground.java`; shared `java/src/shared/PythonWorker.java`, `Json.java`, `PythonToy.java` and Python `playground/worker.py`. Inputs: existing interpreter, optional inspection root or UTF-8 message; outputs: resource paths/model presence or queue snapshots/received bytes. Local only; no model loads. Authored `tests/test_playground_worker.py` and `java/tests/PythonWorkerTest.java`; execution pending. IPC demonstration is single-process and disposable.

- keflex — Build 5: `java/src/toys/KeflexPlayground.java`, `src/forbantearny/playground/keflex_adapter.py`; original `src/waves/chaos/keflex.py` unchanged. Existing NumPy required. Fixed/clock start, file/sample, text ingestion, random/bits, state, genome distribution, rewind. Tests authored in `tests/test_playground_keflex.py`. Java/native variants remain a separate comparison task.

- gametes / mutation — Build 6: `java/src/toys/GeneticsPlayground.java` and `src/forbantearny/playground/genetics_adapter.py`. Real gametes padding/crossover; deterministic random-mask generation and distinct-bit flip mutation are explicit new toy policies. Inputs: files, mask or probability and seed, mutation count and seed; outputs: bit previews, ancestry-mask ratio, changed-bit count and optional exclusive .bin export. Legacy evolutionary populations and culling remain separate; no execution of generated files. Tests authored in `tests/test_playground_genetics.py`.

- distribution — Build 7: `java/src/toys/RandomnessLaboratory.java` and `src/forbantearny/playground/randomness_adapter.py`. Original Keflex and standard Python Mersenne Twister; file/sample inputs, fresh offset/seed, optional ingestion, bounded float draws, histogram, sequence, lag plot and descriptive statistics. Inspired by randdist.py; intentionally does not use its unbounded randint rejection loop. agkov/agnder language generation candidates remain pending, not alternate random engines. Tests authored in `tests/test_playground_randomness.py`.

- file-creature — supplementary instrument after Build 7: `java/src/capabilities/FileCreature.java` and `java/src/toys/FileCreaturePlayground.java`. Native bounded cyclic bit reader adapted from user-owned Ganglion `Engine.Keflex` (main), existing `ByteMaterial` read and shared `Theme`; new four-byte anatomical interpreter, bounded graph excitation, articulated rendering and explicit pulse sonification. Inputs: local file/sample, offset, cap, selected organ/bit; outputs: anatomy, byte provenance, visible signal and optional audio. Genetics exports are interoperable via files. Java 17+ only; no Python, neural engine, fluid simulation or external dependency. Tests: `java/tests/FileCreatureTest.java`; see progress for validation limits.

- pcm / audio-gain / audio-devices — Build 8: `java/src/toys/WavInspector.java`, `AudioTransformLab.java`, `AudioDeviceLab.java`, common `AudioInstrument.java`, `src/forbantearny/playground/audio_adapter.py`. Original PCM16 conversion, gain, mono, polyphase resampling, record and play operations reused. Source/current waveform envelopes and metrics, bounded files and recordings, explicit device I/O and new-file-only export. Focused tests authored in `tests/test_playground_audio.py`; real hardware unverified.

- Keflex embedding lab — supplementary geometry instrument: `java/src/toys/KeflexEmbeddingLab.java` and the existing Python Keflex adapter's read-only `embeddings` operation. Independent fresh original genomes, line-by-line ingestion, 1–512 dimensions, up to 32 entries, fixed start byte, Euclidean or cosine chord distance, classical metric MDS with variance/stress, exact distance table and selected vector preview. No trained semantic model or dependencies beyond existing NumPy. Standalone IDEA configuration and launcher tile; tests authored in `tests/test_playground_embeddings.py`.

- tones / tone-mix — Build 9: `java/src/toys/OscillatorPlayground.java`, `ToneMixerPlayground.java`, shared `ToneScope.java`, Python `tone_adapter.py`. Existing stereo_tone, loop_tone, pan_stereo, mix_tones. Inputs: stereo frequency/pan/amplitude, loop duration, ID-keyed targets and monitor volume; outputs: scope, phase, peaks and explicit local sound. Live session capped at 60 seconds and independent of offline block phase; hardware unverified. Tests authored in `tests/test_playground_tones.py`.

- File Creature pond revision: `java/src/capabilities/FilePond.java` adds bounded region sampling, mutation/crossover and swimming dynamics. File Creature now opens as a multi-creature pond, with four synthetic starters, click/drag ripples, double-click mutant hatching, random-region siblings, bit-mask hybridization, optional genome inspector and explicit pulse audition. Accepts files through 256 MiB inclusive; a short cyclic genome window of at most 384 actual bytes is read per creature, with exact source offset/wrap, no whole-file clone or persistent file handle. Source files are never written. Default random offsets, exact offset available in Genome inspector. Mutations/hybrids affect only the small expressed regions. Animated articulation, approximate anisotropic drag and a controllable environmental current are toy dynamics, not a fluid solver or neural engine. Cap 24 creatures. Regression source extended for boundary/region wrap, mutation and motion; compilation and GUI execution not yet verified.

- audio-analysis / pitch / centroid / sample-compose — Build 10: `signal_adapter.py`, standalone SpectrumPitchLab, WaveletPlayground, CentroidPlayground, CompositionPlayground. FFT and CWT adapted from scratch/gensound/audobot_fft.py and audobot_wavelets.py; actual shared estimate_pitch and crossfade. Centroid adapted from Overtone main src/CentroidTrail.java and Sidewinder.java (offline full-window equivalent, not live incremental capture). Existing NumPy; PyWavelets for CWT, SciPy for optional resampling and sounddevice for audition. Tests authored in `tests/test_playground_signal.py`. Legacy realpitcher processing deferred.

- audio-devices cross-cutting follow-up: `mic_adapter.py`, `shared/MicrophonePanel.java`; shared microphone controls for all nine existing dedicated audio instruments (WAV, transform, devices, oscillator, mixer, spectrum, wavelets, centroid, composition). See progress for live vs captured behavior. Tests in `tests/test_playground_microphone.py`.

## File Creature: continuous world and actions

File Creature: fixed 1000 × 1000 m periodic world (flat torus, not true spherical geometry), camera pan via middle/Shift-drag and wheel zoom; wrapped motion, rendering, hit testing, impulses and crossing midpoint. Direct left-drag holds a creature until release. Right-click places food; selected Eat seeks nearest food, contact consumes and briefly nourishes the creature. Make sound produces a visible call, excites nearby creatures and explicitly auditions PCM; audio device availability varies. Add random file selects an eligible direct child of a user-selected folder using reservoir sampling, remembers folder for this session, and samples a real genome region up to 256 MiB. No recursive or whole-drive scanning. Added regression source for wrap, hold/drag, actions and random selection; compilation/UI/audio not yet verified.

## File Creature: autonomous ingestion, spatial calls and wave field

Autonomous bite/call clocks derived from genome hue; manual Eat opens a contact-bite window, no seek force. Food and prey bytes undergo native raw-byte Keflex rotate-right/XOR, zero-padding to bounded region length; successful ingestion redevelops anatomy, removes consumed prey/pellet, and does not modify source files. Autonomous toggle, sound toggle; one bounded asynchronous stereo mixer uses wrapped distance gain, pan, low-pass, listener camera position and up to eight simultaneous calls, no microphone. Calls are generated from snapshot organs and emitted from fixed call origins. Wheel scroll pans vertically, Shift-wheel horizontally, Ctrl-wheel zooms, arrow keys pan. Autonomous wakes and call/eat waves propagate impulses, with hue-shifting layered relief ridges and corrected seam draw order. Telemetry: retained file-creature ID, explicitly registered custom frame, allowlisted button labels and native action IDs including bite/ingest/predation/call with autonomous events classified background, hatch outcomes, drag/pan/zoom/stir/food/poke and bit operations, audio queue/device outcomes. No content/coordinates in telemetry. Regression source extended; compilation, session/privacy runtime inspection, Windows UI/audio/performance not verified.

- Launcher cultivation: shared UsageHistory reads local usage sessions, uses stable instrument IDs, produces adaptive recency/cumulative-use illumination, and records structured load failures with existing UsageTelemetry. Regression source java/tests/UsageHistoryTest.java; runtime and Windows visual verification pending.

## Genefall — native first playable

Genefall Build 1: explicit user direction to reuse Maritime Age, not software reimplementation. Native renderer source extraction from habitation f851862d3737f5d535aac5132a50254369164ea1, existing local LWJGL/JOML jars at launch, Surface Nets and volumetric lobe/cave adaptations, session-only expanding genetic pool, varied growing trees, dropping fruit and seeds. No RL creature yet (Jolt/Ganglion extraction next). See docs/GENEFALL-PLAN.md for controls and limitations. Shared telemetry genefall ID, fixed allowlists, native deliberate/background operations; native focus/mouse look/close bridged, runtime session verification pending. No dependencies downloaded, numbered builds unchanged. Tests authored, native compilation/runtime not verified.

## Genefall local runtime correction

User explicitly directs copying code into forbanTearny, assuming the local lib directory has already been copied. Moved the extracted Maritime Age renderer sources to java/src/genefallnative; the IDEA Playground module directly references repository-root lib using the same module-library pattern as Maritime Age. Direct native invocation, no sibling detection, dependency chooser, reflection, runtime javac or custom classloader. Single-world guard retained, local compile worker updated to use lib/* and report missing required jars as blocked. Existing stable telemetry IDs/actions retained except the retired library chooser is no longer used (legacy allowlist retained for history). No binary jars committed or downloaded; local lib ignored to avoid accidental publication. Native compilation and execution remain unverified.

- Worker Ant Colony: `java/src/toys/AntColonyPlayground.java`, `ant_colony.py`, `ant_tools.py`, `playground/ant_adapter.py`, jobs/board.json. Real mechanical audits, bounded model tools, local candidate manifests and guarded authorized integration, compiler verification, configurable concurrency and live activity field. Telemetry ID ant-colony and fixed operations, background errors, private full conversation archive. Runtime verification pending.

- Ant Colony native replacement: capabilities/AntColony.java, AntWorkspace.java, AntInference.java, shared/RepositoryRoot.java. Existing GUI uses NativeToy, no Python bridge. Native receipts, compiler, full ignored archives. Native regression test added.

- Shared Playground settings: java/src/shared/PlaygroundSettings.java and PlaygroundCredentials.java, common Theme.frame Settings header button, shared OpenRouter key precedence for Java/Python, fixed telemetry settings operations, local ignored credential storage. Native credential test and Python precedence tests.

## Genefall Build 2.2a — physical player

Extracted Maritime Age Jolt04 native loader, physics filters, mesh bodies, CharacterVirtual capsule and ground/jump/extendedUpdate mechanics into GenefallPhysics. Native player starts grounded; walk 4.5 m/s, sprint 8 m/s, jump, gravity and true mesh collision. River render faces excluded from collision. Collision readiness gates movement; creative flight returns to prior physical location or known safe recovery. R recovers. Added reusable bone/hinge/force operations for next checkpoint. Existing local Jolt 8.0.0 jars required. Telemetry adds jump/sprint/recovery fixed IDs. No native execution, full javac or frame-rate verification yet; synchronous chunk generation remains. Player and creature contexts will be separate. Partial Build 2, not a completed playable milestone.

## Genefall Build 2 — First Steps integration

Connected isolated Jolt trial, default starter specimen, B grow from selected seed, V follow/free (walking cancels follow), J directional goal, T train/Y champion replay/U creature pause/I single step/O reset, 1 normal/2 accelerated/3 rendering-off accelerated, K/L local champion save/load. Player gravity/jump/sprint and world flora remain independent. Render actual bone poses and muscle activation; native bars and host labelled live sensor/region/muscle inspector. Fixed telemetry IDs, background episode events, no genetic payloads. Source-only integration: full javac/native execution, held-out learning improvement, Windows frame rate and real session logs unverified. Current limits: isolated trial uses 3×3 world chunks; no player-creature contact; no real contact sensors yet; sequential bounded ticks on render thread, no standalone headless runner; synchronous terrain meshing, no staged curriculum or full graph visual editor. Build 2 implementation checkpoint, acceptance not yet passed. No external checkout or new downloads.

- Ant Colony: native scoped literal search, batch tool dispatcher, count-guarded replace-all, staged mutation checkpoints and compiler-feedback repair before finish; expanded NativeAntTest and fixed telemetry IDs. Runtime verification pending.

## Genefall stabilization — terrain snapshots and exploration controls

Adapted Maritime Age MeshPrep06 owner-snapshot/CPU-worker separation. Live owner pins bounded immutable province records before submitting at most two jobs; worker computes Surface Nets and packs indexed render data, no GL/Jolt or live world access. At most one completed terrain upload/collision installation per frame; obsolete completed jobs discarded, current collision neighborhood prioritized. Planting no longer forces synchronous meshing. Creature growth and champion load wait for cached 3×3 terrain before creating native trial, startup queues automatic specimen as background. F1 releases/recaptures cursor for host inspector; minus/equal change sensitivity, diagnostics show frame time/chunk/job counts. Regression tests for snapshot equivalence after gene pool changes, fixed native action IDs. Limitations: Jolt collision creation and initial trial topology still synchronous; no standalone training worker/contact sensors yet. No real local telemetry available remotely (private policy), no native compilation or measured FPS verified. Source-only checkpoint.

## Genefall random world seed

Launcher Random file and Random folder… reuse FilePond.randomFile's read-only bounded eligible direct-child selection. First use chooses directory; subsequent click reads another eligible file and starts a fresh session-only world, safely waiting for previous native window to close. No dependency downloads, no filenames or bytes in telemetry, fixed random-file/folder actions; folder selection session-local. Selection randomness is external file sampling, not worldgen. Existing FileCreatureTest covers eligible random-file selection. Runtime/IDE compilation unverified.

## Genefall inventory binding and creature management

User explicitly specifies E for inventory. Added E toggle (also Escape in inventory), retained Tab flight and Q seed cycle, modeless Swing seed inventory with Creature Management button, live inspector and grow/follow/train/replay/pause/step/reset/goal/speed/save/load controls. Bounded native command queue confines mutations to game thread. Cursor released while open; world continues running; focus restored on return. Dynamic seed buttons recorded through fixed select operation, fixed management/inventory/back IDs and static button labels. Shovel, material inventory and hotbar remain pending. No runtime or full compilation verification, no local telemetry access. No dependency changes.

## Genefall Homestead checkpoint

Actual dig/deposit tool uses Maritime Age Brush06 connected traversal (copied) and Ray06 ray-triangle math, authoritative genetic material stock with 512-unit stack views, mouse-wheel selection, E inventory and creature management. Sparse terrain sample overrides are remeshed with revision-stamped immutable snapshots; obsolete worker results rejected, collision and GPU replacement together on owner. Coarse 4 m terrain sample units are conserved as counts, not exact cubic volumes; not yet Maritime Age's fine rhombic construction/bonded movable assemblies. M cycles 1/8/32 brush. Existing trials retain their original terrain until regrown; player sees edited collision. Session only, no actual native test or compile here. Added core conservation/revision regression cases. No dependency change. Fixed telemetry operations, no coordinates or genetic payloads.

## Genefall Homestead — inhabited terrain

Creature Management now releases the trained champion as a real articulated body into the player's Jolt physics system, on dry loaded terrain near the player. It receives neural decisions and muscle forces during the same fixed 60 Hz world steps, including while flying; no periodic episode resets for the inhabitant. The player and inhabitant share terrain collision revisions; dedicated trial physics remains isolated. Recall removes live bones only, preserves training specimen. J directs inhabitant, follow camera and live sensor/brain/muscle inspector prefer live creature. Stream radius adds a bounded 3×3 neighborhood around inhabitant, one live creature at a time; no full ecology yet. Train here queues new isolated trial from current terrain and existing champion, then Train starts learning. Maximum training no longer disables rendering; still bounded sequential training on render thread, not independent worker. No confirmed native runtime, performance or actual learning improvement. Source-only checkpoint, local libraries unchanged. Fixed native release/recall operations; no user data in telemetry.

## Genefall Homestead — orchard cycle

Fruit now collects each contained seed, including duplicates, into counted stock. Founder starts with eight planting seeds; known Keflexes remain in a specimen library for creature development even at zero planting stock. PlantSelected consumes one only on success. Scatter plants where possible and recovers rejected seeds. Tree morphology uses six genetically chosen growth rule families (upright, drooping, spiral, spreading canopy, dense branching, mixed leader/lateral branches), variation in bark/foliage/fruit/size and sequential branch development rather than globally scaled full skeletons. Fruit remains visible and collectible; seed distribution unchanged (target slightly over four). No new assets or dependency downloads. Regression cases authored for fruit counts; source-only, native runtime and full compilation not verified. Known limits: no persistent world save, no automatic germination, no fine rhombic voxel construction, one live creature, no independent training thread, terrain collision/learning validation pending.

## Genefall interface correction — native inventory and pause menu

User reported unintelligible Swing inventory/creature feed and destructive Escape. Extracted MaritimeGPU HUD shaders, texture/damage renderer, panel, slot and tool-icon drawing plus MaritimeInventory slot reconciliation/stack/cursor/quick-move mechanisms. Actual in-world HUD with 5 tool slots (only shovel and pitchfork populated), 10 supply slots, 30-slot paged inventory, counts, splits, move/swap, shift quick move, Ctrl click selection, independent tool and supply selection. E inventory; Esc pause, back/resume; native close button opens explicit discard screen; host close/restart asks confirmation. Pause stops live physics/learning/ecology, creature management runs only isolated learning. Creature page now shows actual physical poses and muscles, real neural graph activation, sensor and actuator bars, state/progress and staged controls. No save feature added; explicit unsaved warning. Full native launch and compilation unverified. Fine construction, persistence, independent training still open. No dependencies added.

## Creature workshop UI

Preview uses actual body-face triangles (bones and muscle geometry, excludes world goal), camera-space projection, depth sorting and directional shading. Automatically orbits at ~0.65 rad/s, drag changes yaw/pitch and holds chosen view, Orbit button resumes; left release and focus changes clear drag. Menu redraw ~22 Hz. Native seed crafting screen follows MaritimeGPU.drawCraft three-panel pattern: available inventory and hotbar centered, recipe left, selectable parent A/B and reusable mask roles right, craft one/all. Same parent requires two units; right click clears roles; selections do not reserve/consume until craft. C opens crafting on foot or inventory button works in flight. Seed counts/pool reconcile on successful craft, output selected; 512 per action cap. Actual source, no separate dependency. Tests authored in prior commit; no full compilation, native execution, or verified motion yet.

## Dedicated Brain Management screen

Creature page replaced miniature graph with a brain summary and Brain Management button. Native full-window Ganglion-style workspace: exact Ganglion dark palette, cubic cable and waveform plot drawing adapted from Ganglion.java at 5ce9add, toolbar, library, movable node cards, port wiring, canvas pan/zoom/fit, signal activity tint, selected-node inspector and live output scope. Real Dense nodes can be added/grown/pruned, widths and activation edited, primary and optional secondary inputs rewired to earlier regions. Sensor input and muscle aggregator fixed and previous motor outputs provide one-tick recurrence. Edits pause/rebase learning and preserve compatible weights; run/pause/replay/save/load wired to actual trial. Full graph topology saved (layout positions currently session only); no audio/webcam/function nodes, arbitrary cycles, Conv1D/GRU or full Ganglion engine, no actual native runtime or full compilation verified. Added fixed telemetry IDs only; no graph contents logged. No new dependencies.

## Genefall random graph, graph growth/pruning, and signal field

Explicit user request: prominent Random Graph (fresh 256-byte Keflex per action, adjustable 1–24 nodes), Grow Graph (+3 Dense/Conv1D), Prune Graph (selected processing region or weakest by current RMS, no selection required), retain Genetic reset. Existing add Dense/Conv1D uses fresh draw source. All graph operations validate and affect actual controller; automatic anatomy candidate is canceled before a deliberate topology replacement. Prune reconnects dependent primary paths and remaps surviving output weights; new output contributions initialized to zero for preserving edits. Random creature button creates fresh Keflex, grows specimen, registers successful specimen in pool/library without inventing planting seeds; no inventory prerequisite. Explicit random operations are the exception to genome-derived entropy. Aura rendered behind all cables/cards with radial gradients, 100x prior gain and 50x prior 12-pixel padding; display alpha clamps, radius scales with graph zoom. Added focused graph/prune/specimen tests. Native compilation, appearance and actual test execution unverified. No new dependencies. Fixed telemetry IDs for random creature/graph/growth/prune/graph-size/genetic reset, no contents logged.

## Explicit block workspace and Ganglion aura

Native node library now supports click-to-place or drag/drop Dense, Conv1D, Sensor and Muscle blocks, independent placement order and actual cable routing with cycle validation. Real automatically partitioned anatomical channels shown in inspector; output blocks accept up to two inputs and directly clamp signal to analog muscle activation. Delete/prune disconnects affected paths; clear either wire. Random/genetic graph defaults to two sensor and two muscle blocks; Grow Graph adds processing blocks. Legacy champions remain playable and inspectable; explicit Random Graph replacement intentionally starts fresh. Copied Ganglion SignalAura.java and adapted bounded heatmap resolution, published copies for changing physical tensors, 40 dB exposure sensitivity and wide radii. Tests authored for direct multiple I/O routing, disconnected motors, reverse node ordering, cycle rejection, continuous tension and archive. Limits 128 blocks/100k weights, 2 incoming cables per block, no instantaneous cycles, no full Ganglion engine port; native runtime/compilation unverified. No dependency changes. Telemetry fixed action IDs only.

## External Ganglion controller

Creature Management now offers Connect/Disconnect Ganglion as primary brain action; original local graph editor remains explicitly legacy. Separate Ganglion repo owns actual neural graph, uses Body Sensors/Muscle Output blocks and Body graph preset. Genefall specimen sends actual sensor vectors via background BodyIpc client and applies continuous returned muscle outputs; no filesystem operations in simulation callbacks. External mode runs real time, disables local body/brain evolution, supports transfer to released inhabitant and recall using new session, disconnect relaxes active muscle signals. Save external graph in Ganglion. Only one active body per IPC root, no external fitness/episode protocol or synced morphology evolution yet. Both repos must be updated/run separately. Fixed connect/disconnect telemetry action IDs; no payloads logged. Tests authored, full native build and cross-app run unverified. No new dependencies.


## Discovery wave (planned, ant-owned)

| Stable ID | Instrument | Interaction |
|---|---|---|
| discovery-ripple-pond | Ripple Pond | Touch water and watch rings meet. |
| discovery-rule-tapestry | Rule Tapestry | Grow a tapestry from a tiny rule. |
| discovery-magnetic-ink | Magnetic Ink | Move magnets through a field of ink. |
| discovery-gravity-orchard | Gravity Orchard | Plant attractors and watch seeds wander. |
| discovery-sand-table | Sand Table | Pour grains and sculpt slopes. |
| discovery-moss-window | Moss Window | Plant cells and watch a colony bloom. |
| discovery-path-loom | Path Loom | Draw a maze and weave a route through it. |
| discovery-paper-river | Paper River | Sculpt terrain and watch water choose its way. |
| discovery-crystal-table | Crystal Table | Grow competing crystals from seeds. |
| discovery-ink-diffusion | Ink Diffusion | Paint pigment and watch it spread. |
| discovery-orbit-clock | Orbit Clock | Compose moving circles into a drawing. |
| discovery-folded-light | Folded Light | Draw one line and let mirrors make a flower. |
| discovery-bead-abacus | Bead Abacus | Play with carries in colorful beads. |
| discovery-strange-atlas | Strange Atlas | Watch nearby seeds diverge in a chaotic map. |
| discovery-little-language | Little Language | Rewrite a tiny grammar and see it grow. |
| discovery-word-constellations | Word Constellations | Find unexpected neighbors among words. |
| discovery-phrase-press | Phrase Press | Cut two phrases apart and weave them together. |
| discovery-string-orchard | String Orchard | Breed little strings and see their family tree. |
| discovery-color-mill | Color Mill | Mix colors and grow a palette. |
| discovery-tile-weaver | Tile Weaver | Make mosaics by copying local patterns. |
| discovery-signal-garden | Signal Garden | Draw a signal and feed it through a filter. |
| discovery-echo-mirror | Echo Mirror | Sculpt a pulse into a pattern of echoes. |
| discovery-tiny-compass | Tiny Compass | Draw a route by turning a little compass. |
| discovery-domino-garden | Domino Garden | Set up a chain and knock it over. |

Existing Theme window registration and fixed action/operation IDs; no content telemetry. Pending until implementation exists and behavior is checked.


## Keflex Atlas

`keflex-atlas` — `java/src/toys/KeflexAtlas.java`, `java/src/capabilities/KeflexLenses.java`. Overtone-inspired tabbed split workspace, shared specimen and byte offset, independently pinned panes, 36 named visual lenses (existing native bit stream, text vectors and File Creature anatomy plus explicit new mathematical transforms). Bounded 4 MiB file reads, 16–512 draws, 24 panes; text ingestion uses shared native rotation/XOR. Explicit local files only; no dependencies, network or paid inference. Stable telemetry registration with fixed atlas-add/dock/close/pin and existing load/ingest/render operations; no content. See progress for verification.


Atlas revision: live acyclic lens routing, explicit float64/normalized/RGB encoding, export and promote, byte stepping and opt-in sweep, gradient plots, numerical hover, aspect-correct XY and geometry zoom. Fixed atlas-route/encoding/promote/export/offset/sweep operations; existing canvas counters and error reporting. No new dependencies or paid calls.

Atlas layout revision: local automatic and explicit saving of split tree, proportions, tabs, routes, output encodings and draw count; no specimen material, source paths, typed text, pinned data or external transmission. Restore invalid layouts to default workspace; drag docking target overlay. Fixed layout save/restore error IDs.

Atlas clock revision: three independent source banks A/B/C; per-lens offset, draw count and text override; live DAG and explicit previous-step connections (including self), simultaneous delay snapshots, manual step/reset and opt-in clock. Additional numeric decoders, network function, logistic orbit, word scatter, Bernoulli/logistic/shuffle. Output adds exact byte values and interleaved XY float64. Fixed clock, delay and parameter telemetry operations. Layout stores numeric overrides, bank and delay routing but not specimens, local text or delay state.

Atlas drawing revision: Draw freezes a line or scalar grid as an editable output; mouse strokes interpolate series or raster cells, release propagates downstream, turning Draw off resumes interpretation. New AtlasDrawing and AtlasFeedback helpers. Fixed atlas-draw-mode/stroke telemetry; no drawing payloads or persisted edits.

Atlas chrome revision: local custom tabs/dividers/buttons, compact scrollable grouped command dock, searchable lens catalogue, draggable lens tiles, tab insertion/reordering and edge docking. Existing atlas-add/dock/close telemetry and fixed command IDs; no global look-and-feel changes.

Atlas anatomy revision: native FileCreature.Motion canvas with gradient tissue, responsive energy pulses, animated limbs, zoom/pan/fit, selected organ inspector and one-bit pinned sibling, explicit sound via shared PondAudio, capture pose to downstream output and reconnect. Ordinary anatomy output remains the rest pose until capture; no implicit downstream clock changes. Fixed creature operation IDs; audio closes on window disposal.

Atlas mixer revision: each lens can preprocess its primary and second live source using circular bounded byte blend, sum, difference, multiply, XOR, AND, OR, interleave, mask and saturating gain; primary may be delayed. Immediate dependency validation traverses both inputs. Mixer routing and controls persist in layout. Fixed atlas-mix telemetry; no source contents saved.

Atlas material exploration revision: discover random file region from explicit folder using existing FilePond reader (up to 256 MiB source, 384-byte region), siblings at random/exact byte, expressed-region mutation, raw-byte meals from banks or lens outputs, masked crossbreeding, publish creature material into any bank. Variants hatch pinned alongside parent. Fixed discover and creature operation IDs. Folder and genome data not persisted.

Atlas temporal display revision: per-lens nonmodal visual controls, bounded distinct-frame overlays or bounding-box-center trails for numerical and XY lenses, decay, sensitivity, palette, fit/locked bounds, pan and zoom; separate sweep and feedback timing and byte stride. Visual settings persist, trace data does not. Fixed atlas-view-settings/trail-clear/timing telemetry; no sample logging.

## Overtone (full application)
- Stable instrument ID: `overtone`. Existing full dockable audio workspace imported at 80367e351626fe4e41db09db2df488e3082afa60; amplitude, Sidewinder centroid trail, mixer, amplifier, WAV and microphone sources, device selection, saved layout. Existing Playground grid, isolated cached child JVM, JDK 17, no new dependencies. Shared local-only window/input/launch telemetry, fixed add/dock/close/source operation IDs; other processor controls counted generically, detailed action attribution pending. Original upstream tests retained in applications/Overtone/tests; supervisor fixture extends IntegratedApplicationsTest. Windows devices, full compile and live telemetry unverified.

Atlas computational history revision: independent bounded compatible-frame recorder, current/mean/distinct-frame difference/center history/waterfall/range output modes. All live routes, mixers, clocked feedback, promotion and export consume the selected output, using explicit encoding. Nonmodal actual-output inspector and history length/reset; settings persist, samples remain session-local. Shape changes reset recording. Fixed history/output operation IDs.

Overtone persistence: local automatic configuration checkpoint every 1.5 seconds when changed and on normal close; original XML format retained, restore errors safely backed up, fixed save/restore failure telemetry. Regression fixture extended; runtime verification outstanding.

Atlas spatial revision: dedicated CPU-rendered interactive spatial walk, constellation, terrain and voxel field lenses; rotate/pan/zoom, inspect, wireframe, threshold and slice, persisted camera/display settings. Explicit coordinate triplets or row-major values remain routable through existing output/history/encoding APIs; camera does not change material. Fixed atlas-space-settings and existing canvas/fit telemetry. No new dependencies.

Atlas sculpt revision: freeze spatial walk/cloud for point movement, terrain raise/lower, editable voxel slice including empty cells, 24-stroke undo/redo, clear fields, radius/strength/density controls. Commit completed edits to existing computational history and output routing. Explicit reconnect discards local edits; export remains available. Fixed sculpt operations and canvas telemetry.

Atlas macro revision: default Prism shares one source across living anatomy, spatial walk, color mosaic and byte signal. Organ selection points to its source byte; bit flips transform all manifestations without patch routing. Cabinet sidebar explicitly collects immutable named material, byte offset and verified parent IDs for reopened-material descendants; local binary persistence (128 items, 16 MiB total, 4 MiB/item), family inspection, export and remove leaf. Laboratory layout retained. Lens output may be collected as encoded bytes, not a full restorable geometry object yet. Fixed cabinet/Prism/Laboratory operations, no payload logging.

Atlas Expedition: six actual native previews, bounded region sampling from current or collected material or explicitly chosen folder, optional one-bit variants, hold/open/keep, opt-in wandering, background worker stopped on leaving. Actual byte diversity and entropy metadata, explicit Cabinet save with known parent. Fixed expedition actions/background operation telemetry, no user payload logging.

Shared material shelf: explicit one-slot local snapshot with integrity identity, bytes and offset, non-consuming reads across JVMs. Atlas (Prism/Cabinet/lens/Expedition), File Creature (bounded hatch/share genome), File Byte Explorer (open at offset/share visible window). Fixed material-shelf-read/publish telemetry, no data logging. Cabinet remains persistent collection; shelf is not a queue.

Overtone material shelf integration: explicit byte sonification or validated WAV input on source and mixer menus, recent mono PCM16 WAV publication of source/mix; retained content-addressed WAVs support workspace reopen, actual sample rate in header. Background I/O, fixed shared shelf ops, no automatic audio publication. Cache retention manual for now.

## Current architecture: native Overtone and Ganglion
User explicitly rejected the runtime compiler / child JVM integration for Overtone and Ganglion. The complete existing Java source moved to `java/src/overtone` and `java/src/ganglion` and the original regression fixtures to matching `java/tests` packages. The ordinary Playground module compiles them; tiles directly invoke public openWindow() methods in the same JVM, no reflection, classloader, source discovery, separate JDK, child compiler, cache or sibling checkout. The old source directories and child enum entries are removed. Shared material shelf, neural/PCM/IPC capabilities and telemetry are ordinary imports; no manual dependency lists. Existing Overtone user-home workspace and Ganglion recovery/preferences retain their paths; Ganglion discovers the actual Playground root for optional existing Python-backed nodes. Each native app has one live window, independent close, and uses the common Swing theme without resetting other windows' global defaults. Overtone original dark custom painting remains; appearance under Nimbus needs visual verification. Ganglion window ID now resolves to ganglion; shared error diagnostics recognize both packages. Maritime Age and Chatterbox retain their current child launchers for now (not converted in this change). NativeApplicationTest references both actual native entry points and same classloader; original regression fixtures relocated. Compilation, Windows audio, and GUI lifecycle tests not executed in this environment.

## Native Maritime Age (current implementation)
User requested the same ordinary-module integration as Overtone and Ganglion. All 40 Java sources and 31 regression fixtures moved from applications/MaritimeAge into java/src/maritime and java/tests/maritime; the old source directories are removed and the provenance marker is retained. The existing Playground tile directly calls maritime.MaritimeGPU.openWindow(JFrame), with the standard IDEA classpath and local lib JARs. No runtime compiler, separate JDK, child JVM, cache, source linking or downloads. A dedicated native game thread owns GLFW/GL, never blocks the Swing event thread; existing world chooser and filesystem survey are retained. Existing LOCALAPPDATA/MaritimeAge/habitation (or existing override) world metadata, locks, save slots and sources remain unchanged. World selection refreshes Build03 paths and catalogue/cache and per-world audio/control/region settings paths; interrupted geology tasks drain before the next world can start. Shared NativeGraphics ownership prevents Maritime and Genefall running simultaneously because GLFW is process-global; shared JoltRuntime loads local 8.0.0 ReleaseSp native library and registers the factory once per JVM. Each game still owns its own physics systems. No new libraries. Existing legacy prototype no longer exits the entire JVM on window close. Native input/focus, launch and close-save telemetry uses existing local-only IDs and added fixed error IDs; no coordinates or source paths in telemetry. More granular gameplay action attribution remains outstanding. NativeApplicationTest and NativeGraphicsTest cover direct classloader wiring and exclusive ownership; Windows graphics, repeated world switching and actual saves remain unverified, as does whole-module compilation (execution environment cannot resolve GitHub and lacks merged local lib). Chatterbox alone retains the prior isolated launcher. No board or budget changes.


## Builder B01 (partial)

`playground-builder` — `java/src/builder/BuilderWindow.java`, `JavaBuild`, `PortTrace`, `TraceModel`, `BuilderExample`. Installed JDK only; explicit source/classpath, independent JVM, actual per-port/edge count and decay, fixed generated example and editable source. No payloads in trace; local live pipe, bounded history/log, separate allowlisted usage actions. `java/tests/builder/BuilderSmoke.java` passed in Linux JDK 21 with Java 17 source target and UTF-8 locale, using exact Git-blob-matched backend sources. Full Swing/Windows integration unverified. No editor/project model yet.

Builder B01 second increment: `BuildFingerprint`, `CompilerDiagnostics`, port inspector and display freeze. Classpath inputs are fingerprinted, not copied; stale builds are rejected. Approximate rates are interval estimates, not individual timing records. Fixed example graph remains, dynamic port list reflects child registrations. See progress for verification limits.

Builder B02/B03 initial design: `BuilderProject`, `ProjectHistory`, `ProjectIO`, `ProjectGenerator`, `DesignPanel`. Supported palette: frequency slider (20–12000 Hz), multiplier (0–1000 percent), actual NativeTones.mix oscillator (1024 stereo frames at 44.1 kHz), waveform and numeric display. No audio playback; generation produces direct calls, typed ports, per-edge traces and stable IDs. Fixed-size layout canvas, single input per node, acyclic event graph. Tests authored; not executed in this increment.

Builder additional palette: button emits configured number, constant emits at launch, clock emits increasing tick count at configured 20–10000 ms period (Swing EDT), offset adds integer, custom Java calls UserFunctions.transform(double). ProjectFolder provides source ownership and actual Java compilation. Reusable fragments copy internal edges with new IDs; crossing edges must be reconnected. No nested module boundary yet.

Builder registry: CapabilityRegistry describes all supported kinds (symbol, timing, units/configuration and behavior). NativeKeflex per-node state uses built-in sample; PCM RMS and bounded NativeSignal.pitch. No arbitrary method introspection yet.

Nested groups are persisted and crossing edges have independent boundary traces; no encapsulated module registry or public port naming yet.

Builder function laboratory: explicit recipes for NativeKeflex, NativeTones, NativeSignal, NativeFft, NeuralKernels, TextTokens and AudioMath; separate compiled child preserves state until reset. Bounded text/arrays and output plots, no audio playback or external resources. See ExperimentCatalog for signatures and limits.

ExperimentFixture saves bounded explicit call sequences and observed expected results, replays in fresh child, reports first mismatch. User-entered data remains local and is saved only by deliberate action.

Builder timing: TracePlayback immutable bounded aggregate observations, TimelinePanel local history replay and step; PortTrace completion timings are inclusive wall durations. WiringLayers filters the same typed graph by data/audio/time/event/state/presentation. Not new execution modes.

Builder execution: ExecutionPolicy and DispatchQueue define bounded serial worker/EDT/delayed lanes. Worker and Delay are numeric pass-through nodes; computational operations execute serially per instance away from EDT; visible sinks update on EDT. Queue signals expose admitted, dropped, processed and wait durations. No real-time audio guarantee or feedback loops yet.

Builder GL_VIEWPORT: shared.NativeScene, shared.SceneMesh, NativeClasspath. Real GLFW window in generated hybrid child, one scene; control speed mrad/s, output swapped frame count, measured CPU update/draw/swap. Local existing LWJGL/JOML and native JARs only. 3D example included. Native compilation/runtime not yet verified; no physics/terrain yet.

Builder UX correction: Ganglion-style free graph navigation and cable gestures, dark compact local chrome, direct port inspection, tools drawer hidden by default. Layout view remains separate. Graph placement currently session-local.


## Overtone — Pitchbench processors

Native XY Trajectory and Harmonic Balance are available in + Processor. Both accept the existing mono source routes (microphone, WAV, mix/amplifier output or material shelf). Shared PitchbenchAnalysis reuses NativeFft with the original Hamming window, 4096 samples; default pitch is explicitly the strongest nonzero FFT bin, not an inferred fundamental. RMS and harmonics use normalized PCM; 8 harmonic spokes normalized to the strongest, missing above-Nyquist harmonics zero, no peak for silence. XY independently chooses any available scalar metric (including individual harmonic magnitudes, time and rolling variability); 10–500 frame history, recent-bound axes, age-colored connected samples, invalid values break the path. Live observations approximately 30 Hz with bounded catch-up; static WAVs sampled across the clip for XY and final window for radial. No playback added. Workspace XML saves XY axis IDs and history length. Native same-JVM processor, no dependencies or Python. EDT work bounded to four 4096-point FFTs per view per refresh; actual laptop performance pending. Stable existing Overtone instrument/add/source/dock/close telemetry plus allowlisted overtone-xy-axis/history actions (no axis values, audio, or polling events). PitchbenchTest authored for synthetic FFT/RMS/ratios/silence, source sampling and workspace persistence. Compilation, Windows devices, UI and actual telemetry session not executed here.


## Harmonic Balance — six-anchor spectral memory

User-directed revision supersedes the original instantaneous eight-spoke radial view (XY metrics remain unchanged). Six f0-relative anchors, 24 intervals per adjacent harmonic pair (121 sampled spectrum points total, H1–H6), open seam H6→H1 rather than fabricating intervening frequencies. Magnitudes linearly sample the existing windowed FFT; oversampling is display interpolation, not independent resolution. Each frame normalized by strongest contour magnitude. Shared NativeSignal.pitch normalized autocorrelation estimates f0 (65–1500 Hz, rejects weak periodicity), rather than treating dominant bin as fundamental; no artificial f0 for silence/unvoiced material. No pitch smoothing or polyphonic separation yet. Six radial 64-bin recency-weighted occupancy heatmaps, 10–500 frames, adjustable persistent history. Invalid observations age the heatmap without inventing values; WAV samples across clip. New fixed telemetry action overtone-harmonic-history; no signal values recorded. Existing source routing and native module unchanged. Authored missing-fundamental, heat decay and persistence regressions; compilation, real audio, telemetry and performance remain unverified in connector-only environment.


## Overtone — joint fundamental inference

Harmonic Balance now uses reusable capabilities.FundamentalEstimator instead of the earlier single autocorrelation estimate. 40–2000 Hz search (also limited to at least three observed periods and below Nyquist); FFT-based normalized autocorrelation and cumulative mean normalized difference produce candidates, then up to 16 strong interpolated spectral peaks score harmonic alignment and penalize unnecessarily high harmonic orders. Missing fundamentals allowed, weak/noisy/nonperiodic signals rejected. Short recent prior (<120 ms) is only a 0.01 tie preference, never held through an unvoiced observation, reset or source change; no interpolation between notes. Bounded spectral refinement only near the temporal estimate. UI reports heuristic pitch quality rather than a calibrated probability. Existing XY peak-frequency semantics preserved. No new controls/telemetry IDs; existing fixed action coverage retained. New standalone synthetic fixtures for missing first/second harmonic, dominant upper partial, off-bin frequency, noise, DC, range, and octave transitions. Full compilation, actual voice/music, and real-time performance not verified by connector authoring; polyphonic inference remains out of scope.


## Overtone — resilient automatic workspace persistence

User reports configuration lost across runs. Existing native autosave was timer/normal-close dependent and discarded valid processor data on a malformed dock tree. Preserve ~/.overtone/workspace.xml and version. Start checkpoint immediately after visible layout, poll configuration every 250 ms (write only on change), debounce explicit actions, and flush before JFrame.dispose including programmatic disposal. XML writes sync and replace atomically where supported; rotate last valid snapshot to workspace.previous.xml. Validate processor membership before writing; malformed docking layout restores otherwise valid processors/routes/settings as tabs; damaged primary preserved and previous snapshot retried if full restore fails. Visible save status with path tooltip; existing fixed failure telemetry reused. Monitoring stays off on reopen to avoid feedback. Regression fixture extended for previous checkpoint and malformed layout. Actual Windows failure cause not confirmed without local file/log; compile and restart tests not executed here. Forced termination can still lose edits since the most recent checkpoint.


## Overtone — continuous spectral analyzer and rolling history

User reported whole history periodically cleared and almost no pitch on speech. Live catch-up previously cleared the deque whenever more than four hops behind, including normal GUI stalls. Keep sample grid, skip only excess/unavailable windows and evict oldest frames individually at capacity; real source changes still reset, XY breaks lines over missed intervals. FundamentalEstimator.analyze is a separate continuous mode (strict estimate API retained): relaxed temporal candidate gates, bounded spectral proposals when evidence is weak, and a low-evidence reference rather than a blank graph. Every valid PCM frame yields an f0-relative contour; silence uses zero magnitudes and zero evidence, does not vote into heat history; weak nonquiet spectra do vote. Recent reliable f0 preferred as continuity reference, quality shown rather than used as display gate. No new telemetry IDs. Tests added for rolling overflow, catch-up, noise, quiet reference and noisy voiced signal. Java compilation and real microphone performance not verified here.


## Overtone — 32k analyzer histories and spectral occupancy palette

XY Trajectory and Harmonic Balance share AnalyzerHistory.MAX_FRAMES=32768 in their frame spinner and workspace restore clamp. Sidewinder's seconds-based persistence is unchanged, but the centroid trail also enforces the common 32768-point safety ceiling. Live histories remain rolling; static WAV analysis still samples the selected number of available observations across the clip. Incremental removable variance and exact integer occupancy moments replace per-observation history scans and per-paint heat replay; the original direct calculations remain reference fixtures. Heat colors use a common hottest-bin reference across all six bars (not per spoke), purple through blue/cyan/green/yellow/orange to red; untouched bins retain the background and quiet intervals fade brightness using recent active weight. XY batches all retained segments by age and requests at most 10 Hz redraws above 4096 observations without reducing acquisition cadence. Existing history action telemetry and workspace keys reused; no additional payloads/dependencies. Tests authored for 32k rollover and heat/variance parity, palette and persisted limits. Compilation, GUI appearance and laptop performance remain unverified until local execution.


## Overtone — optional live contour

Harmonic Balance now offers a Live contour checkbox (default on), hiding only the instantaneous spectral line and its harmonic markers. Heatmap accumulation, rolling history, pitch readout and source analysis remain active and unchanged. Workspace XML persists the per-processor harmonicContour flag, defaulting to true for older saves. Fixed overtone-harmonic-contour telemetry counts deliberate toggles only. PitchbenchTest covers toggle/history preservation and saved visibility. Compilation and UI execution not verified here.


## Overtone — Spectrogram processor

Native + Processor > Spectrogram uses existing microphone, WAV, mixer and amplifier routing and shared NativeFft. A 4096-sample Hann window measures 512 log-frequency bands (20 Hz to Nyquist at normal sample rates), peak aggregation for wide bands and interpolated FFT samples for narrow bands. Absolute magnitude maps -90 to 0 dBFS through the exact Harmonic Balance purple-to-red palette; silence/background remains dark. Time axis X (newest right) or Y (newest top) is a projection of the same raster and can change without clearing history. Default 300, selectable 10–32768 rolling frames at approximately 30 Hz; byte-indexed raster uses 16 MiB at maximum, draws at most two ring spans, nearest-neighbor projection may omit narrow transient columns when heavily compressed. Up to four analysis windows per refresh; gaps are empty columns, source generation changes reset, hidden tabs continue acquiring, static WAV shows most recent available windows. Orientation and history capacity persist in workspace XML, not audio measurements. Existing Overtone launch/add/source/dock/close telemetry plus fixed overtone-spectrogram-axis/history action IDs (no values or signal data). SpectrogramTest covers tone placement, silence, rolling/gaps/resize, raster ordering, axis preservation and workspace round trip. Test configuration in .idea/runConfigurations. Compilation, real audio and UI performance remain unverified here.
