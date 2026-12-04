import dis
import hashlib
import inspect
import sys
from pathlib import Path
from .state import Serializer, differences


def record(target, graph, args=(), kwargs=None, root=None, max_events=20000, serializer=None):
    """Execute a synchronous callable. Target exceptions propagate after attaching trace."""
    if inspect.isgeneratorfunction(target) or inspect.iscoroutinefunction(target) or inspect.isasyncgenfunction(target):
        raise ValueError("Generator and asynchronous targets are unsupported")
    serializer = serializer or Serializer()
    root = Path(root or Path(target.__code__.co_filename).parent).resolve()
    trace = dict(schema_version="1.0", analysis_id=graph["analysis_id"],
                 metadata=dict(granularity="python_line", max_events=max_events),
                 frames=[], events=[], snapshots=[], diagnostics=[], outcome=None)
    files = {s["file"] for s in graph["sources"]}
    by_function = {(f["file"], f["name"]): f for f in graph["functions"]}
    active, previous, verified = {}, {}, set()
    instructions = {}
    def hook(frame, event, arg):
        path = Path(frame.f_code.co_filename).resolve()
        try: filename = path.relative_to(root).as_posix()
        except ValueError: return None
        if filename not in files: return None
        if path not in verified:
            expected = next(s["sha256"] for s in graph["sources"] if s["file"] == filename)
            actual = hashlib.sha256(path.read_text(encoding="utf-8-sig").encode()).hexdigest()
            if actual != expected: raise ValueError("Source changed since analysis")
            verified.add(path)
        if event not in ("call", "line", "return", "exception"): return hook
        if len(trace["events"]) >= max_events:
            warning = "Event limit reached; replay is incomplete"
            if warning not in trace["diagnostics"]:
                trace["diagnostics"].append(warning)
            return hook
        key = id(frame)
        qualified = frame.f_code.co_qualname
        if frame.f_code.co_flags & (inspect.CO_GENERATOR | inspect.CO_COROUTINE | inspect.CO_ASYNC_GENERATOR):
            warning = "Generator/coroutine frame observed; suspension and resumption are not modeled"
            if warning not in trace["diagnostics"]:
                trace["diagnostics"].append(warning)
        if key not in active:
            fid = f"f{len(trace['frames']) + 1}"
            active[key] = fid
            trace["frames"].append(dict(id=fid, function=qualified, file=filename, parent=active.get(id(frame.f_back))))
        fid = active[key]
        function = by_function.get((filename, qualified))
        candidates = []
        if event == "call" and function:
            candidates = [function["entry"]]
        elif event == "line":
            candidates = [n["id"] for n in graph["nodes"] if n["source"]["file"] == filename and n["function"] == qualified and n["kind"] not in ("entry", "exit") and n["source"]["line"] <= frame.f_lineno <= n["source"]["end_line"] and (n["kind"] not in ("If", "For", "While") or n["source"]["line"] == frame.f_lineno)]
        snapshot = serializer.snapshot(dict(frame.f_locals))
        sid = f"s{len(trace['snapshots']) + 1}"
        trace["snapshots"].append(dict(id=sid, frame=fid, locals=snapshot,
                                       changes=differences(previous.get(fid, {}), snapshot)))
        previous[fid] = snapshot
        detail = None
        if event == "return":
            code = frame.f_code
            if code not in instructions: instructions[code] = {i.offset: i.opname for i in dis.get_instructions(code)}
            normal = instructions[code].get(frame.f_lasti, "").startswith("RETURN")
            detail = dict(termination="normal" if normal else "unwind_or_suspend", value=serializer.snapshot(arg))
            if normal and function: candidates = [function["exit"]]
        elif event == "exception":
            detail = dict(type=arg[0].__name__, value=serializer.snapshot(arg[1]))
        trace["events"].append(dict(sequence=len(trace["events"]) + 1, kind=event, frame=fid,
                                    source=dict(file=filename, line=frame.f_lineno), snapshot=sid,
                                    node_id=candidates[0] if len(candidates) == 1 else None,
                                    correspondence="resolved" if len(candidates) == 1 else "ambiguous" if candidates else "unresolved",
                                    candidates=candidates, detail=detail))
        if event == "return": active.pop(key, None)
        return hook
    old = sys.gettrace()
    try:
        sys.settrace(hook)
        result = target(*args, **(kwargs or {}))
        trace["outcome"] = dict(status="returned", value=serializer.snapshot(result))
    except BaseException as error:
        trace["outcome"] = dict(status="raised", type=type(error).__name__, value=serializer.snapshot(error))
        try: error.m0_trace = trace
        except Exception: pass
        raise
    finally:
        sys.settrace(old)
    return result, trace
