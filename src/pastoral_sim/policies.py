from .config import Config
from .models import Site


def score(site: Site, travel_cost: float, config: Config) -> float:
    return (config.pasture_weight * site.current_pasture / site.config.pasture_capacity
            + config.water_weight * site.current_water / site.config.water_capacity
            - config.travel_weight * travel_cost)


class NeverMovePolicy:
    def choose(self, current: str, sites: dict[str, Site], config: Config) -> str:
        return current


class GreedyMobilityPolicy:
    def choose(self, current: str, sites: dict[str, Site], config: Config) -> str:
        best = current
        best_score = score(sites[current], 0.0, config)
        # Strict improvement preserves staying on ties, then alphabetical order.
        for neighbor, cost in sorted(sites[current].config.neighbors.items()):
            candidate_score = score(sites[neighbor], cost, config)
            if candidate_score > best_score:
                best, best_score = neighbor, candidate_score
        return best
