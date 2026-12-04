"""Tropical, geocentric ecliptic longitudes using Moshier ephemerides."""

from datetime import datetime, timezone
import math

import swisseph as swe

from .constants import (
    DAYS_PER_YEAR, MINUTES_PER_HOUR, SECONDS_PER_HOUR, MICROSECONDS_PER_SECOND,
    EPHEMERIS_COORDINATES_INDEX, ECLIPTIC_LONGITUDE_INDEX,
)

MIN_DURATION_SECONDS = 0


def datetime_to_jd(value: datetime) -> float:
    """Include sub-hour UTC precision when converting to a Julian date."""
    if value.tzinfo is None or value.utcoffset() is None:
        raise ValueError("Start datetime must include a UTC timezone")
    value = value.astimezone(timezone.utc)
    # Swiss Ephemeris expects a fractional hour rather than minute/second fields.
    hour = (value.hour + value.minute / MINUTES_PER_HOUR
            + (value.second + value.microsecond / MICROSECONDS_PER_SECOND) / SECONDS_PER_HOUR)
    return swe.julday(value.year, value.month, value.day, hour)


def julian_date_at(start_jd: float, elapsed_seconds: float,
                   duration_seconds: float, years: float) -> float:
    if not all(math.isfinite(x) for x in
               (start_jd, elapsed_seconds, duration_seconds, years)):
        raise ValueError("Time mapping values must be finite")
    if duration_seconds <= MIN_DURATION_SECONDS:
        raise ValueError("Duration must be positive")
    return start_jd + elapsed_seconds / duration_seconds * years * DAYS_PER_YEAR


def longitude(jd: float, planet: int) -> float:
    # Keep the reference model: no sidereal or heliocentric flags are added.
    result = swe.calc_ut(jd, planet, swe.FLG_MOSEPH)
    return result[EPHEMERIS_COORDINATES_INDEX][ECLIPTIC_LONGITUDE_INDEX]
