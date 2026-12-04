from dataclasses import dataclass, field


@dataclass
class SiteConfig:
    name: str
    water_capacity: float
    pasture_capacity: float
    wet_pasture_regrowth: float
    dry_pasture_regrowth: float
    wet_water_recharge: float
    dry_water_recharge: float
    neighbors: dict[str, float]
    initial_water_fraction: float = 1.0
    initial_pasture_fraction: float = 1.0


def default_sites() -> list[SiteConfig]:
    # Rates are resource units/day; edge costs are dimensionless.
    return [
        SiteConfig("Spring", 400, 500, 45, 12, 140, 110,
                   {"Well": 0.15, "Crossroads": 0.08}),
        SiteConfig("Well", 350, 450, 40, 10, 130, 105,
                   {"Spring": 0.15, "Meadow": 0.12}),
        SiteConfig("Meadow", 250, 1100, 160, 5, 100, 8,
                   {"Well": 0.12, "Crossroads": 0.07}),
        SiteConfig("Basin", 300, 1000, 150, 6, 120, 5,
                   {"Crossroads": 0.10, "Upland": 0.18}),
        SiteConfig("Upland", 180, 1500, 220, 0, 80, 0,
                   {"Basin": 0.18}),
        SiteConfig("Crossroads", 250, 550, 55, 15, 65, 20,
                   {"Spring": 0.08, "Meadow": 0.07, "Basin": 0.10}),
    ]


@dataclass
class Config:
    days: int = 365
    live_mode: bool = False
    live_delay_seconds: float = 0.1  # Pause after each simulated day when live.
    seed: int = 0  # Stored for future extensions; no random draws in v0.
    starting_site: str = "Spring"
    initial_herd: int = 100
    water_per_animal: float = 1.0
    pasture_per_animal: float = 1.0
    shortage_loss_rate: float = 0.10
    travel_water_multiplier: float = 1.0
    pasture_weight: float = 1.0
    water_weight: float = 1.0
    travel_weight: float = 1.0
    year_days: int = 365
    start_day_of_year: int = 1
    wet_start_day: int = 1
    wet_end_day: int = 120  # Inclusive; all other days are dry.
    sites: list[SiteConfig] = field(default_factory=default_sites)

    def validate(self) -> None:
        import math

        if len(self.sites) != 6 or len({s.name for s in self.sites}) != 6:
            raise ValueError("Exactly six uniquely named sites are required")
        names = {s.name for s in self.sites}
        if self.starting_site not in names:
            raise ValueError("Unknown starting site")
        if self.days < 1 or self.initial_herd < 1:
            raise ValueError("Run length and initial herd must be positive")
        if not math.isfinite(self.live_delay_seconds) or self.live_delay_seconds < 0:
            raise ValueError("Live delay must be finite and nonnegative")
        if not 1 <= self.wet_start_day <= self.wet_end_day <= self.year_days:
            raise ValueError("Invalid inclusive wet-season boundaries")
        if not 1 <= self.start_day_of_year <= self.year_days:
            raise ValueError("Invalid starting day of year")
        values = [self.water_per_animal, self.pasture_per_animal,
                  self.travel_water_multiplier, self.pasture_weight,
                  self.water_weight, self.travel_weight, self.shortage_loss_rate]
        if any(not math.isfinite(v) or v < 0 for v in values):
            raise ValueError("Consumption, costs, weights and loss rate must be finite and nonnegative")
        if self.shortage_loss_rate > 1:
            raise ValueError("Shortage loss rate must be at most one")
        for s in self.sites:
            if any(not math.isfinite(v) or v <= 0 for v in
                   (s.water_capacity, s.pasture_capacity)):
                raise ValueError("Capacities must be finite and positive")
            if any(not math.isfinite(v) or v < 0 for v in
                   (s.wet_pasture_regrowth, s.dry_pasture_regrowth,
                    s.wet_water_recharge, s.dry_water_recharge)):
                raise ValueError("Regeneration rates must be finite and nonnegative")
            if not (0 <= s.initial_water_fraction <= 1 and
                    0 <= s.initial_pasture_fraction <= 1):
                raise ValueError("Initial resource fractions must be in [0, 1]")
            for neighbor, cost in s.neighbors.items():
                if neighbor not in names or neighbor == s.name:
                    raise ValueError("Invalid neighbor")
                if not math.isfinite(cost) or cost < 0:
                    raise ValueError("Travel costs must be finite and nonnegative")
        if all(len(s.neighbors) == 5 for s in self.sites):
            raise ValueError("The graph must not be fully connected")
