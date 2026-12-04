from dumbmachine_learning.corpus import CorpusIngester
from dumbmachine_learning.grammar import ConstraintSearcher, GrammarMiner, load_grammar
from dumbmachine_learning.models import Judgment
from dumbmachine_learning.oracle.base import FakeOracle
from dumbmachine_learning.query_learning import QueryEndpointLearner
from dumbmachine_learning.representation.latent import LatentMembershipModel
from dumbmachine_learning.representation.membership import MembershipSource


def _fixture(db):
    CorpusIngester(db).ingest_documents([
        ("target", "Every word is essential."),
        ("two", "Another item became useful."),
        ("three", "Small objects move quickly."),
    ])
    queries = [int(row[0]) for row in db.connection.execute("SELECT id FROM queries ORDER BY id")]
    words = [db.add_word(f"probe{i}") for i in range(6)]
    # Give the numerical model a compact supported interaction graph.
    for wi, word in enumerate(words):
        for qi, query in enumerate(queries[:6]):
            db.store_observation(query, word,
                Judgment.VALID if (wi < 3) == (qi < 3) else Judgment.INVALID, "fake")
    target_query = queries[0]
    return words, target_query


def test_latent_membership_preserves_evidence_and_does_not_persist_inference(db):
    words, query = _fixture(db)
    model = LatentMembershipModel(db, rank=1, min_word_observations=2,
                                  min_query_observations=2, max_iterations=60)
    observed = model.estimate(words[0], query)
    assert observed.source is MembershipSource.OBSERVED and observed.probability_valid == 1.0
    before = db.connection.execute("SELECT COUNT(*) FROM observations").fetchone()[0]
    # A supported modeled word/query pair without direct evidence is an inferred belief.
    candidate = next((q for q in model.model.queries if db.observation(q, words[0]) is None), None)
    if candidate is not None:
        inferred = model.estimate(words[0], candidate)
        assert inferred.source is MembershipSource.INFERRED
    assert db.connection.execute("SELECT COUNT(*) FROM observations").fetchone()[0] == before


def test_grammar_induction_preserves_order_and_constraint_search_assigns_once(db):
    words, query = _fixture(db)
    model = LatentMembershipModel(db, rank=1, min_word_observations=2,
                                  min_query_observations=2, max_iterations=60)
    summary = GrammarMiner(db, model).mine(limit=10, min_slots=1, max_slots=2,
        max_sentence_length=10, seed=1, replaceability_probes=6)
    assert summary.created >= 1
    grammar = load_grammar(db, summary.examples[0]["grammar_id"])
    positions = [element["position"] for element in grammar["elements"]]
    assert positions == sorted(positions)
    assert any(element["kind"] == "literal" for element in grammar["elements"])
    slots = [element for element in grammar["elements"] if element["kind"] == "slot"]
    assert all(element["query_id"] is not None for element in slots)
    compatible_word = int(db.connection.execute(
        "SELECT word_id FROM observations WHERE query_id=? AND judgment=1 ORDER BY word_id LIMIT 1",
        (slots[0]["query_id"],)).fetchone()[0])
    results = ConstraintSearcher(db, model).search([compatible_word], threshold=.5, limit=5)
    assert results
    for result in results:
        required = [item for item in result["assignments"] if item["word_id"] == compatible_word]
        assert len(required) == 1
    required_position = int(slots[0]["position"])
    positioned = ConstraintSearcher(db, model).search(
        [compatible_word], positions={compatible_word: required_position}, threshold=.5, limit=5)
    assert positioned
    assert all(next(item for item in result["assignments"]
                    if item["word_id"] == compatible_word)["position"] == required_position
               for result in positioned)


def test_query_endpoint_learning_handles_arbitrary_query_and_refreshes_cache(db):
    words, _ = _fixture(db)
    query = int(db.connection.execute("SELECT id FROM queries ORDER BY id DESC LIMIT 1").fetchone()[0])
    space = LatentMembershipModel(db, rank=1, min_word_observations=2, min_query_observations=2,
                                  max_iterations=60, excluded_query_ids=(query,))
    db.store_observation(query, words[0], Judgment.VALID, "fake")
    first = space.estimate(words[1], query)
    assert first.source is MembershipSource.INFERRED
    assert space._adapted_queries[query][0] == 1
    db.store_observation(query, words[2], Judgment.INVALID, "fake")
    space.estimate(words[1], query)
    assert space._adapted_queries[query][0] == 2

    oracle = FakeOracle(lambda _: Judgment.VALID)
    learner = QueryEndpointLearner(db, query, oracle, strategy="active-latent",
                                   seed=9, probe_count=6, space=space)
    before = db.connection.execute(
        "SELECT COUNT(*) FROM observations WHERE query_id=?", (query,)).fetchone()[0]
    result = learner.step()
    after = db.connection.execute(
        "SELECT COUNT(*) FROM observations WHERE query_id=?", (query,)).fetchone()[0]
    assert not result.cached and after == before + 1
    assert db.observation(query, result.word_id) is Judgment.VALID


def test_query_driven_mining_is_zero_oracle_merges_slots_and_upserts(db):
    _fixture(db)
    model = LatentMembershipModel(db, rank=1, min_word_observations=2,
                                  min_query_observations=2, max_iterations=40)
    before_observations = db.connection.execute("SELECT COUNT(*) FROM observations").fetchone()[0]
    first = GrammarMiner(db, model).mine(limit=10, min_slots=1, max_slots=10,
                                         candidate_limit=100)
    assert first.oracle_judgments == 0
    assert db.connection.execute("SELECT COUNT(*) FROM observations").fetchone()[0] == before_observations
    # At least one sentence has several independently supported holes merged.
    merged = db.connection.execute(
        """SELECT grammar_id,COUNT(*) slots FROM grammar_elements WHERE kind='slot'
           GROUP BY grammar_id HAVING COUNT(*)>1 LIMIT 1""").fetchone()
    assert merged is not None
    grammar = load_grammar(db, int(merged["grammar_id"]))
    slot_positions = {element["position"] for element in grammar["elements"] if element["kind"] == "slot"}
    literal_positions = {element["position"] for element in grammar["elements"] if element["kind"] == "literal"}
    assert slot_positions and slot_positions.isdisjoint(literal_positions)
    assert all(element["query_id"] is not None for element in grammar["elements"] if element["kind"] == "slot")
    count = db.connection.execute("SELECT COUNT(*) FROM grammars").fetchone()[0]
    second = GrammarMiner(db, model).mine(limit=10, min_slots=1, max_slots=10,
                                          candidate_limit=100)
    assert second.created == 0 and second.updated == count
    assert db.connection.execute("SELECT COUNT(*) FROM grammars").fetchone()[0] == count
