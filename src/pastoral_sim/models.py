from dataclasses import dataclass

from .config import Config, SiteConfig


@dataclass
class Site:
    config: SiteConfig
    current_water: float
    current_pasture: float


@dataclass
class Group:
    current_site: str
    herd_size: int
    water_per_animal: float
    pasture_per_animal: float


def make_sites(config: Config) -> dict[str, Site]:
    return {s.name: Site(s, s.water_capacity * s.initial_water_fraction,
                         s.pasture_capacity * s.initial_pasture_fraction)
            for s in config.sites}


def season_for_day(config: Config, day: int) -> str:
    calendar_day = (config.start_day_of_year + day - 2) % config.year_days + 1
    return "wet" if config.wet_start_day <= calendar_day <= config.wet_end_day else "dry"


def consume(available: float, required: float) -> tuple[float, float]:
    """Return remaining stock and unmet fraction of demand."""
    shortage = max(0.0, 1 - available / required) if required > 0 else 0.0
    return max(0.0, available - required), shortage


def regenerate(site: Site, season: str) -> None:
    s = site.config
    pasture_rate = s.wet_pasture_regrowth if season == "wet" else s.dry_pasture_regrowth
    water_rate = s.wet_water_recharge if season == "wet" else s.dry_water_recharge
    site.current_pasture = min(s.pasture_capacity, site.current_pasture + pasture_rate)
    site.current_water = min(s.water_capacity, site.current_water + water_rate)
