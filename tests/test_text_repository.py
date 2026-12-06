import json
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch
from forbantearny import text_repository as corpus
from forbantearny.playground.registry import new_instance, invoke


class TextRepositoryTest(unittest.TestCase):
    def test_incremental_search_and_shared_access(self):
        with tempfile.TemporaryDirectory() as folder:
            root=Path(folder)/"texts";root.mkdir()
            db=Path(folder)/"index.sqlite3"
            note=root/"note.md";note.write_text("River water flows toward the ocean.",encoding="utf-8")
            (root/"secrets.txt").write_text("private marker",encoding="utf-8")
            with patch.dict("os.environ",{"FORBANTEARNY_TEXT_REPOSITORY":str(db)}):
                self.assertEqual(corpus.scan(root)["indexed"],1)
                self.assertEqual(corpus.scan(root)["unchanged"],1)
                hit=corpus.search('"river water"')[0]
                self.assertEqual(corpus.passage(hit["id"])["body"],"River water flows toward the ocean.")
                self.assertFalse(corpus.search("private marker"))
                session={};new_instance(session,"language","a")
                self.assertIn("river",invoke(session,"a","corpus-words",["river",32]))
                note.write_text("A completely new garden.",encoding="utf-8")
                self.assertEqual(corpus.scan(root)["indexed"],1)
                self.assertFalse(corpus.search("river"))
                self.assertEqual(len(corpus.search("garden")),1)
                self.assertEqual(corpus.forget(str(root.resolve()))["files"],0)
                self.assertTrue(note.exists())

    def test_corpusinator_zip_and_cancel(self):
        with tempfile.TemporaryDirectory() as folder:
            root=Path(folder)
            archive=root/"conversations.zip"
            db=root/"db.sqlite3"
            with zipfile.ZipFile(archive,"w") as z:
                z.writestr("export/canonical_corpus/messages.jsonl",
                    "\n".join(json.dumps(x) for x in [{"role":"user","text":"A little moon."},
                      {"role":"system","text":"not included"}]))
            corpus.scan(archive,db)
            self.assertEqual(len(corpus.search("moon",path=db)),1)
            self.assertFalse(corpus.search("included",path=db))
            self.assertEqual(corpus.scan(archive,db,cancelled=lambda:True)["indexed"],0)
