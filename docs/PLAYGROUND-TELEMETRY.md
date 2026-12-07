# Playground usage telemetry (schema 1)

On by default at the user's request. One file per Java JVM (launcher and child instrument windows share a session), or per interactive Python shell. Files are created automatically in `telemetry/sessions/`, ignored by Git. Use normal IDEA commit and push on your existing branch. No copying files, switching branches, automatic Git operations, separate upload process or credentials. Close applications before committing for complete records. The repository is public: dates, usage patterns and Git author metadata can be public. For opt-out create an empty ignored `.telemetry-off` in the repository root or set `FORBANTEARNY_TELEMETRY=0` before launching.

## Recorded data

Session UUID, UTC date, elapsed relative time; instrument opens/closes; approximately ten-second incremental usage buckets (also flushed on close and shutdown); shown/focused/active milliseconds, fixed control categories, allowlisted button labels and named Python operations, success/failure counts and duration. Active time means focused with a keyboard/mouse interaction in the previous 30 seconds, not a measure of enjoyment. No keys, typed text, mouse coordinates, slider values, file names or paths, device names, corpus contents, microphone samples, request/response bodies, exception details or API keys. Unknown identifiers are reduced to generic labels. No persistent device or user ID. Dialogs excluded. Explicit button action counts and input counts are separate; some programmatic actions may be counted, automatic renders and initialization may appear as ordinary operations. Known periodic mic/mixer/corpus polling is classified separately. Native toys get UI engagement, not detailed algorithm outcomes; future toys should use shared Theme.frame and PythonToy or add explicit fixed-ID instrumentation. Unknown instruments are labeled unclassified until registered. CLI records recognized command IDs, not text or arguments.

The file is incrementally appended by a background Java writer, capped at 2 MiB; abrupt termination may lose the last bucket or footer. I/O failure disables telemetry. Python CLI writes one bounded line per command. No data is transmitted by the app itself. A completed file can be read after your next ordinary commit/push.

## Ingest

Read `telemetry/sessions/*.jsonl` from the branch the user pushed. `python -m forbantearny.playground.telemetry` aggregates the local files into JSON (no CLI options). Deduplicates session IDs, distinguishes incomplete sessions and tolerates partial tail lines. Compare opens, actions, focused time, active time, repeated visits and failures; do not infer disinterest solely from lack of interaction or a missing log. No dependencies added.

## Developer acceptance gate

Before implementing or extending any Playground instrument or CLI capability, read the mandatory telemetry checklist in [PLAYGROUND-PLAN.md](PLAYGROUND-PLAN.md#mandatory-telemetry-acceptance-checklist). Update the stable ID and fixed action/operation allowlists, classify automated activity separately, cover custom interaction paths, and verify or explicitly document outstanding session/privacy checks. Shared UI registration alone is not sufficient evidence that a new feature is tracked. Keep generated session files local and ignored by Git. Parallel contributors follow the same rules.

## Structured error records (schema 1 compatible extension)

Session JSONL includes event "error" with instrument/window, operation, background flag, elapsed time, language, allowlisted exception category, up to eight repository-code source identifiers and line numbers, and count. No raw messages, external paths, user input, locals, payloads, credentials or audio. Java emits first occurrences promptly and groups repeats; CLI writes errors at command boundaries. Java revalidates remote diagnostics. Native reported failures may lack a stack. Microphone, mixer and corpus terminal failures are recorded when observed by polling, with duplicate persistent statuses suppressed. Older sessions remain readable. The summary adds error_groups separately from existing failure counts; do not add the two together. Abrupt termination, unobserved background failures and errors before initialization remain limitations.

All new error handling must use these shared diagnostics rather than only displaying errors. Errors stay with the local ignored telemetry sessions. No automatic Git operations. Test privacy, source locations, and grouping.

## Launcher history visualization

Schema 1 session headers now optionally contain started_epoch_ms (UTC milliseconds of elapsed-time origin). Old sessions have day-only timestamps; the launcher estimates their start from file modification time minus recorded duration, clamped to recorded UTC day/current time. These estimates are not exact and can change on checkout. The native launcher reads local tracked and untracked JSONL asynchronously, does not send anything, and deduplicates session IDs. Visits and active interaction time drive glow; background operations and idle intervals cannot refresh recency. Half-life = 25% of elapsed history, min 15 minutes, max 30 days. Missing usage is labeled not observed, not evidence of disinterest. Respect local opt-out; neutral display when disabled. No new file or telemetry branch.

## Current policy: private local telemetry and paid conversation retention

The user's latest instruction supersedes earlier tracked-telemetry rules. All generated usage JSONL and full paid inference archives are local-only under `telemetry/` and ignored by Git. Preserve existing data; do not delete or rewrite historical tracked sessions, force-add new records, or automatically upload them. Local workers read usage data directly; remote planning can use user-provided summaries, not assume new logs arrive in Git. Full paid conversations are retained without pruning, including exact messages/request options, provider replies (all fields returned, including reasoning if provided), tool commands/results and failures. Never include authorization headers or keys. Logs can contain source text and are not public telemetry.
