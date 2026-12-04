import pytest
from pydantic import ValidationError

from wander.models import PagePlan


def test_structured_output_validation():
    plan = PagePlan.model_validate({
        "title": "A strange title",
        "teaser": "A teaser with enough useful detail.",
        "body": "x" * 120,
        "children": [
            {"title": "Door one", "teaser": "A sufficiently detailed teaser", "topic": "one"},
            {"title": "Door two", "teaser": "A second sufficiently detailed teaser", "topic": "two"},
        ],
    })
    assert len(plan.children) == 2


def test_structured_output_rejects_extra_fields():
    with pytest.raises(ValidationError):
        PagePlan.model_validate({"title": "Title", "teaser": "Long enough teaser", "body": "x" * 120, "children": [], "surprise": True})

