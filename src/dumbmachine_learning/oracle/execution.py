from __future__ import annotations

import random
import time
import urllib.error
from concurrent.futures import FIRST_COMPLETED, ThreadPoolExecutor, wait
from dataclasses import dataclass
from typing import Callable, Iterable

from ..models import Judgment
from .base import GrammarOracle


@dataclass(frozen=True)
class OracleWorkItem:
    experiment_id: int | None
    game_id: int | None
    query_id: int
    word_id: int
    rendered_sentence: str
    planned_ordinal: int


@dataclass(frozen=True)
class OracleWorkResult:
    work_item: OracleWorkItem
    judgment: Judgment | None
    oracle_seconds: float
    attempts: int
    retry_attempts: int
    error: str | None = None


def _is_transient(error: BaseException) -> bool:
    status = getattr(error, "status", None)
    if status in {429, 500, 502, 503, 504}:
        return True
    if isinstance(error, (TimeoutError, ConnectionError, urllib.error.URLError)):
        return True
    text = str(error).lower()
    return any(marker in text for marker in (" 429", " 500", " 502", " 503", " 504", "timeout", "connection reset"))


def call_oracle_with_retry(item: OracleWorkItem, oracle: GrammarOracle, *, max_attempts: int = 5,
                           sleep: Callable[[float], None] = time.sleep) -> OracleWorkResult:
    started = time.perf_counter()
    for attempt in range(1, max_attempts + 1):
        try:
            judgment = oracle.judge(item.rendered_sentence)
            return OracleWorkResult(item, judgment, time.perf_counter() - started, attempt, attempt - 1)
        except BaseException as error:
            if attempt >= max_attempts or not _is_transient(error):
                return OracleWorkResult(item, None, time.perf_counter() - started, attempt, attempt - 1,
                                        f"{type(error).__name__}: {error}")
            retry_after = getattr(error, "retry_after", None)
            delay = float(retry_after) if retry_after is not None else min(30.0, 2 ** (attempt - 1))
            sleep(delay + random.random() * min(0.25, delay * 0.1))
    raise AssertionError("unreachable")


def execute_bounded(items: Iterable[OracleWorkItem], oracle: GrammarOracle, workers: int,
                    on_result: Callable[[OracleWorkResult, int], None], *, max_attempts: int = 5) -> None:
    """Bounded producer/consumer executor; workers never touch SQLite."""
    if workers < 1:
        raise ValueError("workers must be at least 1")
    iterator = iter(items)
    completion = 0
    executor = ThreadPoolExecutor(max_workers=workers, thread_name_prefix="oracle")
    interrupted = False
    try:
        futures = {}
        for _ in range(workers):
            try:
                item = next(iterator)
            except StopIteration:
                break
            futures[executor.submit(call_oracle_with_retry, item, oracle, max_attempts=max_attempts)] = item
        try:
            while futures:
                done, _ = wait(futures, return_when=FIRST_COMPLETED)
                for future in done:
                    futures.pop(future)
                    completion += 1
                    on_result(future.result(), completion)
                    try:
                        item = next(iterator)
                    except StopIteration:
                        continue
                    futures[executor.submit(call_oracle_with_retry, item, oracle, max_attempts=max_attempts)] = item
        except KeyboardInterrupt:
            interrupted = True
            # Persist every result already returned before abandoning pending work.
            for future in list(futures):
                if future.done() and not future.cancelled():
                    completion += 1
                    on_result(future.result(), completion)
                else:
                    future.cancel()
            raise
    finally:
        executor.shutdown(wait=not interrupted, cancel_futures=interrupted)
