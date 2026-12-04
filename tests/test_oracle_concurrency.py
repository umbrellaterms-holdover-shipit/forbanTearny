import threading
import time

from dumbmachine_learning.models import Judgment
from dumbmachine_learning.oracle.execution import (OracleWorkItem,
                                                    call_oracle_with_retry,
                                                    execute_bounded)


def item(index):
    return OracleWorkItem(None, None, index, index, f"sentence {index}", index)


def test_bounded_executor_limits_in_flight_and_persists_on_caller_thread():
    lock = threading.Lock()
    state = {"active": 0, "maximum": 0}
    worker_threads = set()
    callback_threads = set()
    caller = threading.get_ident()

    class DelayedOracle:
        name, version = "delayed", "1"
        def judge(self, sentence):
            with lock:
                state["active"] += 1
                state["maximum"] = max(state["maximum"], state["active"])
                worker_threads.add(threading.get_ident())
            time.sleep(0.01)
            with lock:
                state["active"] -= 1
            return Judgment.VALID

    completed = []
    execute_bounded((item(i) for i in range(12)), DelayedOracle(), 3,
                    lambda result, ordinal: (callback_threads.add(threading.get_ident()), completed.append(result)))
    assert len(completed) == 12
    assert state["maximum"] == 3
    assert worker_threads and caller not in worker_threads
    assert callback_threads == {caller}


def test_transient_errors_retry_but_permanent_errors_do_not():
    sleeps = []

    class TemporaryError(RuntimeError):
        status = 429
        retry_after = 0

    class FlakyOracle:
        name, version = "flaky", "1"
        def __init__(self): self.calls = 0
        def judge(self, sentence):
            self.calls += 1
            if self.calls < 3:
                raise TemporaryError("rate limited")
            return Judgment.INVALID

    oracle = FlakyOracle()
    result = call_oracle_with_retry(item(1), oracle, sleep=sleeps.append)
    assert result.judgment is Judgment.INVALID
    assert result.attempts == 3 and result.retry_attempts == 2
    assert len(sleeps) == 2

    class PermanentOracle:
        name, version = "permanent", "1"
        def judge(self, sentence): raise ValueError("bad request")

    failed = call_oracle_with_retry(item(2), PermanentOracle(), sleep=sleeps.append)
    assert failed.judgment is None and failed.attempts == 1
    assert "bad request" in failed.error
