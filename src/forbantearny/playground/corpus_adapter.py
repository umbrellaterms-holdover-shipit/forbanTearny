"""Worker bridge for a shared text repository; scan jobs are cancellable."""
from threading import Event, Thread, Lock
from .error_details import diagnostic
from forbantearny import text_repository as corpus


def create():
    return {"cancel": Event(), "lock": Lock(), "job": None, "progress": {"running": False}}


def progress(state):
    with state["lock"]:
        return dict(state["progress"])


def start(state, root):
    if state["job"] is not None and state["job"].is_alive():
        raise ValueError("A scan is already running in this window")
    state["cancel"].clear()
    with state["lock"]:
        state["progress"] = {"running": True, "root": root, "found": 0, "indexed": 0,
                             "unchanged": 0, "skipped": 0, "errors": 0}
    def report(**updates):
        with state["lock"]:
            state["progress"].update(updates)
    def work():
        try:
            corpus.scan(root, report=report, cancelled=state["cancel"].is_set)
            report(outcome="cancelled" if state["cancel"].is_set() else "complete")
        except Exception as exc:
            report(outcome="failed", last_error=str(exc)[:500], diagnostic=diagnostic(exc))
        finally:
            report(running=False)
    state["job"] = Thread(target=work, daemon=True, name="text-repository-scan")
    state["job"].start()
    return progress(state)


def stop(state):
    state["cancel"].set()
    return progress(state)


def cleanup(state):
    stop(state)
    if state["job"] is not None:
        state["job"].join(timeout=1)


def stats(state):
    return corpus.stats()


def search(state, query="", limit=30):
    return corpus.search(query, limit)


def passage(state, identifier):
    return corpus.passage(identifier)


def words(state, query="", count=24):
    return corpus.words(query, count)


def forget(state, root):
    if progress(state)["running"]:
        raise ValueError("Stop the scan before forgetting a source")
    return corpus.forget(root)
