package tests;

import capabilities.Genefall;
import capabilities.GenefallEpisodeComparison;
import capabilities.GenefallPopulation;
import java.util.List;

/**
 * Tests for GenefallPopulation: acceptance, rejection, parent lineage,
 * bounded IDs, checkpoint references, and independent sessions.
 */
public final class GenefallPopulationTest {
    public static void main(String[] args) {
        testAcceptNoCurrent();
        testRejectWorse();
        testAcceptBetter();
        testParentLineage();
        testMultipleSessions();
        testFullPopulation();
        testSpecimenBounds();
        testCheckpointRef();
        System.out.println("All GenefallPopulation tests passed.");
    }

    private static Genefall.Gene makeGene(byte[] data) {
        return GenefallPopulation.createGene(data);
    }

    private static Genefall.Gene geneA() {
        return makeGene(new byte[]{1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16});
    }

    private static Genefall.Gene geneB() {
        return makeGene(new byte[]{2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17});
    }

    private static GenefallEpisodeComparison.Episode ep(String condition, int repeat, double score, double progress, boolean completed) {
        return new GenefallEpisodeComparison.Episode(condition, repeat, score, progress, completed);
    }

    private static void assertEquals(Object expected, Object actual, String msg) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError(msg + ": expected <" + expected + "> but got <" + actual + ">");
        }
    }

    private static void assertTrue(boolean condition, String msg) {
        if (!condition) throw new AssertionError(msg);
    }

    private static void assertFalse(boolean condition, String msg) {
        if (condition) throw new AssertionError(msg);
    }

    /** First candidate with no current accepted -> accepted. */
    private static void testAcceptNoCurrent() {
        GenefallPopulation pop = new GenefallPopulation();
        assertEquals(-1, pop.currentAcceptedId(), "initial accepted should be -1");
        List<GenefallEpisodeComparison.Episode> episodes = List.of(
            ep("walk", 1, 10.0, 1.0, true),
            ep("run", 1, 20.0, 1.0, true)
        );
        GenefallPopulation.ComparisonResult r = pop.evaluateCandidate(geneA(), geneB(), episodes, null);
        assertTrue(r.accepted(), "first candidate should be accepted");
        assertEquals(0, r.acceptedId(), "acceptedId should be 0");
        assertEquals(0, r.pairs().size(), "no pairs for first acceptance");
        assertEquals(0, r.unmatched(), "no unmatched");
        assertEquals(0, r.incomplete(), "no incomplete");
        assertEquals(0, pop.currentAcceptedId(), "current accepted should be 0");
        assertEquals(1, pop.ledger().size(), "ledger size 1");
        GenefallPopulation.Specimen s = pop.ledger().get(0);
        assertEquals(-1, s.parentId(), "parent should be -1 for first");
        assertEquals(null, s.checkpointRef(), "checkpoint null");
    }

    /** Worse candidate -> rejected, current preserved. */
    private static void testRejectWorse() {
        GenefallPopulation pop = new GenefallPopulation();
        pop.evaluateCandidate(geneA(), geneB(), List.of(
            ep("walk", 1, 100.0, 1.0, true)
        ), "ckpt1");
        assertEquals(0, pop.currentAcceptedId(), "first accepted id 0");
        GenefallPopulation.ComparisonResult r = pop.evaluateCandidate(geneA(), geneB(), List.of(
            ep("walk", 1, 50.0, 1.0, true)
        ), "ckpt2");
        assertFalse(r.accepted(), "worse candidate should be rejected");
        assertEquals(0, r.acceptedId(), "acceptedId remains 0");
        assertEquals(0, pop.currentAcceptedId(), "current accepted unchanged");
        assertTrue(r.pairs().size() > 0, "should have one pair");
        GenefallEpisodeComparison.Pair pair = r.pairs().get(0);
        assertTrue(pair.scoreDelta() < 0, "score delta should be negative");
        assertEquals(2, pop.ledger().size(), "ledger size 2");
        GenefallPopulation.Specimen rejected = pop.ledger().get(1);
        assertEquals(0, rejected.parentId(), "rejected parent should be 0");
        assertEquals("ckpt2", rejected.checkpointRef(), "checkpoint ref preserved");
    }

    /** Better candidate -> accepted, replaces current. */
    private static void testAcceptBetter() {
        GenefallPopulation pop = new GenefallPopulation();
        pop.evaluateCandidate(geneA(), geneB(), List.of(
            ep("walk", 1, 10.0, 1.0, true)
        ), null);
        assertEquals(0, pop.currentAcceptedId(), "first accepted id 0");
        GenefallPopulation.ComparisonResult r = pop.evaluateCandidate(geneA(), geneB(), List.of(
            ep("walk", 1, 20.0, 1.0, true)
        ), null);
        assertTrue(r.accepted(), "better candidate should be accepted");
        assertEquals(1, r.acceptedId(), "acceptedId should be 1");
        assertEquals(1, pop.currentAcceptedId(), "current accepted changed to 1");
        assertEquals(2, pop.ledger().size(), "ledger size 2");
        GenefallPopulation.Specimen s = pop.ledger().get(1);
        assertEquals(0, s.parentId(), "parent id 0");
        assertEquals(null, s.checkpointRef(), "checkpoint null");
    }

    /** Parent lineage tracking across accept/reject cycles. */
    private static void testParentLineage() {
        GenefallPopulation pop = new GenefallPopulation();
        // accepted: 0
        pop.evaluateCandidate(geneA(), geneB(), List.of(
            ep("x", 1, 10.0, 1.0, true)
        ), "c0");
        // rejected: 1
        pop.evaluateCandidate(geneA(), geneB(), List.of(
            ep("x", 1, 5.0, 1.0, true)
        ), "c1");
        // accepted (replaces): 2
        GenefallPopulation.ComparisonResult r = pop.evaluateCandidate(geneA(), geneB(), List.of(
            ep("x", 1, 20.0, 1.0, true)
        ), "c2");
        assertTrue(r.accepted(), "third candidate accepted");
        assertEquals(2, pop.currentAcceptedId(), "current accepted 2");
        GenefallPopulation.Specimen s = pop.ledger().get(2);
        assertEquals(0, s.parentId(), "parent of accepted is 0 (not the rejected one)");
        // rejected candidate has parent 0
        GenefallPopulation.Specimen r1 = pop.ledger().get(1);
        assertEquals(0, r1.parentId(), "rejected parent 0");
    }

    /** Independent sessions: separate populations don't interfere. */
    private static void testMultipleSessions() {
        GenefallPopulation pop1 = new GenefallPopulation();
        GenefallPopulation pop2 = new GenefallPopulation();
        pop1.evaluateCandidate(geneA(), geneB(), List.of(
            ep("walk", 1, 10.0, 1.0, true)
        ), null);
        pop2.evaluateCandidate(geneA(), geneB(), List.of(
            ep("run", 1, 20.0, 1.0, true)
        ), null);
        assertEquals(1, pop1.ledger().size(), "pop1 size");
        assertEquals(0, pop1.currentAcceptedId(), "pop1 accepted id 0");
        assertEquals(1, pop2.ledger().size(), "pop2 size");
        assertEquals(0, pop2.currentAcceptedId(), "pop2 accepted id 0");
        // different episode sets
        assertFalse(pop1.ledger().equals(pop2.ledger()), "ledgers differ");
    }

    /** Population full throws exception. */
    private static void testFullPopulation() {
        GenefallPopulation pop = new GenefallPopulation(3);
        pop.evaluateCandidate(geneA(), geneB(), List.of(ep("a", 1, 1.0, 1.0, true)), null);
        pop.evaluateCandidate(geneA(), geneB(), List.of(ep("a", 1, 2.0, 1.0, true)), null);
        pop.evaluateCandidate(geneA(), geneB(), List.of(ep("a", 1, 3.0, 1.0, true)), null);
        boolean threw = false;
        try {
            pop.evaluateCandidate(geneA(), geneB(), List.of(ep("a", 1, 4.0, 1.0, true)), null);
        } catch (IllegalStateException e) {
            threw = true;
        }
        assertTrue(threw, "should throw when full");
        assertEquals(3, pop.ledger().size(), "ledger remains 3");
    }

    /** Specimen id bounds in constructor. */
    private static void testSpecimenBounds() {
        boolean threw = false;
        try {
            new GenefallPopulation(0);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        assertTrue(threw, "zero max should throw");
        threw = false;
        try {
            new GenefallPopulation(65537);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        assertTrue(threw, "above absolute max should throw");
    }

    /** Checkpoint refs tracked in ledger. */
    private static void testCheckpointRef() {
        GenefallPopulation pop = new GenefallPopulation();
        pop.evaluateCandidate(geneA(), geneB(), List.of(ep("a", 1, 1.0, 1.0, true)), "genesis-1");
        assertEquals("genesis-1", pop.ledger().get(0).checkpointRef(), "checkpoint ref");
        pop.evaluateCandidate(geneA(), geneB(), List.of(ep("a", 1, 2.0, 1.0, true)), "mutation-7");
        assertEquals("mutation-7", pop.ledger().get(1).checkpointRef(), "second checkpoint ref");
    }
}
