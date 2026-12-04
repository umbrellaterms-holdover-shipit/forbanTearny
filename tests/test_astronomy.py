from datetime import datetime, timezone, timedelta

import pytest
import swisseph as swe

from planetary_harmony.astronomy import datetime_to_jd, julian_date_at, longitude
from planetary_harmony.settings import PLANETS

J2000_UTC = datetime.fromisoformat("2000-01-01T12:00:00+00:00")
J2000_JD = 2451545.0
FRACTIONAL_UTC = datetime.fromisoformat("2000-01-01T12:30:45.500000+00:00")
FRACTIONAL_OFFSET_SECONDS = 1845.5
SECONDS_PER_DAY = 86400
JULIAN_DATE_TOLERANCE = 1e-9
ALTERNATE_TIMEZONE_HOURS = 5
RECORDING_SECONDS = 80
HALFWAY_SECONDS = 40
SIMULATED_YEARS = 8
HALFWAY_YEARS = 4
REFERENCE_DAYS_PER_YEAR = 365.2425
START_ELAPSED_SECONDS = 0
INVALID_DURATION_SECONDS = 0
POSITIVE_ELAPSED_SECONDS = 1
J2000_LONGITUDES = (272, 242, 328, 25, 40, 315, 303)
MIN_LONGITUDE = 0
MAX_LONGITUDE = 360
POSITION_TOLERANCE_DEGREES = 2
FAKE_LONGITUDE = 123.4
UNUSED_COORDINATE = 0


def test_j2000_and_fractional_hours():
    assert datetime_to_jd(J2000_UTC) == J2000_JD
    value = FRACTIONAL_UTC
    assert datetime_to_jd(value) == pytest.approx(
        J2000_JD + FRACTIONAL_OFFSET_SECONDS / SECONDS_PER_DAY, abs=JULIAN_DATE_TOLERANCE)
    assert datetime_to_jd(value.astimezone(timezone(timedelta(hours=ALTERNATE_TIMEZONE_HOURS)))) == datetime_to_jd(value)
    with pytest.raises(ValueError):
        datetime_to_jd(J2000_UTC.replace(tzinfo=None))


def test_linear_time_mapping():
    start = J2000_JD
    assert julian_date_at(start, START_ELAPSED_SECONDS, RECORDING_SECONDS, SIMULATED_YEARS) == start
    assert julian_date_at(start, HALFWAY_SECONDS, RECORDING_SECONDS, SIMULATED_YEARS) == start + HALFWAY_YEARS * REFERENCE_DAYS_PER_YEAR
    assert julian_date_at(start, RECORDING_SECONDS, RECORDING_SECONDS, SIMULATED_YEARS) == start + SIMULATED_YEARS * REFERENCE_DAYS_PER_YEAR
    assert julian_date_at(start, HALFWAY_SECONDS, RECORDING_SECONDS, -SIMULATED_YEARS) == start - HALFWAY_YEARS * REFERENCE_DAYS_PER_YEAR
    with pytest.raises(ValueError):
        julian_date_at(start, POSITIVE_ELAPSED_SECONDS, INVALID_DURATION_SECONDS, SIMULATED_YEARS)


def test_known_j2000_positions():
    # Approximate tropical geocentric longitudes at J2000, deliberately broad
    # enough to avoid coupling the test to ephemeris version precision.
    expected = J2000_LONGITUDES
    for planet, degrees in zip(PLANETS, expected):
        result = longitude(J2000_JD, planet.body)
        assert MIN_LONGITUDE <= result < MAX_LONGITUDE
        assert result == pytest.approx(degrees, abs=POSITION_TOLERANCE_DEGREES)


def test_moshier_flags(monkeypatch):
    calls = []
    def calc(jd, planet, flags):
        calls.append((jd, planet, flags))
        return ((FAKE_LONGITUDE, UNUSED_COORDINATE, UNUSED_COORDINATE,
                 UNUSED_COORDINATE, UNUSED_COORDINATE, UNUSED_COORDINATE), flags)
    monkeypatch.setattr(swe, "calc_ut", calc)
    assert longitude(J2000_JD, swe.MERCURY) == FAKE_LONGITUDE
    assert calls == [(J2000_JD, swe.MERCURY, swe.FLG_MOSEPH)]
