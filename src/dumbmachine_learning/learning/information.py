from __future__ import annotations

import math


def entropy(probabilities: list[float]) -> float:
    """Shannon entropy in bits, ignoring zero-mass outcomes."""
    return -sum(p * math.log2(p) for p in probabilities if p > 0.0)


def expected_binary_information(valid_mass: float, invalid_mass: float, uncertain_mass: float = 0.0) -> float:
    total = valid_mass + invalid_mass + uncertain_mass
    if total <= 0:
        return 0.0
    return entropy([valid_mass / total, invalid_mass / total, uncertain_mass / total])

