from dumbmachine_learning.corpus import CorpusIngester
from dumbmachine_learning.learning import (InformationGainExperimentSelector, LearningGame, QueryRetriever,
                                            known_partition_utility, sparse_exploration_value)
from dumbmachine_learning.models import Judgment
from dumbmachine_learning.oracle import FakeOracle


def test_game_persists_evolving_state_and_resumes(db):
    CorpusIngester(db).ingest_documents([("x", "The dog ate dinner. Birds sing softly.")])
    tested = db.add_word("occurred")
    survivor = db.add_word("devoured")
    population = db.create_population("game-words", [tested, survivor])
    oracle = FakeOracle(lambda _: Judgment.INVALID)
    query_id = db.connection.execute("SELECT id FROM queries ORDER BY id LIMIT 1").fetchone()[0]
    game = LearningGame.create(db, "discovery", "discovery", oracle, population,
                               seed_query_id=query_id, retrieval_limit=4)

    first = game.step()
    assert first.candidates_before == 2
    assert first.candidates_after == 2  # direct evidence is not fake generalization
    assert first.query_id == query_id
    assert first.retrieval_count == 1
    assert db.connection.execute("SELECT COUNT(*) FROM game_steps WHERE game_id=?", (game.id,)).fetchone()[0] == 1

    resumed = LearningGame(db, game.id, oracle, QueryRetriever(4))
    second = resumed.step()
    assert second.step_number == 2
    assert db.connection.execute(
        "SELECT COUNT(*) FROM game_candidate_snapshots WHERE game_id=?", (game.id,)
    ).fetchone()[0] == 0


def test_unknown_candidates_are_not_removed_by_uncertain_result(db):
    CorpusIngester(db).ingest_documents([("x", "The dog ate dinner.")])
    ids = [db.add_word("devoured"), db.add_word("occurred")]
    population = db.create_population("uncertain-words", ids)
    query_id = db.connection.execute("SELECT id FROM queries ORDER BY id LIMIT 1").fetchone()[0]
    game = LearningGame.create(db, "uncertain", "discovery", FakeOracle(lambda _: Judgment.UNCERTAIN),
                               population, seed_query_id=query_id)
    result = game.step()
    assert result.candidates_before == result.candidates_after == 2


def test_word_identification_tests_target_and_preserves_unknowns(db):
    CorpusIngester(db).ingest_documents([("x", "The dog ate dinner.")])
    target, opposite, unknown = [db.add_word(word) for word in ("devour", "occur", "consume")]
    population = db.create_population("identify-words", [target, opposite, unknown])
    query_id = db.connection.execute("SELECT id FROM queries ORDER BY id LIMIT 1").fetchone()[0]
    db.store_observation(query_id, opposite, Judgment.INVALID, "fake")
    game = LearningGame.create(db, "identify", "word-identification",
                               FakeOracle(lambda _: Judgment.VALID), population,
                               target_word_id=target, retrieval_limit=1)
    result = game.step()
    assert result.candidate_word_id == target
    assert result.candidates_after == 2  # contradictory known candidate removed; UNKNOWN retained


def test_unknown_is_exploration_not_fake_exploitation():
    assert known_partition_utility(0, 0, 0, 80_000) == 0.0
    assert sparse_exploration_value(0, 0, 0, 80_000) > 0.0
    assert known_partition_utility(50, 50, 0, 0) > 0.0


def test_discovery_ties_are_seeded_reproducible_and_not_id_first(db):
    CorpusIngester(db).ingest_documents([("x", "The dog ate dinner.")])
    query_id = db.connection.execute("SELECT id FROM queries ORDER BY id LIMIT 1").fetchone()[0]
    ids = [db.add_word(f"candidate-{letter}") for letter in "abcdefghijklmnopqrstuvwxyz"]
    population = db.create_population("tie-words", ids)
    oracle = FakeOracle(lambda _: Judgment.INVALID)
    first = LearningGame.create(db, "seed-a", "discovery", oracle, population,
                                seed=17, seed_query_id=query_id)
    same = LearningGame.create(db, "seed-b", "discovery", oracle, population,
                               seed=17, seed_query_id=query_id)
    different = LearningGame.create(db, "seed-c", "discovery", oracle, population,
                                    seed=99, seed_query_id=query_id)
    selector = InformationGainExperimentSelector()
    a = selector.select(db, first.id, [query_id])
    b = selector.select(db, same.id, [query_id])
    c = selector.select(db, different.id, [query_id])
    assert a.word_id == b.word_id
    assert a.word_id != ids[0]
    assert a.word_id != c.word_id
    assert a.profile["unknown_lookup_ms"] >= 0


def test_discovery_never_selects_known_provenance_word(db):
    CorpusIngester(db).ingest_documents([("x", "The dog ate dinner.")])
    query_id = db.connection.execute("SELECT id FROM queries ORDER BY id LIMIT 1").fetchone()[0]
    provenance_word = db.connection.execute(
        "SELECT word_id FROM observations WHERE query_id=? AND oracle='provenance'", (query_id,)
    ).fetchone()[0]
    unknown = db.add_word("candidate-unknown")
    population = db.create_population("provenance-check", [provenance_word, unknown])
    game = LearningGame.create(db, "provenance-check", "discovery",
                               FakeOracle(lambda _: Judgment.INVALID), population,
                               seed_query_id=query_id)
    result = game.step()
    assert result.candidate_word_id == unknown
    assert result.profile["membership_estimation_ms"] == 0.0
