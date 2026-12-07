"""Expose the local colony through the persistent Playground worker."""
from forbantearny.ant_colony import Colony, DEFAULT_MODEL
from forbantearny.config import project_root


def create():
    return Colony(project_root())


def info(state):
    return state.snapshot()


def start(state,limit=4,model=DEFAULT_MODEL,budget=.25,apply="no",javac=""):
    return state.start(limit,model,budget,apply,javac)


def limit(state,value):
    return state.set_limit(value)


def pause(state):
    return state.pause()


def resume(state):
    return state.resume()


def stop(state):
    return state.stop()


def refresh(state):
    state.load()
    return state.snapshot()


def cleanup(state):
    state.close()
