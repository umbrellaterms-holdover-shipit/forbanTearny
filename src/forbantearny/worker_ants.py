"""First worker-ant engine: repository jobs, atomic local claims and mechanical tools.

No inference, network, arbitrary command execution, source mutation or Git writes.
A job receipt proves only the recorded mechanical action, not its objective's success.
"""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from datetime import datetime, timezone
import hashlib
import json
import os
import re
import shutil
import sqlite3
import subprocess
import tempfile
import xml.etree.ElementTree as ET

MECHANICAL = {"idea-audit", "telemetry-audit", "java-compile"}
KINDS = MECHANICAL | {"code", "research"}
MAX_JOBS = 512


def now():
    return datetime.now(timezone.utc).isoformat()


def read_board(root):
    path = root / "jobs/board.json"
    raw = path.read_bytes()
    if len(raw) > 512_000:
        raise ValueError("Job board too large")
    board = json.loads(raw)
    jobs = board["jobs"]
    if board.get("schema") != 1 or not isinstance(jobs, list) or len(jobs) > MAX_JOBS:
        raise ValueError("Invalid job board")
    by_id = {}
    for job in jobs:
        key = job["id"]
        if not re.fullmatch(r"[a-z0-9][a-z0-9-]{0,63}", key) or key in by_id:
            raise ValueError("Invalid or duplicate job ID")
        if job["kind"] not in KINDS or job["lane"] not in ("stabilization","cultivation","exploration"):
            raise ValueError("Unknown job kind/lane")
        if not job["objective"] or not job["acceptance"] or not isinstance(job["depends_on"],list):
            raise ValueError("Incomplete job")
        by_id[key] = job
    done, visiting = set(), set()
    def visit(key):
        if key in visiting or key not in by_id:
            raise ValueError("Dependency cycle or missing dependency")
        if key in done:
            return
        visiting.add(key)
        for dep in by_id[key]["depends_on"]:
            visit(dep)
        visiting.remove(key)
        done.add(key)
    for key in by_id:
        visit(key)
    return jobs


def revision(root):
    # Fixed command only; no shell and no credentials in the receipts.
    try:
        p = subprocess.run(["git","rev-parse","HEAD"],cwd=root,capture_output=True,
                           text=True,timeout=5,check=True)
        h = p.stdout.strip()
        return h if re.fullmatch(r"[0-9a-f]{40,64}",h) else "unknown"
    except (OSError,subprocess.SubprocessError):
        return "unknown"


def fingerprint(job, rev):
    # Same job/revision isn't silently repeated. Changed definition/revision is new.
    return hashlib.sha256(json.dumps([job,rev],sort_keys=True).encode()).hexdigest()


def connect(db):
    con=sqlite3.connect(db,timeout=15)
    con.row_factory=sqlite3.Row
    con.execute("PRAGMA busy_timeout=15000")
    con.execute("""CREATE TABLE IF NOT EXISTS attempts(
        key TEXT PRIMARY KEY, job TEXT NOT NULL, revision TEXT NOT NULL,
        status TEXT NOT NULL, started TEXT NOT NULL, finished TEXT, report TEXT
    )""")
    return con


def claim(db,key,job,rev):
    with connect(db) as con:
        result=con.execute("INSERT OR IGNORE INTO attempts VALUES(?,?,?,?,?,NULL,NULL)",
                           (key,job,rev,"running",now()))
        return result.rowcount==1


def complete(db,key,status,report):
    if status not in ("passed","failed","blocked"):
        raise ValueError("Invalid terminal state")
    with connect(db) as con:
        con.execute("UPDATE attempts SET status=?,finished=?,report=? WHERE key=? AND status='running'",
                    (status,now(),json.dumps(report,ensure_ascii=True),key))


def status(db,key):
    with connect(db) as con:
        row=con.execute("SELECT status FROM attempts WHERE key=?",(key,)).fetchone()
        return row["status"] if row else "queued"


def idea_audit(root):
    entries=[]
    missing=[]
    for p in sorted((root/".run").glob("*.run.xml")):
        try:
            conf=ET.parse(p).getroot().find("configuration")
            if conf is None or conf.get("type")!="Application":
                continue
            opt=conf.find("option[@name='MAIN_CLASS_NAME']")
            if opt is None:
                raise ValueError("Missing main class")
            name=opt.get("value","")
            if not re.fullmatch(r"[A-Za-z_$][\w$]*(?:\.[A-Za-z_$][\w$]*)*",name):
                raise ValueError("Invalid class")
            rel=Path(*name.split(".")).with_suffix(".java")
            candidates=[root/"java/src"/rel,root/"java/tests"/rel]
            # Tests may have a package declaration but live directly in java/tests.
            candidates.append(root/"java/tests"/rel.name)
            source=next((x for x in candidates if x.is_file()),None)
            entries.append(name)
            if source is None or not re.search(r"\bstatic\s+void\s+main\s*\(",source.read_text(encoding="utf-8")):
                missing.append(p.name)
        except (OSError,ValueError,ET.ParseError):
            missing.append(p.name)
    result={"configs":len(entries),"classes":entries,"missing_or_invalid":missing}
    return ("passed" if entries and not missing else "failed"),result


def telemetry_audit(root):
    from forbantearny.playground.telemetry import summarize
    # Only read tracked session paths; never stage unpushed personal files.
    try:
        p=subprocess.run(["git","ls-tree","-r","--name-only","HEAD","--","telemetry/sessions/"],
                         cwd=root,capture_output=True,text=True,timeout=10,check=True)
        names=[n for n in p.stdout.splitlines() if re.fullmatch(r"telemetry/sessions/[\w.-]+\.jsonl",n)]
    except (OSError,subprocess.SubprocessError):
        return "blocked",{"reason":"git-unavailable"}
    with tempfile.TemporaryDirectory(prefix="ant-telemetry-") as folder:
        paths=[]
        for i,name in enumerate(names[:10000]):
            # Read immutable committed content, not possibly modified working files.
            spec="HEAD:"+name
            try:
                size=subprocess.run(["git","cat-file","-s",spec],cwd=root,capture_output=True,
                                    text=True,timeout=5,check=True)
                if int(size.stdout)>2*1024*1024+1024:
                    continue
                p=subprocess.run(["git","show",spec],cwd=root,capture_output=True,timeout=10,check=True)
                path=Path(folder)/f"{i}.jsonl";path.write_bytes(p.stdout);paths.append(path)
            except (OSError,ValueError,subprocess.SubprocessError):
                return "blocked",{"reason":"committed-session-read-failed"}
        result=summarize(paths)
    # Report only counts; detailed labels come from user-generated logs and are
    # not suitable for automatic publication without validation.
    result.pop("instruments",None)
    groups=result.pop("error_groups",[])
    result["error_group_count"]=len(groups)
    result["error_occurrences"]=sum(g["count"] for g in groups)
    result.update(eligible_files=len(names),files_read=len(paths),
                  usage_observed=result["sessions"]>0)
    return "passed",result


def java_compile(root):
    javac=shutil.which("javac")
    if not javac:
        home=os.environ.get("JAVA_HOME")
        if home:
            p=Path(home)/"bin"/("javac.exe" if os.name=="nt" else "javac")
            if p.is_file():
                javac=str(p)
    if not javac:
        return "blocked",{"reason":"installed-javac-not-found"}
    files=sorted(p for base in ("java/src","java/tests") for p in (root/base).rglob("*.java"))
    if not files:
        return "blocked",{"reason":"no-java-sources"}
    # Fixed tool invocation; use only the project-local, already installed jars.
    # No downloads, model-supplied commands, processors or build scripts.
    lib=root/"lib"
    if (root/"java/src/genefallnative/GenefallNative.java").is_file():
        required=("lwjgl.jar","lwjgl-glfw.jar","lwjgl-opengl.jar")
        joml=any(p.is_file() and not any(s in p.name for s in ("sources","javadoc","primitives"))
                 for p in lib.glob("joml-*.jar"))
        if not joml or any(not (lib/name).is_file() for name in required):
            return "blocked",{"reason":"project-local-graphics-jars-missing"}
    with tempfile.TemporaryDirectory(prefix="ant-javac-") as tmp:
        dest=Path(tmp)
        args=dest/"sources.txt"
        def quote(p):
            return '"'+str(p).replace("\\","/").replace('"','\\"')+'"'
        args.write_text("\n".join(quote(p.resolve()) for p in files),encoding="utf-8")
        try:
            p=subprocess.run([javac,"--release","17","-proc:none","-encoding","UTF-8",
                              "-classpath",str(lib/"*"),"-d",str(dest/"classes"),"@"+str(args)],cwd=root,
                             capture_output=True,timeout=120)
        except (OSError,subprocess.TimeoutExpired):
            return "blocked",{"reason":"compiler-unavailable-or-timeout"}
        # Raw diagnostics stay local and never enter generated public reports.
        local=root/".worker-ants"/"last-javac.txt"
        local.write_bytes((p.stdout+p.stderr)[:256_000])
        return ("passed" if p.returncode==0 else "failed"),{"sources":len(files),"exit_code":p.returncode}


TOOLS={"idea-audit":idea_audit,"telemetry-audit":telemetry_audit,"java-compile":java_compile}


def run(root, workers=3):
    root=Path(root).resolve()
    if not 1<=workers<=16:
        raise ValueError("Worker count must be 1..16")
    jobs=read_board(root)
    rev=revision(root)
    local=root/".worker-ants";local.mkdir(exist_ok=True)
    db=local/"state.sqlite3"
    with connect(db):
        pass
    keys={j["id"]:fingerprint(j,rev) for j in jobs}
    def execute(job):
        key=keys[job["id"]]
        if not claim(db,key,job["id"],rev):
            return
        try:
            outcome,report=TOOLS[job["kind"]](root)
        except Exception as exc:
            outcome,report="failed",{"error_type":type(exc).__name__}
        complete(db,key,outcome,report)
    with ThreadPoolExecutor(max_workers=workers) as pool:
        pending={j["id"]:j for j in jobs if j["kind"] in MECHANICAL}
        while pending:
            ready=[j for j in pending.values() if all(status(db,keys[d])=="passed" for d in j["depends_on"])]
            if not ready:
                break
            list(pool.map(execute,ready))
            for j in ready:
                pending.pop(j["id"])
    results=[]
    with connect(db) as con:
        for j in jobs:
            row=con.execute("SELECT status,report FROM attempts WHERE key=?",(keys[j["id"]],)).fetchone()
            results.append({"job":j["id"],"kind":j["kind"],"status":row["status"] if row else
                            ("awaiting-worker" if j["kind"] not in MECHANICAL else "waiting-dependency"),
                            "report":json.loads(row["report"]) if row and row["report"] else None})
    return {"revision":rev,"jobs":results}
