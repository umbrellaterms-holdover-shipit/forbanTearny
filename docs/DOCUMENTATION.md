# Documentation map

Start here for current technical orientation. The repository contains historical build records as well as current contracts; do not mistake a past plan or source inventory for a runtime result.

## Start and architecture

| Document | Use it for |
|---|---|
| [README](../README.md) | Overview and launch entry point |
| [Architecture](ARCHITECTURE.md) | Source map, runtime boundaries, ownership |
| [Developer guide](DEVELOPMENT-GUIDE.md) | IDEA, troubleshooting, tests and contribution checklist |
| [Integrated applications](INTEGRATED-APPLICATIONS.md) | App provenance, build and launch details |
| [Resource layout](RESOURCE_LAYOUT.md) | Assets, local state and migration history |
| [Workspace synchronization](WORKSPACE_SYNC.md) | Existing local source submission/update workflow |

## Instrument guides

[Playground instrument guide](INSTRUMENT-GUIDE.md) explains what to open and how to begin. [Keflex Atlas guide](ATLAS-GUIDE.md) documents Prism, Expedition, Laboratory, Cabinet and Shelf workflows. These are source-observed controls; Windows validation is separate.

## Development plans

| Document | Use it for |
|---|---|
| [Macro improvement roadmap](IMPROVEMENT-ROADMAP.md) | Prioritized cross-cutting work packages M01–M14 |
| [Playground Builder plan](BUILDER-PLAN.md) | WYSIWYG intent editor, generated Java, compilation and live port tracing |
| [Playground plan](PLAYGROUND-PLAN.md) | Numbered builds and Play roadmap |
| [Integration plan](INTEGRATION-PLAN.md) | Consolidation and canonical shared implementations |
| [Playground catalogue](PLAYGROUND-CATALOG.md) | Capability/source inventory and instrument ledger |
| [Progress](PLAYGROUND-PROGRESS.md) | Historical development, evidence and remaining checks |
| [In-flight review](IN-FLIGHT-REVIEW.md) | Historical project baseline; verify its date |
| [Agent instructions](../AGENTS.md) | Contributor obligations and privacy/delegation constraints |

## Runtime and data contracts

| Document | Use it for |
|---|---|
| [Runtime lifecycle](RUNTIME-LIFECYCLE.md) | Threading, hidden work, cancellation, benchmarks |
| [Material exchange](MATERIAL-EXCHANGE.md) | Shelf, Cabinet, formats, limits, future typed conversion |
| [IPC](IPC.md) | Existing filesystem message transport |
| [Audio](AUDIO.md) | Audio arrays, sample rates and transformations |
| [Speech](SPEECH.md) | Local recognition and synthesis |
| [Language](LANGUAGE.md) | Tokenizer policies and NLP |
| [Word garden](WORD_GARDEN.md) | Word-learning experiment |
| [LLM](LLM.md) | Existing transport and explicit live requests |
| [Shared capabilities](CAPABILITIES.md) | Python capability APIs |
| [Experiments](EXPERIMENTS.md) | Historical research inventory |
| [Consolidation history](CONSOLIDATION.md) | Prior migration and retirement records |

## Colony and telemetry

[Worker ants](WORKER-ANTS.md) describes the native scheduler and evolution of its design. [Colony delivery](COLONY-DELIVERY.md) covers evidence, admission bottlenecks, escalation and candidate recovery. [Telemetry specification](PLAYGROUND-TELEMETRY.md) covers current local-only session rules. The current plan and AGENTS control authorization; this map does not grant new paid work.

## Maintenance

Keep a living contract separate from historical progress. New documentation should identify implementation versus proposal and actual source revision or verification. Add new pages here, link them from their relevant plan, and update them with behavior changes. A useful page explains why the code exists, how to use it, invariants, boundaries, examples, failure modes and what remains unverified. Do not add prose solely to inflate documentation volume.
