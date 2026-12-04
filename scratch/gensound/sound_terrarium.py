"""Navigate a small ecosystem of sounds. No models or external assets required."""
from collections import deque
from contextlib import closing
import math
from queue import Empty, Full, Queue
from threading import Event, Thread
import random
import time

import numpy as np

from forbantearny.audio import (crossfade, estimate_pitch, gain, pcm16, record_chunks,
                                rms, shift_speed, stereo_tone, to_mono, write_wav)
from forbantearny.config import resource_path

RATE = 22050
BLOCK = 2048
INPUT_DEVICE = None  # None honors shared audio config/default
USE_MIC = True
WIDTH, HEIGHT = 920, 650
START_COUNT, MAX_COUNT = 10, 30
MAX_SECONDS = 1.5
CAPTURE_SECONDS = .65
PITCH_MIN, PITCH_MAX = 65., 600.
QUIET, LOUD = .008, .15
TOUCH = 33.
VOLUME = .22
SEED = None
REPRODUCE = True


def prepare_clip(samples):
    """Bound length, peak and edges for this toy; no changes to the input."""
    clip, _ = to_mono(samples[:int(MAX_SECONDS * RATE)], RATE)
    clip = clip.copy()
    if not len(clip):
        return clip
    peak = float(np.max(np.abs(clip)))
    if peak:
        clip, _ = gain(clip / peak, RATE, factor=.7)
    fade = min(int(.012 * RATE), len(clip) // 2)
    if fade:
        ramp = np.linspace(0, 1, fade, dtype=np.float32)
        clip[:fade] *= ramp
        clip[-fade:] *= ramp[::-1]
    return clip


def creature(identifier, clip, pos, rng, generation=0, parents=()):
    angle = rng.uniform(0, math.tau)
    speed = rng.uniform(17, 52)
    return dict(id=identifier, clip=prepare_clip(clip), pos=np.array(pos, dtype=float),
                vel=np.array([math.cos(angle), math.sin(angle)]) * speed,
                generation=generation, parents=parents, age=0.)


def seed_world(rng):
    inhabitants = []
    for i in range(START_COUNT):
        freq = rng.uniform(130, 500)
        frames = int(RATE * rng.uniform(.2, .48))
        raw, _ = stereo_tone(frames, RATE, (freq, freq))
        overtone, _ = stereo_tone(frames, RATE, (freq * 2, freq * 2))
        clip = (raw[:, 0] + .25 * overtone[:, 0]) * np.sin(np.linspace(0, np.pi, frames))
        inhabitants.append(creature(i, clip, (rng.uniform(50, WIDTH-50), rng.uniform(55, HEIGHT-95)), rng))
    return inhabitants


def advance(inhabitants, dt, old_pairs, next_id, rng, breed=REPRODUCE):
    """Advance in place; birth on contact entry only, bounded and age-gated."""
    bounds = ((24., WIDTH-24.), (24., HEIGHT-75.))
    for c in inhabitants:
        c['age'] += dt
        c['pos'] += c['vel'] * dt
        for axis, (low, high) in enumerate(bounds):
            if c['pos'][axis] < low or c['pos'][axis] > high:
                c['pos'][axis] = np.clip(c['pos'][axis], low, high)
                c['vel'][axis] *= -1
    contacts = set()
    born = []
    for i, a in enumerate(inhabitants):
        for b in inhabitants[i+1:]:
            if np.linalg.norm(a['pos'] - b['pos']) > TOUCH:
                continue
            pair = tuple(sorted((a['id'], b['id'])))
            contacts.add(pair)
            if (not breed or pair in old_pairs or len(inhabitants) + len(born) >= MAX_COUNT
                    or min(a['age'], b['age']) < 2.):
                continue
            clip, _ = crossfade(a['clip'], RATE, b['clip'], RATE, overlap_ms=40.)
            clip, _ = shift_speed(clip, RATE, factor=rng.uniform(.85, 1.18))
            born.append(creature(next_id, clip, (a['pos'] + b['pos']) / 2, rng,
                                 max(a['generation'], b['generation']) + 1, pair))
            next_id += 1
    inhabitants.extend(born)
    return contacts, next_id, born


def encounters(inhabitants, player, previous):
    now = {c['id'] for c in inhabitants if np.linalg.norm(c['pos'] - player) <= TOUCH}
    return now, [c for c in inhabitants if c['id'] in now - previous]


def voice_position(samples):
    hz, confidence = estimate_pitch(samples, RATE, PITCH_MIN, PITCH_MAX, silence_rms=QUIET)
    level = rms(samples)
    if hz is None or level < QUIET:
        return None, hz, level, confidence
    x = np.clip(math.log(hz / PITCH_MIN) / math.log(PITCH_MAX / PITCH_MIN), 0, 1)
    y = np.clip((level - QUIET) / (LOUD - QUIET), 0, 1)
    return np.array([24 + x * (WIDTH-48), HEIGHT-75 - y * (HEIGHT-99)]), hz, level, confidence


def capture_worker(queue, errors, stop):
    try:
        with closing(record_chunks(BLOCK, RATE, device=INPUT_DEVICE)) as chunks:
            for samples, _ in chunks:
                if stop.is_set():
                    break
                try:
                    queue.put_nowait(samples)
                except Full:
                    # Drop stale backlog; main loop discards incomplete capture.
                    while True:
                        try:
                            queue.get_nowait()
                        except Empty:
                            break
                    queue.put_nowait(None)
                    queue.put_nowait(samples)
    except Exception as exc:
        errors.put(str(exc))


def main():
    import pygame
    rng = random.Random(SEED)
    pygame.mixer.pre_init(RATE, -16, 1, 512, allowedchanges=0)
    pygame.init()
    stop = Event()
    worker = None
    try:
        if pygame.mixer.get_init() != (RATE, -16, 1):
            raise RuntimeError('pygame mixer could not open requested mono PCM16 format')
        pygame.mixer.set_num_channels(4)
        screen = pygame.display.set_mode((WIDTH, HEIGHT))
        pygame.display.set_caption('Sound Terrarium')
        font = pygame.font.Font(None, 23)
        clock = pygame.time.Clock()
        inhabitants = seed_world(rng)
        next_id = len(inhabitants)
        player = np.array([WIDTH/2, HEIGHT/2])
        pairs, touched = set(), set()
        audio_queue, errors = Queue(maxsize=8), Queue()
        recent = deque(maxlen=math.ceil(CAPTURE_SECONDS * RATE / BLOCK))
        mic, breed = USE_MIC, REPRODUCE
        if USE_MIC:
            worker = Thread(target=capture_worker, args=(audio_queue, errors, stop), daemon=True)
            worker.start()
        hz, level, conf = None, 0., 0.
        selected = None
        sounds = {}
        status = 'Headphones recommended. Hum to explore, or use arrows.'
        running = True
        while running:
            dt = min(clock.tick(60) / 1000, .05)
            latest = None
            while True:
                try:
                    block = audio_queue.get_nowait()
                except Empty:
                    break
                if block is None:
                    recent.clear()
                    latest = None
                else:
                    recent.append(block)
                    latest = block
            if latest is not None:
                target, hz, level, conf = voice_position(latest)
                if mic and target is not None:
                    player += (target - player) * min(1., dt * 14)
            if not errors.empty():
                mic = False
                status = 'Mic unavailable: ' + errors.get_nowait()[:100] + ' | arrows work'
            for event in pygame.event.get():
                if event.type == pygame.QUIT or (event.type == pygame.KEYDOWN and event.key == pygame.K_ESCAPE):
                    running = False
                elif event.type == pygame.KEYDOWN:
                    if event.key == pygame.K_m and worker and worker.is_alive():
                        mic = not mic
                    elif event.key == pygame.K_b:
                        breed = not breed
                    elif event.key == pygame.K_SPACE:
                        if recent and worker and worker.is_alive() and len(inhabitants) < MAX_COUNT:
                            clip = np.concatenate(recent)[-int(CAPTURE_SECONDS * RATE):]
                            if rms(clip) >= QUIET:
                                inhabitants.append(creature(next_id, clip, player.copy(), rng))
                                next_id += 1
                                status = 'Captured an unlabeled sound.'
                            else:
                                status = 'Too quiet to capture.'
                        else:
                            status = 'Capture unavailable: no microphone samples or habitat full.'
                    elif event.key == pygame.K_s and selected is not None:
                        path = resource_path('runtime') / 'sound_terrarium' / f'sound-{time.time_ns()}.wav'
                        write_wav(path, selected['clip'], RATE)
                        status = f'Saved {path.name}'
                    elif event.key == pygame.K_DELETE and selected is not None:
                        inhabitants.remove(selected)
                        sound = sounds.pop(selected['id'], None)
                        if sound is not None:
                            sound.stop()
                        selected = None
                        status = 'Released the last encountered sound.'
                    elif event.key == pygame.K_r:
                        inhabitants = seed_world(rng)
                        next_id = len(inhabitants)
                        pairs, touched, sounds = set(), set(), {}
                        selected = None
                        pygame.mixer.stop()
                        status = 'Fresh habitat.'
            keys = pygame.key.get_pressed()
            move = np.array([int(keys[pygame.K_RIGHT])-int(keys[pygame.K_LEFT]),
                             int(keys[pygame.K_DOWN])-int(keys[pygame.K_UP])])
            player += move * dt * 260
            player[:] = np.clip(player, [24, 24], [WIDTH-24, HEIGHT-75])
            pairs, next_id, born = advance(inhabitants, dt, pairs, next_id, rng, breed)
            if born:
                status = f'{len(born)} new sound(s) born.'
            touched, entered = encounters(inhabitants, player, touched)
            for c in entered:
                selected = c
                if c['id'] not in sounds:
                    sound = pygame.sndarray.make_sound(np.ascontiguousarray(pcm16(c['clip'])))
                    sound.set_volume(VOLUME)
                    sounds[c['id']] = sound
                sounds[c['id']].play()  # drops encounters if all four channels busy
            screen.fill((13, 18, 28))
            for x in range(0, WIDTH, 40):
                pygame.draw.line(screen, (24, 33, 44), (x, 0), (x, HEIGHT-62))
            for y in range(0, HEIGHT-62, 40):
                pygame.draw.line(screen, (24, 33, 44), (0, y), (WIDTH, y))
            for c in inhabitants:
                pos = tuple(c['pos'].astype(int))
                col = (90, 220, 180) if c['generation'] == 0 else (205, 155, 245)
                pygame.draw.circle(screen, col, pos, 14, 0 if c['id'] in touched else 2)
                screen.blit(font.render(str(c['id']), True, col), (pos[0]+17, pos[1]-9))
            pos = tuple(player.astype(int))
            pygame.draw.circle(screen, (240, 244, 255), pos, 7)
            pygame.draw.circle(screen, (120, 140, 160), pos, int(TOUCH), 1)
            pitch = '--' if hz is None else f'{hz:.0f} Hz'
            lines = [f'{len(inhabitants)}/{MAX_COUNT} sounds | {pitch} | RMS {level:.3f} | mic {mic} | breeding {breed}',
                     'Arrows move | M voice on/off | Space capture | B breed | S save | Del release | R reset', status]
            pygame.draw.rect(screen, (13, 18, 28), (0, HEIGHT-65, WIDTH, 65))
            for i, line in enumerate(lines):
                screen.blit(font.render(line, True, (215, 225, 235)), (10, HEIGHT-64 + i*21))
            pygame.display.flip()
    finally:
        stop.set()
        if worker:
            worker.join(timeout=1.)
        pygame.quit()


if __name__ == '__main__':
    main()
