"""Local filesystem IPC based on the original FileChannel prototype."""
import math
import os
from pathlib import Path
import re
import time
import uuid

from ..config import resource_path

SLOTS = 16
BLOCK_SIZE = 4096
POLL_INTERVAL = 0.01


def _deadline(timeout):
    if timeout is None:
        return None
    if not math.isfinite(timeout) or timeout < 0:
        raise ValueError('timeout must be finite and nonnegative, or None')
    return time.monotonic() + timeout


def _wait(deadline, interval):
    if deadline is None:
        time.sleep(interval)
        return
    remaining = deadline - time.monotonic()
    if remaining <= 0:
        raise TimeoutError('FileChannel operation timed out')
    time.sleep(min(remaining, interval))


class Block:
    """A claimed block. The consumer must ack, skip or save it exactly once."""

    def __init__(self, channel, slot, data):
        self.channel = channel
        self.slot = slot
        self.data = data
        self.finished = False

    def _check(self):
        if self.finished:
            raise RuntimeError('Block already released')

    def ack(self):
        self._check()
        (self.slot / 'reading').unlink()
        self.finished = True
        self.slot.rmdir()

    def skip(self):
        self.ack()

    def save(self):
        self._check()
        destination = self.channel.saved / f'{uuid.uuid4().hex}.bin'
        os.replace(self.slot / 'reading', destination)
        self.finished = True
        self.slot.rmdir()
        return destination


class FileChannel:
    """Bounded byte queue on a trusted local filesystem.

    All participants must agree on root, name, slots and block_size.
    Publication/claim uses atomic same-directory rename; no crash durability
    or strict global FIFO is promised. See docs/IPC.md for recovery semantics.
    """

    def __init__(self, name, root=None, slots=SLOTS, block_size=BLOCK_SIZE,
                 poll_interval=POLL_INTERVAL):
        if not isinstance(name, str) or not re.fullmatch(r'[A-Za-z0-9_-]+', name):
            raise ValueError('name must contain only ASCII letters, digits, underscores or hyphens')
        if name.upper() in {'CON', 'PRN', 'AUX', 'NUL', *(f'COM{i}' for i in range(1, 10)), *(f'LPT{i}' for i in range(1, 10))}:
            raise ValueError('name is reserved on Windows')
        if not isinstance(slots, int) or slots <= 0:
            raise ValueError('slots must be a positive integer')
        if not isinstance(block_size, int) or block_size <= 0:
            raise ValueError('block_size must be a positive integer')
        if not math.isfinite(poll_interval) or poll_interval <= 0:
            raise ValueError('poll_interval must be finite and positive')
        root = resource_path('ipc') if root is None else Path(root).expanduser().resolve()
        self.path = root / name
        self.saved = self.path / 'saved'
        self.slots = slots
        self.block_size = block_size
        self.poll_interval = poll_interval
        self.saved.mkdir(parents=True, exist_ok=True)

    def _slots(self):
        for i in range(self.slots):
            yield self.path / f'slot_{i:04d}'

    def write(self, data, *, timeout=None):
        """Publish a complete block, waiting for space; timeout=0 tries once."""
        data = bytes(data)
        if len(data) > self.block_size:
            raise ValueError('Block exceeds capacity')
        deadline = _deadline(timeout)
        while True:
            for slot in self._slots():
                try:
                    slot.mkdir()
                except FileExistsError:
                    continue
                temp = slot / 'writing'
                ready = slot / 'ready'
                try:
                    with temp.open('wb') as file:
                        file.write(data)
                except BaseException:
                    # No publication has occurred, so the reservation is ours.
                    temp.unlink(missing_ok=True)
                    slot.rmdir()
                    raise
                # Close before publication; no fsync (not crash-durable).
                # Do not clean up after an interrupted publication attempt:
                # another process may already own or have recycled the slot.
                os.rename(temp, ready)
                return
            _wait(deadline, self.poll_interval)

    def read(self, *, timeout=None):
        """Claim one block; timeout=0 tries once. Empty payloads are valid."""
        deadline = _deadline(timeout)
        while True:
            candidates = []
            for slot in self._slots():
                try:
                    candidates.append(((slot / 'ready').stat().st_mtime_ns, slot))
                except FileNotFoundError:
                    continue
            for _, slot in sorted(candidates):
                reading = slot / 'reading'
                try:
                    os.rename(slot / 'ready', reading)
                except (FileNotFoundError, FileExistsError):
                    continue
                # If reading fails, leave the claimed file intact for recovery.
                return Block(self, slot, reading.read_bytes())
            _wait(deadline, self.poll_interval)

    def inspect(self):
        """Return a non-atomic diagnostic snapshot; never modifies the channel."""
        states = {'empty': 0, 'writing': 0, 'ready': 0, 'reading': 0, 'unknown': 0}
        for slot in self._slots():
            try:
                names = {p.name for p in slot.iterdir()}
            except FileNotFoundError:
                states['empty'] += 1
                continue
            if len(names) == 1 and next(iter(names)) in ('writing', 'ready', 'reading'):
                states[next(iter(names))] += 1
            else:
                states['unknown'] += 1
        return states
