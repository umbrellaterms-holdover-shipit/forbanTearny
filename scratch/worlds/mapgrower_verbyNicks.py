"""Animated fictional kingdom map with concurrent, multi-party territorial wars.

Run after installing pygame. Set region areas and border rules below.
Space: pause | R: regenerate | S: save PNG | Up/Down: change speed.

War-timeout is an accepted terminal state called SKIRMISHES. The resulting
map can be exported, even if some conflicts remain unresolved.
"""
import math
import random as standard_random
from collections import deque
from pathlib import Path

import pygame

try:
    from waves.chaos.keflex import get_keflex
    random = get_keflex()
except ImportError:
    random = standard_random

# ============================= SETTINGS =============================
COLORS = [
    (207, 174, 116), (128, 165, 112), (188, 131, 112),
    (149, 144, 190), (216, 192, 136), (110, 162, 162),
    (177, 184, 121), (200, 154, 166), (155, 185, 199),
    (198, 180, 143), (146, 176, 149), (178, 157, 204),
    (152, 177, 205), (200, 200, 200)
]
REGIONS = [
    {"name": f"Kingdom {letter}", "area": 1, "color": COLORS[i]}
    for i, letter in enumerate("ABCDEFGHIJKL")
]+[{"name": f"The Northlands", "area": 18, "color": COLORS[12]}]+[
    {"name": f"Unclaimed 1", "area": 10, "color": COLORS[13]}
]+[
    {"name": f"Unclaimed 2", "area": 10, "color": COLORS[13]}
]+[
    {"name": f"Unclaimed 3", "area": 10, "color": COLORS[13]}
]+[
    {"name": f"Unclaimed 4", "area": 10, "color": COLORS[13]}
]+[
    {"name": f"Unclaimed 5", "area": 10, "color": COLORS[13]}
]



# Actual border constraints go here. Empty means unconstrained.
REQUIRED_BORDERS = [
    # ("Kingdom A", "Kingdom B"),
]
FORBIDDEN_BORDERS = [
    # ("Kingdom C", "Kingdom D"),
]

GRID_WIDTH = 230
GRID_HEIGHT = 120
PIXELS_PER_CELL = 6
TOTAL_LAND_CELLS = 9500
SEEDS_PER_KINGDOM = 2
SEED_SCATTER = 23
CENTER_SPREAD = 0.58  # Relative to sqrt(TOTAL_LAND_CELLS / pi)
GROWTH_PER_FRAME = 90
WAR_BATTLES_PER_FRAME = 2  # One turn PER ACTIVE WAR, each round
WAR_CONTACT_FRACTION = 0.25
MAX_WAR_BATTLES = 1000  # Per pocket; reaching this ACCEPTS SKIRMISHES
MAX_ATTEMPTS = 500
OCEAN = (195, 222, 232)
BORDER = (63, 76, 79)
SHOW_BORDERS = True
EXPORT_FILE = "generated_map.png"
# ====================================================================

W, H = GRID_WIDTH, GRID_HEIGHT
N = len(REGIONS)
NAME_TO_ID = {r["name"]: i for i, r in enumerate(REGIONS)}
if len(NAME_TO_ID) != N or any(r["area"] <= 0 for r in REGIONS):
    raise ValueError("Region names must be unique and areas must be positive")
if not (0 < SEEDS_PER_KINGDOM and N * SEEDS_PER_KINGDOM <= TOTAL_LAND_CELLS < W * H):
    raise ValueError("Invalid seed/land/grid capacity settings")
if MAX_ATTEMPTS < 1 or MAX_WAR_BATTLES < 1:
    raise ValueError("Attempt and war battle limits must be positive")


def resolve_pairs(pairs, label):
    result = set()
    for a, b in pairs:
        if a not in NAME_TO_ID or b not in NAME_TO_ID or a == b:
            raise ValueError(f"Invalid {label}: {(a, b)}")
        result.add(tuple(sorted((NAME_TO_ID[a], NAME_TO_ID[b]))))
    return result


REQUIRED = resolve_pairs(REQUIRED_BORDERS, "REQUIRED_BORDERS")
FORBIDDEN = resolve_pairs(FORBIDDEN_BORDERS, "FORBIDDEN_BORDERS")
if REQUIRED & FORBIDDEN:
    raise ValueError("The same border cannot be required and forbidden")

NEAR = []
for y in range(H):
    for x in range(W):
        NEAR.append(tuple(
            (y + dy) * W + x + dx
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))
            if 0 <= x + dx < W and 0 <= y + dy < H
        ))


def target_sizes():
    areas = [r["area"] for r in REGIONS]
    exact = [TOTAL_LAND_CELLS * a / sum(areas) for a in areas]
    targets = [int(v) for v in exact]
    order = sorted(range(N), key=lambda i: exact[i] - targets[i], reverse=True)
    for i in order[:TOTAL_LAND_CELLS - sum(targets)]:
        targets[i] += 1
    if min(targets) < SEEDS_PER_KINGDOM:
        raise ValueError("Too few cells allotted to at least one kingdom")
    return targets


TARGETS = target_sizes()


def paint(idx):
    canvas.set_at((idx % W, idx // W),
                  OCEAN if owners[idx] < 0 else REGIONS[owners[idx]]["color"])


def transfer(idx, new_owner):
    global land
    old = owners[idx]
    if old == new_owner:
        return False
    if old >= 0:
        sizes[old] -= 1
    else:
        land += 1
    if new_owner >= 0:
        sizes[new_owner] += 1
    else:
        land -= 1
    owners[idx] = new_owner
    paint(idx)
    return True


def claim(i, idx, seed):
    if owners[idx] != -1:
        return False
    transfer(idx, i)
    seed_sizes[i][seed] += 1
    for j in NEAR[idx]:
        if owners[j] == -1:
            seed_frontiers[i][seed].add(j)
    return True


def reset():
    """Return None on success; failure reason on unsuccessful placement."""
    global owners, seed_frontiers, seed_sizes, sizes, positions, land
    global canvas, attempt, phase, active_wars, finished_wars, last_battle
    attempt += 1
    owners = [-1] * (W * H)
    seed_frontiers = [[set() for _ in range(SEEDS_PER_KINGDOM)] for _ in range(N)]
    seed_sizes = [[0] * SEEDS_PER_KINGDOM for _ in range(N)]
    sizes = [0] * N
    positions = [[] for _ in range(N)]
    land = 0
    canvas = pygame.Surface((W, H))
    canvas.fill(OCEAN)
    phase = "GROWING"
    active_wars = []
    finished_wars = 0
    last_battle = None

    # Landmass extent depends on its area, not on the size of the ocean canvas.
    radius = math.sqrt(TOTAL_LAND_CELLS / math.pi)
    spread = max(4.0, radius * CENTER_SPREAD)
    center_x, center_y = W / 2, H / 2
    placement_order = sorted(range(N), key=lambda i: -sum(i in pair for pair in REQUIRED))
    centers = {}
    for i in placement_order:
        friends = [centers[j] for a, b in REQUIRED
                   for j in ([b] if a == i else ([a] if b == i else []))
                   if j in centers]
        for _ in range(2000):
            if friends:
                mx = sum(p[0] for p in friends) / len(friends)
                my = sum(p[1] for p in friends) / len(friends)
                x = round(mx + random.uniform(-spread * 0.55, spread * 0.55))
                y = round(my + random.uniform(-spread * 0.55, spread * 0.55))
            else:
                x = round(center_x + random.uniform(-spread, spread))
                y = round(center_y + random.uniform(-spread, spread))
            if (2 <= x < W - 2 and 2 <= y < H - 2
                    and all((x - px)**2 + (y - py)**2 >= 36
                            for px, py in centers.values())):
                centers[i] = (x, y)
                break
        else:
            return "could not place kingdom centers"

    for i in range(N):
        cx, cy = centers[i]
        for seed in range(SEEDS_PER_KINGDOM):
            for _ in range(5000):
                x = round(cx + random.uniform(-SEED_SCATTER, SEED_SCATTER))
                y = round(cy + random.uniform(-SEED_SCATTER, SEED_SCATTER))
                if not (2 <= x < W - 2 and 2 <= y < H - 2):
                    continue
                idx = y * W + x
                if owners[idx] != -1:
                    continue
                if any(tuple(sorted((i, owners[j]))) in FORBIDDEN
                       for j in NEAR[idx] if owners[j] >= 0):
                    continue
                positions[i].append((x, y))
                claim(i, idx, seed)
                break
            else:
                return f"could not place seed {seed + 1} for {REGIONS[i]['name']}"
    return None


def grow_once():
    candidates = []
    for i in range(N):
        if sizes[i] >= TARGETS[i]:
            continue
        for seed in range(SEEDS_PER_KINGDOM):
            frontier = seed_frontiers[i][seed]
            frontier.difference_update({j for j in frontier if owners[j] != -1})
            if frontier:
                candidates.append((i, seed))
    if not candidates:
        return False
    weights = []
    for i, seed in candidates:
        remaining = max(0.02, (TARGETS[i] - sizes[i]) / TARGETS[i])
        weights.append(remaining**1.3 / (1 + seed_sizes[i][seed])**0.65)
    i, seed = random.choices(candidates, weights=weights, k=1)[0]
    frontier = seed_frontiers[i][seed]
    sample = random.sample(tuple(frontier), min(26, len(frontier)))
    sx, sy = positions[i][seed]
    best, best_score = None, -float("inf")
    for idx in sample:
        if owners[idx] != -1:
            frontier.discard(idx)
            continue
        nearby = [owners[j] for j in NEAR[idx]]
        others = {j for j in nearby if j not in (-1, i)}
        if any(tuple(sorted((i, j))) in FORBIDDEN for j in others):
            continue
        x, y = idx % W, idx // W
        required_contact = sum(tuple(sorted((i, j))) in REQUIRED for j in others)
        score = (2.4 * nearby.count(i) + 0.6 * len(others) + 12 * required_contact
                 - 0.055 * math.hypot(x - sx, y - sy)
                 + random.uniform(-2.5, 2.5))
        if score > best_score:
            best_score, best = score, idx
    return claim(i, best, seed) if best is not None else False


def components(owner):
    unseen = {idx for idx, v in enumerate(owners) if v == owner}
    result = []
    while unseen:
        start = unseen.pop()
        part = {start}
        todo = deque([start])
        while todo:
            for j in NEAR[todo.popleft()]:
                if j in unseen:
                    unseen.remove(j)
                    part.add(j)
                    todo.append(j)
        result.append(part)
    result.sort(key=len, reverse=True)
    return result


def pocket_perimeter(cells):
    return (sum(1 for idx in cells for j in NEAR[idx] if j not in cells)
            + sum((idx % W == 0) + (idx % W == W - 1)
                  + (idx // W == 0) + (idx // W == H - 1) for idx in cells))


def find_wars():
    """Make one concurrent war for each land-encircled disconnected component."""
    result = []
    for i in sorted(range(N), key=lambda k: -sizes[k]):
        parts = components(i)
        if len(parts) <= 1:
            continue
        main = parts[0]
        for pocket in sorted(parts[1:], key=len):
            enemies = {owners[j] for idx in pocket for j in NEAR[idx]
                       if owners[j] >= 0 and owners[j] != i}
            if not enemies:
                continue  # Sea-separated islands are allowed.
            boundary = pocket_perimeter(pocket)
            result.append({
                "attacker": i,
                "band": set(pocket),
                "main": set(main),
                "initial_perimeter": boundary,
                "needed": max(1, math.ceil(boundary * WAR_CONTACT_FRACTION)),
                "enemies": set(enemies),
                "battles": 0,
            })
    return result


def contact_edges(w):
    attacker = w["attacker"]
    return sum(1 for idx in w["band"] if owners[idx] == attacker
               for j in NEAR[idx] if j in w["main"] and owners[j] == attacker)


def distances_to_main(main, attacker):
    """Land-only BFS, traversing any kingdom's territory."""
    distances = [-1] * (W * H)
    todo = deque()
    for idx in main:
        if owners[idx] == attacker:
            distances[idx] = 0
            todo.append(idx)
    while todo:
        idx = todo.popleft()
        for j in NEAR[idx]:
            if distances[j] == -1 and owners[j] >= 0:
                distances[j] = distances[idx] + 1
                todo.append(j)
    return distances


def battle_once(w):
    """One fair coin flip; opponents are chosen from current neighboring owners."""
    global last_battle
    attacker = w["attacker"]
    band = {idx for idx in w["band"] if owners[idx] == attacker}
    w["band"] = band
    if not band:
        return "lost"
    if contact_edges(w) >= w["needed"]:
        return "won"
    if w["battles"] >= MAX_WAR_BATTLES:
        return "timeout"

    fronts = {}
    for idx in band:
        for j in NEAR[idx]:
            defender = owners[j]
            if defender >= 0 and defender != attacker:
                if defender not in fronts:
                    fronts[defender] = (set(), set())
                fronts[defender][0].add(j)
                fronts[defender][1].add(idx)
    if not fronts:
        return "isolated"

    distances = distances_to_main(w["main"], attacker)
    viable = [(defender, target) for defender, (attack, _) in fronts.items()
              for target in attack if distances[target] >= 0]
    if viable:
        best_distance = min(distances[target] for _, target in viable)
        choices = [(defender, target) for defender, target in viable
                   if distances[target] <= best_distance + 3]
        defender, target = random.choice(choices)
    else:
        defender = random.choice(tuple(fronts))
        target = random.choice(tuple(fronts[defender][0]))

    w["enemies"].add(defender)
    if random.random() < 0.5:
        transfer(target, attacker)
        band.add(target)
        last_battle = target
    else:
        victim = random.choice(tuple(fronts[defender][1]))
        transfer(victim, defender)
        band.discard(victim)
        last_battle = victim
    w["band"] = band
    w["battles"] += 1
    if not band:
        return "lost"
    if contact_edges(w) >= w["needed"]:
        return "won"
    return "continue"


def borders_now():
    result = set()
    for idx, a in enumerate(owners):
        if a < 0:
            continue
        x, y = idx % W, idx // W
        for j in (idx + 1 if x + 1 < W else -1,
                  idx + W if y + 1 < H else -1):
            if j >= 0 and owners[j] >= 0 and owners[j] != a:
                result.add(tuple(sorted((a, owners[j]))))
    return result


def validate():
    current = borders_now()
    missing = REQUIRED - current
    prohibited = FORBIDDEN & current
    unresolved = []
    for i in range(N):
        for pocket in components(i)[1:]:
            if any(owners[j] >= 0 and owners[j] != i
                   for idx in pocket for j in NEAR[idx]):
                unresolved.append(i)
    return missing, prohibited, unresolved


def make_image():
    cell = PIXELS_PER_CELL
    result = pygame.transform.scale(canvas, (W * cell, H * cell))
    if SHOW_BORDERS:
        for idx, own in enumerate(owners):
            if own < 0:
                continue
            x, y = idx % W, idx // W
            px, py = x * cell, y * cell
            if x + 1 == W or owners[idx + 1] != own:
                pygame.draw.line(result, BORDER, (px + cell - 1, py),
                                 (px + cell - 1, py + cell - 1), 1)
            if y + 1 == H or owners[idx + W] != own:
                pygame.draw.line(result, BORDER, (px, py + cell - 1),
                                 (px + cell - 1, py + cell - 1), 1)
    font = pygame.font.SysFont("arial", max(12, cell * 2), bold=True)
    sx, sy = [0] * N, [0] * N
    for idx, own in enumerate(owners):
        if own >= 0:
            sx[own] += idx % W
            sy[own] += idx // W
    for i, region in enumerate(REGIONS):
        if sizes[i] <= 0:
            continue
        x = round(sx[i] / sizes[i]) * cell + cell // 2
        y = round(sy[i] / sizes[i]) * cell + cell // 2
        label = font.render(region["name"], True, (32, 45, 46))
        outline = font.render(region["name"], True, (245, 242, 220))
        rect = label.get_rect(center=(x, y))
        for dx, dy in ((-1, 0), (1, 0), (0, -1), (0, 1)):
            result.blit(outline, rect.move(dx, dy))
        result.blit(label, rect)
    return result


def main():
    global GROWTH_PER_FRAME, WAR_BATTLES_PER_FRAME, attempt, phase
    global active_wars, finished_wars
    pygame.init()
    width, height = W * PIXELS_PER_CELL, H * PIXELS_PER_CELL
    screen = pygame.display.set_mode((width, height + 48))
    pygame.display.set_caption("Kingdoms | Space pause | R restart | S PNG | Up/Down speed")
    clock = pygame.time.Clock()
    hud = pygame.font.SysFont("consolas", 16)
    paused = False
    attempt = 0
    last_reason = ""

    def start_attempt():
        nonlocal paused, last_reason
        global phase
        while attempt < MAX_ATTEMPTS:
            failure = reset()
            if failure is None:
                paused = False
                return
            last_reason = failure
            print(f"Attempt {attempt} placement rejected: {failure}")
        phase = "STOPPED"

    def reject(reason):
        nonlocal last_reason
        global phase
        last_reason = reason
        print(f"Attempt {attempt} rejected: {reason}")
        if attempt >= MAX_ATTEMPTS:
            phase = "STOPPED"
        else:
            start_attempt()

    start_attempt()
    running = True
    while running:
        for event in pygame.event.get():
            if event.type == pygame.QUIT:
                running = False
            elif event.type == pygame.KEYDOWN:
                if event.key == pygame.K_SPACE:
                    paused = not paused
                elif event.key == pygame.K_r:
                    attempt = 0
                    last_reason = ""
                    start_attempt()
                elif event.key == pygame.K_UP:
                    GROWTH_PER_FRAME = min(3000, GROWTH_PER_FRAME * 2)
                    WAR_BATTLES_PER_FRAME = min(500, WAR_BATTLES_PER_FRAME * 2)
                elif event.key == pygame.K_DOWN:
                    GROWTH_PER_FRAME = max(1, GROWTH_PER_FRAME // 2)
                    WAR_BATTLES_PER_FRAME = max(1, WAR_BATTLES_PER_FRAME // 2)
                elif event.key == pygame.K_s:
                    if phase in ("VALID", "SKIRMISHES"):
                        path = Path(EXPORT_FILE)
                        pygame.image.save(make_image(), str(path))
                        print(f"Saved {phase} map to {path}")
                    else:
                        print("Map must reach VALID or SKIRMISHES before exporting.")

        if not paused and phase == "GROWING":
            for _ in range(GROWTH_PER_FRAME):
                if land >= TOTAL_LAND_CELLS:
                    phase = "WARS"
                    break
                if not grow_once():
                    reject("growth stalled")
                    break

        if not paused and phase == "WARS":
            if not active_wars:
                active_wars = find_wars()
                if not active_wars:
                    missing, prohibited, unresolved = validate()
                    if missing or prohibited or unresolved:
                        reject(f"missing {len(missing)}, forbidden {len(prohibited)}, "
                               f"unresolved {len(unresolved)}")
                    else:
                        phase = "VALID"
                        print(f"VALID map on attempt {attempt}, after {finished_wars} wars")
            for _ in range(WAR_BATTLES_PER_FRAME):
                if phase != "WARS" or not active_wars:
                    break
                remaining = []
                for war in active_wars:
                    outcome = battle_once(war)
                    if outcome == "continue":
                        remaining.append(war)
                    elif outcome == "won":
                        names = ", ".join(REGIONS[j]["name"] for j in sorted(war["enemies"]))
                        print(f"{REGIONS[war['attacker']]['name']} reconnected after "
                              f"{war['battles']} battles against {names}")
                        finished_wars += 1
                    elif outcome in ("lost", "isolated"):
                        print(f"Pocket of {REGIONS[war['attacker']]['name']}: {outcome}")
                        finished_wars += 1
                    elif outcome == "timeout":
                        # A persistent border skirmish is a legitimate endpoint.
                        # Freeze the ENTIRE map, even if other wars are ongoing.
                        phase = "SKIRMISHES"
                        print(f"SKIRMISHES: {REGIONS[war['attacker']]['name']} "
                              f"reached {war['battles']:,} battles. Map is exportable.")
                        break
                    else:
                        reject(f"Unexpected war result: {outcome}")
                        break
                if phase != "WARS":
                    break
                active_wars = remaining
                # Once a wave resolves, detect any freshly severed territories.
                if not active_wars:
                    break

        terminal = phase in ("VALID", "SKIRMISHES")
        view = make_image() if terminal else pygame.transform.scale(canvas, (width, height))
        screen.blit(view, (0, 0))
        if phase == "WARS" and last_battle is not None:
            px = (last_battle % W) * PIXELS_PER_CELL
            py = (last_battle // W) * PIXELS_PER_CELL
            pygame.draw.rect(screen, (255, 244, 231),
                             (px, py, PIXELS_PER_CELL, PIXELS_PER_CELL), 1)
        pygame.draw.rect(screen, (31, 42, 50), (0, height, width, 48))
        state = "PAUSED " + phase if paused else phase
        status = (f"{state} | try {attempt}/{MAX_ATTEMPTS} | land {land:,} "
                  f"| active wars {len(active_wars)} | finished {finished_wars}")
        if active_wars and phase == "WARS":
            summary = ", ".join(
                f"{REGIONS[w['attacker']]['name']} vs {len(w['enemies'])} "
                f"({contact_edges(w)}/{w['needed']})"
                for w in active_wars[:2]
            )
            if len(active_wars) > 2:
                summary += f" +{len(active_wars) - 2} more"
            secondary = f"{summary} | {WAR_BATTLES_PER_FRAME} rounds/frame"
        elif phase == "SKIRMISHES":
            secondary = "Border skirmishes reached battle limit | Press S to export PNG"
        elif phase == "VALID":
            secondary = "All wars resolved | Press S to export PNG"
        elif last_reason:
            secondary = f"Last retry: {last_reason}"
        else:
            secondary = "SPACE pause | R restart | S export | UP/DOWN speed"
        screen.blit(hud.render(status, True, (239, 239, 233)), (10, height + 4))
        screen.blit(hud.render(secondary, True, (240, 190, 157)), (10, height + 25))
        pygame.display.flip()
        clock.tick(30)
    pygame.quit()


if __name__ == "__main__":
    main()
