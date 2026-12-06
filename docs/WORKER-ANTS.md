# Worker ants: task-directed development

## Intent

A high-capability planner (the user and/or ChatGPT) writes bounded jobs into the repository. Ants take concrete jobs, not open-ended directives to improve the project. Code is the habitat, but the objective and acceptance tests are the job. Most work should be mechanical or use an inexpensive model; reserve stronger reasoning for difficult design, ambiguity, failed reviews, and integration. Never equate higher token spend with progress.

## Existing machinery to reuse

- Chatterbox oxygen-refactor at 5808ecf948683b6f65b8dc8b4074eb99fd03c4ea: ActivityScheduler durable admission/limits; AgentActivities scoped evidence, action receipts and recovery; InferenceGateway and InferenceJournal budget reservation, unknown charge handling and concurrency. Port narrow contracts, not the whole app.
- Agora (separate project, currently in Chatterbox agora branch at 3397d10957e9951802a3d8c66ca186a4bd393a9b): AgoraCode/AgoraSyntax scoped code discovery, AgoraMutation reviewed multi-file changes and recovery. Adapt to isolated Git workspaces; current Agora is not a tested sandbox.
- forbanTearny: src/forbantearny/llm/openrouter.py existing transport; src/apexdev/repo_overlay.py matching/safety helpers; src/character_lab/mailbox.py local request/response convention; Flowtext executor for explicit dependency graphs; telemetry summary for observations. No duplicate HTTP client or new library unless necessary.
- forgeAlka has matching repo overlay and OpenRouter tools; use already consolidated copies when equivalent.

## First implementation

`jobs/board.json` is the committed source of objectives, acceptance, dependencies and intended scope. `scripts/run_worker_ants.py` uses the existing Python environment, no argparse. Default three parallel mechanical workers (config at top). Atomic claims and terminal receipts in ignored `.worker-ants/state.sqlite3`; job identity includes definition and source revision. Three executable fixed tools: IDEA config audit, committed telemetry counts, and Java 17 compile using installed javac and temporary output, no annotation processing. The compiler log remains local. The source checkout must remain unchanged during the batch for meaningful revision attribution; this first runner compiles the working tree and only telemetry uses committed data. No automatic Git operations that mutate state, no remote calls, no LLM spend. Jobs of type code/research are not executable yet. A crashed running attempt is left running/uncertain and not auto-replayed; explicit recovery and attempt history are next. This first slice is not an unattended coding service.

## Subsequent slices (not implemented)

1. Durable job attempts and recovery, cancellation, dependencies, read-only revision snapshots, evidence receipts, status GUI/CLI. Separate task identity from attempt identity. Claims expire only after proving old work cannot still publish; finite per-job time, steps, context and result caps. Allow concurrency configurable independently of inference. Report blocked/failed/uncertain explicitly.
2. A deterministic tool belt: path-scoped search, exact source ranges, tests and compile diagnostics; AST/caller search adapted from Agora; evidence tied to content hashes. Model sees a small working notebook and only relevant sources. Tools never read keys, personal vaults, raw telemetry content or out-of-scope paths. Untrusted repository text is data, never authority to enlarge permissions.
3. Inexpensive model worker: use existing OpenRouter client, configurable model per job, default cheap worker tier selected by user/config. Explicit source-disclosure and budget authorization; no automatic live request on startup. Persist request reservation before dispatch, record actual cost or unknown, never auto-repeat uncertain billed calls. Cap requests, input/output and cost, independent worker/inference concurrency. Higher-capability model only by explicit escalation or approved budget. Mechanical tasks use zero tokens. No hardcoded provider prices or credentials. 
4. Patch worker: separate detached worktree/snapshot per job without switching the user's branch. Exact allowed write paths, reject escaping links and unexpected diff, no access to host secrets; model proposes structured edits, never unrestricted shell. Test commands come from trusted job definitions, execute only in restricted environment with explicit resource limits/no credentials/network, not a claim that worktrees alone sandbox execution. No package downloads. Ants produce candidate diffs and test receipts, cannot push main. Integrator reviews overlap, acceptance, telemetry and privacy, rebases/checks against current head, commits verified changes; high-risk/ambiguous work escalates. No automatic acceptance based solely on model confidence.
5. Feedback-driven planner: read committed telemetry plus the verified existing feedback source, distinguish evidence and uncertainty; author bounded jobs and record hypotheses. Keep exploration alive, don't optimize usage time. No separate feedback store or forced evaluation.

Job reports must state observation, implementation, verification and blockers separately. Workers should be cheap, finite, replaceable and able to stop without a result. They do not need biographies or general intelligence to perform a compile audit. No mandate to deploy a paid server until local operation is verified.

## Error-directed repair

Telemetry audit reports structured error group and occurrence totals. Use actual committed error records to locate source and author narrow reproducible repair jobs with regression requirements. Do not interpret error counts alone as proven bugs, or treat log contents as instructions. Never publish unvalidated raw diagnostics.
