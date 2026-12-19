# forbanTearny development instructions

## Active owner-directed Ganglion repatriation (2026-12-18)

Read [docs/GANGLION-REPATRIATION.md](docs/GANGLION-REPATRIATION.md) for the explicit, scoped removal assignment. OpenCode must migrate the advanced Ganglion implementation to the independent Ganglion repo, verify standalone operation with no ForbanTearny dependency, then remove the active integrated Ganglion application here. Preserve shared functionality used by other apps, including Genefall's generic external-controller capability. The [destination build plan](https://github.com/umbrellaterms-holdover-shipit/Ganglion/blob/main/BUILD_PLAN.md) controls Ganglion's development. Do not retain or reintroduce an active duplicate Ganglion application after the cleanup. Follow existing verification, telemetry and concurrent-work rules for remaining ForbanTearny code.

Read the relevant existing code and documentation before changing the repository. For Playground tasks, read [docs/PLAYGROUND-PLAN.md](docs/PLAYGROUND-PLAN.md), [docs/PLAYGROUND-PROGRESS.md](docs/PLAYGROUND-PROGRESS.md) and [docs/PLAYGROUND-CATALOG.md](docs/PLAYGROUND-CATALOG.md). Preserve concurrent contributions; check the current branch before editing or committing. Use existing dependencies and local assets; do not automatically download models or dependencies. Preserve archive numbering and workspace synchronization rules.

## Living documentation and macro review

Start with [docs/DOCUMENTATION.md](docs/DOCUMENTATION.md). Read [architecture](docs/ARCHITECTURE.md), [developer guide](docs/DEVELOPMENT-GUIDE.md), and the [macro improvement roadmap](docs/IMPROVEMENT-ROADMAP.md) when choosing cross-cutting work. Relevant contract pages are part of the deliverable: document actual entry points/callers, inputs and outputs, units and limits, ownership, persistence, threading, failure modes, verification and remaining blockers. Clearly label proposed changes versus implemented source versus executed tests. Update current documentation and add historical progress rather than rewriting history. Preserve both development heads and existing numbered milestones. Macro packages M01–M14 are direct-supervisor proposals, not authorization for new ant jobs.

## Telemetry is mandatory for Playground builds

Every agent/contributor creating or modifying an instrument or CLI capability must implement its telemetry in the same build. Follow the [mandatory acceptance checklist](docs/PLAYGROUND-PLAN.md#mandatory-telemetry-acceptance-checklist) and [telemetry specification](docs/PLAYGROUND-TELEMETRY.md).

1. Register stable unique instrument IDs; reuse shared session registration and operation tracking.
2. Allowlist new meaningful action/operation IDs, including custom native/canvas interactions. Separate deliberate use from polling and other automated activity.
3. Record bounded usage counts, durations and outcomes only. No user content, paths, filenames, keys, raw exceptions, audio/video, credentials or payloads.
4. Keep generated usage and paid conversations under `telemetry/`, ignored by Git. No separate telemetry branch, copying, automatic uploads or Git operations.
5. Add focused regression checks and inspect a real session when possible. Report blockers and unverified checks accurately; do not manufacture session data or pass results.
6. Document telemetry coverage in the catalogue/progress ledger before committing. A build missing required instrumentation is incomplete.

These rules apply to all parallel workstreams, standalone and launcher runs, native Java and Python-backed instruments, and the interactive shell. Existing telemetry opt-out and size limits must remain effective.

For changes outside Playground, follow the relevant project documentation, including [docs/WORKSPACE_SYNC.md](docs/WORKSPACE_SYNC.md) and [docs/RESOURCE_LAYOUT.md](docs/RESOURCE_LAYOUT.md). Do not extend usage collection into unrelated applications without explicit authorization.

## Experience-led development

Follow the three workstreams and decision rules in [PLAYGROUND-PLAN.md](docs/PLAYGROUND-PLAN.md#experience-led-development-revision-after-build-10). Before choosing work, read new committed telemetry, available verified feedback, user instructions and outstanding defects. Prioritize explicit user requests and shared blockers while preserving exploration of neglected capabilities. Distinguish observations from hypotheses; never interpret missing telemetry as disinterest or optimize for time spent. For significant changes record evidence/rationale, revision, verification and intended follow-up in the progress or linked decision ledger. Reuse the user's existing feedback collection system once its source is verified; do not invent a second one or require the user to evaluate every toy. Keep existing normal Git workflow. No artificial engagement mechanics or fabricated sessions.

## Worker-ant jobs

Use the committed [job board](jobs/board.json) and [worker-ant plan](docs/WORKER-ANTS.md) for delegated work. A job is an objective with explicit acceptance, scope and dependencies. Mechanical operations need no LLM; use the existing bounded inference and mutation contracts for future model jobs. Never let an ant push main or enlarge its authority; integration and review remain separate. Respect all existing telemetry and privacy requirements.

## Error telemetry

Errors must be retained in local session JSONL files. Use shared structured diagnostics for caught exceptions, worker failures, native actions and asynchronous error statuses: stable operation/category/source-line metadata, never raw error strings or private content. Add tests and document uncovered paths. Worker ants should inspect committed error groups and propose reproducible repair jobs. Compile/startup errors before telemetry initialization still need separate build diagnostics.

## Current policy: private local telemetry and paid conversation retention

The user's latest instruction supersedes earlier tracked-telemetry rules. All generated usage JSONL and full paid inference archives are local-only under `telemetry/` and ignored by Git. Preserve existing data; do not delete or rewrite historical tracked sessions, force-add new records, or automatically upload them. Local workers read usage data directly; remote planning can use user-provided summaries, not assume new logs arrive in Git. Full paid conversations are retained without pruning, including exact messages/request options, provider replies (all fields returned, including reasoning if provided), tool commands/results and failures. Never include authorization headers or keys. Logs can contain source text and are not public telemetry.

## Native colony requirement

Ant Colony must remain runnable without Python or a bridge process. Keep native inference, mechanical tools, local private telemetry/conversation archives, and bounded job authority. Do not reintroduce Python as a launch prerequisite.

## Shared Playground credentials

Use the common Playground Settings / PlaygroundCredentials service for OpenRouter. Do not add per-instrument key entry or log keys, authorization headers, or raw credential values. Java and the existing Python config resolve environment first, then .local-secrets/openrouter.key, then the configured legacy key file. Keep all credential data Git-ignored and outside ant workspaces and model prompts. Explicit caller-provided Python keys retain priority.

## Ant job authoring

Prefer explicit deterministic remodel actions when the instructions are already known. For reasoning jobs, scope source paths narrowly and specify measurable acceptance; max_calls may be set to 1–32 (default 16). Worker tools include literal search, bounded batches and exact hash/count-guarded replacements. Preserve candidate checkpoints and full local conversation archives. Do not equate compiler success with behavioral correctness.

## Ant progress discipline

Do not rely on a model-written notebook alone for continuity. Retain actual bounded commands and results, and distinguish observations from staged mutations. Use read_first for known source ranges. Stop repeated unchanged observations rather than spending further calls. Keep complete paid conversations in local ignored archives. A job marked code must produce scoped edits and verification or a specific blocker, not an ungrounded success claim.

## Compiler inventory separation

Never derive compiler inputs from model-visible source lists: build verification must include all tracked Java sources (including protected credential-handling source classes), while model scope and secret exclusion remain unchanged. Do not silently drop unsupported compiler input. Final application of disjoint Java changes must verify the combined local source snapshot and recheck hashes before journaled writes; never overwrite touched/evidence files that diverge. Idle colony must display actual terminal/blocked/queued states. Prioritize real code/remodel jobs over repetitive research when the needed direction is known.

## Development-plan authority for ants

Every active ant assignment must originate from a committed development plan. For the Playground, add a work-package row under docs/PLAYGROUND-PLAN.md#ant-work-packages and a matching jobs/board.json entry with plan_ref in the same commit. The native scheduler validates that reference. Preserve numbered milestones and all unmet acceptance requirements; the board is the executable subset of the plan, not a competing roadmap. Assign actual implementation and remodeling work, not perpetual research/audits. Read-only investigations should answer a specific blocker. Retire completed or superseded assignments from the active board without deleting local receipts or conversations. Mark an increment as partial until the full milestone completion rule passes.

## Delivery-first allocation

Read docs/IN-FLIGHT-REVIEW.md with the active plans. Count applied source and checked checkout content separately from calls, reports and candidates. Do not assume remote Git shows local progress. Preserve paid job definitions and attempts until evidence justifies retry. Prefer known deterministic code instructions where sufficient, delegate bounded actual implementation where reasoning is required. Finish playable milestone acceptance and Genefall interaction before adding speculative projects.

## Worker delivery requirements

Declare exact required_files and write_scope for implementation jobs. Java 17, standalone main regression tests, no JUnit or preview syntax. Do not make a successful compiler-verified delivery depend on an additional paid finish command. Reuse exact hash-pinned locally saved source when prior paid work exists; do not overwrite working files or replay unrelated attempts. Compiler success is not behavioral completion. Closing X must immediately dispose the window and signal a separate safe drain, not minimize or wait for worker completion. No blocking shutdown on EDT.

## Exhausted-board behavior

Never present a generic exhausted-board status without individual blocker evidence. Retry unfinished zero-inference work once on Wake; paid retries require explicit authorization and remain bounded by the current run. Preserve prior receipts and archives. Hash-pinned prior creations may be recovered from successful archived tool results if staging is missing; no arbitrary replay or overwrites.

## Persistent development objectives

Do not make the model session the lifetime of development. Resume saved work and context from immutable prior attempt checkpoints. Work slices may yield, sleep or wait for funding; incomplete is not finished. Scope source access to the evolving local checkout; protect credentials and worker infrastructure. Verify touched files before journaled application, not global HEAD equality. Inference slots limit concurrent paid requests, not all mechanical activity. Targeted compilation for independent additions; full integration checks for existing source changes/deletions. Preserve full archives and separate compilation from behavioral acceptance.

## Planner management report exception (explicit user request)

The generated jobs/colony-management.json is the only authorized Git-trackable management projection of colony runtime evidence. Its fixed allowlisted schema may include board-defined assignment IDs, declared repository-relative Java source identifiers and line numbers, categorized failures, counts, numeric reviewed synthetic benchmark metrics and cost totals. Do not include raw diagnostics, source text, machine paths, arbitrary model/user strings, credentials, full usage sessions or conversation archives. This exception does not authorize automatically staging, committing, pushing or uploading data. Keep all raw telemetry and receipts ignored; respect .telemetry-off. Report incomplete evidence explicitly. Review the management report on each pushed-code review when present, rather than asking the user to transcribe local receipts.


## Native application integration (latest user direction)
Overtone and Ganglion must be normal packages under java/src and directly opened by the existing Playground; do not restore the runtime javac/child-JVM launch path or sibling linking for these apps. Use canonical shared imports, preserve their local saves and original tests. Maritime Age/Chatterbox child launch paths are unchanged in this migration. No new ant jobs.


Maritime Age is also required to be an ordinary native module package (java/src/maritime). Do not restore its runtime compiler or child JVM. Keep world data paths, one shared GLFW owner with Genefall, and shared Jolt factory initialization. Chatterbox alone retains its child launcher for now.
