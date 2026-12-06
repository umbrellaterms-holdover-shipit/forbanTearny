"""Local session files for the normal repository commit workflow."""
from collections import Counter, defaultdict
from datetime import datetime, timezone
from pathlib import Path
from time import monotonic
from uuid import uuid4
import json
import os
import time

LIMIT = 2 * 1024 * 1024


def root():
    for path in (Path.cwd(), *Path.cwd().parents, *Path(__file__).resolve().parents):
        if (path/"pyproject.toml").is_file() and (path/"java/src/Playground.java").is_file():
            return path
    raise OSError("Playground repository not found")


class Session:
    def __init__(self, directory=None):
        self.id = str(uuid4())
        self.begin = monotonic()
        self.path = None
        self.bytes = 0
        self.closed = False
        try:
            if os.environ.get("FORBANTEARNY_TELEMETRY") == "0":
                return
            if directory is None:
                repo = root()
                if (repo/".telemetry-off").exists():
                    return
                directory = repo/"telemetry/sessions"
            day = datetime.now(timezone.utc).date().isoformat()
            directory = Path(directory)
            directory.mkdir(parents=True, exist_ok=True)
            self.path = directory/f"{day}-cli-{self.id}.jsonl"
            self.path.touch(exist_ok=False)
            self._write({"event":"session_start","schema":1,"session":self.id,"client":"cli","utc_day":day,"started_epoch_ms":int(time.time()*1000)-self.elapsed()})
        except OSError:
            self.path = None

    def elapsed(self):
        return round((monotonic()-self.begin)*1000)

    def _write(self, record):
        if self.path is None or self.closed:
            return
        try:
            data = (json.dumps(record,ensure_ascii=True,allow_nan=False)+"\n").encode()
            with self.path.open("ab") as f:
                if self.bytes+len(data)>LIMIT:
                    f.write(b'{"event":"session_truncated"}\n')
                    self.closed=True
                    return
                f.write(data)
            self.bytes += len(data)
        except (OSError,ValueError,TypeError):
            self.closed = True

    def command(self, capability, operation, ok, duration_ms):
        from .registry import CAPABILITIES, describe
        from .shell import GLOBAL
        cap = capability if capability in CAPABILITIES else "root"
        allowed = set(GLOBAL) | {"?","quit"}
        if cap != "root":
            allowed.update(describe(cap)[cap]["operations"])
        op = operation if operation in allowed else "unknown-command"
        self._write({"event":"command","instrument":"cli:"+cap,"operation":op,
                     "ok":bool(ok),"duration_ms":max(0,int(duration_ms)),"at_ms":self.elapsed()})

    def failure(self, capability, operation, exc):
        from .registry import CAPABILITIES, describe
        from .shell import GLOBAL
        from .error_details import diagnostic
        cap = capability if capability in CAPABILITIES else "root"
        allowed = set(GLOBAL) | {"?","quit","parse"}
        if cap != "root":
            allowed.update(describe(cap)[cap]["operations"])
        op = operation if operation in allowed else "unknown-command"
        self._write({"event":"error","instrument":"cli:"+cap,"operation":op,
                     "background":False,"count":1,"at_ms":self.elapsed(),**diagnostic(exc)})

    def close(self):
        self._write({"event":"session_end","at_ms":self.elapsed()})
        self.closed=True


def summarize(paths):
    """Deduplicate sessions, aggregate usage, tolerate interrupted final records."""
    totals=defaultdict(lambda:{"opens":0,"shown_ms":0,"focused_ms":0,"active_ms":0,
                               "actions":Counter(),"inputs":Counter(),"operations":Counter(),
                               "background_calls":0,"failures":0,"job_errors":0,"commands":0})
    seen=set()
    errors=Counter()
    sessions=complete=malformed=0
    for path in paths:
        try:
            if path.stat().st_size>LIMIT+1024:
                malformed+=1;continue
            with path.open(encoding="utf-8") as f:
                header=json.loads(f.readline())
                if not isinstance(header,dict) or header.get("schema")!=1 or header.get("event")!="session_start":
                    malformed+=1;continue
                sid=header.get("session")
                if not isinstance(sid,str) or not sid:
                    malformed+=1;continue
                if sid in seen:continue
                seen.add(sid);sessions+=1
                ended=False
                for line in f:
                    try:
                        e=json.loads(line)
                        if not isinstance(e,dict):raise ValueError()
                        event=e.get("event")
                        if event=="session_end":
                            ended=True;continue
                        if event not in ("window_open","window_interval","command","error"):continue
                        key=e.get("instrument")
                        if not isinstance(key,str) or len(key)>100:raise ValueError()
                        t=totals[key]
                        if event=="error":
                            fingerprint=json.dumps({k:e.get(k) for k in ("instrument","operation","language","type","frames","background")},sort_keys=True)
                            errors[fingerprint]+=max(0,int(e.get("count",1)))
                        elif event=="window_open":t["opens"]+=1
                        elif event=="command":
                            t["commands"]+=1;t["operations"][e["operation"]]+=1
                            t["failures"]+=int(not e.get("ok",False))
                        else:
                            for field in ("shown_ms","focused_ms","active_ms","job_errors"):
                                t[field]+=max(0,int(e.get(field,0)))
                            for field,dest in (("action_counts","actions"),("input_counts","inputs")):
                                for name,count in e.get(field,{}).items():t[dest][name]+=max(0,int(count))
                            for name,m in e.get("operations",{}).items():
                                calls=max(0,int(m["calls"]))
                                if name.startswith("background:"):t["background_calls"]+=calls
                                else:t["operations"][name.removeprefix("ordinary:")]+=calls
                                t["failures"]+=max(0,int(m["failures"]))
                    except (ValueError,TypeError,KeyError,AttributeError,OverflowError):
                        malformed+=1
                complete+=int(ended)
        except (OSError,ValueError,TypeError,UnicodeError):
            malformed+=1
    return {"sessions":sessions,"complete_sessions":complete,"incomplete_sessions":sessions-complete,
            "malformed_records_or_files":malformed,"instruments":dict(sorted(totals.items())),
            "error_groups":[{**json.loads(k),"count":n} for k,n in errors.most_common()]}


def main():
    print(json.dumps(summarize(sorted((root()/"telemetry/sessions").glob("*.jsonl"))),indent=2))


if __name__=="__main__":
    main()
