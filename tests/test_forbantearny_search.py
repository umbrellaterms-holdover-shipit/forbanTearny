import unittest
from forbantearny.search import SearchDocument, build_search_index, parse_query
from forbantearny.conversations import conversation_documents
from forbantearny.conversations import Conversation, Message


class SearchTests(unittest.TestCase):
    def setUp(self):
        self.index = build_search_index([
            SearchDocument("a", "The river river runs", {"kind": "a"}),
            SearchDocument("b", "river runs over rocks", {}),
            SearchDocument("c", "rocks and trees", {}),
        ])

    def test_rank_matches_legacy(self):
        result = self.index.search("river rocks")
        self.assertEqual([doc.id for doc, _ in result], ["b", "a", "c"])
        for (_, score), expected in zip(result, [0.8173976160795402, 0.6714337560653366, 0.5529454461714537]):
            self.assertAlmostEqual(score, expected)
        self.assertEqual(self.index.search("the"), [])
        self.assertEqual(self.index.search("unknown"), [])

    def test_replace_and_remove(self):
        self.index.add(SearchDocument("a", "snow", {}))
        self.assertEqual([doc.id for doc, _ in self.index.search("river")], ["b"])
        self.index.remove("b")
        self.assertEqual(self.index.search("river"), [])
        self.assertNotIn("river", self.index.doc_freqs)
        self.assertEqual(self.index.to_dict()["documents"]["a"]["text"], "snow")

    def test_parse_is_separate_from_rank(self):
        q = parse_query('river "over rocks" +trees -sand')
        self.assertEqual((q.terms, q.phrases, q.required, q.excluded),
                         (["river"], ["over rocks"], ["trees"], ["sand"]))

    def test_conversation_adapter(self):
        docs = conversation_documents([Conversation("c", "Title", [
            Message("a", "user", "river river", ordinal=0),
            Message("b", "assistant", "rocks", ordinal=1),
        ])])
        self.assertEqual(docs[0].metadata["conversation_id"], "c")
        self.assertEqual(docs[1].metadata["role"], "assistant")
        self.assertEqual(build_search_index(docs).search("river")[0][0].id, "a")

    def test_boolean_matches_and_token_policy(self):
        from forbantearny.language import index_tokens
        idx = build_search_index([
            SearchDocument('a', 'the river river', {}),
            SearchDocument('b', 'the rock river', {}),
            SearchDocument('c', 'rock rock rock', {}),
        ], tokenizer=index_tokens)
        self.assertEqual(sorted(idx.postings), ['river', 'rock', 'the'])
        self.assertEqual([d.id for d in idx.match('the river')], ['a', 'b'])
        self.assertEqual([d.id for d in idx.match('river rock', 'or')], ['c', 'a', 'b'])
        self.assertEqual([d.id for d in idx.match('the')], ['a', 'b'])
        self.assertEqual(idx.match('river unknown'), [])
        self.assertEqual(idx.match(''), [])
        with self.assertRaises(ValueError):
            idx.match('river', 'xor')
        self.assertEqual(self.index.match('the'), [])

    def test_postings_replacement_and_removal(self):
        self.index.add(SearchDocument('a', 'snow', {}))
        self.assertEqual(list(self.index.postings['river']), ['b'])
        self.assertEqual([d.id for d in self.index.match('river')], ['b'])
        self.index.remove('b')
        self.index.remove('nonexistent')
        self.assertNotIn('river', self.index.postings)
        self.assertEqual(self.index.match('river', 'or'), [])
        self.assertEqual(self.index.search('river'), [])

    def test_rank_tie_order_after_replacement(self):
        idx = build_search_index([SearchDocument(k, 'river', {}) for k in ['z', 'a']])
        self.assertEqual([d.id for d, _ in idx.search('river')], ['z', 'a'])
        idx.add(SearchDocument('z', 'river', {}))
        self.assertEqual([d.id for d, _ in idx.search('river')], ['a', 'z'])
