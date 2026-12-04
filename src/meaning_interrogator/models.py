from dataclasses import dataclass, field

OPERATORS = {"ALL", "NONE", "SOME", "SOME_NOT"}

@dataclass
class Concept:
    id: str
    text: str
    status: str = "UNDEFINED"
    introduced_by: list[str] = field(default_factory=list)
    definition: str | None = None
    definition_source: str | None = None
    declined: bool = False

@dataclass
class ConceptExtraction:
    concepts: list[str]
    definition_provided: bool

@dataclass(frozen=True)
class Assertion:
    operator: str
    left: str
    right: str
    id: str = ""
    source_id: str = ""
    source_text: str = ""

    def __post_init__(self):
        if self.operator not in OPERATORS:
            raise ValueError(f"Unsupported operator: {self.operator}")
        if not all(isinstance(x, str) and x.strip() for x in (self.left, self.right)):
            raise ValueError("Concept names must be nonempty strings")

@dataclass
class Interpretation:
    concepts: list[str]
    assertions: list[Assertion]
    unrepresentable: list[str]
    notes: list[str]

@dataclass
class SolverResult:
    status: str
    core: list[str] = field(default_factory=list)
    reason: str = ""
