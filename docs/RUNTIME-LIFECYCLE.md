# Runtime lifecycle and responsiveness

Status: current behavior inspected at 9d136203; design and tests below are proposed. See roadmap M02–M04/M09. No performance results are claimed.

## Current concurrency map

| Component | Mechanism | Ownership |
|---|---|---|
| NativeToy | SwingWorker per accepted operation; busy gate; display callback on EDT | Per toy window |
| Atlas | Swing timers for creature animation, feedback, offset sweep; SwingWorker for file/expedition sampling | Per Atlas window |
| File Creature | 16 ms Swing timer, own audio lifecycle | Per creature window |
| IntegratedApplicationLauncher | SwingWorker for compile/start; Process.onExit callback | Launcher JVM |
| IntegratedApplications | synchronized compile/start method, child process, fingerprinted class directories | JVM-local synchronization |
| Ganglion | single scheduled engine executor, independent device and graph state | Native Ganglion window |
| Overtone | Swing timer, processor-specific audio workers and workspace checkpoints | Native Overtone window |
| Ant Colony | native scheduler and worker/compile slots | Colony run; separate policy from ordinary toys |

Swing timers execute their action on EDT. A background worker can still saturate CPU or heap. Hidden UI does not by itself stop a timer. The native work helper ignores calls while busy and marks disposal when closed, but does not retain the worker to cancel. Do not treat these as proof that every instrument freezes; profile actual workloads.

## Proposed work classes

| Class | Example | Admission and cancellation |
|---|---|---|
| Replaceable preview | search text, projection, slider lens | newest request wins; bounded pending slot, discard stale result |
| Ordered mutation | keep specimen, save graph | serialize; explicit success/failure; never silently drop |
| User-driven background task | import/index/export | visible progress, cooperative cancel, bounded work |
| Real-time | audio, physics, neural tick | own timing and deadlines; avoid generic request pool and EDT work |
| Paid/external side effect | inference or remote mutation | explicit authorization, durable accounting; cancellation is not proof of no charge |

A small native helper should capture immutable input and generation, do work outside EDT, then apply only if owner remains open and generation matches. Cancellation tokens must be checked at sensible chunk boundaries; interruption alone is not a guarantee. Never wait for a Future or process on EDT. Keep mutation transaction ordering separate from replaceable visual updates.

## Window lifecycle contract

Opening: construct UI cheaply; initialize expensive resources asynchronously; show availability or clear blocker. Active: update only as needed; deliberate inputs distinct from automated activity. Hidden: dormant by default, except explicitly active audio/feedback/simulation or required upstream dependencies. Closing: stop UI timers and invalidate callbacks; dispose immediately; cooperative cancel and resource cleanup off EDT when blocking; preserve durable saves. Closed: no callbacks into disposed components, no lingering owned threads/handles. A child JVM is not implicitly owned by a particular launcher window.

Do not conflate focus, visibility, activity or intent. A user can deliberately leave music playing while another app is focused. Expose explicit keep-running state when it matters.

## Dirty evaluation

A computational graph can maintain material revision, parameter revision, topology revision, upstream output revision and clock generation. Cache by the meaningful dependency set, not screen repaint. For Atlas, a live source of a visible pane must still evaluate even if its own tab is hidden. Delayed feedback is a separate time boundary; do not convert it to an immediate cycle. Pin/edit/history semantics require golden regression before replacing evaluation. Repaint uses immutable computed view; history capture happens at meaningful sample boundaries.

## Resource budgets

The user's machine has limited CPU capacity and no discrete GPU. Avoid fixed system-wide assumptions about throughput. Record real workloads with input sizes, pane count, graph nodes, visible state, source revision and device constraints. Use bounded queues, byte caps and work chunks. A governor should coordinate background CPU work without interfering with audio deadline threads. Separate child JVMs can optionally coordinate through local opt-in state; do not require a server. Do not introduce new library dependencies simply to coordinate work.

## Measure before claiming improvement

Use reproducible synthetic inputs and record cold versus warm runs. Track EDT delay (posted callback timestamp to execution), p50/p95 compute duration, cancellation latency, discarded stale results, active worker count, heap or bounded data size, tick deadline misses. For Atlas compare hidden/visible panes, explicit feedback and offset jumps. For Ganglion compare same graph and input before/after execution-plan caching. For integrated apps record cold compile, cache hit, missing-library path, active revision retention. Do not substitute frame rate or compiler success for behavioral evidence.

## Suggested regression fixtures (not implemented here)

1. Rapid preview A/B/C with intentionally reordered completion; only C displays.
2. Close during cooperative work; no blocking close, no post-disposal UI update.
3. Two ordered saves; both succeed or second has clear failure, never disappears.
4. Hidden idle pane receives zero animation work; live upstream path remains correct.
5. Change a graph connection during queued evaluation; stale frame cannot overwrite newer state.
6. Launch cache retains running revision and does not touch user data.
7. Failure categories show appropriate recovery actions and structured privacy-safe diagnostics.

Telemetry: use fixed IDs, distinguish automated/deliberate work, no raw source material or paths, honor opt-out. Full paid archives remain private. See [PLAYGROUND-TELEMETRY.md](PLAYGROUND-TELEMETRY.md).

Native Maritime Age: one dedicated game thread, shared GLFW ownership with Genefall, process-lifetime Jolt factory, independent physics systems, world-specific save paths refreshed before startup; geology worker drains before releasing ownership. Windows behavior and shutdown duration are unverified. Chatterbox alone retains isolated JVM lifecycle.
