# Colony delivery and supervisor guide

This guide supplements [WORKER-ANTS.md](WORKER-ANTS.md), [AGENTS.md](../AGENTS.md) and the [macro roadmap](IMPROVEMENT-ROADMAP.md). It does not authorize new paid work or change budget. The current two-head direct-supervisor development decision remains in effect.

## Evidence hierarchy

A plan describes the objective. Board entries are executable assignments with explicit plan reference, scope, acceptance and prerequisites. A receipt describes an attempt. A candidate is staged source. Applied means accepted mutation reached a checkout; it does not imply user-facing behavior passed. A pushed revision is independently inspectable source, but cannot establish all unpushed local activity. Behavioral verification is separate from compile success.

Raw attempts and full paid conversations stay local and ignored, unpruned. The only authorized trackable operational projection is jobs/colony-management.json with fixed allowlisted fields. No automatic Git operation, no arbitrary source content or secrets. Report age, source revision and partial cost accounting every time historical evidence is used. Never ask the user to upload private logs merely because a remote planner lacks them.

## Historical case: 2026-12-07

Management report observed 21:21:56 UTC, source cf76b860735df7281b050e76b012ead0f03463a8. Counts: 182 total, 133 applied, 5 passed, 12 failed, 23 interrupted, 9 queued; no ready work, all 9 queued dependency-blocked. Multiple ConnectException events; cannot infer provider outage or current network state from those alone. Four repeated problem assignments had about $0.58 observed confirmed cumulative costs; unknown and truncated ledger fields prohibit treating this as total spend.

Kanban grid repair: 28 terminal attempts, repeated syntax diagnostic line 444 in staged source. Dashboard shell: 10 attempts, syntax errors in shell/test. Embedding query queue: 18 attempts, duplicate definition and other diagnostics. Corpus index I/O supervisor: 7 attempts. At report time none had matching checkout delivery. Main has since changed; check current source before repair. Do not infer line 444 exists on current main.

Dependency chain: embedding queue -> Germarium lineage UI -> Resonance Terrarium UI -> Thought Breeder UI -> Acoustic Ecology UI -> Patch Laboratory UI -> Language Garden UI -> Corpus Evidence UI -> Experiment Garden UI (some have extra dependencies). Kanban assembly is separately blocked by grid repair. The chain is evidence of admission bottlenecks, not proof all those interfaces are technically independent.

## Proposed admission model

Distinguish:
- Contract-ready: stable interface and fixture exist; an independent component can be staged.
- Source-ready: actual required implementation is available to the candidate compiler.
- Integration-ready: dependent deliverables satisfy relevant behavioral gates and can assemble.

Do not weaken genuine prerequisites. Replace artificial sequential UI dependencies with minimal source/contract dependencies only after checking imports and actual behavior. Track integration gate separately. Detect missing references, cycles, blocked fanout and eligible independent work. Report individual blockers instead of a generic exhausted state.

## Proposed escalation and recovery

1. Classify interruption, deterministic compiler/test failure, scope rejection, write conflict, dependency or unknown provider charge separately.
2. Fingerprint unchanged diagnostics with source revision/hash, check, normalized category and bounded location. Do not log raw exception text in usage telemetry.
3. When the same failure recurs without meaningful progress, stop automated retries and escalate to the supervisor. Threshold is a proposed implementation parameter, not authorization to spend.
4. Reuse exact hash-pinned staged source or successful archived tool output when authorized. Never replay arbitrary old mutations into changed files; check touched and evidence hashes.
5. Supervisor writes or reviews independent acceptance, resolves known deterministic defects without unnecessary inference, then verifies candidate and combined checkout. Preserve all previous archives.
6. Record applied files and acceptance separately. Retire completed/superseded board entries only with plan reconciliation and without deleting receipts.

Interrupted work is unfinished, not failed by definition; no paid retry without explicit authorization. Unknown provider cost is neither zero nor confirmed. Never encode the user's overall monthly budget into lower-level job definitions.

## Supervisor review checklist

Read current board, plan, source revision and latest management report; inspect actual candidate evidence if accessible. Pick a concrete blocker or usable deliverable. Write behavioral tests first where feasible. Avoid assigning the same broad research twice. Check source scope, fixture independence, compile environment, application-specific source roots, and concurrent work. Report what was inspected, staged, applied, executed, and still blocked. Do not conflate more inference slots with more useful progress.
