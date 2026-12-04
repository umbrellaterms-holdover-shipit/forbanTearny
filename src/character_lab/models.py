from typing import Literal
from uuid import UUID
from pydantic import BaseModel, ConfigDict, Field


class Model(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)


class Character(Model):
    name: str = Field(min_length=1, max_length=200)
    description: str = ""
    type: Literal["source", "meta"] = "source"
    image_path: str = ""
    source_ids: list[UUID] = []


class Question(Model):
    text: str = Field(min_length=1)


class Answer(Model):
    character_id: UUID
    question_id: UUID
    behavior: str = Field(min_length=1)
    motivation: str = Field(min_length=1)
    classification: Literal["yes", "no", "depends", "not_applicable", "other"] | None = None


class Run(Model):
    character_ids: list[UUID] = Field(min_length=1)
    question_id: UUID
    regenerate: bool = False


class Proposal(Character):
    name: str = Field(default="", max_length=200, description="Omit: the application assigns a name after synthesis. Names must not influence personality.")
    type: Literal["meta"] = "meta"
    principles: str = ""
    explanation: str = ""
    relationship: str = ""
    source_ids: list[UUID] = Field(min_length=1)


class Equivalence(Model):
    character_a_id: UUID
    character_b_id: UUID
    rationale: str = Field(min_length=1)
    status: Literal["proposed", "accepted", "rejected", "revoked"] = "proposed"


class LegacyResponse(Model):
    schema_version: Literal[1]
    request_id: UUID
    operation: Literal["interrogate", "reflect", "synthesize", "compare"]
    answers: list[Answer] = []
    analysis: str = ""
    proposals: list[Proposal] = []
    equivalences: list[Equivalence] = []


class Finding(Model):
    relationship: str = Field(min_length=1)
    behavior: str = ""
    motivation: str = ""
    character_ids: list[UUID] = []


class SourceProposal(Character):
    name: str = Field(default="", max_length=200, description="Omit: the application assigns a name after the proposal is complete.")
    type: Literal["source"] = "source"
    source_ids: list[UUID] = Field(default_factory=list, max_length=0)
    origin: str = ""


class QuestionProposal(Question):
    rationale: str = ""


class GenerateCharacters(Model):
    movie_titles: list[str] = []
    character_names: list[str] = []
    descriptions: str = ""
    count: int = Field(default=3, ge=1, le=30)


class SuggestQuestions(Model):
    character_ids: list[UUID] = Field(min_length=1)
    count: int = Field(default=5, ge=1, le=30)


class NameRequest(Model):
    locale: str | None = None
    exclude_names: list[str] = []


class Response(LegacyResponse):
    operation: Literal["interrogate", "reflect", "synthesize", "compare", "create_characters", "suggest_questions"]
    summary: str = ""
    findings: list[Finding] = []
    character_proposals: list[SourceProposal] = []
    question_proposals: list[QuestionProposal] = []
