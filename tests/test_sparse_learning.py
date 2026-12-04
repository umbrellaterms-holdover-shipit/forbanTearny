from dumbmachine_learning.corpus import CorpusIngester
from dumbmachine_learning.learning import BayesianMembershipEstimator, CandidatePopulation, LearningSession
from dumbmachine_learning.models import Judgment
from dumbmachine_learning.oracle import FakeOracle
from dumbmachine_learning.queries import InformationGainPolicy, RandomQueryPolicy
from dumbmachine_learning.queries.selector import score_query


def setup_graph(db):
    CorpusIngester(db).ingest_documents([("x", "The dog ate the sandwich.")])
    words = {word: db.add_word(word) for word in ["devoured", "occurred", "democracy"]}
    query_id = db.connection.execute(
        "SELECT q.id FROM queries q JOIN sentence_tokens t ON t.sentence_id=q.sentence_id AND t.position=q.slot_position WHERE t.literal='ate'"
    ).fetchone()[0]
    population_id = db.create_population("test", list(words.values()))
    db.connection.commit()
    return query_id, words, population_id


def test_sparse_observations_and_duplicate_prevention(db):
    query_id, words, _ = setup_graph(db)
    assert db.observation(query_id, words["devoured"]) is None
    assert db.store_observation(query_id, words["devoured"], Judgment.VALID, "fake", "1")
    assert not db.store_observation(query_id, words["devoured"], Judgment.INVALID, "fake", "2")
    assert db.observation(query_id, words["devoured"]) is Judgment.VALID
    assert db.connection.execute("SELECT COUNT(*) FROM observations WHERE oracle='fake'").fetchone()[0] == 1


def test_valid_invalid_uncertain_unknown_partition(db):
    query_id, words, population_id = setup_graph(db)
    db.store_observation(query_id, words["devoured"], Judgment.VALID, "fake")
    db.store_observation(query_id, words["occurred"], Judgment.INVALID, "fake")
    partition = CandidatePopulation(db, population_id).partition(query_id)
    assert partition.valid == (words["devoured"],)
    assert partition.invalid == (words["occurred"],)
    assert partition.uncertain == ()
    assert partition.unknown == (words["democracy"],)


def test_query_score_is_candidate_local(db):
    CorpusIngester(db).ingest_documents([("x", "One sees it. Two likes it.")])
    query_ids = [r[0] for r in db.connection.execute("SELECT id FROM queries ORDER BY id LIMIT 2")]
    ids = [db.add_word(w) for w in ["a", "b", "c", "d"]]
    small = db.create_population("small", ids[:2])
    large = db.create_population("large", ids)
    for query_id in query_ids:
        for word_id, judgment in zip(ids, [Judgment.VALID, Judgment.INVALID, Judgment.INVALID, Judgment.INVALID]):
            db.store_observation(query_id, word_id, judgment, "fake")
    estimator = BayesianMembershipEstimator(db)
    balanced = score_query(query_ids[0], CandidatePopulation(db, small), estimator)
    skewed = score_query(query_ids[0], CandidatePopulation(db, large), estimator)
    assert balanced.utility > skewed.utility


def test_policies_and_resumable_session(db):
    query_id, words, population_id = setup_graph(db)
    oracle = FakeOracle(lambda sentence: Judgment.VALID if "devoured" in sentence else Judgment.INVALID)
    session = LearningSession.create(db, "run", oracle, population_id, seed=3, policy=RandomQueryPolicy(3))
    event = session.step([query_id])
    assert event.step == 1
    assert len(oracle.calls) == 1
    resumed = LearningSession(db, session.id, oracle, RandomQueryPolicy(3))
    second = resumed.step([query_id])
    assert second.step == 2
    assert second.word_id != event.word_id
    assert db.connection.execute("SELECT COUNT(*) FROM experiments WHERE session_id=?", (session.id,)).fetchone()[0] == 2


def test_information_policy_prefers_more_balanced_known_partition(db):
    CorpusIngester(db).ingest_documents([("x", "Dogs chase cats. Birds eat seeds.")])
    queries = [r[0] for r in db.connection.execute("SELECT id FROM queries ORDER BY id LIMIT 2")]
    ids = [db.add_word(w) for w in ["wone", "wtwo", "wthree", "wfour"]]
    population_id = db.create_population("p", ids)
    for word, judgment in zip(ids, [Judgment.VALID, Judgment.VALID, Judgment.INVALID, Judgment.INVALID]):
        db.store_observation(queries[0], word, judgment, "fake")
    for word, judgment in zip(ids, [Judgment.VALID, Judgment.INVALID, Judgment.INVALID, Judgment.INVALID]):
        db.store_observation(queries[1], word, judgment, "fake")
    selected = InformationGainPolicy().select(queries, CandidatePopulation(db, population_id), BayesianMembershipEstimator(db))
    assert selected.query_id == queries[0]

