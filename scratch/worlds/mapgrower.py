"""Animated kingdom map solver. Dependency: pip install pygame

Edit REGIONS and REQUIRED_BORDERS at the top. A rejected map automatically
restarts with a fresh random seed; only accepted maps can be exported.
"""
import math
import random
from pathlib import Path

import pygame

# ======================= EDIT THESE =======================
# The twelve lettered kingdoms are A-L. Replace the area=1 placeholders
# with your actual relative areas when you have them.
REGIONS = [
    {"name": f"Kingdom {letter}", "area": 1, "color": color}
    for letter, color in zip("ABCDEFGHIJKL", [
        (207, 174, 116), (128, 165, 112), (188, 131, 112),
        (149, 144, 190), (216, 192, 136), (110, 162, 162),
        (177, 184, 121), (200, 154, 166), (155, 185, 199),
        (198, 180, 143), (146, 176, 149), (178, 157, 204),
    ])
] + [{"name": "The Northlands", "area": 1, "color": (152, 177, 205)}]

# Every named pair MUST share at least one land edge (not just a corner).
# These are EXAMPLES ONLY. Enter your real constraints; an empty list means
# there are no adjacency requirements to test.
REQUIRED_BORDERS = [
    # ("Kingdom A", "Kingdom B"),
    # ("Kingdom A", "The Northlands"),
]

# Optional: pairs that must NOT share a land edge.
FORBIDDEN_BORDERS = [
    # ("Kingdom C", "Kingdom D"),
]

GRID_WIDTH = 180
GRID_HEIGHT = 120
PIXELS_PER_CELL = 6
TOTAL_LAND_CELLS = 9000
GROWTH_PER_FRAME = 90
SEED = None           # None: fresh random map on every retry.
OCEAN = (195, 222, 232)
BORDER = (63, 76, 79)
SHOW_BORDERS = True
EXPORT_FILE = "generated_map.png"
MAX_ATTEMPTS = 500   # Stops impossible/unlikely constraints from looping forever.
# =========================================================

W, H = GRID_WIDTH, GRID_HEIGHT
DELTAS = ((1, 0), (-1, 0), (0, 1), (0, -1))
N = len(REGIONS)
NAME_TO_ID = {r["name"]: i for i, r in enumerate(REGIONS)}


def resolve_pairs(pairs, label):
    resolved = set()
    for a, b in pairs:
        if a not in NAME_TO_ID or b not in NAME_TO_ID:
            raise ValueError(f"{label}: unknown region in {(a, b)}")
        if a == b:
            raise ValueError(f"{label}: region cannot border itself: {a}")
        resolved.add(tuple(sorted((NAME_TO_ID[a], NAME_TO_ID[b]))))
    return resolved


REQUIRED = resolve_pairs(REQUIRED_BORDERS, "REQUIRED_BORDERS")
FORBIDDEN = resolve_pairs(FORBIDDEN_BORDERS, "FORBIDDEN_BORDERS")
if REQUIRED & FORBIDDEN:
    raise ValueError("A pair cannot be both required and forbidden.")
if len(NAME_TO_ID) != N or any(r["area"] <= 0 for r in REGIONS):
    raise ValueError("Region names must be unique and every area must be positive.")
if TOTAL_LAND_CELLS < N or TOTAL_LAND_CELLS >= W * H:
    raise ValueError("TOTAL_LAND_CELLS must fit the grid and allow one cell per region.")


def adjacent(x, y):
    for dx, dy in DELTAS:
        xx, yy = x + dx, y + dy
        if 0 <= xx < W and 0 <= yy < H:
            yield xx, yy


def target_sizes():
    budget = TOTAL_LAND_CELLS
    areas = [r["area"] for r in REGIONS]
    exact = [budget * a / sum(areas) for a in areas]
    targets = [int(v) for v in exact]
    for i in sorted(range(N), key=lambda j: exact[j] - targets[j], reverse=True)[:budget - sum(targets)]:
        targets[i] += 1
    if any(t < 1 for t in targets):
        raise ValueError("Some target area is too small for even one cell.")
    return targets


TARGETS = target_sizes()


def claim(i, x, y):
    global land
    index = y * W + x
    if owners[index] != -1:
        return False
    owners[index] = i
    sizes[i] += 1
    land += 1
    canvas.set_at((x, y), REGIONS[i]["color"])
    frontiers[i].discard(index)
    for xx, yy in adjacent(x, y):
        near = yy * W + xx
        if owners[near] == -1:
            frontiers[i].add(near)
    return True


def reset():
    global owners, frontiers, sizes, positions, land, canvas, rng, attempt
    attempt += 1
    # Preserve reproducibility if SEED is set, while ensuring retries differ.
    rng = random.Random(None if SEED is None else SEED + attempt - 1)
    owners = [-1] * (W * H)
    frontiers = [set() for _ in REGIONS]
    sizes = [0] * N
    positions = []
    land = 0
    canvas = pygame.Surface((W, H))
    canvas.fill(OCEAN)

    # Cluster seeds, but encourage required neighboring seeds to begin nearby.
    placement_order = sorted(range(N), key=lambda i: -sum(i in pair for pair in REQUIRED))
    seeds = {}
    for i in placement_order:
        required_placed = [seeds[j] for a, b in REQUIRED for j in ([b] if a == i else ([a] if b == i else [])) if j in seeds]
        for _ in range(10000):
            if required_placed:
                cx = sum(p[0] for p in required_placed) / len(required_placed)
                cy = sum(p[1] for p in required_placed) / len(required_placed)
                x, y = round(rng.gauss(cx, 12)), round(rng.gauss(cy, 12))
            else:
                x = round(rng.gauss(W / 2, W * 0.115))
                y = round(rng.gauss(H / 2, H * 0.115))
            if not (5 <= x < W - 5 and 5 <= y < H - 5):
                continue
            if all((x - sx)**2 + (y - sy)**2 >= 5**2 for sx, sy in seeds.values()):
                seeds[i] = (x, y)
                break
        else:
            raise RuntimeError("Could not place the seeds. Increase the grid dimensions.")
    positions = [seeds[i] for i in range(N)]
    for i, (x, y) in enumerate(positions):
        claim(i, x, y)


def borders_now():
    found = set()
    for y in range(H):
        for x in range(W):
            a = owners[y * W + x]
            if a < 0:
                continue
            if x + 1 < W:
                b = owners[y * W + x + 1]
                if b >= 0 and a != b:
                    found.add(tuple(sorted((a, b))))
            if y + 1 < H:
                b = owners[(y + 1) * W + x]
                if b >= 0 and a != b:
                    found.add(tuple(sorted((a, b))))
    return found


def grow_once():
    available = [i for i in range(N) if sizes[i] < TARGETS[i] and frontiers[i]]
    if not available:
        return False
    weights = [max(0.02, (TARGETS[i] - sizes[i]) / TARGETS[i]) ** 1.3 for i in available]
    i = rng.choices(available, weights=weights, k=1)[0]
    frontier = frontiers[i]
    sample = rng.sample(tuple(frontier), min(26, len(frontier)))
    sx, sy = positions[i]
    best_score, best = -float("inf"), None
    for index in sample:
        if owners[index] != -1:
            frontier.discard(index)
            continue
        x, y = index % W, index // W
        neighbors = [owners[yy * W + xx] for xx, yy in adjacent(x, y)]
        same = neighbors.count(i)
        others = {j for j in neighbors if j not in (-1, i)}
        # Avoid forming explicitly prohibited borders.
        if any(tuple(sorted((i, j))) in FORBIDDEN for j in others):
            continue
        unmet_contact = sum(tuple(sorted((i, j))) in REQUIRED for j in others)
        distance = math.hypot(x - sx, y - sy)
        score = 2.4 * same + 0.6 * len(others) + 12 * unmet_contact - 0.055 * distance + rng.uniform(-2.5, 2.5)
        if score > best_score:
            best_score, best = score, (x, y)
    return claim(i, *best) if best else False


def make_image(include_labels=True):
    cell = PIXELS_PER_CELL
    result = pygame.transform.scale(canvas, (W * cell, H * cell))
    if SHOW_BORDERS:
        for y in range(H):
            for x in range(W):
                own = owners[y * W + x]
                if own < 0:
                    continue
                px, py = x * cell, y * cell
                right = owners[y * W + x + 1] if x + 1 < W else -1
                down = owners[(y + 1) * W + x] if y + 1 < H else -1
                if right != own:
                    pygame.draw.line(result, BORDER, (px + cell - 1, py), (px + cell - 1, py + cell - 1), 1)
                if down != own:
                    pygame.draw.line(result, BORDER, (px, py + cell - 1), (px + cell - 1, py + cell - 1), 1)
    if include_labels:
        font = pygame.font.SysFont("arial", max(12, cell * 2), bold=True)
        xs, ys = [0] * N, [0] * N
        for index, own in enumerate(owners):
            if own >= 0:
                xs[own] += index % W
                ys[own] += index // W
        for i, region in enumerate(REGIONS):
            if not sizes[i]:
                continue
            cx = round(xs[i] / sizes[i]) * cell + cell // 2
            cy = round(ys[i] / sizes[i]) * cell + cell // 2
            label = font.render(region["name"], True, (32, 45, 46))
            outline = font.render(region["name"], True, (245, 242, 220))
            rect = label.get_rect(center=(cx, cy))
            for ox, oy in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                result.blit(outline, rect.move(ox, oy))
            result.blit(label, rect)
    return result


def main():
    global GROWTH_PER_FRAME, attempt
    pygame.init()
    width, height = W * PIXELS_PER_CELL, H * PIXELS_PER_CELL
    screen = pygame.display.set_mode((width, height + 42))
    pygame.display.set_caption("Kingdom Solver | SPACE pause | R retry | S save valid map | UP/DOWN speed")
    clock = pygame.time.Clock()
    hud_font = pygame.font.SysFont("consolas", 16)
    paused = False
    accepted = False
    halted = False
    attempt = 0
    last_reason = ""
    reset()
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
                    reset()
                    accepted = halted = paused = False
                    last_reason = ""
                elif event.key == pygame.K_UP:
                    GROWTH_PER_FRAME = min(4000, GROWTH_PER_FRAME * 2)
                elif event.key == pygame.K_DOWN:
                    GROWTH_PER_FRAME = max(1, GROWTH_PER_FRAME // 2)
                elif event.key == pygame.K_s:
                    if accepted:
                        path = Path(EXPORT_FILE)
                        pygame.image.save(make_image(), str(path))
                        print(f"Saved VALID map to {path}")
                    else:
                        print("Not saved: map has not passed its constraints.")

        if not paused and not accepted and not halted:
            for _ in range(GROWTH_PER_FRAME):
                if land == sum(TARGETS):
                    present = borders_now()
                    missing = REQUIRED - present
                    unexpected = FORBIDDEN & present
                    if not missing and not unexpected and sizes == TARGETS:
                        accepted = True
                        print(f"Map accepted on attempt {attempt}. Borders satisfied; areas exact.")
                    else:
                        last_reason = f"missing {len(missing)} / forbidden {len(unexpected)}"
                        print(f"Rejected attempt {attempt}: {last_reason}; regenerating...")
                        if attempt >= MAX_ATTEMPTS:
                            halted = True
                            print("Reached MAX_ATTEMPTS. Check if constraints are feasible.")
                        else:
                            reset()
                    break
                if not grow_once():
                    last_reason = "growth got stuck"
                    print(f"Rejected attempt {attempt}: {last_reason}; regenerating...")
                    if attempt >= MAX_ATTEMPTS:
                        halted = True
                    else:
                        reset()
                    break

        view = make_image() if accepted else pygame.transform.scale(canvas, (width, height))
        screen.blit(view, (0, 0))
        pygame.draw.rect(screen, (31, 42, 50), (0, height, width, 42))
        state = "VALID" if accepted else ("STOPPED" if halted else ("PAUSED" if paused else "GROWING"))
        status = f"{state} | try {attempt}/{MAX_ATTEMPTS} | {land:,}/{sum(TARGETS):,} | {GROWTH_PER_FRAME}/frame | SPACE pause  R retry  S export"
        screen.blit(hud_font.render(status, True, (239, 239, 233)), (10, height + 5))
        if last_reason and not accepted:
            screen.blit(hud_font.render(f"Last rejection: {last_reason}", True, (240, 190, 157)), (10, height + 23))
        pygame.display.flip()
        clock.tick(30)
    pygame.quit()


if __name__ == "__main__":
    main()
