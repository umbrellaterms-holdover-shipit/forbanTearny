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


    def test_native_chatgpt_and_claude_exports(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            db = root / "index.sqlite3"
            chat = root / "chatgpt.zip"
            claude = root / "claude.zip"
            def node(role, text, **kwargs):
                return {"message": {"author": {"role": role}, "content":
                    {"content_type": "text", "parts": [text]}, **kwargs}}
            with zipfile.ZipFile(chat, "w") as z:
                z.writestr("folder/conversations-000.json", json.dumps([{
                    "id": "chat1", "title": "Ocean diary", "mapping": {
                        "node1": node("user", "A turquoise wave."),
                        "node2": node("assistant", "A distant harbor."),
                        "node3": node("system", "secret system marker"),
                        "node4": node("assistant", "hidden marker",
                                      metadata={"is_visually_hidden_from_conversation": True})
                    }}]))
                z.writestr("folder/conversations-001.json", json.dumps([{
                    "id": "chat2", "title": "Second chat", "mapping": {"node5": node("user", "Jasmine")}
                }]))
                z.writestr("user.json", '{"email":"account metadata marker"}')
            with zipfile.ZipFile(claude, "w") as z:
                z.writestr("conversations.json", json.dumps([{
                    "uuid": "claude1", "name": "Garden diary", "chat_messages": [
                        {"uuid": "m1", "sender": "human", "text": "Green garden"},
                        {"uuid": "m2", "sender": "assistant", "text": "old redundant field",
                         "content": [{"type": "thinking", "thinking": "private thought marker"},
                                     {"type": "text", "text": "A blooming orchard."}]}]}]))
            self.assertEqual(corpus.scan(chat, db)["indexed"], 1)
            self.assertEqual(corpus.scan(claude, db)["indexed"], 1)
            hit = corpus.search("turquoise", path=db)[0]
            self.assertIn("Ocean diary", hit["locator"])
            self.assertIn("node1 (user)", hit["locator"])
            self.assertEqual(corpus.passage(hit["id"], db)["body"], "A turquoise wave.")
            self.assertEqual(len(corpus.search("jasmine", path=db)), 1)
            self.assertEqual(len(corpus.search("orchard", path=db)), 1)
            self.assertEqual(len(corpus.search("garden", path=db)), 1)
            self.assertFalse(corpus.search("marker", path=db))
            self.assertFalse(corpus.search("redundant", path=db))

    def test_stream_json_array(self):
        import io
        records = [{"title": "a" * 90000}, {"title": "b"}]
        self.assertEqual(list(corpus.json_array(io.StringIO(json.dumps(records)))), records)
        self.assertEqual(list(corpus.json_array(io.StringIO(" [ ] "))), [])
        for invalid in ('[{} ,]', '[{}', '[{}] garbage'):
            with self.assertRaises(ValueError):
                list(corpus.json_array(io.StringIO(invalid)))
