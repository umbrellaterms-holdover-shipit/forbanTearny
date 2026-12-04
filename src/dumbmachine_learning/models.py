from __future__ import annotations

from dataclasses import dataclass
from enum import IntEnum, StrEnum


class Judgment(IntEnum):
    INVALID = 0
    VALID = 1
    UNCERTAIN = 2


class ExperimentReason(StrEnum):
    EXPLORATION = "exploration"
    QUERY_SELECTION = "query_selection"
    CANDIDATE_DISAMBIGUATION = "candidate_disambiguation"
    EVALUATION = "evaluation"
    RECHECK = "recheck"


@dataclass(frozen=True)
class Token:
    literal: str
    is_word: bool
    normalized: str | None = None


@dataclass(frozen=True)
class QueryScore:
    query_id: int
    utility: float
    valid: int
    invalid: int
    uncertain: int
    unknown: int


@dataclass(frozen=True)
class LearningEvent:
    session_id: int
    step: int
    query_id: int
    word_id: int
    sentence: str
    judgment: Judgment
    cached: bool
    utility: float
    reason: ExperimentReason

