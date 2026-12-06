# Local worker protocol (Build 4)

The Java bridge invokes the same registry as the interactive shell, not the shell itself. Launch the existing interpreter with `-u -m forbantearny.playground.worker` and repository src on PYTHONPATH. UTF-8 JSON lines, one request at a time per process, no network. The protocol is trusted local parent/child communication, not a sandbox or public server.

Request: {"version":1,"id":"1","action":"hello"}.

Success: {"id":"1","ok":true,"result":...}. Error: {"id":"1","ok":false,"error":{"type":"ValueError","message":"..."}}.

Actions: hello (version/python/executable), describe (optional capability), instances, open (capability/name), invoke (name/operation/args array), reset and close (name), shutdown. Registry instance names and operations are validated. No arbitrary code evaluation. A remote operation error does not automatically kill the worker. No automatic retry. Protocol limits: 64 KiB request including newline, 1 MiB response including newline, one in-flight request and 30-second Java timeout. Invalid or truncated frame closes the session; unknown transport outcome is explicitly reported. A response-size error can happen after execution. stdout is protocol; normal Python print calls during dispatch go to stderr. Native output that corrupts stdout is a transport failure. stderr is inherited rather than buffered.

The current bridge is serial and intended for small controls/metadata, not audio or tensors. Future bulk data should use bounded files or the existing IPC mechanisms. Java does not submit multiple jobs from a single toy; GUI work is off the EDT. Disconnect/window close kills the owned process; no automatic replay. Timeout includes write/read and terminates the worker; operation may already have completed. This is not transactional cancellation. Graceful shutdown is available in the protocol and covered by the authored test, but GUI disconnect intentionally stops immediately. No global server or new dependencies.

Resource Inspector and FileChannel Playground have separate main classes and IDEA configurations. IPC roundtrip uses temporary local directories; no real vault or shared IPC queue is modified. Original FileChannel semantics and recovery caveats remain in IPC.md.
