from __future__ import annotations

from pydantic import BaseModel, ConfigDict, Field, field_validator


class StrictModel(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)


class ChildIdea(StrictModel):
    title: str = Field(min_length=3, max_length=160)
    teaser: str = Field(min_length=10, max_length=400)
    topic: str = Field(min_length=3, max_length=500)


class PagePlan(StrictModel):
    title: str = Field(min_length=3, max_length=160)
    teaser: str = Field(min_length=10, max_length=400)
    body: str = Field(min_length=100, max_length=15000)
    children: list[ChildIdea]

    @field_validator("children")
    @classmethod
    def unique_children(cls, children: list[ChildIdea]) -> list[ChildIdea]:
        titles = [child.title.casefold() for child in children]
        if len(titles) != len(set(titles)):
            raise ValueError("child titles must be unique")
        return children


class ChildArticle(StrictModel):
    topic: str
    body: str = Field(min_length=100, max_length=15000)


class ChildArticleBatch(StrictModel):
    articles: list[ChildArticle]

