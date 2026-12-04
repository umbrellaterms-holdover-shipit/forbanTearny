from __future__ import annotations

from collections.abc import Callable
from typing import Protocol

from ..models import Judgment


class GrammarOracle(Protocol):
    name: str
    version: str | None

    def judge(self, sentence: str) -> Judgment: ...


class FakeOracle:
    name = "fake"
    version = "1"

    def __init__(self, answers: dict[str, Judgment] | Callable[[str], Judgment] | None = None) -> None:
        self.answers = answers or {}
        self.calls: list[str] = []

    def judge(self, sentence: str) -> Judgment:
        self.calls.append(sentence)
        if callable(self.answers):
            return self.answers(sentence)
        return self.answers.get(sentence, Judgment.UNCERTAIN)

