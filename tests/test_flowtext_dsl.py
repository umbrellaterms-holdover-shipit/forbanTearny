import json
import unittest
from unittest.mock import patch
from pathlib import Path
from tempfile import TemporaryDirectory

from flowtext.dsl.compiler import FlowTextDSLError, compile_flowtext, graph_to_xml
from flask import Flask
from flowtext.web.routes import register_routes


def saved(dag_id, inputs, outputs):
    nodes = []
    for i, name in enumerate(inputs):
        interface, label = name if isinstance(name, tuple) else (name, name)
        nodes.append({"id": interface, "type": "input", "data": {"interface": interface, "label": label, "field": "value"}})
    for i, name in enumerate(outputs):
        interface, label = name if isinstance(name, tuple) else (name, name)
        nodes.append({"id": interface, "type": "output", "data": {"interface": interface, "label": label}})
    return {"dagId": dag_id, "name": f"Saved {dag_id}", "nodes": nodes, "edges": []}


class FlowTextDSLTests(unittest.TestCase):
    def setUp(self):
        self.temp = TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.registry = self.root / "registry.json"
        self.registry.write_text(json.dumps([
            {"name": "OpenRouter LLM", "endpoint": "/transform/llm", "inputs": ["model", "prompt", "system"], "outputs": ["text"]},
            {"name": "Workspace READ", "endpoint": "/transform/workspace-read", "inputs": ["path", "start", "end"], "outputs": ["text"]},
            {"name": "Workspace WRITE", "endpoint": "/transform/workspace-write", "inputs": ["path", "mode", "content"], "outputs": ["text"]},
        ]), encoding="utf-8")
        (self.root / "actor.json").write_text(json.dumps(saved("actor", [("model", "Model"), ("scene_context", "Scene Context")], [("attempt", "Attempt")])), encoding="utf-8")
        (self.root / "resolve.json").write_text(json.dumps(saved("resolve", [("actor_a_attempt", "Actor A Attempt"), ("scene_context", "Scene Context")], [("world_state", "World State"), ("event", "Event")])), encoding="utf-8")

    def tearDown(self): self.temp.cleanup()

    def test_primitives_ports_fan_in_and_determinism(self):
        source = '''
graph "Example"
input model = "m" persist
input scene = "start"
a = @actor
r = @resolve
model -> a.model
scene -> a.scene_context
a.attempt -> r.actor_a_attempt
scene -> r.scene_context
a.attempt -> r.scene_context
r.world_state -> output world as "World State"
'''
        first = compile_flowtext(source, dags_dir=self.root)
        second = compile_flowtext(source, dags_dir=self.root)
        self.assertEqual(first, second)
        self.assertEqual(6, len(first["edges"]))
        self.assertEqual(2, sum(e["targetHandle"] == "scene_context" and e["target"] == "r" for e in first["edges"]))
        self.assertIn('<flow dagId="">', graph_to_xml(first))

    def test_nodes_are_laid_out_in_non_overlapping_execution_waves(self):
        graph = compile_flowtext('''
input a = "a"
input b = "b"
read = transform "Workspace READ"
a -> read.path
b -> output independent
read.text -> output result
''', dags_dir=self.root, registry_file=self.registry)
        positions = {node["id"]: node["position"] for node in graph["nodes"]}
        self.assertEqual(positions["a"]["x"], positions["b"]["x"])
        self.assertEqual(positions["read"]["x"], positions["independent"]["x"])
        self.assertLess(positions["a"]["x"], positions["read"]["x"])
        self.assertLess(positions["read"]["x"], positions["result"]["x"])
        self.assertEqual(len(positions), len({(position["x"], position["y"]) for position in positions.values()}))

    def test_multiline_input_string(self):
        graph = compile_flowtext('''
input system = "First line.

Second line with # and ; punctuation." persist
system -> output result
''', dags_dir=self.root)
        system = next(node for node in graph["nodes"] if node["id"] == "system")
        self.assertEqual("First line.\n\nSecond line with # and ; punctuation.", system["data"]["value"])
        self.assertTrue(system["data"]["persist"])

    def test_multiline_string_normalizes_crlf(self):
        graph = compile_flowtext('input prompt = "one\r\ntwo"', dags_dir=self.root)
        prompt = next(node for node in graph["nodes"] if node["id"] == "prompt")
        self.assertEqual("one\ntwo", prompt["data"]["value"])

    def test_template_expands_to_same_primitives(self):
        graph = compile_flowtext('''
input scene = "start"
template beat(previous) {
  actor = @actor
  previous -> actor.scene_context
  export attempt = actor.attempt
}
b1 = beat(scene)
b2 = beat(b1.attempt)
b2.attempt -> output final
''', dags_dir=self.root)
        self.assertEqual({"scene", "b1-actor", "b2-actor", "final"}, {n["id"] for n in graph["nodes"]})
        self.assertEqual(3, len(graph["edges"]))

    def test_patch_remove_disconnect_and_set(self):
        base = compile_flowtext('input seed = "x"\na = @actor\nseed -> a.scene_context', dags_dir=self.root)
        result = compile_flowtext('set a.label = "Renamed"\ndisconnect seed -> a.scene_context\nremove seed', dags_dir=self.root, base_graph=base)
        self.assertEqual(["a"], [n["id"] for n in result["nodes"]])
        self.assertEqual("Renamed", result["nodes"][0]["data"]["label"])

    def test_validation_errors(self):
        with self.assertRaisesRegex(FlowTextDSLError, "no input port"):
            compile_flowtext('a = @actor\ninput x = ""\nx -> a.Nope', dags_dir=self.root)
        with self.assertRaisesRegex(FlowTextDSLError, "cycle"):
            compile_flowtext('a = @actor\nr = @resolve\na.attempt -> r.actor_a_attempt\nr.event -> a.scene_context', dags_dir=self.root)

    def test_saved_dag_interface_ids_are_independent_of_labels(self):
        child_path = self.root / "child.json"
        child = saved("child", [("model", "Model"), ("analyze_instruction", "Analyze Instruction")], [("final_result", "Final Hypothesis")])
        child_path.write_text(json.dumps(child), encoding="utf-8")
        source = '''
input model
input instruction
child = @child
model -> child.model
instruction -> child.analyze_instruction
child.final_result -> output result
'''
        first = compile_flowtext(source, dags_dir=self.root)
        child["nodes"][1]["data"]["label"] = "Completely Different Instruction"
        child["nodes"][2]["data"]["label"] = "A Renamed Result"
        child_path.write_text(json.dumps(child), encoding="utf-8")
        second = compile_flowtext(source, dags_dir=self.root)
        self.assertEqual(
            [(e["sourceHandle"], e["targetHandle"]) for e in first["edges"]],
            [(e["sourceHandle"], e["targetHandle"]) for e in second["edges"]],
        )
        dag_node = next(node for node in second["nodes"] if node["id"] == "child")
        self.assertEqual(["model", "analyze_instruction"], [p["name"] for p in dag_node["data"]["inputs"]])
        self.assertEqual(["final_result"], [p["name"] for p in dag_node["data"]["outputs"]])
        self.assertIn('interface="result"', graph_to_xml(second))

    def test_compiler_boundary_nodes_store_identifier_and_label_separately(self):
        graph = compile_flowtext('input analyze_instruction = "" as "Analyze Instruction"\nanalyze_instruction -> output final_result as "Final Hypothesis"', dags_dir=self.root)
        nodes = {node["id"]: node for node in graph["nodes"]}
        self.assertEqual(("analyze_instruction", "Analyze Instruction"), (nodes["analyze_instruction"]["data"]["interface"], nodes["analyze_instruction"]["data"]["label"]))
        self.assertEqual(("final_result", "Final Hypothesis"), (nodes["final_result"]["data"]["interface"], nodes["final_result"]["data"]["label"]))

    def test_http_compile_contract(self):
        app = Flask(__name__)
        register_routes(app)
        # The application endpoint uses the real saved DAG library.
        response = app.test_client().post("/api/dsl/compile", json={
            "source": 'input value = "hello"\nvalue -> output result'
        })
        self.assertEqual(200, response.status_code)
        payload = response.get_json()
        self.assertEqual(2, len(payload["graph"]["nodes"]))
        self.assertIn("<flow", payload["xml"])

    def test_structured_hypothesis_compile_then_save_preserves_interfaces(self):
        source = '''
graph "Structured Hypothesis Operator"
input model = "" as "Model" persist
input experiment = "" as "Experiment" persist
input problem = "" as "Problem" persist
input seed = "" as "Seed" persist
input analyze_instruction = "" as "Analyze Instruction" persist
input transform_instruction = "" as "Transform Instruction" persist
input generate_instruction = "" as "Generate Instruction" persist
input verify_instruction = "" as "Verify Instruction" persist
input finalize_instruction = "" as "Finalize Instruction" persist
analyze = transform "OpenRouter LLM"
transform = transform "OpenRouter LLM"
generate = transform "OpenRouter LLM"
verify = transform "OpenRouter LLM"
finalize = transform "OpenRouter LLM"
model -> analyze.model
analyze_instruction -> analyze.prompt
experiment -> analyze.prompt
problem -> analyze.prompt
seed -> analyze.prompt
model -> transform.model
transform_instruction -> transform.prompt
analyze.text -> transform.prompt
model -> generate.model
generate_instruction -> generate.prompt
transform.text -> generate.prompt
model -> verify.model
verify_instruction -> verify.prompt
generate.text -> verify.prompt
model -> finalize.model
finalize_instruction -> finalize.prompt
verify.text -> finalize.prompt
analyze.text -> output analysis_result as "Analysis"
transform.text -> output transformation_result as "Transformation"
generate.text -> output candidate_result as "Candidate Hypothesis"
verify.text -> output verification_result as "Verification"
finalize.text -> output final_result as "Final Hypothesis"
'''
        app = Flask(__name__)
        register_routes(app)
        with TemporaryDirectory() as directory:
            root = Path(directory)
        with patch("flowtext.web.routes.GRAPH_FILE", root / "graph.json"), \
             patch("flowtext.web.routes.dag_file", side_effect=lambda dag_id: root / f"{dag_id}.json"):
                client = app.test_client()
                compiled = client.post("/api/dsl/compile", json={"source": source})
                self.assertEqual(200, compiled.status_code, compiled.get_json())
                graph = compiled.get_json()["graph"]
                boundary = {node["id"]: node["data"]["interface"] for node in graph["nodes"] if node["type"] in {"input", "output"}}
                self.assertEqual("model", boundary["model"])
                self.assertEqual("analyze_instruction", boundary["analyze_instruction"])
                self.assertEqual("final_result", boundary["final_result"])
                saved = client.put("/api/graph", json=graph)
                self.assertEqual(200, saved.status_code, saved.get_json())

    def test_registered_transform_by_name_and_endpoint(self):
        source = '''
input path
read = transform "Workspace READ"
path -> read.path
read.text -> output result
write = transform "/transform/workspace-write"
'''
        first = compile_flowtext(source, dags_dir=self.root, registry_file=self.registry)
        second = compile_flowtext(source, dags_dir=self.root, registry_file=self.registry)
        self.assertEqual(first, second)
        read = next(node for node in first["nodes"] if node["id"] == "read")
        self.assertEqual("transform", read["type"])
        self.assertEqual("/transform/workspace-read", read["data"]["endpoint"])
        self.assertEqual(["path", "start", "end"], [port["name"] for port in read["data"]["inputs"]])
        self.assertEqual(["text"], [port["name"] for port in read["data"]["outputs"]])
        write = next(node for node in first["nodes"] if node["id"] == "write")
        self.assertEqual("Workspace WRITE", write["data"]["label"])

    def test_registered_transform_errors_and_cycle_validation(self):
        with self.assertRaisesRegex(FlowTextDSLError, "does not exist"):
            compile_flowtext('x = transform "Missing"', dags_dir=self.root, registry_file=self.registry)
        with self.assertRaisesRegex(FlowTextDSLError, "no input port 'Nope'"):
            compile_flowtext('input x\nllm = transform "OpenRouter LLM"\nx -> llm.Nope', dags_dir=self.root, registry_file=self.registry)
        with self.assertRaisesRegex(FlowTextDSLError, "no output port 'Nope'"):
            compile_flowtext('llm = transform "OpenRouter LLM"\nllm.Nope -> output x', dags_dir=self.root, registry_file=self.registry)
        with self.assertRaisesRegex(FlowTextDSLError, "cycle"):
            compile_flowtext('a = transform "OpenRouter LLM"\nb = transform "OpenRouter LLM"\na.text -> b.prompt\nb.text -> a.prompt', dags_dir=self.root, registry_file=self.registry)


if __name__ == "__main__": unittest.main()
