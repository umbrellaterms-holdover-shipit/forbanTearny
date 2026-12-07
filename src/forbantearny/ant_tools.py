"""Constrained mechanical repository remodeling. No model-supplied shell commands."""
from pathlib import Path, PurePosixPath
import ast
import hashlib
import json
import os
import re
import shutil
import stat
import subprocess
import tempfile

MAX_FILE = 256_000
MAX_ACTIONS = 64
MAX_STAGE = 64 * 1024 * 1024
PREFIXES = ("src/", "java/src/", "java/tests/", "tests/", "docs/", ".run/", "scripts/")
SUFFIXES = {".py", ".java", ".md", ".xml", ".txt"}
PROTECTED = {"AGENTS.md", "jobs/board.json", "src/forbantearny/ant_tools.py",
             "src/forbantearny/ant_colony.py", "src/forbantearny/worker_ants.py",
             "src/forbantearny/playground/ant_adapter.py", "java/src/toys/AntColonyPlayground.java"}


def normalized(data):
    return None if data is None else data.replace(b"\r\n",b"\n")


def digest(data):
    return None if data is None else hashlib.sha256(data).hexdigest()


def safe_name(name):
    if not isinstance(name,str) or not re.fullmatch(r"[A-Za-z0-9_. /-]{1,240}",name):
        raise ValueError("Invalid repository path")
    parts=name.split("/")
    if any(p in ("",".","..") or p.endswith(("."," ")) for p in parts):
        raise ValueError("Invalid path component")
    if any(p.split(".")[0].upper() in {"CON","PRN","AUX","NUL",*(f"COM{i}" for i in range(1,10)),*(f"LPT{i}" for i in range(1,10))} for p in parts):
        raise ValueError("Reserved path component")
    if not name.startswith(PREFIXES) or PurePosixPath(name).suffix.lower() not in SUFFIXES:
        raise ValueError("Path is outside allowed source categories")
    if any(re.search(r"secret|credential|api.?key|password|token.?file|private",p,re.I) for p in parts):
        raise ValueError("Sensitive path denied")
    return name


def in_scope(name, scope):
    return any(name==p or name.startswith(p.rstrip("/")+"/") for p in scope)


def local_path(root,name):
    safe_name(name)
    p=root
    for part in name.split("/"):
        p=p/part
        try:
            s=p.lstat()
        except FileNotFoundError:
            continue
        if stat.S_ISLNK(s.st_mode) or getattr(s,"st_file_attributes",0)&0x400 or (stat.S_ISREG(s.st_mode) and s.st_nlink>1):
            raise ValueError("Links/reparse points are not supported")
    if not p.resolve().is_relative_to(root.resolve()):
        raise ValueError("Path escapes repository")
    return p


def git(root,*args,timeout=30):
    p=subprocess.run(["git","-c","core.quotepath=false",*args],cwd=root,
                     capture_output=True,timeout=timeout,check=True)
    return p.stdout


def inventory(root,rev):
    raw=git(root,"ls-tree","-rz",rev)
    out={}
    for line in raw.split(b"\0"):
        if not line:continue
        meta,path=line.split(b"\t",1)
        mode,kind,sha=meta.decode("ascii").split()
        if mode not in ("100644","100755") or kind!="blob":continue
        try:name=safe_name(path.decode("utf-8"))
        except (UnicodeError,ValueError):continue
        out[name]=sha
    return out


def blob(root,sha):
    if not re.fullmatch(r"[0-9a-f]{40,64}",sha):
        raise ValueError("Invalid blob ID")
    size=int(git(root,"cat-file","-s",sha))
    if size>MAX_FILE:raise ValueError("File exceeds source size cap")
    data=git(root,"cat-file","blob",sha)
    data.decode("utf-8")
    return data


def working_bytes(path):
    if not path.exists():return None
    if not path.is_file() or path.stat().st_size>MAX_FILE:
        raise ValueError("Working tree path is not a bounded regular file")
    with path.open("rb") as f:
        data=f.read(MAX_FILE+1)
    if len(data)>MAX_FILE:raise ValueError("Working tree file too large")
    return data


def atomic(path,data):
    path.parent.mkdir(parents=True,exist_ok=True)
    fd,temp=tempfile.mkstemp(prefix=".ant-",dir=path.parent)
    try:
        with os.fdopen(fd,"wb") as stream:
            stream.write(data);stream.flush();os.fsync(stream.fileno())
        os.replace(temp,path)
    finally:
        try:os.unlink(temp)
        except FileNotFoundError:pass


def write_json(path,data):
    atomic(path,(json.dumps(data,ensure_ascii=True,indent=2)+"\n").encode())


class Workspace:
    def __init__(self,root,rev,scope,folder,files=None):
        self.root=Path(root).resolve()
        self.rev=rev
        self.scope=tuple(scope)
        self.folder=Path(folder)
        self.folder.mkdir(parents=True,exist_ok=True)
        self.files=inventory(self.root,rev) if files is None else files
        self.original={}
        self.changes={}
        self.evidence=set()

    def check(self,name,write=False):
        safe_name(name)
        if not in_scope(name,self.scope):
            raise ValueError("Path is outside job scope")
        if write and (name in PROTECTED or name.startswith(("src/forbantearny/llm/","src/forbantearny/playground/error_details"))):
            raise ValueError("Worker infrastructure is protected")
        local_path(self.root,name)
        return name

    def original_bytes(self,name):
        if name not in self.original:
            self.original[name]=blob(self.root,self.files[name]) if name in self.files else None
        return self.original[name]

    def current(self,name):
        self.check(name)
        return self.changes[name] if name in self.changes else self.original_bytes(name)

    def list(self,contains=""):
        if not isinstance(contains,str) or len(contains)>100:
            raise ValueError("Invalid filter")
        names=(set(self.files)|set(self.changes))
        return [p for p in sorted(names) if in_scope(p,self.scope) and contains.lower() in p.lower()
                and self.changes.get(p,True) is not None][:400]

    def read(self,name,start=1,count=160):
        self.check(name)
        start,count=int(start),int(count)
        if start<1 or not 1<=count<=240:raise ValueError("Invalid line range")
        raw=self.current(name)
        if raw is None:raise ValueError("File does not exist")
        self.evidence.add(name)
        lines=raw.decode("utf-8").splitlines(keepends=True)
        text="".join(lines[start-1:start-1+count])
        return {"path":name,"sha256":digest(raw),"start":start,"lines":len(lines),"text":text[:16000]}

    def actions(self,actions):
        if not isinstance(actions,list) or not 1<=len(actions)<=MAX_ACTIONS:
            raise ValueError("Supply 1–64 structured actions")
        pending=dict(self.changes)
        def current(name):
            return pending[name] if name in pending else self.original_bytes(name)
        for a in actions:
            if not isinstance(a,dict):raise ValueError("Invalid action")
            op=a.get("op")
            path=self.check(a.get("path"),True)
            before=current(path)
            if op in ("move","copy","replace"):
                if before is None:raise ValueError("Source missing")
                if a.get("sha256")!=digest(before):raise ValueError("Source hash mismatch")
                self.evidence.add(path)
            if op in ("move","copy"):
                target=self.check(a.get("to"),True)
                if target.casefold()==path.casefold() or current(target) is not None:
                    raise ValueError("Destination already exists or is source")
                pending[target]=before
                if op=="move":pending[path]=None
            elif op=="replace":
                old,new=a.get("old"),a.get("new")
                if not isinstance(old,str) or not old or not isinstance(new,str):
                    raise ValueError("Replace requires exact old/new strings")
                text=before.decode("utf-8")
                if text.count(old)!=1:raise ValueError("Replacement must match exactly once")
                pending[path]=text.replace(old,new,1).encode("utf-8")
            elif op=="create":
                if before is not None or not isinstance(a.get("text"),str):
                    raise ValueError("Create requires a new path and text")
                pending[path]=a["text"].encode("utf-8")
            else:
                raise ValueError("Unsupported action")
            if len(pending)>MAX_ACTIONS or any(v is not None and len(v)>MAX_FILE for v in pending.values()):
                raise ValueError("Mutation size exceeds limits")
        # Detect case aliases, including unmodified tracked paths, before writes.
        remaining=(set(self.files)|set(pending))-{p for p,v in pending.items() if v is None}
        if len({p.casefold() for p in remaining})!=len(remaining):
            raise ValueError("Case-insensitive filename collision")
        self.changes=pending
        return {"changed":sorted(self.changes),"count":len(self.changes)}

    def manifest(self):
        return [{"path":p,"before":digest(self.original_bytes(p)),"after":digest(data)}
                for p,data in sorted(self.changes.items()) if self.original_bytes(p)!=data]

    def save_candidate(self):
        manifest=self.manifest()
        for row in manifest:
            p=row["path"]; before=self.original_bytes(p);after=self.changes[p]
            if before is not None:atomic(self.folder/"before"/p,before)
            if after is not None:atomic(self.folder/"after"/p,after)
        write_json(self.folder/"manifest.json",{"revision":self.rev,"files":manifest})
        return manifest

    def verify(self,javac=None):
        """Syntax check Python; compile staged Java source with installed JDK.
        Never execute model-generated code, tests, build scripts or processors.
        """
        for row in self.manifest():
            name=row["path"];data=self.changes[name]
            if data is None:continue
            if name.endswith(".py"):ast.parse(data.decode("utf-8"),filename=name)
            if name.endswith(".xml"):
                import xml.etree.ElementTree as ET
                ET.fromstring(data)
        java=any(p.endswith(".java") for p in self.changes)
        if not java:return {"status":"passed","check":"syntax-only"}
        from .worker_ants import java_compile
        with tempfile.TemporaryDirectory(prefix="ant-verify-",dir=self.folder) as tmp:
            stage=Path(tmp)
            total=0
            for p in sorted(set(self.files)|set(self.changes)):
                if not p.startswith(("java/src/","java/tests/")) or not p.endswith(".java"):continue
                data=self.changes[p] if p in self.changes else blob(self.root,self.files[p])
                if data is None:continue
                total+=len(data)
                if total>MAX_STAGE:raise ValueError("Compiler snapshot exceeds size cap")
                atomic(stage/p,data)
            (stage/".worker-ants").mkdir()
            outcome,report=java_compile(stage,javac_override=javac,library_root=self.root/"lib")
            diag=stage/".worker-ants/last-javac.txt"
            if diag.is_file():atomic(self.folder/"javac.txt",diag.read_bytes())
            return {"status":outcome,"check":"javac","report":report}

    def apply(self):
        """Trusted caller serializes application and authorizes it via job and UI."""
        rows=self.save_candidate()
        for name in self.evidence|set(self.changes):
            path=local_path(self.root,name)
            current=working_bytes(path)
            if normalized(current)!=normalized(self.original_bytes(name)):raise ValueError("Working-tree conflict")
        for row in rows:
            name=row["path"]
            path=local_path(self.root,name)
            current=working_bytes(path)
            if normalized(current)!=normalized(self.original_bytes(name)):raise ValueError("Working-tree conflict")
            after=self.changes[name]
            if current is not None:
                atomic(self.folder/"before"/name,current)
            if after is not None:
                if current and b"\r\n" in current and b"\r\n" not in after:
                    after=after.replace(b"\n",b"\r\n")
                self.changes[name]=after
                atomic(self.folder/"after"/name,after)
            row["before"],row["after"]=digest(current),digest(after)
        # Before-images and after-images durable before touching the checkout.
        journal=self.folder/"apply.json"
        write_json(journal,{"state":"applying","files":rows})
        for row in rows:
            name=row["path"]
            path=local_path(self.root,name)
            current=working_bytes(path)
            if digest(current)!=row["before"]:raise ValueError("Concurrent edit detected")
            after=self.changes[name]
            if after is None:path.unlink()
            else:atomic(path,after)
        write_json(journal,{"state":"applied","files":rows})
        return len(rows)


def recover(root,folder):
    """Rollback interrupted transactions, refusing to overwrite subsequent edits."""
    journal=folder/"apply.json"
    if not journal.is_file():return True
    record=json.loads(journal.read_text(encoding="utf-8"))
    if record["state"]!="applying":return True
    for row in record["files"]:
        path=local_path(root,row["path"])
        current=working_bytes(path)
        if digest(current) not in (row["before"],row["after"]):
            return False
    for row in reversed(record["files"]):
        name=row["path"];path=local_path(root,name)
        current=working_bytes(path)
        if digest(current)==row["before"]:continue
        if digest(current)!=row["after"]:return False
        if row["before"] is None:path.unlink()
        else:
            original=(folder/"before"/name).read_bytes()
            if digest(original)!=row["before"]:return False
            atomic(path,original)
    write_json(journal,{"state":"rolled-back","files":record["files"]})
    return True
