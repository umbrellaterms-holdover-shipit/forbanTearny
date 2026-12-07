import json
import tempfile
import unittest
from pathlib import Path
from forbantearny.ant_tools import Workspace, digest, safe_name, recover, atomic
from forbantearny.ant_colony import Ledger, BudgetBlocked, archive, key_for


class AntColonyTest(unittest.TestCase):
    def test_deterministic_move_and_recovery(self):
        with tempfile.TemporaryDirectory() as folder:
            root=Path(folder)
            attempt=root/".worker-ants"/"attempts"/"test"
            ws=Workspace(root,"rev",["docs"],attempt,files={})
            ws.actions([{"op":"create","path":"docs/a.md","text":"hello\n"}])
            ws.actions([{"op":"move","path":"docs/a.md","to":"docs/b.md","sha256":digest(b"hello\n")}])
            self.assertEqual(ws.apply(),1)
            self.assertEqual((root/"docs/b.md").read_text(),"hello\n")
            self.assertFalse((root/"docs/a.md").exists())
            journal=attempt/"apply.json"
            data=json.loads(journal.read_text());data["state"]="applying"
            journal.write_text(json.dumps(data))
            self.assertTrue(recover(root,attempt))
            self.assertFalse((root/"docs/b.md").exists())

    def test_scope_and_hash(self):
        with tempfile.TemporaryDirectory() as folder:
            root=Path(folder)
            ws=Workspace(root,"rev",["docs"],root/"attempt",files={})
            for name in ("../x.py","src/secret.py","docs/NUL.txt","docs/a.key"):
                with self.assertRaises(ValueError):safe_name(name)
            with self.assertRaises(ValueError):
                ws.actions([{"op":"create","path":"src/x.py","text":"pass"}])
            ws.actions([{"op":"create","path":"docs/a.md","text":"abc"}])
            with self.assertRaises(ValueError):
                ws.actions([{"op":"replace","path":"docs/a.md","sha256":"bad","old":"abc","new":"def"}])

    def test_budget_and_full_archive(self):
        with tempfile.TemporaryDirectory() as folder:
            root=Path(folder)
            attempt=root/".worker-ants"/"attempts"/"test";attempt.mkdir(parents=True)
            ledger=Ledger(root/"state.sqlite","arm",10000)
            rid=ledger.reserve("job")
            with self.assertRaises(BudgetBlocked):ledger.reserve("job")
            response={"id":"generation","choices":[{"message":{"content":"answer","reasoning":"retained"}}],"usage":{"cost":.001}}
            archive(attempt,{"event":"response","request_id":rid,"response":response})
            ledger.settle(rid,response)
            self.assertEqual(ledger.metrics()["spent"],1000)
            line=(root/"telemetry/conversations/test.jsonl").read_text()
            self.assertEqual(json.loads(line)["response"],response)

    def test_unknown_charge(self):
        with tempfile.TemporaryDirectory() as folder:
            ledger=Ledger(Path(folder)/"state.sqlite","arm",100000)
            rid=ledger.reserve("job")
            with self.assertRaises(BudgetBlocked):ledger.settle(rid,{})
            with self.assertRaises(BudgetBlocked):ledger.reserve("other")

    def test_durable_job_key(self):
        job={"id":"x","kind":"remodel"}
        self.assertEqual(key_for(job,"rev1"),key_for(job,"rev2"))
