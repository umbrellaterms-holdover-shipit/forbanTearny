package capabilities;

import java.util.*;
import java.nio.charset.StandardCharsets;

public final class ThoughtCollisions {

    public static final String ASSOCIATION_SYSTEM_PROMPT = """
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
""";

    public static final String COLLISION_SYSTEM_PROMPT = """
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
""";

    public enum Provenance {
        SOURCE,
        SYNTHESIZED
    }

    public static final class CollisionResult {
        private final String sourceA;
        private final String sourceB;
        private final String result; // null if NO ASSOCIATION
        private final Provenance provenance;

        public CollisionResult(String sourceA, String sourceB, String result, Provenance provenance) {
            this.sourceA = sourceA;
            this.sourceB = sourceB;
            this.result = result;
            this.provenance = provenance;
        }

        public CollisionResult(String sourceA, String sourceB, String result) {
            this(sourceA, sourceB, result, result != null ? Provenance.SYNTHESIZED : Provenance.SOURCE);
        }

        public String sourceA() { return sourceA; }
        public String sourceB() { return sourceB; }
        public String result() { return result; }
        public boolean hasCollision() { return result != null; }
        public Provenance provenance() { return provenance; }
    }

    private static final int MAX_RESPONSE_LENGTH = 1024;

    public static String buildCollisionPrompt(String associationA, String associationB) {
        return "ASSOCIATION A:\n" + associationA + "\n\nASSOCIATION B:\n" + associationB;
    }

    public static CollisionResult parseCollisionResponse(String response, String associationA, String associationB) {
        if (response == null) {
            return new CollisionResult(associationA, associationB, null, Provenance.SOURCE);
        }
        String trimmed = response.trim();
        if (trimmed.isEmpty()) {
            return new CollisionResult(associationA, associationB, null, Provenance.SOURCE);
        }
        // Reject multi-line responses (explanations or lists) as invalid
        if (trimmed.contains("\n")) {
            return new CollisionResult(associationA, associationB, null, Provenance.SOURCE);
        }
        // Reject list-like responses (numbered or bulleted)
        if (trimmed.matches("^\\s*[-*]\\s.*") || trimmed.matches("^\\s*\\d+[\\.)]\\s.*")) {
            return new CollisionResult(associationA, associationB, null, Provenance.SOURCE);
        }
        // Reject over-limit responses
        if (trimmed.length() > MAX_RESPONSE_LENGTH) {
            return new CollisionResult(associationA, associationB, null, Provenance.SOURCE);
        }
        if (trimmed.toUpperCase(Locale.ROOT).startsWith("NO ASSOCIATION")) {
            return new CollisionResult(associationA, associationB, null, Provenance.SOURCE);
        }
        if (trimmed.equalsIgnoreCase(associationA.trim()) || trimmed.equalsIgnoreCase(associationB.trim())) {
            return new CollisionResult(associationA, associationB, null, Provenance.SOURCE);
        }
        return new CollisionResult(associationA, associationB, trimmed, Provenance.SYNTHESIZED);
    }

    private ThoughtCollisions() {}
}
