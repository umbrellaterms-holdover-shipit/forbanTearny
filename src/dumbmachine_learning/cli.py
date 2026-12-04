from __future__ import annotations
from forbantearny.config import resource_path

import argparse
import json
import sys
import statistics
import re
from contextlib import redirect_stderr, redirect_stdout
from datetime import datetime, timezone
from io import TextIOBase
from pathlib import Path
from typing import Sequence
from tqdm import tqdm

from .corpus.ingest import CorpusIngester
from .db.database import Database
from .evaluation.holdout import create_holdout
from .evaluation.metrics import evaluate_baselines
from .evaluation.latent_holdout import LatentHoldoutExperiment
from .evaluation.endpoint_learning_curve import EndpointLearningCurveExperiment
from .evaluation.active_endpoint_acquisition import ActiveEndpointAcquisitionExperiment
from .experiments import DiscoverySweep, ProbeSweep
from .learning.candidate_set import CandidatePopulation
from .learning.membership import BayesianMembershipEstimator
from .learning.session import LearningSession
from .learning.game import LearningGame, QueryRetriever, LatentActiveExperimentSelector
from .models import Judgment
from .oracle.deepseek import DeepSeekOracle
from .queries.generation import query_text
from .queries.selector import InformationGainPolicy, RandomQueryPolicy, score_query
from .representation.signatures import behavioral_signature
from .representation.latent import LatentMembershipModel
from .grammar import ConstraintSearcher, GrammarMiner, load_grammar
from .query_learning import QueryEndpointLearner
from .active_sweep import ActiveSweep
from .settings import DATABASE_PATH

DEFAULT_DB = DATABASE_PATH


def parser() -> argparse.ArgumentParser:
    root = argparse.ArgumentParser(prog="dumbmachine")
    root.add_argument("--db", type=Path, default=DEFAULT_DB)
    commands = root.add_subparsers(dest="command", required=True)
    ingest = commands.add_parser("ingest", help="ingest corpus provenance and vocabulary")
    ingest.add_argument("--corpus", type=Path, required=True)
    ingest.add_argument("--wordlist", type=Path)
    ingest.add_argument("--roles", default="user,assistant")
    commands.add_parser("status", help="summarize corpus, learning, games, and oracle activity")
    discover = commands.add_parser("discover", help="start a persistent discovery game")
    discover.add_argument("--name", required=True)
    discover.add_argument("--population", default="all-words")
    discover.add_argument("--seed-query", type=int, required=True)
    discover.add_argument("--steps", type=int, default=1)
    discover.add_argument("--seed", type=int, default=0)
    discover.add_argument("--retrieval-limit", type=int, default=128)
    discover.add_argument("--model")
    discover.add_argument("--json", action="store_true")
    discover.add_argument("--profile", action="store_true")
    learn_word = commands.add_parser("learn-word", help="start a word-identification game")
    learn_word.add_argument("word")
    learn_word.add_argument("--name")
    learn_word.add_argument("--population", default="all-words")
    learn_word.add_argument("--steps", type=int, default=1)
    learn_word.add_argument("--seed", type=int, default=0)
    learn_word.add_argument("--retrieval-limit", type=int, default=128)
    learn_word.add_argument("--model")
    learn_word.add_argument("--json", action="store_true")
    learn_word.add_argument("--profile", action="store_true")
    learn_word.add_argument("--strategy", choices=["active-latent", "query-entropy", "random", "observed"],
                            default="active-latent")
    learn_sentence = commands.add_parser("learn-sentence", help="actively learn a sentence-hole/query endpoint")
    learn_sentence.add_argument("query_id", type=int)
    learn_sentence.add_argument("--steps", type=int, default=1)
    learn_sentence.add_argument("--seed", type=int, default=42)
    learn_sentence.add_argument("--strategy", choices=["active-latent", "high-information", "random"],
                                default="active-latent")
    learn_sentence.add_argument("--probe-words", type=int, default=128)
    learn_sentence.add_argument("--model")
    learn_sentence.add_argument("--json", action="store_true")
    game = commands.add_parser("game", help="list, show, pause, or resume learning games")
    game_commands = game.add_subparsers(dest="game_command", required=True)
    game_commands.add_parser("list")
    show = game_commands.add_parser("show")
    show.add_argument("game_id", type=int)
    show.add_argument("--limit", type=int, default=20)
    resume = game_commands.add_parser("resume")
    resume.add_argument("game_id", type=int)
    resume.add_argument("--steps", type=int, default=1)
    resume.add_argument("--model")
    resume.add_argument("--json", action="store_true")
    resume.add_argument("--profile", action="store_true")
    pause = game_commands.add_parser("pause")
    pause.add_argument("game_id", type=int)
    experiment = commands.add_parser("experiment", help="run reproducible multi-game experiments")
    experiment_commands = experiment.add_subparsers(dest="experiment_command", required=True)
    sweep = experiment_commands.add_parser("discovery-sweep", help="sample and run provenance discovery queries")
    sweep.add_argument("--queries", type=int, default=20)
    sweep.add_argument("--steps-per-query", type=int, default=30)
    sweep.add_argument("--seed", type=int, default=42)
    sweep.add_argument("--output", type=Path)
    sweep.add_argument("--profile", action="store_true")
    sweep.add_argument("--resume", type=int, metavar="RUN_ID")
    sweep.add_argument("--verbose", action="store_true")
    sweep.add_argument("--model")
    sweep.add_argument("--workers", type=int, default=1)
    probe = experiment_commands.add_parser("probe-sweep", help="build sparse rectangular word-query patches")
    probe.add_argument("--words", type=int, default=20)
    probe.add_argument("--queries-per-word", type=int, default=30)
    probe.add_argument("--seed", type=int, default=42)
    probe.add_argument("--output", type=Path)
    probe.add_argument("--resume", type=int, metavar="RUN_ID")
    probe.add_argument("--verbose", action="store_true")
    probe.add_argument("--model")
    probe.add_argument("--workers", type=int, default=1)
    probe.add_argument("--anchor-words", type=int, default=0)
    probe.add_argument("--anchor-queries", type=int, default=0)
    probe.add_argument("--anchor-min-word-support", type=int, default=20)
    probe.add_argument("--anchor-min-query-support", type=int, default=20)
    latent = experiment_commands.add_parser("latent-holdout", help="evaluate latent prediction on probe rectangles")
    latent.add_argument("--source", choices=["canonical", "run"], default="canonical")
    latent.add_argument("--run-id", type=int, action="append")
    latent.add_argument("--holdout", type=float, default=0.2)
    latent.add_argument("--splits", type=int, default=20)
    latent.add_argument("--seed", type=int, default=42)
    latent.add_argument("--ranks", default="1,2,3,4,6")
    latent.add_argument("--regularization", type=float, default=0.1)
    latent.add_argument("--min-support", type=int, default=3)
    latent.add_argument("--min-word-observations", type=int, default=5)
    latent.add_argument("--min-query-observations", type=int, default=5)
    latent.add_argument("--output", type=Path)
    latent.add_argument(
        "--include-prediction-details", action="store_true",
        help="include full held-out cell predictions in a separate JSON artifact (disabled by default because it can be large)",
    )
    endpoint = experiment_commands.add_parser(
        "endpoint-learning-curve", help="measure target-word prediction versus revealed judgments")
    endpoint.add_argument("--support-levels", default="2,5,10,15,20,25,30,40")
    endpoint.add_argument("--min-word-support", type=int, default=50)
    endpoint.add_argument("--trials-per-word", type=int, default=5)
    endpoint.add_argument("--seed", type=int, default=42)
    endpoint.add_argument("--ranks", default="1,2,3,4,6")
    endpoint.add_argument("--max-words", type=int)
    endpoint.add_argument("--regularization", type=float, default=0.1)
    endpoint.add_argument("--min-query-observations", type=int, default=5)
    endpoint.add_argument("--target-folds", type=int, default=5)
    endpoint.add_argument("--max-iterations", type=int, default=300)
    endpoint.add_argument("--target-max-iterations", type=int, default=100)
    endpoint.add_argument("--output", type=Path)
    active = experiment_commands.add_parser(
        "active-endpoint-acquisition", help="compare active and random new-word query acquisition")
    active.add_argument("--checkpoints", default="0,1,2,3,5,8,10,15,20")
    active.add_argument("--min-word-support", type=int, default=30)
    active.add_argument("--trials-per-word", type=int, default=3)
    active.add_argument("--seed", type=int, default=42)
    active.add_argument("--ranks", default="1,2,3,4,6")
    active.add_argument("--max-words", type=int)
    active.add_argument("--regularization", type=float, default=0.1)
    active.add_argument("--min-query-observations", type=int, default=5)
    active.add_argument("--target-folds", type=int, default=5)
    active.add_argument("--max-iterations", type=int, default=300)
    active.add_argument("--target-max-iterations", type=int, default=100)
    active.add_argument("--reference-checkpoint", type=int, default=20)
    active.add_argument("--output", type=Path)
    learn = commands.add_parser("legacy-learn", help="run the isolated M0 baseline learner")
    learn.add_argument("--steps", type=int, default=1)
    learn.add_argument("--session", default="default")
    learn.add_argument("--population", default="all-words")
    learn.add_argument("--seed", type=int, default=0)
    learn.add_argument("--policy", choices=["information", "random"], default="information")
    learn.add_argument("--model")
    inspect = commands.add_parser("inspect", help="inspect queries, words, populations, and sessions")
    inspect.add_argument("kind", choices=["query", "word", "population", "session", "game", "best"])
    inspect.add_argument("identifier")
    inspect.add_argument("--limit", type=int, default=20)
    holdout = commands.add_parser("holdout", help="isolate training observations for evaluation")
    holdout.add_argument("--fraction", type=float, default=0.2)
    holdout.add_argument("--seed", type=int, default=0)
    commands.add_parser("evaluate", help="score baselines on isolated holdouts")
    mine = commands.add_parser("mine-grammars", help="induce locked-literal and variable-slot grammars")
    mine.add_argument("--limit", type=int, default=100)
    mine.add_argument("--min-slots", type=int, default=1)
    mine.add_argument("--max-slots", type=int, default=4)
    mine.add_argument("--max-sentence-length", type=int, default=30)
    mine.add_argument("--candidate-limit", type=int)
    mine.add_argument("--keep-limit", type=int)
    grammar = commands.add_parser("grammar", help="list or inspect induced grammars")
    grammar_commands = grammar.add_subparsers(dest="grammar_command", required=True)
    grammar_list = grammar_commands.add_parser("list")
    grammar_list.add_argument("--limit", type=int, default=20)
    grammar_inspect = grammar_commands.add_parser("inspect")
    grammar_inspect.add_argument("grammar_id", type=int)
    find = commands.add_parser("find-sentences", help="constraint-search induced grammars")
    find.add_argument("--word", action="append", required=True)
    find.add_argument("--position", action="append", default=[])
    find.add_argument("--threshold", type=float, default=.5)
    find.add_argument("--limit", type=int, default=20)
    find.add_argument("--rank", type=int, default=3)
    nearest = commands.add_parser("nearest-words", help="find behavioral latent neighbors")
    nearest.add_argument("word")
    nearest.add_argument("--limit", type=int, default=20)
    nearest.add_argument("--rank", type=int, default=3)
    inspect_query = commands.add_parser("inspect-query", help="inspect observed and latent query behavior")
    inspect_query.add_argument("query_id", type=int)
    inspect_query.add_argument("--limit", type=int, default=20)
    inspect_query.add_argument("--rank", type=int, default=3)
    nearest_queries = commands.add_parser("nearest-queries", help="find behavioral query neighbors")
    nearest_queries.add_argument("query_id", type=int)
    nearest_queries.add_argument("--limit", type=int, default=20)
    nearest_queries.add_argument("--rank", type=int, default=3)
    active_sweep = commands.add_parser("active-sweep", help="actively acquire informative unknown graph edges")
    active_sweep.add_argument("--judgments", type=int, default=50000)
    active_sweep.add_argument("--workers", type=int, default=10)
    active_sweep.add_argument("--seed", type=int, default=42)
    active_sweep.add_argument("--exploration", type=float, default=.15)
    active_sweep.add_argument("--refit-every", type=int, default=100)
    active_sweep.add_argument("--rank", type=int, default=3)
    active_sweep.add_argument("--pool-size", type=int, default=96)
    active_sweep.add_argument("--aggressive-word-frontier", action="store_true")
    active_sweep.add_argument("--word-frontier-target", type=int, default=48)
    active_sweep.add_argument("--resume", type=int, metavar="RUN_ID")
    active_sweep.add_argument("--model")
    active_sweep.add_argument("--output", type=Path)
    diagnose_active = commands.add_parser(
        "diagnose-active-planner", help="dry-run the active candidate pipeline without oracle calls")
    diagnose_active.add_argument("--batches", type=int, default=3)
    diagnose_active.add_argument("--active-slots", type=int, default=17)
    diagnose_active.add_argument("--rank", type=int, default=3)
    diagnose_active.add_argument("--pool-size", type=int, default=96)
    diagnose_active.add_argument("--output", type=Path)
    return root


def _open(path: Path) -> Database:
    db = Database(path)
    db.migrate()
    return db


def _resolve_population(db: Database, value: str) -> int:
    row = db.connection.execute("SELECT id FROM candidate_populations WHERE name=? OR id=?", (value, value)).fetchone()
    if row is None:
        raise SystemExit(f"unknown population: {value}")
    return int(row[0])


class _Tee(TextIOBase):
    def __init__(self, *streams) -> None:
        self.streams = streams

    def write(self, value: str) -> int:
        for stream in self.streams:
            stream.write(value)
            stream.flush()
        return len(value)

    def flush(self) -> None:
        for stream in self.streams:
            try:
                stream.flush()
            except ValueError:
                # A redirected/captured console can close before TextIOBase's
                # finalizer performs its last harmless flush.
                pass


def run(argv: Sequence[str] | None = None) -> int:
    arguments = list(sys.argv[1:] if argv is None else argv)
    command_names = {"ingest", "status", "discover", "learn-word", "game", "experiment", "legacy-learn",
                     "inspect", "holdout", "evaluate", "mine-grammars", "grammar", "find-sentences",
                     "nearest-words", "learn-sentence", "inspect-query", "nearest-queries", "active-sweep",
                     "diagnose-active-planner"}
    command = next((item for item in arguments if item in command_names), "command")
    report_dir = (resource_path('data') / 'reports')
    report_dir.mkdir(parents=True, exist_ok=True)
    stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%S.%fZ")
    report_path = report_dir / f"{stamp}-{command}.txt"
    result = 0
    caught: tuple[type[BaseException], BaseException, object] | None = None
    with report_path.open("w", encoding="utf-8", buffering=1) as report:
        stdout_tee = _Tee(sys.stdout, report)
        stderr_tee = _Tee(sys.stderr, report)
        with redirect_stdout(stdout_tee), redirect_stderr(stderr_tee):
            print(f"REPORT {report_path.resolve()}")
            try:
                result = _run(arguments)
            except SystemExit as exc:
                if exc.code not in (None, 0):
                    print(f"COMMAND FAILED: SystemExit: {exc.code}")
                caught = sys.exc_info()
            except BaseException as exc:
                print(f"COMMAND FAILED: {type(exc).__name__}: {exc}")
                caught = sys.exc_info()
    if command == "experiment":
        match = re.search(r"(?:DISCOVERY SWEEP|PROBE SWEEP|LATENT HOLDOUT|ENDPOINT LEARNING CURVE|ACTIVE ENDPOINT ACQUISITION) (\d+)",
                          report_path.read_text(encoding="utf-8"))
        if match:
            run_report = report_dir / f"experiment-run-{match.group(1)}-console.txt"
            report_path.replace(run_report)
            print(f"REPORT SAVED {run_report.resolve()}")
    if caught is not None:
        raise caught[1].with_traceback(caught[2])
    return result


def _run(argv: Sequence[str] | None = None) -> int:
    args = parser().parse_args(argv)
    with _open(args.db) as db:
        if args.command == "ingest":
            ingester = CorpusIngester(db)
            word_count = ingester.add_wordlist(args.wordlist) if args.wordlist else 0
            stats = ingester.ingest_path(
                args.corpus, set(args.roles.split(",")), progress=True
            )
            population_id = db.create_population("all-words", description="Complete vocabulary at latest ingestion")
            print(json.dumps({**stats.__dict__, "wordlist_added": word_count, "population_id": population_id}, indent=2))
        elif args.command == "status":
            _status(db)
        elif args.command == "learn-sentence":
            oracle = DeepSeekOracle(model=args.model)
            learner = QueryEndpointLearner(db, args.query_id, oracle, args.strategy,
                                           args.seed, args.probe_words, progress=not args.json)
            step_bar = tqdm(total=args.steps, desc=f"Learning query {args.query_id}", unit="step",
                            disable=args.json, dynamic_ncols=True)
            last_support = 0
            for _ in range(args.steps):
                step_bar.set_postfix(stage="selecting probe", refresh=True)
                result = learner.step()
                last_support = result.support
                step_bar.update(1)
                step_bar.set_postfix(word=result.word, result=result.judgment.name,
                                     support=result.support, refresh=True)
                if args.json:
                    print(json.dumps({**result.__dict__, "judgment": result.judgment.name}))
                else:
                    tqdm.write(f"Q{result.query_id}  probe={result.word!r}  "
                               f"result={result.judgment.name}  support={result.support}\n"
                               f"  {result.rendered_sentence}")
            step_bar.close()
            if not args.json:
                print(f"LEARN SENTENCE COMPLETE — Q{args.query_id}, steps={args.steps}, support={last_support}")
        elif args.command == "active-sweep":
            oracle = DeepSeekOracle(model=args.model)
            sweep = ActiveSweep(db, oracle)
            run_id = args.resume or sweep.create(
                args.judgments, args.workers, args.seed, args.exploration,
                args.refit_every, args.rank, args.output, args.pool_size,
                args.aggressive_word_frontier, args.word_frontier_target)
            print(f"ACTIVE SWEEP {run_id} — {'RESUMING' if args.resume else 'STARTING'}", flush=True)
            result = sweep.run(run_id, workers=args.workers, output=args.output, progress=True)
            print(json.dumps({"run_id": result.run_id, "new_judgments": result.new_judgments,
                              "report": str(result.report_path.resolve()),
                              "json": str(result.json_path.resolve())}, indent=2))
        elif args.command == "diagnose-active-planner":
            report, path = ActiveSweep(db, None).diagnose(
                batches=args.batches, active_slots=args.active_slots, rank=args.rank,
                pool_size=args.pool_size, output=args.output, progress=True)
            print(json.dumps({
                "planner_starvation_reproduced": report["planner_starvation_reproduced"],
                "requested_active_slots": report["requested_active_slots"],
                "filled_active_slots": report["filled_active_slots"],
                "failed_active_slots": report["failed_active_slots"],
                "fallback_reasons": report["fallback_reasons"],
                "endpoint_state": report["endpoint_state"],
                "window_rotation": report["window_rotation"],
                "bookkeeping_checks": report["bookkeeping_checks"],
                "diagnosis": report["diagnosis"],
                "report": str(path.resolve()),
            }, indent=2))
        elif args.command in ("discover", "learn-word"):
            population = db.create_population(args.population) if args.population == "all-words" else _resolve_population(db, args.population)
            oracle = DeepSeekOracle(model=args.model)
            if args.command == "discover":
                name, mode, target_word_id = args.name, "discovery", None
                seed_query_id = args.seed_query
            else:
                target_word_id = db.word_id(args.word.lower())
                if target_word_id is None:
                    raise SystemExit(f"unknown word: {args.word}")
                name, mode, seed_query_id = args.name or f"word-{args.word.lower()}", "word-identification", None
            learning_game = LearningGame.create(db, name, mode, oracle, population, args.seed,
                                                seed_query_id, target_word_id, args.retrieval_limit)
            if args.command == "learn-word" and args.strategy != "observed":
                learning_game.selector = LatentActiveExperimentSelector(db, args.strategy, progress=True)
                db.connection.execute("UPDATE learning_games SET policy=? WHERE id=?",
                                      (learning_game.selector.name, learning_game.id))
                db.connection.commit()
            _run_game_steps(learning_game, args.steps, args.json, args.profile)
        elif args.command == "game":
            _game_command(db, args)
        elif args.command == "experiment":
            if args.experiment_command == "active-endpoint-acquisition":
                checkpoints = tuple(int(value) for value in args.checkpoints.split(",") if value.strip())
                ranks = tuple(int(value) for value in args.ranks.split(",") if value.strip())
                result = ActiveEndpointAcquisitionExperiment(db).run(
                    checkpoints, args.min_word_support, args.trials_per_word, args.seed, ranks,
                    args.max_words, args.regularization, args.output, args.min_query_observations,
                    progress=True, target_fold_count=args.target_folds,
                    max_iterations=args.max_iterations,
                    target_max_iterations=args.target_max_iterations,
                    reference_checkpoint=args.reference_checkpoint)
                print(f"ACTIVE ENDPOINT ACQUISITION {result.run_id} — COMPLETE")
                print(json.dumps({"run_id": result.run_id,
                                  "report": str(result.report_path.resolve()),
                                  "json": str(result.json_path.resolve())}, indent=2))
                return 0
            if args.experiment_command == "endpoint-learning-curve":
                levels = tuple(int(value) for value in args.support_levels.split(",") if value.strip())
                ranks = tuple(int(value) for value in args.ranks.split(",") if value.strip())
                result = EndpointLearningCurveExperiment(db).run(
                    levels, args.min_word_support, args.trials_per_word, args.seed, ranks,
                    args.max_words, args.regularization, args.output,
                    args.min_query_observations, progress=True,
                    target_fold_count=args.target_folds, max_iterations=args.max_iterations,
                    target_max_iterations=args.target_max_iterations)
                print(f"ENDPOINT LEARNING CURVE {result.run_id} — COMPLETE")
                print(json.dumps({"run_id": result.run_id,
                                  "report": str(result.report_path.resolve()),
                                  "json": str(result.json_path.resolve())}, indent=2))
                return 0
            if args.experiment_command == "latent-holdout":
                ranks = tuple(int(value) for value in args.ranks.split(",") if value.strip())
                result = LatentHoldoutExperiment(db).run(
                    args.run_id, args.holdout, args.splits, args.seed, ranks,
                    args.regularization, args.output, args.min_support, args.source,
                    args.min_word_observations, args.min_query_observations, progress=True,
                    include_prediction_details=args.include_prediction_details)
                print(f"LATENT HOLDOUT {result.run_id} — COMPLETE")
                print(json.dumps({"run_id": result.run_id, "report": str(result.report_path.resolve()),
                                  "json": str(result.json_path.resolve()),
                                  "prediction_details": (str(result.details_path.resolve())
                                                         if result.details_path else None)}, indent=2))
                return 0
            oracle = DeepSeekOracle(model=args.model)
            if args.experiment_command == "discovery-sweep":
                harness = DiscoverySweep(db, oracle)
                run_id = args.resume or harness.create(
                    args.queries, args.steps_per_query, args.seed, args.output, args.profile
                )
                label = "DISCOVERY SWEEP"
            else:
                harness = ProbeSweep(db, oracle)
                run_id = args.resume or harness.create(
                    args.words, args.queries_per_word, args.seed, args.output,
                    args.anchor_words, args.anchor_queries,
                    args.anchor_min_word_support, args.anchor_min_query_support
                )
                label = "PROBE SWEEP"
            print(f"{label} {run_id} — {'RESUMING' if args.resume else 'PLANNED'}", flush=True)
            result = harness.run(run_id, output=args.output, progress=True, verbose=args.verbose,
                                 workers=args.workers)
            print(json.dumps({
                "run_id": result.run_id, "report": str(result.report_path.resolve()),
                "json": str(result.json_path.resolve()),
                "completed": getattr(result, "queries_completed", getattr(result, "words_completed", 0)),
                "oracle_calls": result.oracle_calls, "cache_hits": result.cache_hits,
                "elapsed_seconds": result.elapsed_seconds,
            }, indent=2))
        elif args.command == "legacy-learn":
            population = db.create_population(args.population) if args.population == "all-words" else _resolve_population(db, args.population)
            oracle = DeepSeekOracle(model=args.model)
            policy = RandomQueryPolicy(args.seed) if args.policy == "random" else InformationGainPolicy()
            session = LearningSession.create(db, args.session, oracle, population, args.seed, policy)
            for _ in range(args.steps):
                print(json.dumps(session.step().__dict__, default=lambda obj: obj.name if isinstance(obj, Judgment) else str(obj)))
        elif args.command == "holdout":
            print(json.dumps({"moved_to_holdout": create_holdout(db, args.fraction, args.seed)}))
        elif args.command == "evaluate":
            print(json.dumps(evaluate_baselines(db), indent=2))
        elif args.command == "mine-grammars":
            keep_limit = args.keep_limit or args.limit
            summary = GrammarMiner(db).mine(
                keep_limit, args.min_slots, args.max_slots, args.max_sentence_length,
                candidate_limit=args.candidate_limit, progress=True)
            print(json.dumps(summary.__dict__, indent=2))
        elif args.command == "grammar":
            if args.grammar_command == "inspect":
                print(json.dumps(load_grammar(db, args.grammar_id), indent=2))
            else:
                rows = db.connection.execute(
                    """SELECT g.id,g.source_text,SUM(e.kind='slot') slots,
                              SUM(e.kind='literal') literals,
                              GROUP_CONCAT(CASE WHEN e.kind='slot'
                                THEN e.position||':Q'||e.query_id END) slot_queries
                       FROM grammars g JOIN grammar_elements e ON e.grammar_id=g.id
                       GROUP BY g.id ORDER BY g.id DESC LIMIT ?""", (args.limit,)).fetchall()
                print(json.dumps([dict(row) for row in rows], indent=2))
        elif args.command == "find-sentences":
            word_ids = []
            names = {}
            for word in args.word:
                word_id = db.word_id(word.lower())
                if word_id is None:
                    raise SystemExit(f"unknown word: {word}")
                word_ids.append(word_id); names[word.lower()] = word_id
            positions = {}
            for value in args.position:
                word, separator, position = value.partition(":")
                if not separator or word.lower() not in names:
                    raise SystemExit(f"invalid position constraint: {value}")
                positions[names[word.lower()]] = int(position)
            membership = LatentMembershipModel(db, rank=args.rank, progress=True)
            print(json.dumps(ConstraintSearcher(db, membership).search(
                word_ids, positions, args.threshold, args.limit), indent=2))
        elif args.command == "nearest-words":
            word_id = db.word_id(args.word.lower())
            if word_id is None:
                raise SystemExit(f"unknown word: {args.word}")
            membership = LatentMembershipModel(db, rank=args.rank, progress=True)
            neighbors = membership.nearest_words(word_id, args.limit)
            output = [{"word_id": other, "word": db.connection.execute(
                "SELECT text FROM words WHERE id=?", (other,)).fetchone()[0], "similarity": score}
                for other, score in neighbors]
            print(json.dumps(output, indent=2))
        elif args.command in ("inspect-query", "nearest-queries"):
            db.query_tokens(args.query_id)
            membership = LatentMembershipModel(db, rank=args.rank, progress=True)
            if args.command == "nearest-queries":
                output = [{"query_id": query, "query": query_text(db, query), "similarity": score}
                          for query, score in membership.nearest_queries(args.query_id, args.limit)]
            else:
                query, tokens = db.query_tokens(args.query_id)
                original = next(row for row in tokens if row["position"] == query["slot_position"])
                counts = {Judgment(int(row["judgment"])).name: int(row["count"]) for row in
                          db.connection.execute("SELECT judgment,COUNT(*) count FROM observations WHERE query_id=? GROUP BY judgment",
                                                (args.query_id,))}
                compatible = [{"word_id": word, "word": db.connection.execute(
                    "SELECT text FROM words WHERE id=?", (word,)).fetchone()[0], "probability": probability}
                    for word, probability in membership.compatible_words(args.query_id, args.limit)]
                output = {"query_id": args.query_id, "context": query_text(db, args.query_id),
                          "source_text": query["source_text"], "original_word": original["literal"],
                          "observations": counts,
                          "endpoint": "established" if args.query_id in membership.model.qi else
                                      ("adaptable" if compatible else "unavailable"),
                          "query_bias": (float(membership.model.query_bias[membership.model.qi[args.query_id]])
                                         if args.query_id in membership.model.qi else None),
                          "top_compatible_words": compatible}
            print(json.dumps(output, indent=2))
        else:
            _inspect(db, args.kind, args.identifier, args.limit)
    return 0


def _inspect(db: Database, kind: str, identifier: str, limit: int) -> None:
    if kind == "query":
        query_id = int(identifier)
        query_row, tokens = db.query_tokens(query_id)
        provenance_token = next(token for token in tokens if token["position"] == query_row["slot_position"])
        groups = {}
        counts = {}
        for judgment in Judgment:
            counts[judgment.name.lower()] = _scalar(
                db, "SELECT COUNT(*) FROM observations WHERE query_id=? AND judgment=?", (query_id, int(judgment))
            )
            groups[judgment.name.lower()] = [dict(row) for row in db.connection.execute(
                """SELECT w.text AS word,o.oracle AS source,o.created_at FROM observations o
                   JOIN words w ON w.id=o.word_id WHERE o.query_id=? AND o.judgment=?
                   ORDER BY (o.oracle='provenance') DESC,w.text LIMIT ?""", (query_id, int(judgment), limit),
            )]
        print(json.dumps({"id": query_id, "template": query_text(db, query_id),
            "provenance_sentence": query_row["source_text"], "provenance_word": provenance_token["literal"],
            "total_observed": sum(counts.values()), "counts": counts, "observations": groups}, indent=2))
    elif kind == "word":
        word_id = db.word_id(identifier.lower())
        if word_id is None:
            raise SystemExit(f"unknown word: {identifier}")
        rows = db.connection.execute(
            """SELECT o.query_id,o.judgment,o.oracle FROM observations o
               WHERE o.word_id=? ORDER BY o.query_id""", (word_id,)
        ).fetchall()
        counts = {judgment.name.lower(): sum(int(row["judgment"]) == int(judgment) for row in rows)
                  for judgment in Judgment}
        print(json.dumps({"id": word_id, "word": identifier.lower(), "total_observations": len(rows),
            "counts": counts, "observed_query_signature": [{"query_id": int(row["query_id"]),
            "judgment": Judgment(row["judgment"]).name, "source": row["oracle"],
            "template": query_text(db, int(row["query_id"]))} for row in rows]}, indent=2))
    elif kind == "population":
        population_id = _resolve_population(db, identifier)
        count = len(db.active_word_ids(population_id))
        print(json.dumps({"id": population_id, "active_words": count}, indent=2))
    elif kind == "session":
        row = db.connection.execute("SELECT * FROM learning_sessions WHERE id=? OR name=?", (identifier, identifier)).fetchone()
        if row is None:
            raise SystemExit(f"unknown session: {identifier}")
        history = [dict(item) for item in db.connection.execute("SELECT * FROM experiments WHERE session_id=? ORDER BY step DESC LIMIT ?", (row["id"], limit))]
        print(json.dumps({"session": dict(row), "recent_experiments": history}, indent=2))
    elif kind == "game":
        _show_game(db, int(identifier), limit)
    else:
        population_id = _resolve_population(db, identifier)
        population = CandidatePopulation(db, population_id)
        estimator = BayesianMembershipEstimator(db)
        scores = [score_query(int(r[0]), population, estimator) for r in db.connection.execute("SELECT id FROM queries")]
        print(json.dumps([item.__dict__ for item in sorted(scores, key=lambda x: x.utility, reverse=True)[:limit]], indent=2))


def _scalar(db: Database, sql: str, parameters: tuple[object, ...] = ()) -> int:
    return int(db.connection.execute(sql, parameters).fetchone()[0])


def _status(db: Database) -> None:
    word_degrees = [int(row[0]) for row in db.connection.execute(
        "SELECT COUNT(*) FROM observations WHERE oracle<>'provenance' GROUP BY word_id")]
    query_degrees = [int(row[0]) for row in db.connection.execute(
        "SELECT COUNT(*) FROM observations WHERE oracle<>'provenance' GROUP BY query_id")]
    metrics = {
        "messages": _scalar(db, "SELECT COUNT(DISTINCT source_id) FROM sentences WHERE source_id IS NOT NULL"),
        "sentences": _scalar(db, "SELECT COUNT(*) FROM sentences"),
        "words": _scalar(db, "SELECT COUNT(*) FROM words"),
        "queries": _scalar(db, "SELECT COUNT(*) FROM queries"),
        "observations": _scalar(db, "SELECT COUNT(*) FROM observations"),
        "valid": _scalar(db, "SELECT COUNT(*) FROM observations WHERE judgment=1"),
        "invalid": _scalar(db, "SELECT COUNT(*) FROM observations WHERE judgment=0"),
        "uncertain": _scalar(db, "SELECT COUNT(*) FROM observations WHERE judgment=2"),
        "completed": _scalar(db, "SELECT COUNT(*) FROM learning_games WHERE status='complete'"),
        "active": _scalar(db, "SELECT COUNT(*) FROM learning_games WHERE status='active'"),
        "paused": _scalar(db, "SELECT COUNT(*) FROM learning_games WHERE status='paused'"),
        "calls": _scalar(db, "SELECT COUNT(*) FROM experiments WHERE cached=0") + _scalar(db, "SELECT COUNT(*) FROM game_steps WHERE cached=0"),
        "cache_hits": _scalar(db, "SELECT COUNT(*) FROM experiments WHERE cached=1") + _scalar(db, "SELECT COUNT(*) FROM game_steps WHERE cached=1"),
        "provenance": _scalar(db, "SELECT COUNT(*) FROM observations WHERE oracle='provenance'"),
        "oracle_observations": _scalar(db, "SELECT COUNT(*) FROM observations WHERE oracle<>'provenance'"),
        "provenance_only_queries": _scalar(db, """SELECT COUNT(*) FROM (SELECT query_id FROM observations GROUP BY query_id
            HAVING SUM(oracle<>'provenance')=0)"""),
        "mixed_queries": _scalar(db, """SELECT COUNT(*) FROM (SELECT query_id FROM observations GROUP BY query_id
            HAVING SUM(judgment=1)>0 AND SUM(judgment=0)>0)"""),
        "experiments": _scalar(db, "SELECT COUNT(*) FROM game_steps"),
        "direct_eliminations": _scalar(db, "SELECT COUNT(*) FROM game_candidate_deltas WHERE basis='direct_observation'"),
        "known_eliminations": _scalar(db, "SELECT COUNT(*) FROM game_candidate_deltas WHERE basis='known_query_contradiction'"),
        "inferred_eliminations": _scalar(db, "SELECT COUNT(*) FROM game_candidate_deltas WHERE basis='inferred_membership'"),
    }
    print(f"""CORPUS
  messages      {metrics['messages']:>10,}
  sentences     {metrics['sentences']:>10,}
  words         {metrics['words']:>10,}
  queries       {metrics['queries']:>10,}

LEARNING
  observations  {metrics['observations']:>10,}
  valid         {metrics['valid']:>10,}
  invalid       {metrics['invalid']:>10,}
  uncertain     {metrics['uncertain']:>10,}
  provenance    {metrics['provenance']:>10,}
  oracle        {metrics['oracle_observations']:>10,}

QUERY EVIDENCE
  provenance only {metrics['provenance_only_queries']:>8,}
  valid + invalid {metrics['mixed_queries']:>8,}

GAMES
  completed     {metrics['completed']:>10,}
  active        {metrics['active']:>10,}
  paused        {metrics['paused']:>10,}
  experiments   {metrics['experiments']:>10,}

ELIMINATIONS
  known conflict {metrics['known_eliminations']:>9,}
  direct         {metrics['direct_eliminations']:>9,}
  inferred       {metrics['inferred_eliminations']:>9,}

ORACLE
  calls         {metrics['calls']:>10,}
  cache hits    {metrics['cache_hits']:>10,}

SPARSE MATRIX (ORACLE)
  observed pairs       {sum(word_degrees):>10,}
  observed words       {len(word_degrees):>10,}
  observed queries     {len(query_degrees):>10,}
  words >=2 queries    {sum(value >= 2 for value in word_degrees):>10,}
  words >=5 queries    {sum(value >= 5 for value in word_degrees):>10,}
  words >=10 queries   {sum(value >= 10 for value in word_degrees):>10,}
  queries >=2 words    {sum(value >= 2 for value in query_degrees):>10,}
  queries >=10 words   {sum(value >= 10 for value in query_degrees):>10,}
  queries >=30 words   {sum(value >= 30 for value in query_degrees):>10,}
  mean / median word   {(statistics.mean(word_degrees) if word_degrees else 0):>5.1f} / {(statistics.median(word_degrees) if word_degrees else 0):.1f}
  mean / median query  {(statistics.mean(query_degrees) if query_degrees else 0):>5.1f} / {(statistics.median(query_degrees) if query_degrees else 0):.1f}""")


def _print_game_step(result, as_json: bool = False) -> None:
    if as_json:
        print(json.dumps(result.__dict__, default=lambda obj: obj.name if isinstance(obj, Judgment) else str(obj)))
        return
    print(f"""GAME {result.game_id} — STEP {result.step_number}

Candidates:
    {result.candidates_before:,}

Selected discriminator:
    Q{result.query_id}

Experiment:
    {result.word!r}

Rendered:
    {result.rendered_sentence}

Oracle:
    {result.judgment.name}{' (cached)' if result.cached else ''}

Candidate population:
    {result.candidates_before:,} -> {result.candidates_after:,}

Selection:
    {result.selection_reason}
    retrieved {result.retrieval_count}; scored {result.queries_scored}; {result.selection_ms:.1f} ms""")


def _run_game_steps(game: LearningGame, steps: int, as_json: bool, profile: bool) -> None:
    label = "Learning word" if game.row["mode"] == "word-identification" else "Discovery"
    step_bar = tqdm(total=steps, desc=f"{label} game {game.id}", unit="step",
                    disable=as_json, dynamic_ncols=True)
    for index in range(steps):
        if not as_json:
            next_step = int(game.row["step_count"]) + 1
            step_bar.set_postfix(stage=f"selecting step {index + 1}/{steps}", refresh=True)
        result = game.step()
        step_bar.update(1)
        step_bar.set_postfix(query=result.query_id, result=result.judgment.name,
                             word=result.word, refresh=True)
        if as_json:
            _print_game_step(result, as_json)
        else:
            tqdm.write(f"GAME {game.id}  step={index + 1}/{steps}  Q{result.query_id}  "
                       f"word={result.word!r}  result={result.judgment.name}\n"
                       f"  {result.rendered_sentence}")
        if profile and not as_json:
            print("\nSELECTION PROFILE")
            labels = {
                "query_retrieval_ms": "query retrieval",
                "candidate_loading_ms": "candidate loading",
                "observation_aggregate_ms": "observation lookup",
                "partition_ms": "partitioning",
                "unknown_lookup_ms": "unknown lookup",
                "word_selection_ms": "word selection",
                "membership_estimation_ms": "membership estimation",
                "proposal_ms": "proposal construction",
                "selector_total_ms": "selector total",
            }
            for key, label in labels.items():
                if key in result.profile:
                    print(f"  {label:<24} {result.profile[key]:>10.2f} ms")
            print(f"  {'SQLite persistence':<24} {result.sqlite_ms:>10.2f} ms")
            print(f"  {'selection total':<24} {result.selection_ms:>10.2f} ms")
    step_bar.close()
    if not as_json:
        print(f"{label.upper()} COMPLETE — game={game.id}, requested_steps={steps}")


def _show_game(db: Database, game_id: int, limit: int = 20) -> None:
    game = dict(db.game(game_id))
    game["candidate_count"] = db.game_candidate_count(game_id)
    if game.get("seed_query_id") is not None:
        game["seed_query"] = query_text(db, int(game["seed_query_id"]))
    if game.get("target_word_id") is not None:
        game["target_word"] = db.connection.execute(
            "SELECT text FROM words WHERE id=?", (game["target_word_id"],)
        ).fetchone()[0]
    game["recent_steps"] = [dict(row) for row in db.connection.execute(
        "SELECT * FROM game_steps WHERE game_id=? ORDER BY step DESC LIMIT ?", (game_id, limit))]
    print(json.dumps(game, indent=2))


def _game_command(db: Database, args) -> None:
    if args.game_command == "list":
        rows = db.connection.execute(
            """SELECT g.id,g.name,g.mode,g.status,g.step_count,COUNT(CASE WHEN gc.active=1 THEN 1 END) candidates
               FROM learning_games g LEFT JOIN game_candidates gc ON gc.game_id=g.id
               GROUP BY g.id ORDER BY g.updated_at DESC""")
        print(json.dumps([dict(row) for row in rows], indent=2))
    elif args.game_command == "show":
        _show_game(db, args.game_id, args.limit)
    elif args.game_command == "pause":
        db.connection.execute("UPDATE learning_games SET status='paused',updated_at=CURRENT_TIMESTAMP WHERE id=?", (args.game_id,))
        db.connection.commit()
        _show_game(db, args.game_id, 5)
    else:
        db.connection.execute("UPDATE learning_games SET status='active',updated_at=CURRENT_TIMESTAMP WHERE id=?", (args.game_id,))
        db.connection.commit()
        row = db.game(args.game_id)
        config = json.loads(row["config_json"])
        game = LearningGame(db, args.game_id, DeepSeekOracle(model=args.model),
                            QueryRetriever(int(config.get("retrieval_limit", 128))))
        _run_game_steps(game, args.steps, args.json, args.profile)


def main() -> None:
    raise SystemExit(run())


def _prefixed(command: str) -> None:
    import sys
    raise SystemExit(run([command, *sys.argv[1:]]))


def ingest_main() -> None: _prefixed("ingest")
def learn_main() -> None: _prefixed("legacy-learn")
def inspect_main() -> None: _prefixed("inspect")
def evaluate_main() -> None: _prefixed("evaluate")

