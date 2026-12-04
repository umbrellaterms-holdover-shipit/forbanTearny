"""M0 static analysis and execution recording."""
from .cfg import analyze
from .recorder import record
__all__ = ["analyze", "record"]
