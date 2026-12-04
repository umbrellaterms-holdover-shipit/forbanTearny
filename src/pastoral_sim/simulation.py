import math
import time
from collections.abc import Callable
from dataclasses import dataclass

from .config import Config
from .models import Group, consume, make_sites, regenerate, season_for_day
from .policies import GreedyMobilityPolicy, NeverMovePolicy, score


@dataclass
class Result:
    policy: str
    seed: int
    run_days: int
    days_completed: int
    initial_herd: int
    final_herd: int
    moves: int
    days_at_site: dict[str, int]
    minimum_pasture: dict[str, float]
    minimum_water: dict[str, float]
    pasture_shortage_days: int
    water_shortage_days: int
    survived: bool
    events: list[str]

    @property
    def total_lost(self) -> int:
        return self.initial_herd - self.final_herd


def herd_loss(herd: int, pasture_shortage: float, water_shortage: float,
              rate: float) -> int:
    # Integer animals, rounded upward; concurrent shortages are not added.
    return min(herd, math.ceil(herd * rate * max(pasture_shortage, water_shortage)))


def run(config: Config, policy: NeverMovePolicy | GreedyMobilityPolicy,
        on_event: Callable[[str], None] | None = None) -> Result:
    config.validate()
    sites = make_sites(config)
    group = Group(config.starting_site, config.initial_herd,
                  config.water_per_animal, config.pasture_per_animal)
    result = Result(type(policy).__name__, config.seed, config.days, 0,
                    config.initial_herd, config.initial_herd, 0,
                    {name: 0 for name in sites},
                    {name: s.current_pasture for name, s in sites.items()},
                    {name: s.current_water for name, s in sites.items()},
                    0, 0, False, [])
    previous_season = None
    for day in range(1, config.days + 1):
        first_event = len(result.events)
        season = season_for_day(config, day)
        if season != previous_season:
            result.events.append(f"Day {day}: SEASON {season}")
            previous_season = season
        origin = group.current_site
        destination = policy.choose(origin, sites, config)
        travel_cost = 0.0
        if destination != origin:
            if destination not in sites[origin].config.neighbors:
                raise ValueError(f"Illegal move: {origin} -> {destination}")
            travel_cost = sites[origin].config.neighbors[destination]
            result.events.append(
                f"Day {day}: MOVE {origin} -> {destination}\n"
                f"  {origin} score: {score(sites[origin], 0, config):.3f}\n"
                f"  {destination} score: {score(sites[destination], travel_cost, config):.3f}\n"
                f"  Travel cost: {travel_cost:.3f}")
            group.current_site = destination
            result.moves += 1
        site = sites[group.current_site]
        result.days_at_site[group.current_site] += 1
        old_pasture, old_water = site.current_pasture, site.current_water
        site.current_pasture, pasture_shortage = consume(
            old_pasture, group.herd_size * group.pasture_per_animal)
        site.current_water, water_shortage = consume(
            old_water, group.herd_size * group.water_per_animal
            * (1 + config.travel_water_multiplier * travel_cost))
        for resource, before, after in (
                ("pasture", old_pasture, site.current_pasture),
                ("water", old_water, site.current_water)):
            if before > 0 and after == 0:
                result.events.append(f"Day {day}: EXHAUSTED {resource} at {group.current_site}")
        result.pasture_shortage_days += int(pasture_shortage > 0)
        result.water_shortage_days += int(water_shortage > 0)
        lost = herd_loss(group.herd_size, pasture_shortage, water_shortage,
                         config.shortage_loss_rate)
        if lost:
            causes = []
            if pasture_shortage > 0:
                causes.append(f"pasture ({pasture_shortage:.1%} unmet)")
            if water_shortage > 0:
                causes.append(f"water ({water_shortage:.1%} unmet)")
            result.events.append(
                f"Day {day}: HERD LOSS\n  Cause: insufficient {' and '.join(causes)}\n"
                f"  Herd: {group.herd_size} -> {group.herd_size - lost}")
            group.herd_size -= lost
        # Observe troughs before regeneration, including the starting stocks.
        for name, s in sites.items():
            result.minimum_pasture[name] = min(result.minimum_pasture[name], s.current_pasture)
            result.minimum_water[name] = min(result.minimum_water[name], s.current_water)
            regenerate(s, season)
        result.days_completed = day
        if group.herd_size == 0:
            result.events.append(f"Day {day}: FAILURE herd extinct")
        if on_event is not None:
            for event in result.events[first_event:]:
                on_event(event)
        if config.live_mode:
            time.sleep(config.live_delay_seconds)
        if group.herd_size == 0:
            break
    result.final_herd = group.herd_size
    result.survived = group.herd_size > 0 and result.days_completed == config.days
    return result


def summary(result: Result) -> str:
    lines = [f"Policy: {result.policy}", f"Seed: {result.seed}",
             f"Days completed: {result.days_completed}/{result.run_days}",
             f"Herd: {result.initial_herd} -> {result.final_herd}",
             f"Total herd lost: {result.total_lost}", f"Moves: {result.moves}",
             f"Pasture-shortage days: {result.pasture_shortage_days}",
             f"Water-shortage days: {result.water_shortage_days}",
             f"Survived full run: {result.survived}",
             "Site          Days    Min pasture    Min water"]
    for name in result.days_at_site:
        lines.append(f"{name:<13} {result.days_at_site[name]:>4}"
                     f" {result.minimum_pasture[name]:>14.2f} {result.minimum_water[name]:>12.2f}")
    return "\n".join(lines)
