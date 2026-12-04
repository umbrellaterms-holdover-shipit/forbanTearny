from __future__ import annotations

import heapq
import itertools
import time
from collections import defaultdict
from dataclasses import dataclass
from typing import Any, Callable, Type

import fluidsynth


# ============================================================
# CONFIGURATION
# ============================================================

SOUNDFONT = "C:/SoundFonts/GeneralUser-GS/GeneralUser-GS.sf2"

DEFAULT_BPM = 120

# Wake slightly before the next musical deadline.
WAKE_EARLY_SECONDS = 0.002


# ============================================================
# EVENTS
# ============================================================

@dataclass(frozen=True)
class NoteOn:
    channel: int
    note: int
    velocity: int = 100


@dataclass(frozen=True)
class NoteOff:
    channel: int
    note: int


@dataclass(frozen=True)
class ProgramChange:
    channel: int
    program: int


@dataclass(frozen=True)
class Stop:
    pass


# ============================================================
# EVENT BUS
# ============================================================

class EventBus:
    def __init__(self):
        self._handlers: dict[Type, list[Callable[[Any], None]]] = defaultdict(list)

    def on(self, event_type: Type, handler: Callable[[Any], None]):
        self._handlers[event_type].append(handler)

    def fire(self, event: Any):
        for handler in self._handlers[type(event)]:
            handler(event)


# ============================================================
# MUSICAL CLOCK
# ============================================================

class Clock:
    def __init__(self, bpm: float):
        self.bpm = bpm
        self._start_time: float | None = None

    def start(self):
        self._start_time = time.perf_counter()

    @property
    def beat(self) -> float:
        if self._start_time is None:
            return 0.0

        elapsed_seconds = time.perf_counter() - self._start_time
        return elapsed_seconds * self.bpm / 60.0

    def beats_to_seconds(self, beats: float) -> float:
        return beats * 60.0 / self.bpm

    def seconds_to_beats(self, seconds: float) -> float:
        return seconds * self.bpm / 60.0


# ============================================================
# SCHEDULER
# ============================================================

@dataclass
class ScheduledEvent:
    beat: float
    sequence: int
    event: Any

    def __lt__(self, other):
        return (self.beat, self.sequence) < (
            other.beat,
            other.sequence,
        )


class Scheduler:
    def __init__(self, bus: EventBus):
        self.bus = bus
        self._queue: list[ScheduledEvent] = []
        self._sequence = itertools.count()

    def schedule(self, beat: float, event: Any):
        heapq.heappush(
            self._queue,
            ScheduledEvent(
                beat=beat,
                sequence=next(self._sequence),
                event=event,
            ),
        )

    def schedule_after(
        self,
        current_beat: float,
        delay_beats: float,
        event: Any,
    ):
        self.schedule(
            current_beat + delay_beats,
            event,
        )

    def update(self, current_beat: float):
        while self._queue and self._queue[0].beat <= current_beat:
            scheduled = heapq.heappop(self._queue)
            self.bus.fire(scheduled.event)

    @property
    def next_beat(self) -> float | None:
        if not self._queue:
            return None

        return self._queue[0].beat

    @property
    def empty(self) -> bool:
        return not self._queue


# ============================================================
# FLUIDSYNTH OUTPUT
# ============================================================

class SynthOutput:
    def __init__(
        self,
        soundfont: str,
        bus: EventBus,
    ):
        self.synth = fluidsynth.Synth()

        self.synth.start(driver="dsound")

        self.sfid = self.synth.sfload(soundfont)

        bus.on(NoteOn, self.on_note_on)
        bus.on(NoteOff, self.on_note_off)
        bus.on(ProgramChange, self.on_program_change)

    def on_note_on(self, event: NoteOn):
        self.synth.noteon(
            event.channel,
            event.note,
            event.velocity,
        )

    def on_note_off(self, event: NoteOff):
        self.synth.noteoff(
            event.channel,
            event.note,
        )

    def on_program_change(self, event: ProgramChange):
        self.synth.program_select(
            event.channel,
            self.sfid,
            0,
            event.program,
        )

    def close(self):
        self.synth.delete()


# ============================================================
# MUSICAL API
# ============================================================

class Music:
    def __init__(self, scheduler: Scheduler):
        self.scheduler = scheduler

    def instrument(
        self,
        beat: float,
        program: int,
        channel: int = 0,
    ):
        self.scheduler.schedule(
            beat,
            ProgramChange(
                channel=channel,
                program=program,
            ),
        )

    def note(
        self,
        start: float,
        note: int,
        duration: float,
        velocity: int = 100,
        channel: int = 0,
    ):
        self.scheduler.schedule(
            start,
            NoteOn(
                channel=channel,
                note=note,
                velocity=velocity,
            ),
        )

        self.scheduler.schedule(
            start + duration,
            NoteOff(
                channel=channel,
                note=note,
            ),
        )

    def chord(
        self,
        start: float,
        notes: list[int],
        duration: float,
        velocity: int = 100,
        channel: int = 0,
    ):
        for note in notes:
            self.note(
                start=start,
                note=note,
                duration=duration,
                velocity=velocity,
                channel=channel,
            )

    def stop(self, beat: float):
        self.scheduler.schedule(
            beat,
            Stop(),
        )


# ============================================================
# EVENT LOOP
# ============================================================

def run_event_loop(
    clock: Clock,
    scheduler: Scheduler,
    should_continue: Callable[[], bool],
):
    while should_continue():
        scheduler.update(clock.beat)

        if not should_continue():
            break

        next_beat = scheduler.next_beat

        if next_beat is None:
            time.sleep(0.001)
            continue

        beats_remaining = next_beat - clock.beat

        if beats_remaining <= 0:
            continue

        seconds_remaining = clock.beats_to_seconds(
            beats_remaining
        )

        if seconds_remaining > WAKE_EARLY_SECONDS:
            time.sleep(
                seconds_remaining - WAKE_EARLY_SECONDS
            )
        else:
            time.sleep(0)


# ============================================================
# PUBLIC ENTRY POINT
# ============================================================

def play(
    build_song: Callable[[Music, Scheduler], None],
    bpm: float = DEFAULT_BPM,
    soundfont: str = SOUNDFONT,
):
    bus = EventBus()
    scheduler = Scheduler(bus)
    clock = Clock(bpm)

    synth = SynthOutput(
        soundfont=soundfont,
        bus=bus,
    )

    music = Music(
        scheduler=scheduler,
    )

    running = True

    def on_stop(_: Stop):
        nonlocal running
        running = False

    bus.on(
        Stop,
        on_stop,
    )

    build_song(
        music,
        scheduler,
    )

    clock.start()

    try:
        run_event_loop(
            clock=clock,
            scheduler=scheduler,
            should_continue=lambda: running,
        )

    finally:
        synth.close()


# ============================================================
# OPTIONAL BUILT-IN DEMO
# ============================================================

C4 = 60
D4 = 62
E4 = 64
F4 = 65
G4 = 67


def build_demo(music: Music, scheduler: Scheduler):
    music.instrument(
        beat=0,
        program=40,
        channel=0,
    )

    melody = [
        (E4, 1),
        (E4, 1),
        (F4, 1),
        (G4, 1),

        (G4, 1),
        (F4, 1),
        (E4, 1),
        (D4, 1),

        (C4, 1),
        (C4, 1),
        (D4, 1),
        (E4, 1),

        (E4, 1.5),
        (D4, 0.5),
        (D4, 2),
    ]

    beat = 0.0

    for note, duration in melody:
        music.note(
            start=beat,
            note=note,
            duration=duration * 0.9,
            velocity=100,
            channel=0,
        )

        beat += duration

    music.stop(
        beat + 0.5
    )


if __name__ == "__main__":
    play(
        build_demo,
        bpm=120,
    )