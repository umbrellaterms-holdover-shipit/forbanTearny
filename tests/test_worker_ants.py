import json
import tempfile
import unittest
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from forbantearny.worker_ants import claim, complete, status, read_board, idea_audit


class WorkerAntTest(unittest.TestCase):
    def test_claim_once(self):
        with tempfile.TemporaryDirectory() as d:
            db=Path(d)/"jobs.sqlite"
            with ThreadPoolExecutor(max_workers=8) as pool:
                claims=list(pool.map(lambda _:claim(db,"key","test","rev"),range(8)))
            self.assertEqual(sum(claims),1)
            complete(db,"key","passed",{"count":1})
            self.assertEqual(status(db,"key"),"passed")

    def test_cycle_rejected(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d);(root/"jobs").mkdir()
            j={"id":"a","kind":"idea-audit","lane":"stabilization",
               "objective":"test","acceptance":["test"],"depends_on":["a"]}
            (root/"jobs/board.json").write_text(json.dumps({"schema":1,"jobs":[j]}))
            with self.assertRaises(ValueError):
                read_board(root)

    def test_idea_missing_source(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d);(root/".run").mkdir()
            (root/".run/test.run.xml").write_text('<component><configuration type="Application"><option name="MAIN_CLASS_NAME" value="Test"/></configuration></component>')
            self.assertEqual(idea_audit(root)[0],"failed")
            (root/"java/src").mkdir(parents=True)
            (root/"java/src/Test.java").write_text("class Test { public static void main(String[] args) {} }")
            self.assertEqual(idea_audit(root)[0],"passed")
