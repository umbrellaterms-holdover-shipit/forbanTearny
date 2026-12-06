"""Version 1 local JSON-lines protocol. No terminal parsing or network server."""
import contextlib
import json
import sys
from .error_details import diagnostic

VERSION = 1
MAX_REQUEST = 65536
MAX_RESPONSE = 1048576


def dispatch(instances, request):
    if request.get("version") != VERSION:
        raise ValueError("Unsupported protocol version")
    action = request.get("action")
    if action == "hello":
        return {"version": VERSION, "python": sys.version.split()[0], "executable": sys.executable}
    from .registry import describe, invoke, new_instance, reset_instance, close_instance, close_all
    if action == "describe":
        return describe(request.get("capability"))
    if action == "instances":
        return {name: item["capability"] for name, item in instances.items()}
    if action == "open":
        new_instance(instances, request["capability"], request["name"])
        return {"name": request["name"]}
    if action == "invoke":
        args = request.get("args", [])
        if not isinstance(args, list):
            raise ValueError("args must be an array")
        return invoke(instances, request["name"], request["operation"], args)
    if action == "reset":
        reset_instance(instances, request["name"])
        return None
    if action == "close":
        close_instance(instances, request["name"])
        return None
    if action == "shutdown":
        close_all(instances)
        return None
    raise ValueError("Unknown action")


def serve(reader, writer):
    instances = {}
    try:
        _serve(instances, reader, writer)
    finally:
        if instances:
            from .registry import close_all
            close_all(instances)


def _serve(instances, reader, writer):
    while True:
        line = reader.readline(MAX_REQUEST + 1)
        if not line:
            break
        if len(line) > MAX_REQUEST or not line.endswith(b"\n"):
            # Do not attempt to resynchronize a truncated/overlong frame.
            break
        request_id = None
        shutdown = False
        try:
            request = json.loads(line.decode("utf-8"))
            if not isinstance(request, dict):
                raise ValueError("Request must be an object")
            request_id = request.get("id")
            if not isinstance(request_id, str) or not 1 <= len(request_id) <= 128:
                request_id = None
                raise ValueError("Invalid request id")
            with contextlib.redirect_stdout(sys.stderr):
                result = dispatch(instances, request)
            response = {"id": request_id, "ok": True, "result": result}
            shutdown = request.get("action") == "shutdown"
            encoded = json.dumps(response, ensure_ascii=True, allow_nan=False).encode("utf-8")
            if len(encoded) > MAX_RESPONSE - 1:
                raise ValueError("Response too large; operation may already have executed")
        except Exception as exc:
            response = {"id": request_id, "ok": False,
                        "error": {"type": type(exc).__name__, "message": str(exc)[:2000], "diagnostic": diagnostic(exc)}}
            encoded = json.dumps(response, ensure_ascii=True).encode("utf-8")
        writer.write(encoded + b"\n")
        writer.flush()
        if shutdown:
            break


def main():
    serve(sys.stdin.buffer, sys.stdout.buffer)


if __name__ == "__main__":
    main()
