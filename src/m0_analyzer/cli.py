import argparse
import copy
import importlib
import json
import sys
from pathlib import Path
from .cfg import analyze, combine
from .recorder import record


def write_json(path, value):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, indent=2, ensure_ascii=False, allow_nan=False), encoding="utf-8")


def summary(graph, traces):
    print(f"Static analysis: {len(graph['functions'])} functions, {len(graph['nodes'])} nodes, {len(graph['edges'])} edges, {len(graph['diagnostics'])} diagnostics")
    for name, trace in traces.items():
        unresolved = sum(e["correspondence"] != "resolved" for e in trace["events"])
        print(f"{name}: {len(trace['events'])} events, {len(trace['frames'])} frames, {len(trace['snapshots'])} snapshots, {unresolved} unresolved/ambiguous mappings")


def demo(project, output_dir, days=12):
    project = Path(project).resolve()
    graphs = [analyze(project / "pastoral_sim" / name, root=project) for name in
              ("simulation.py", "models.py", "policies.py", "config.py")]
    graph = combine(graphs)
    # CLI invocation provides a fresh interpreter; library users must avoid conflicting imports.
    sys.path.insert(0, str(project))
    try:
        from pastoral_sim.config import Config
        from pastoral_sim.policies import NeverMovePolicy, GreedyMobilityPolicy
        from pastoral_sim.simulation import run
        if Path(sys.modules[run.__module__].__file__).resolve() != project / "pastoral_sim" / "simulation.py":
            raise ValueError("A different Herdsman project is already imported; use a fresh interpreter")
        config = Config(days=days, seed=42, start_day_of_year=121)
        original = copy.deepcopy(config)
        traces = {}
        write_json(Path(output_dir) / "herdsman_cfg.json", graph)
        for label, policy in (("never_move", NeverMovePolicy()), ("greedy", GreedyMobilityPolicy())):
            baseline = run(copy.deepcopy(config), policy)
            result, trace = record(run, graph, (config, policy), root=project)
            if result != baseline or config != original:
                raise AssertionError("Traced simulation differs from baseline or changed inputs")
            trace["metadata"].update(policy=type(policy).__name__, days=days, seed=42,
                                       start_day_of_year=121, baseline_equivalent=True, inputs_unchanged=True)
            write_json(Path(output_dir) / f"herdsman_{label}_trace.json", trace)
            traces[label] = trace
        summary(graph, traces)
        return graph, traces
    finally:
        sys.path.pop(0)


def main(argv=None):
    parser = argparse.ArgumentParser(description="M0 Python CFG and execution recorder")
    sub = parser.add_subparsers(dest="command", required=True)
    static = sub.add_parser("analyze")
    static.add_argument("source")
    static.add_argument("--function")
    static.add_argument("--output", required=True)
    dynamic = sub.add_parser("trace", help="Execute a synchronous module:function (trusted code)")
    dynamic.add_argument("target")
    dynamic.add_argument("--project", default=".")
    dynamic.add_argument("--args", default="[]", help="JSON positional arguments")
    dynamic.add_argument("--kwargs", default="{}", help="JSON keyword arguments")
    dynamic.add_argument("--output", required=True)
    demonstration = sub.add_parser("demo")
    demonstration.add_argument("--project", required=True)
    demonstration.add_argument("--output-dir", default="output")
    demonstration.add_argument("--days", type=int, default=12)
    options = parser.parse_args(argv)
    if options.command == "analyze":
        write_json(options.output, analyze(options.source, options.function))
    elif options.command == "demo":
        demo(options.project, options.output_dir, options.days)
    else:
        root = Path(options.project).resolve()
        sys.path.insert(0, str(root))
        try:
            module, qualified = options.target.split(":", 1)
            target = importlib.import_module(module)
            for part in qualified.split("."): target = getattr(target, part)
            path = Path(target.__code__.co_filename).resolve()
            graph = analyze(path, target.__qualname__, root)
            write_json(str(Path(options.output).with_suffix(".cfg.json")), graph)
            try:
                _, trace = record(target, graph, json.loads(options.args), json.loads(options.kwargs), root)
            except BaseException as error:
                if hasattr(error, "m0_trace"): write_json(options.output, error.m0_trace)
                raise
            write_json(options.output, trace)
        finally:
            sys.path.pop(0)
