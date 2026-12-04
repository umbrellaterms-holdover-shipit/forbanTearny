"""Command-line configuration for offline recording."""

import argparse
from datetime import datetime
import os

import swisseph as swe

from .renderer import RenderConfig, render
from . import settings
from .constants import EXIT_SUCCESS, EXIT_ARGUMENT_ERROR, PCM_SAMPLE_BITS, DAYS_PER_YEAR
from .instruments import GM_PROGRAMS

UTC_OFFSET_SECONDS = 0


def utc_datetime(value: str) -> datetime:
    """Require explicit UTC so local timezone assumptions cannot shift the sky."""
    try:
        result = datetime.fromisoformat(value.replace("Z", "+00:00"))
        if result.utcoffset() is None or result.utcoffset().total_seconds() != UTC_OFFSET_SECONDS:
            raise ValueError("include Z or +00:00 for UTC")
        return result
    except ValueError as exc:
        raise argparse.ArgumentTypeError(f"Invalid UTC datetime: {exc}") from exc


def main(argv=None) -> int:
    """Apply flags over editable defaults, or list instruments without rendering."""
    parser = argparse.ArgumentParser(
        description="Render planetary zodiac positions as harmonies",
        formatter_class=argparse.ArgumentDefaultsHelpFormatter)
    parser.add_argument("--start", type=utc_datetime, default=settings.START,
                        help="ISO 8601 UTC start datetime (Z or +00:00)")
    parser.add_argument("--years", type=float, default=settings.YEARS,
                        help=f"Astronomical years, each {DAYS_PER_YEAR} days")
    parser.add_argument("--duration", type=float, default=settings.DURATION,
                        help="Recording duration in seconds")
    parser.add_argument("--soundfont", default=os.environ.get("SOUNDFONT") or settings.SOUNDFONT,
                        help="General MIDI .sf2 path; also reads SOUNDFONT")
    parser.add_argument("--output", default=settings.OUTPUT, help="Output WAV filename")
    parser.add_argument("--preset", choices=tuple(settings.PITCH_PRESETS), default=settings.PRESET,
                        help="Twelve-sign semitone offset table from settings.py")
    parser.add_argument("--list-instruments", action="store_true",
                        default=settings.LIST_INSTRUMENTS,
                        help="Print available GM instrument names and zero-indexed programs, then exit")
    args = parser.parse_args(argv)
    # Listing names needs neither a SoundFont file nor the native synth library.
    if args.list_instruments:
        for name, program in GM_PROGRAMS.items():
            print(f"{program}\t{name}")
        return EXIT_SUCCESS
    if not args.soundfont:
        parser.error("Provide --soundfont PATH.sf2 or set SOUNDFONT")
    try:
        config = RenderConfig(start=args.start, years=args.years, duration=args.duration,
                              preset=args.preset, planets=settings.PLANETS)
        print(f"Start: {config.start.isoformat()} | {config.years:g} years in "
              f"{config.duration:g}s | {config.sample_rate} Hz stereo PCM{PCM_SAMPLE_BITS} "
              f"| preset: {config.preset}")
        print(f"SoundFont: {args.soundfont}")
        output = render(args.soundfont, args.output, config)
    except (ValueError, RuntimeError, OSError, swe.Error) as exc:
        parser.exit(EXIT_ARGUMENT_ERROR, f"planetary-harmony: error: {exc}\n")
    print(f"Wrote {output}")
    return EXIT_SUCCESS
