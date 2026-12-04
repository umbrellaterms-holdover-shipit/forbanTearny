import importlib.util
import json
import os
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))
from m0_analyzer import analyze, record
from m0_analyzer.cfg import combine
from m0_analyzer.state import Serializer, differences


class AnalyzerTests(unittest.TestCase):
    def fixture(self, source):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        path = Path(directory.name) / "target.py"
        path.write_text(source, encoding="utf-8")
        spec = importlib.util.spec_from_file_location("target", path)
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        return path, module, analyze(path)

    def test_sequential_return_and_stability(self):
        path, module, graph = self.fixture("def f(x):\n    y = x + 1\n    return y\n    y = 99\n")
        self.assertEqual(graph, analyze(path))
        nodes = {n["kind"]: n["id"] for n in graph["nodes"] if n["source"]["line"] != 4}
        edges = {(e["source"], e["target"], e["category"]) for e in graph["edges"]}
        self.assertIn((nodes["Assign"], nodes["Return"], "next"), edges)
        self.assertIn((nodes["Return"], nodes["exit"], "return"), edges)
        self.assertEqual(sum(e[0] == nodes["Return"] for e in edges), 1)
        result, trace = record(module.f, graph, (2,))
        self.assertEqual(result, 3)
        self.assertEqual([e["sequence"] for e in trace["events"]], list(range(1, len(trace["events"]) + 1)))
        self.assertTrue(all(e["correspondence"] == "resolved" for e in trace["events"]))
        self.assertEqual(json.loads(json.dumps(trace)), trace)

    def test_nested_branch_topology(self):
        _, module, graph = self.fixture("def f(x):\n    if x:\n        if x > 1:\n            return 2\n        return 1\n    else:\n        return 0\n")
        for node in [n for n in graph["nodes"] if n["kind"] == "If"]:
            edges = [e for e in graph["edges"] if e["source"] == node["id"]]
            self.assertEqual({e["category"] for e in edges}, {"true", "false"})
            self.assertEqual(len(edges), 2)
        self.assertEqual([record(module.f, graph, (x,))[0] for x in (0, 1, 2)], [0, 1, 2])

    def test_loop_else_break_continue_and_repetition(self):
        _, module, graph = self.fixture("def f(n):\n    values = []\n    for i in range(n):\n        if i == 1:\n            continue\n        if i == 3:\n            break\n        values.append(i)\n    else:\n        values.append(9)\n    return values\n")
        nodes = {n["kind"]: n for n in graph["nodes"]}
        edges = graph["edges"]
        self.assertIn(dict(source=nodes["Continue"]["id"], target=nodes["For"]["id"], category="continue"), edges)
        return_id = nodes["Return"]["id"]
        self.assertIn(dict(source=nodes["Break"]["id"], target=return_id, category="break"), edges)
        self.assertEqual(record(module.f, graph, (0,))[0], [9])
        result, trace = record(module.f, graph, (5,))
        self.assertEqual(result, [0, 2])
        observations = [e for e in trace["events"] if e["node_id"] == nodes["For"]["id"]]
        self.assertGreater(len(observations), 1)
        lists = [entry[1]["items"] for s in trace["snapshots"] for entry in s["locals"].get("entries", []) if entry[0] == "values"]
        self.assertIn([], lists)
        self.assertIn([0], lists)
        self.assertIn([0, 2], lists)
        self.assertTrue(any(c["kind"] == "contents_changed" for s in trace["snapshots"] for c in s["changes"]))

    def test_while_back_edge(self):
        _, module, graph = self.fixture("def f(n):\n    while n > 0:\n        n -= 1\n    return n\n")
        loop = next(n for n in graph["nodes"] if n["kind"] == "While")
        update = next(n for n in graph["nodes"] if n["kind"] == "AugAssign")
        self.assertIn(dict(source=update["id"], target=loop["id"], category="next"), graph["edges"])
        self.assertEqual(record(module.f, graph, (0,))[0], 0)
        self.assertEqual(record(module.f, graph, (3,))[0], 0)

    def test_repeated_calls_and_parent_frames(self):
        _, module, graph = self.fixture("def child(x):\n    return x + 1\ndef f():\n    a = child(1)\n    return child(a)\n")
        result, trace = record(module.f, graph)
        self.assertEqual(result, 3)
        children = [f for f in trace["frames"] if f["function"] == "child"]
        self.assertEqual(len(children), 2)
        self.assertNotEqual(children[0]["id"], children[1]["id"])
        self.assertEqual(children[0]["parent"], trace["frames"][0]["id"])

    def test_exception_restores_hook_and_records_unwind(self):
        _, module, graph = self.fixture("def f():\n    raise ValueError('bad')\n")
        old = sys.gettrace()
        def prior(*args): return prior
        sys.settrace(prior)
        try:
            with self.assertRaises(ValueError) as caught:
                record(module.f, graph)
            self.assertIs(sys.gettrace(), prior)
        finally: sys.settrace(old)
        trace = caught.exception.m0_trace
        self.assertEqual(trace["outcome"]["status"], "raised")
        self.assertIn("exception", [e["kind"] for e in trace["events"]])
        self.assertFalse(any(e["kind"] == "return" and e["correspondence"] == "resolved" for e in trace["events"]))

    def test_ambiguous_same_line(self):
        _, module, graph = self.fixture("def f():\n    a = 1; b = 2\n    return b\n")
        _, trace = record(module.f, graph)
        event = next(e for e in trace["events"] if e["kind"] == "line" and e["source"]["line"] == 2)
        self.assertEqual(event["correspondence"], "ambiguous")
        self.assertIsNone(event["node_id"])
        self.assertEqual(len(event["candidates"]), 2)

    def test_snapshots_alias_cycles_limits_and_safety(self):
        values = []
        values.append(values)
        serializer = Serializer()
        snapshot = serializer.snapshot({"a": values, "b": values})
        a, b = [entry[1] for entry in snapshot["entries"]]
        self.assertEqual(a["object_id"], b["ref"])
        self.assertEqual(a["items"][0]["ref"], a["object_id"])
        self.assertEqual(Serializer(depth=0).snapshot(values)["reason"], "depth")
        self.assertEqual(Serializer(items=1).snapshot([1, 2])["status"], "truncated")
        self.assertEqual(Serializer(string=1).snapshot("abc")["status"], "truncated")
        self.assertEqual(Serializer(budget=0).snapshot(values)["status"], "truncated")
        bounded = Serializer(budget=200).snapshot({"long": list(range(100))})
        self.assertLessEqual(len(json.dumps(bounded).encode()), 200)
        class Evil:
            @property
            def x(self): raise AssertionError("property called")
            def __repr__(self): raise AssertionError("repr called")
        obj = Evil()
        obj.field = 1
        self.assertIn("fields", serializer.snapshot(obj))
        self.assertEqual(serializer.snapshot(object())["status"], "unsupported")
        self.assertEqual(json.loads(json.dumps(serializer.snapshot(float('nan'))))["type"], "float")

    def test_differences(self):
        serializer = Serializer()
        before = serializer.snapshot({"a": 1, "b": 2})
        after = serializer.snapshot({"a": 3, "c": 4})
        self.assertEqual({c["variable"]: c["kind"] for c in differences(before, after)}, {"a": "reassigned", "b": "disappeared", "c": "created"})

    def test_unsupported_flow_is_opaque_and_source_change_rejected(self):
        path, module, graph = self.fixture("def f():\n    with open('x'):\n        pass\n    return 1\n")
        opaque = next(n for n in graph["nodes"] if n["kind"] == "With")
        self.assertFalse(any(e["source"] == opaque["id"] for e in graph["edges"]))
        self.assertTrue(graph["diagnostics"])
        path.write_text("def f():\n    return 99\n")
        with self.assertRaisesRegex(ValueError, "Source changed"): record(module.f, graph)

    def test_trace_event_limit(self):
        _, module, graph = self.fixture("def f():\n    for i in range(20):\n        pass\n    return 5\n")
        result, trace = record(module.f, graph, max_events=3)
        self.assertEqual(result, 5)
        self.assertEqual(len(trace["events"]), 3)
        self.assertTrue(trace["diagnostics"])

    def test_generators_rejected(self):
        _, module, graph = self.fixture("def f():\n    yield 1\n")
        with self.assertRaisesRegex(ValueError, "unsupported"):
            record(module.f, graph)

    def test_self_analysis(self):
        path = Path(__file__).resolve().parents[1] / "src" / "m0_analyzer" / "state.py"
        graph = analyze(path, "differences")
        self.assertEqual(len(graph["functions"]), 1)
        self.assertGreater(len(graph["edges"]), 5)


class IntegrationTests(unittest.TestCase):
    @unittest.skipUnless(Path(os.environ.get("HERDSMAN_PROJECT", "C:/Users/Admin/code/herdsmanv1")).is_dir(), "Herdsman unavailable")
    def test_herdsman(self):
        from m0_analyzer.cli import demo
        with tempfile.TemporaryDirectory() as directory:
            _, traces = demo(os.environ.get("HERDSMAN_PROJECT", "C:/Users/Admin/code/herdsmanv1"), directory, 3)
            for trace in traces.values():
                self.assertTrue(trace["metadata"]["baseline_equivalent"])
                self.assertTrue(trace["metadata"]["inputs_unchanged"])
            self.assertEqual(len(list(Path(directory).glob("*.json"))), 3)


if "pytest" in sys.modules:
    IntegrationTests.pytestmark = sys.modules["pytest"].mark.integration

if __name__ == "__main__": unittest.main()
