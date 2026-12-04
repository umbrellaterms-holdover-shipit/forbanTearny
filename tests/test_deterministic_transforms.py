import unittest
from unittest.mock import patch

from flask import Flask, jsonify

from flowtext.dags.executor import execute_graph
from flowtext.web.transforms import register_transforms


class DeterministicTransformTests(unittest.TestCase):
    def setUp(self):
        self.app = Flask(__name__)
        register_transforms(self.app)
        self.external_calls = 0

        def external():
            self.external_calls += 1
            return jsonify(outputs={"text": "called"})

        self.app.add_url_rule("/test/external", view_func=external, methods=["POST"])

    def post(self, endpoint, inputs):
        return self.app.test_client().post(endpoint, json={"inputs": inputs})

    def test_has_tag_is_exact_case_insensitive_and_section_bounded(self):
        text = "THREADS:\n\n- engagement\n-  Architecture  \n\nCONTENT:\n- experiment\n"
        for tag in ("architecture", "ARCHITECTURE", " architecture "):
            self.assertEqual({"outputs": {"bool": True}}, self.post("/transform/has-tag", {"text": text, "tag": tag}).json)
        for tag in ("experiment", "arch", "architecture extra"):
            self.assertEqual({"outputs": {"bool": False}}, self.post("/transform/has-tag", {"text": text, "tag": tag}).json)

    def test_has_tag_accepts_workspace_read_line_prefixes(self):
        text = """FILE player/events/latest.md
1 | # Latest Event
2 |
3 | THREADS:
4 | - architecture
5 |
6 | CONTENT:
7 | Something happened."""
        self.assertEqual({"outputs": {"bool": True}}, self.post("/transform/has-tag", {"text": text, "tag": "architecture"}).json)
        for tag in ("engagement", "arch"):
            self.assertEqual({"outputs": {"bool": False}}, self.post("/transform/has-tag", {"text": text, "tag": tag}).json)

    def test_has_tag_does_not_strip_arbitrary_pipe_prefixes(self):
        text = "prefix | THREADS:\nprefix | - architecture"
        self.assertEqual({"outputs": {"bool": False}}, self.post("/transform/has-tag", {"text": text, "tag": "architecture"}).json)

    def test_gate_accepts_only_booleans_and_exact_boolean_text(self):
        self.assertEqual({"outputs": {"value": "kept"}}, self.post("/transform/gate", {"condition": True, "value": "kept"}).json)
        self.assertEqual({"skipped": True}, self.post("/transform/gate", {"condition": "FALSE", "value": "lost"}).json)
        for invalid in (" yes ", " true ", 1, None):
            self.assertEqual(400, self.post("/transform/gate", {"condition": invalid, "value": "x"}).status_code)

    def test_skipped_gate_propagates_without_calling_external_branch(self):
        graph = {
            "nodes": [
                {"id": "condition", "type": "input", "data": {"interface": "condition", "field": "value", "value": "false"}},
                {"id": "value", "type": "input", "data": {"interface": "value", "field": "value", "value": "secret"}},
                {"id": "gate", "type": "transform", "data": {"endpoint": "/transform/gate", "inputs": [{"name": "condition"}, {"name": "value"}]}},
                {"id": "external", "type": "transform", "data": {"endpoint": "/test/external", "inputs": [{"name": "prompt"}]}},
                {"id": "blocked_output", "type": "output", "data": {"interface": "blocked", "label": "blocked"}},
                {"id": "independent", "type": "output", "data": {"interface": "independent", "label": "independent"}},
            ],
            "edges": [
                {"id": "c", "source": "condition", "sourceHandle": "value", "target": "gate", "targetHandle": "condition"},
                {"id": "v", "source": "value", "sourceHandle": "value", "target": "gate", "targetHandle": "value"},
                {"id": "g", "source": "gate", "sourceHandle": "value", "target": "external", "targetHandle": "prompt"},
                {"id": "e", "source": "external", "sourceHandle": "text", "target": "blocked_output", "targetHandle": "value"},
                {"id": "i", "source": "value", "sourceHandle": "value", "target": "independent", "targetHandle": "value"},
            ],
        }
        events = []
        with patch("flowtext.dags.executor.registry_entry", return_value=True):
            payload, status = execute_graph(graph, self.app.test_client(), events.append)
        self.assertEqual(200, status)
        self.assertEqual(0, self.external_calls)
        self.assertEqual({"gate", "external", "blocked_output"}, set(payload["skipped"]))
        self.assertEqual("secret", payload["graphOutputs"]["independent"])
        self.assertEqual({"gate", "external", "blocked_output"}, {event["nodeId"] for event in events if event["type"] == "node-skipped"})

    def cognitive_write_graph(self, condition):
        values = {
            "false_condition": condition,
            "value": "hello",
            "model": "test-model",
            "system": "test",
            "path": "test-output.txt",
            "mode": "REPLACE",
        }
        nodes = [{"id": node_id, "type": "input", "data": {"interface": node_id, "field": "value", "value": value}} for node_id, value in values.items()]
        nodes += [
            {"id": "gate", "type": "transform", "data": {"endpoint": "/transform/gate"}},
            {"id": "llm", "type": "transform", "data": {"endpoint": "/transform/llm"}},
            {"id": "write", "type": "transform", "data": {"endpoint": "/transform/workspace-write"}},
        ]
        links = [
            ("false_condition", "value", "gate", "condition"),
            ("value", "value", "gate", "value"),
            ("model", "value", "llm", "model"),
            ("system", "value", "llm", "system"),
            ("gate", "value", "llm", "prompt"),
            ("path", "value", "write", "path"),
            ("mode", "value", "write", "mode"),
            ("llm", "text", "write", "content"),
        ]
        edges = [
            {"id": f"e{index}", "source": source, "sourceHandle": source_port, "target": target, "targetHandle": target_port}
            for index, (source, source_port, target, target_port) in enumerate(links)
        ]
        return {"nodes": nodes, "edges": edges}

    def test_false_gate_skips_openrouter_and_workspace_write(self):
        events = []
        with patch("flowtext.dags.executor.registry_entry", return_value=True), \
             patch("flowtext.web.transforms.call_openrouter") as openrouter, \
             patch("flowtext.web.transforms.write_workspace") as write_workspace:
            payload, status = execute_graph(self.cognitive_write_graph("false"), self.app.test_client(), events.append)
        self.assertEqual(200, status)
        self.assertEqual("skipped", payload["nodeStates"]["gate"])
        self.assertEqual("skipped", payload["nodeStates"]["llm"])
        self.assertEqual("skipped", payload["nodeStates"]["write"])
        self.assertTrue(all(state in {"complete", "skipped"} for state in payload["nodeStates"].values()))
        self.assertFalse(payload["edgeTransfers"]["e4"])
        self.assertFalse(payload["edgeTransfers"]["e7"])
        openrouter.assert_not_called()
        write_workspace.assert_not_called()

    def test_true_gate_runs_openrouter_and_workspace_write(self):
        with patch("flowtext.dags.executor.registry_entry", return_value=True), \
             patch("flowtext.web.transforms.call_openrouter", return_value="response") as openrouter, \
             patch("flowtext.web.transforms.write_workspace", return_value="written") as write_workspace:
            payload, status = execute_graph(self.cognitive_write_graph("true"), self.app.test_client())
        self.assertEqual(200, status)
        self.assertEqual("complete", payload["nodeStates"]["gate"])
        self.assertEqual("complete", payload["nodeStates"]["llm"])
        self.assertEqual("complete", payload["nodeStates"]["write"])
        openrouter.assert_called_once()
        write_workspace.assert_called_once_with("test-output.txt", "REPLACE", "response")


if __name__ == "__main__":
    unittest.main()
