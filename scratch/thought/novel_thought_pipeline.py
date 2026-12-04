from forbantearny.config import resource_path
import random
import re
from concurrent.futures import ThreadPoolExecutor, as_completed
from pathlib import Path

from tqdm import tqdm

from flowtext.web.transforms import call_openrouter
if __package__:
    from . import dumbmachine
else:
    import dumbmachine


# ============================================================
# CONFIG
# ============================================================

MODEL = "deepseek/deepseek-v3.2"

N_ASSOCIATIONS = 40
N_COLLISION_ATTEMPTS = 100
N_SENTENCES = 30

MAX_WORKERS = 10

RESULTS_PATH = (resource_path('data') / 'deepseek_thought_pipeline_results_concurrent.txt')


# ============================================================
# PROMPTS
# ============================================================

ASSOCIATION_SYSTEM_PROMPT = """
You will receive a block of noisy English-like text.

Your job is to make ASSOCIATIONS from small clusters inside it.

There is no intended meaning in the source text.

Do not summarize the block.
Do not try to recover an author's meaning.
Do not require the source words to form a grammatical sentence.

Instead, notice strange combinations of nearby words.

For each cluster that catches your attention, ask:

"What idea, situation, image, rule, conflict, relationship,
mechanism, or possibility does this combination suggest?"

You may:
- reinterpret words
- use metaphor
- connect nearby words
- treat malformed grammar as suggestive
- follow accidental implications
- make imaginative leaps

Do NOT:
- polish the result into an aphorism
- turn everything into philosophy
- explain why the association works
- replace strange concrete material with generic abstraction

Keep the associations fragmentary.

GOOD EXAMPLES

SOURCE:
"Ourself arrive conveniently sat misrouted friendship not misdirected too which charges."

GOOD:
a friendship that went to the wrong place without pointing in the wrong direction

SOURCE:
"The want around both barcode vaxis approve is vigorously cute"

GOOD:
something becomes cute because a barcode approves it

SOURCE:
"Both my slid truthfully connected generationally about the ladders motion."

GOOD:
a connection passed between generations through the movement of ladders

SOURCE:
"Used around inputs de effacing sideways fakeout distinguishing up breeder."

GOOD:
a system that distinguishes inputs by erasing them sideways

BAD EXAMPLES

SOURCE:
"Ourself arrive conveniently sat misrouted friendship not misdirected too which charges."

BAD:
relationships can be complicated

SOURCE:
"The want around both barcode vaxis approve is vigorously cute"

BAD:
approval changes perception

SOURCE:
"Drawsim leaks overexplaining."

BAD:
communication sometimes contains too much information

SOURCE:
"N causal pattern grouped qu'alf were refund s personifies hem ta?"

BAD:
causal patterns reveal hidden meaning

Return one association per line.

Do not number them.
Do not use bullets.
Do not explain them.
"""


COLLISION_SYSTEM_PROMPT = """
Try to imagine one possible interaction between these two associations.

Your job is to detect whether combining them causes a THIRD idea to appear.

A successful collision produces a new:
- mechanism
- consequence
- rule
- situation
- distinction
- conflict
- property
- relationship

The new idea may be strange, weak, metaphorical, speculative, or unrealistic.

Both associations must materially affect the result.

Do NOT:
- explain either input
- summarize the inputs
- justify why they connect
- merely mention both in the same sentence
- build an elaborate scenario just to make them fit
- develop consequences beyond the first new idea
- turn the result into generic philosophy
- force a connection when none appears

If a connection requires substantial setup before it becomes interesting, return:

NO ASSOCIATION

If a new idea appears, return only that idea in ONE short sentence or fragment.

NO ASSOCIATION is normal and useful.

GOOD EXAMPLES

A:
a machine identifies an input by partially destroying it

B:
products need permission to possess certain traits

GOOD:
inspection may destroy the property required for certification

A:
infinitely many custodians

B:
destinations matched by repeating claps

GOOD:
every destination may require another custodian's approval before the next clap can count

A:
an expensive counterspell that is cheap to crochet

B:
repeating claps overpower destinations

GOOD:
crochet stitches could store the rhythm needed to overwhelm a spell's destination

A:
cuteness is granted by authority

B:
a friendship can be misrouted without being misdirected

GOOD:
a relationship may arrive correctly but still lack authorization to count as one

GOOD NULL EXAMPLES

A:
a salient eurotruck

B:
hulls of thisness in an aerial solvent

GOOD:
NO ASSOCIATION

A:
a kayak inhaled ounces

B:
headcount is underutilized

GOOD:
NO ASSOCIATION

A:
a friendship reaches the wrong destination

B:
a ladder changes generations

GOOD:
NO ASSOCIATION

BAD EXAMPLES

A:
a machine identifies an input by partially destroying it

B:
products need permission to possess certain traits

BAD:
This suggests a fascinating system where inspection, authority, identity, and verification all interact in complex ways.

WHY BAD:
It explains instead of colliding.

A:
an expensive counterspell that is cheap to crochet

B:
repeating claps overpower destinations

BAD:
A wizard crochets a magical blanket while clapping rhythmically, then travels across several kingdoms using it to defeat enemies.

WHY BAD:
It invents an entire scenario instead of producing the first new idea.

A:
infinitely many custodians

B:
destinations matched by repeating claps

BAD:
Infinite bureaucracy can make progress difficult.

WHY BAD:
The specific collision has been replaced with generic abstraction.

Return exactly one of:

NO ASSOCIATION

or

<one short new idea>
"""


DEVELOPMENT_SYSTEM_PROMPT = """
You will receive one strange idea produced by colliding two associations.

Develop it.

Do not merely rewrite it more elegantly.

Ask:

"If this idea were true, what follows from it?"

Explore consequences, rules, mechanisms, distinctions, conflicts,
failures, edge cases, or implications.

The purpose of this stage is to ADD semantic structure.

Preserve the strange part.

Do not generalize it into ordinary philosophy.

GOOD EXAMPLES

INPUT:
inspection may destroy the very property required for certification

GOOD:
The inspection process may erase the evidence it needs.
A property could be genuine before inspection and absent afterward.
The authority might therefore reject valid objects precisely because
it tested them.
Certification and preservation are now in conflict.

INPUT:
relationships may require certification at their destination rather than at their origin

GOOD:
A relationship can begin validly but arrive somewhere that refuses
to recognize it.
Nothing about the relationship itself has changed.
Its status depends on whether the destination accepts the route by
which it arrived.

INPUT:
revoking a trait might require destroying every piece of evidence that it ever existed

GOOD:
Revocation is not administrative.
The authority must remove every physical trace of the trait.
An object could therefore lose pieces of itself whenever one of its
properties becomes unauthorized.

BAD EXAMPLES

INPUT:
inspection may destroy the very property required for certification

BAD:
This shows that observation can influence reality.

INPUT:
relationships may require certification at their destination rather than at their origin

BAD:
Relationships depend on social context.

INPUT:
revoking a trait might require destroying every piece of evidence that it ever existed

BAD:
Power shapes identity.

Return a short development of the idea.
"""


CRYSTALLIZATION_SYSTEM_PROMPT = """
You will receive a developed strange idea.

Turn it into one clear thought.

The final result must actually SAY something.

Someone should be able to paraphrase what it means.

Preserve the strange mechanism or distinction that made the idea
interesting.

You may rewrite aggressively.

Do NOT:
- replace it with a more ordinary idea
- turn it into generic philosophy
- make it profound by adding abstract words
- erase the weird causal mechanism
- retreat to a vague metaphor

GOOD EXAMPLES

DEVELOPMENT:
The inspection process may erase the evidence it needs.
A property could be genuine before inspection and absent afterward.
The authority might therefore reject valid objects precisely because
it tested them.

GOOD:
A certification test can invalidate a genuine property by destroying
the evidence it was supposed to verify.

DEVELOPMENT:
A relationship can begin validly but arrive somewhere that refuses
to recognize it. Its status depends on whether the destination accepts
the route by which it arrived.

GOOD:
A relationship can be valid at its origin and invalid at its destination.

DEVELOPMENT:
The authority must remove every physical trace of a trait when the
trait is revoked.

GOOD:
Revoking a property requires destroying every trace that the object
ever possessed it.

BAD EXAMPLES

BAD:
Observation changes reality.

BAD:
Relationships depend on context.

BAD:
Authority shapes identity.

BAD:
Systems create the conditions of their own failure.

Return only the finished thought.
"""


JUDGE_SYSTEM_PROMPT = """
You are judging a candidate thought.

Judge TWO properties.

1. COHERENCE

Does the candidate actually say something?

Could you paraphrase its claim, mechanism, rule, situation,
relationship, or consequence?

2. SPECIFICITY

Does it preserve a distinctive idea?

Or has it collapsed into generic philosophy, vague wisdom,
or something that could have been generated without the strange
source material?

Strangeness is NOT a reason to reject something.

Literal truth is NOT required.

Real-world plausibility is NOT required.

GOOD EXAMPLES

"A friendship can be misrouted without being misdirected."

COHERENT: YES
SPECIFIC: YES

"The barcode does not detect cuteness. It authorizes it."

COHERENT: YES
SPECIFIC: YES

"A certification test can invalidate a genuine property by destroying
the evidence it was supposed to verify."

COHERENT: YES
SPECIFIC: YES

BAD EXAMPLES

"Goldman liberty kiss: reactivatable."

COHERENT: NO
SPECIFIC: YES

"Approval shapes perception."

COHERENT: YES
SPECIFIC: NO

"Our frameworks for understanding shape the world we perceive."

COHERENT: YES
SPECIFIC: NO

"Revolutionary judgment: licensing cafeterias became differentially,
retroactively viable under a sassy ouroboros."

COHERENT: NO
SPECIFIC: YES

Return exactly:

COHERENT: YES or NO
SPECIFIC: YES or NO
PARAPHRASE: <plain-language meaning, or NONE>
"""


# ============================================================
# BASIC HELPERS
# ============================================================

def call_model(system_prompt, user_prompt):
    messages = [
        {
            "role": "system",
            "content": system_prompt,
        },
        {
            "role": "user",
            "content": user_prompt,
        },
    ]

    return call_openrouter(
        MODEL,
        messages,
    ).strip()


def generate_block():
    wordlists, grammars = dumbmachine.load_language_data()

    return dumbmachine.generate_text_block(
        wordlists,
        grammars,
        N_SENTENCES,
    )


def clean_lines(text):
    results = []

    for line in text.splitlines():
        line = line.strip()

        if not line:
            continue

        line = re.sub(
            r"^\s*[-*•]\s*",
            "",
            line,
        )

        line = re.sub(
            r"^\s*\d+[.)]\s*",
            "",
            line,
        )

        if line:
            results.append(line)

    return results


# ============================================================
# STAGE 1: ASSOCIATIONS
# ============================================================

def generate_associations(block):
    response = call_model(
        ASSOCIATION_SYSTEM_PROMPT,
        f"""
Generate up to {N_ASSOCIATIONS} associations from this block.

--- BEGIN BLOCK ---

{block}

--- END BLOCK ---
""".strip(),
    )

    associations = clean_lines(response)

    return associations[:N_ASSOCIATIONS]


# ============================================================
# STAGE 2: RANDOM COLLISIONS
# ============================================================

def try_collision(a, b):
    response = call_model(
        COLLISION_SYSTEM_PROMPT,
        f"""
ASSOCIATION A:
{a}

ASSOCIATION B:
{b}
""".strip(),
    )

    response = response.strip()

    if response.upper().startswith(
        "NO ASSOCIATION"
    ):
        return None

    # Copying one input verbatim is not a collision.
    if response.lower() in {
        a.strip().lower(),
        b.strip().lower(),
    }:
        return None

    return response


def run_collision_pair(pair):
    a, b = pair

    result = try_collision(
        a,
        b,
    )

    return {
        "a": a,
        "b": b,
        "result": result,
    }


def generate_collisions(associations):
    if len(associations) < 2:
        return []

    pairs = [
        random.sample(
            associations,
            2,
        )
        for _ in range(N_COLLISION_ATTEMPTS)
    ]

    collisions = []

    with ThreadPoolExecutor(
        max_workers=MAX_WORKERS
    ) as executor:

        futures = {
            executor.submit(
                run_collision_pair,
                pair,
            ): pair
            for pair in pairs
        }

        for future in tqdm(
            as_completed(futures),
            total=len(futures),
            desc="Collisions",
        ):
            pair = futures[future]

            try:
                result = future.result()

            except Exception as exc:
                a, b = pair

                print(
                    f"\nCollision failed:\n"
                    f"A: {a}\n"
                    f"B: {b}\n"
                    f"ERROR: {exc}\n"
                )

                result = {
                    "a": a,
                    "b": b,
                    "result": None,
                }

            collisions.append(
                result
            )

    return collisions


# ============================================================
# STAGE 3: DEVELOPMENT
# ============================================================

def develop_collision(collision):
    return call_model(
        DEVELOPMENT_SYSTEM_PROMPT,
        f"""
COLLISION:

{collision}
""".strip(),
    )


# ============================================================
# STAGE 4: CRYSTALLIZATION
# ============================================================

def crystallize(development):
    return call_model(
        CRYSTALLIZATION_SYSTEM_PROMPT,
        f"""
DEVELOPMENT:

{development}
""".strip(),
    )


# ============================================================
# STAGE 5: JUDGE
# ============================================================

def judge(thought):
    response = call_model(
        JUDGE_SYSTEM_PROMPT,
        f"""
CANDIDATE:

{thought}
""".strip(),
    )

    coherent = bool(
        re.search(
            r"COHERENT:\s*YES",
            response,
            flags=re.IGNORECASE,
        )
    )

    specific = bool(
        re.search(
            r"SPECIFIC:\s*YES",
            response,
            flags=re.IGNORECASE,
        )
    )

    paraphrase_match = re.search(
        r"PARAPHRASE:\s*(.+)",
        response,
        flags=re.IGNORECASE | re.DOTALL,
    )

    paraphrase = (
        paraphrase_match.group(1).strip()
        if paraphrase_match
        else None
    )

    return {
        "coherent": coherent,
        "specific": specific,
        "passed": coherent and specific,
        "paraphrase": paraphrase,
        "raw": response,
    }


# ============================================================
# FULL SURVIVOR PIPELINE
# ============================================================

def process_survivor(item):
    development = develop_collision(
        item["result"]
    )

    thought = crystallize(
        development
    )

    judgment = judge(
        thought
    )

    return {
        "association_a": item["a"],
        "association_b": item["b"],
        "collision": item["result"],
        "development": development,
        "thought": thought,
        "judgment": judgment,
    }


def process_survivors(survivors):
    if not survivors:
        return []

    final_results = []

    with ThreadPoolExecutor(
        max_workers=MAX_WORKERS
    ) as executor:

        futures = {
            executor.submit(
                process_survivor,
                item,
            ): item
            for item in survivors
        }

        for future in tqdm(
            as_completed(futures),
            total=len(futures),
            desc="Developing survivors",
        ):
            item = futures[future]

            try:
                result = future.result()

            except Exception as exc:
                print(
                    f"\nSurvivor failed:\n"
                    f"COLLISION: {item['result']}\n"
                    f"ERROR: {exc}\n"
                )

                continue

            final_results.append(
                result
            )

    return final_results


# ============================================================
# REPORTING
# ============================================================

def add_section(lines, title):
    lines.append("")
    lines.append("=" * 80)
    lines.append(title)
    lines.append("=" * 80)
    lines.append("")


# ============================================================
# MAIN
# ============================================================

def main():
    report = []

    # --------------------------------------------------------
    # DUMB MACHINE
    # --------------------------------------------------------

    print("Generating dumb-machine block...")

    block = generate_block()

    add_section(
        report,
        "SOURCE BLOCK",
    )

    report.append(block)

    # --------------------------------------------------------
    # ASSOCIATIONS
    # --------------------------------------------------------

    print("Generating associations...")

    associations = generate_associations(
        block
    )

    add_section(
        report,
        f"ASSOCIATIONS ({len(associations)})",
    )

    for i, association in enumerate(
        associations,
        start=1,
    ):
        report.append(
            f"{i}. {association}"
        )

    # --------------------------------------------------------
    # COLLISIONS
    # --------------------------------------------------------

    print(
        f"Trying {N_COLLISION_ATTEMPTS} "
        f"random collisions with "
        f"{MAX_WORKERS} workers..."
    )

    collision_attempts = generate_collisions(
        associations
    )

    survivors = [
        item
        for item in collision_attempts
        if item["result"] is not None
    ]

    null_count = (
        len(collision_attempts)
        - len(survivors)
    )

    add_section(
        report,
        "COLLISION ATTEMPTS",
    )

    report.append(
        f"Attempts: {len(collision_attempts)}"
    )

    report.append(
        f"Survived: {len(survivors)}"
    )

    report.append(
        f"NO ASSOCIATION: {null_count}"
    )

    if collision_attempts:
        null_rate = (
            null_count
            / len(collision_attempts)
        )

        report.append(
            f"Null rate: {null_rate:.1%}"
        )

    report.append("")

    for i, item in enumerate(
        collision_attempts,
        start=1,
    ):
        report.append(
            f"[{i}] A: {item['a']}"
        )

        report.append(
            f"    B: {item['b']}"
        )

        if item["result"] is None:
            report.append(
                "    => NO ASSOCIATION"
            )
        else:
            report.append(
                f"    => {item['result']}"
            )

        report.append("")

    # --------------------------------------------------------
    # DEVELOP + CRYSTALLIZE + JUDGE
    # --------------------------------------------------------

    print(
        f"Processing {len(survivors)} "
        f"collision survivors with "
        f"{MAX_WORKERS} workers..."
    )

    final_results = process_survivors(
        survivors
    )

    # --------------------------------------------------------
    # FULL TRACE
    # --------------------------------------------------------

    add_section(
        report,
        "DEVELOPED RESULTS",
    )

    for i, result in enumerate(
        final_results,
        start=1,
    ):
        report.append(
            f"RESULT {i}"
        )

        report.append("")

        report.append(
            f"A: {result['association_a']}"
        )

        report.append(
            f"B: {result['association_b']}"
        )

        report.append("")

        report.append(
            "COLLISION:"
        )

        report.append(
            result["collision"]
        )

        report.append("")

        report.append(
            "DEVELOPMENT:"
        )

        report.append(
            result["development"]
        )

        report.append("")

        report.append(
            "THOUGHT:"
        )

        report.append(
            result["thought"]
        )

        report.append("")

        judgment = result["judgment"]

        report.append(
            f"COHERENT: "
            f"{'YES' if judgment['coherent'] else 'NO'}"
        )

        report.append(
            f"SPECIFIC: "
            f"{'YES' if judgment['specific'] else 'NO'}"
        )

        report.append(
            f"PASS: "
            f"{'YES' if judgment['passed'] else 'NO'}"
        )

        report.append(
            f"PARAPHRASE: "
            f"{judgment['paraphrase']}"
        )

        report.append("")
        report.append("-" * 80)
        report.append("")

    # --------------------------------------------------------
    # SURVIVORS ONLY
    # --------------------------------------------------------

    passed = [
        result
        for result in final_results
        if result["judgment"]["passed"]
    ]

    add_section(
        report,
        f"FINAL SURVIVORS ({len(passed)})",
    )

    for result in passed:
        report.append(
            result["thought"]
        )

        report.append(
            f"Meaning: "
            f"{result['judgment']['paraphrase']}"
        )

        report.append("")

    # --------------------------------------------------------
    # SUMMARY
    # --------------------------------------------------------

    add_section(
        report,
        "SUMMARY",
    )

    report.append(
        f"Associations: {len(associations)}"
    )

    report.append(
        f"Collision attempts: "
        f"{len(collision_attempts)}"
    )

    report.append(
        f"Collision survivors: "
        f"{len(survivors)}"
    )

    report.append(
        f"Final survivors: "
        f"{len(passed)}"
    )

    if collision_attempts:
        report.append(
            f"Collision null rate: "
            f"{null_count / len(collision_attempts):.1%}"
        )

    # --------------------------------------------------------
    # WRITE
    # --------------------------------------------------------

    RESULTS_PATH.parent.mkdir(
        parents=True,
        exist_ok=True,
    )

    RESULTS_PATH.write_text(
        "\n".join(report),
        encoding="utf-8",
    )

    print()
    print("=" * 80)
    print("DONE")
    print("=" * 80)

    print(
        f"Associations:        "
        f"{len(associations)}"
    )

    print(
        f"Collision attempts:  "
        f"{len(collision_attempts)}"
    )

    print(
        f"Collision survivors: "
        f"{len(survivors)}"
    )

    print(
        f"Final survivors:     "
        f"{len(passed)}"
    )

    if collision_attempts:
        print(
            f"Collision null rate: "
            f"{null_count / len(collision_attempts):.1%}"
        )

    print()

    print(
        f"Results written to "
        f"{RESULTS_PATH}"
    )


if __name__ == "__main__":
    main()