# FileChannel IPC

A standard-library byte queue, based on the user's original filesystem IPC prototype. No central broker, sockets, shared memory, or engine imports. Local filesystem only; the Google Drive workspace is for source archives, not live IPC.

```python
from forbantearny.ipc import FileChannel

channel = FileChannel('example', slots=16, block_size=4096)
channel.write(b'hello', timeout=1)
block = channel.read(timeout=1)
print(block.data)
block.ack()
```

All producers and consumers must use the same root, channel name, slot count and block size. Defaults: configured `paths.ipc` (normally `apex-ignore/runtime/ipc`), 16 slots, 4096 bytes per block, 0.01 second polling. Explicit `root` is the IPC directory itself, resolved relative to the current directory if relative. Use the same absolute root in all processes. No directories are created at import time; construction creates the channel directory and `saved/`.

- `write(data, timeout=None)` waits for a free slot, publishes bytes, and returns None. Oversize blocks raise ValueError. Empty bytes are a valid payload. No automatic chunking or serialization.
- `read(timeout=None)` claims one published block. A Block exposes `data` (bytes) and `ack()`, `skip()` (same as ack), or `save()` (moves payload to `saved/<uuid>.bin`, returns its Path). Release exactly once; claimed blocks occupy capacity until released. Do not share one Block object between threads/processes.
- `timeout=None` waits indefinitely; `timeout=0` scans once; finite seconds use a monotonic polling deadline and raise TimeoutError if unavailable. Filesystem operations themselves can take longer than the timeout. No dropping/overwrite policy is implemented.
- `inspect()` returns counts for empty/writing/ready/reading/unknown slots. This is a racy, non-atomic diagnostic snapshot, not a synchronization mechanism.

## Filesystem protocol

```
<root>/<name>/
    saved/<uuid>.bin
    slot_0000/writing  # producer exclusively reserves directory via mkdir
    slot_0001/ready    # producer closes file then renames writing -> ready
    slot_0002/reading  # consumer claims ready -> reading via rename
```

An absent slot directory is free. Each occupied slot normally contains one file. Acknowledgement deletes reading and removes its directory. Saving moves reading into saved and removes its directory. Saved files do not consume queue slots, but do consume disk space. The filesystem should provide atomic same-directory rename and exclusive directory creation, and all participants must honor this protocol. Use trusted directories; this is not protection from malicious or noncompliant processes.

Ordering: readers sort visible ready files by modification timestamp and slot path, as in the original prototype. This is approximate age ordering, not strict FIFO, particularly with concurrent publication, timestamp ties, or slot reuse. Do not use a terminal message as a guarantee that earlier messages have all been consumed. This demo uses a known message count; future ordered protocols should define explicit sequence and completion semantics.

## Failure and recovery

Process crashes can leave empty reserved directories, partial `writing` files, or claimed `reading` files. A crash after a consumer's side effect but before ack can leave uncertainty about processing. No automatic retries of claimed messages, exactly-once delivery, crash durability, stale-slot reclamation or fsync. Windows file sharing/permission errors may surface as OSError; they are not silently suppressed. On ambiguous publication/claim failures, inspect the channel rather than blindly retrying.

To recover, stop **all** participating processes first, then inspect the channel directory. Copy any payloads you wish to preserve outside the channel. An abandoned `reading` file can be renamed to `ready` to replay it (potential duplicate effects); incomplete `writing` files should be discarded or explicitly verified, not blindly published. Remove empty abandoned slot directories after confirming no process is using them. Keep ready files if you want to resume. Never reclaim a slot based solely on age. Do not manually modify slots while participants are active.

## Experiment

`python scratch/demos/file_ipc_demo.py` starts three spawned processes using two named channels, capacity two, and simple uppercase transformation. The consumer saves alternate blocks and skips the others. The demo reads back saved bytes and cleans up a fresh temporary channel directory. Change `MESSAGES`, `SLOTS`, or `ROOT` in the script; all processes use the same settings. A multiprocessing parent starts/joins the demo only; the actual data passes via files. No required command-line arguments.

Tested with multiple producers and consumers on Linux using spawn. Windows Python 3.12/local NTFS execution is still unverified. Strict FIFO, crash recovery automation, channel metadata negotiation and streaming overflow policies are deferred.

## Genefall / Ganglion body exchange v1

Shared Java BodyIpc adapter uses NativeFileChannel unchanged. Default common local root `~/.genefall/ipc` (override both JVMs with `-Dgenefall.ipc.root=...`). Atomic active-body session descriptor, UUID-scoped sensors and motors queues (4 slots, 4096 bytes), big-endian versioned sequence-numbered packets with finite float arrays, bounded dimensions (256 sensors / 64 muscles). Single active body per root; no reclamation of abandoned slots. Client background thread exchanges latest snapshot, one outstanding request, output expires after 600 ms and relaxes all muscles if disconnected. Server polls bounded batch and answers latest sequence. This is live-control plumbing, not synchronized training or archive interchange. Tests authored; not yet run.
