package tests;

import capabilities.EvidenceExperimentGame;
import capabilities.SparseEvidence;
import java.util.*;

public class EvidenceExperimentGameTest {
    public static void main(String[] args) {
        // Test 1: Basic step increases observation count
        List<Integer> candidates = Arrays.asList(1, 2, 3);
        List<Integer> queries = Arrays.asList(10, 20);
        EvidenceExperimentGame.Oracle oracle = (qid, wid) -> (qid + wid) % 2 == 0
                ? SparseEvidence.Judgment.VALID
                : SparseEvidence.Judgment.INVALID;
        EvidenceExperimentGame game = new EvidenceExperimentGame(42, candidates, queries, oracle);
        int obsBefore = game.getObservations().size();
        EvidenceExperimentGame.ExperimentResult result = game.step();
        int obsAfter = game.getObservations().size();
        if (obsAfter != obsBefore + 1) {
            throw new AssertionError("Observation count should increase by 1, got " + obsBefore + " -> " + obsAfter);
        }
        if (result.candidatesBefore != 3) {
            throw new AssertionError("candidatesBefore should be 3");
        }
        if (result.candidatesAfter != 3) {
            throw new AssertionError("candidatesAfter should be 3");
        }
        if (result.knownObservationsBefore != obsBefore) {
            throw new AssertionError("knownObservationsBefore mismatch");
        }
        if (result.knownObservationsAfter != obsAfter) {
            throw new AssertionError("knownObservationsAfter mismatch");
        }
        if (result.judgment == null) {
            throw new AssertionError("judgment should not be null");
        }
        if (result.reason == null || result.reason.isEmpty()) {
            throw new AssertionError("reason should not be empty");
        }
        System.out.println("Test 1 passed: observation count increased.");

        // Test 2: Exhaust all unknown pairs, then expect exception
        EvidenceExperimentGame game2 = new EvidenceExperimentGame(42, candidates, queries, oracle);
        int maxSteps = candidates.size() * queries.size();
        for (int i = 0; i < maxSteps; i++) {
            try {
                game2.step();
            } catch (IllegalArgumentException e) {
                // selectBestExperiment throws when no unknown scores remain
                if (i == 0) {
                    throw new AssertionError("Unexpected early exhaustion at step 0");
                }
                break;
            }
        }
        // After exhaustion, another step should throw
        try {
            game2.step();
            throw new AssertionError("Expected exception when all unknown pairs exhausted");
        } catch (IllegalArgumentException e) {
            // expected
        }
        System.out.println("Test 2 passed: exhaustion detected.");

        // Test 3: Reason contains query id
        EvidenceExperimentGame game3 = new EvidenceExperimentGame(0, candidates, queries, oracle);
        EvidenceExperimentGame.ExperimentResult result3 = game3.step();
        if (!result3.reason.contains(String.valueOf(result3.queryId))) {
            throw new AssertionError("Reason should contain query id");
        }
        System.out.println("Test 3 passed: reason contains query id.");

        // Test 4: Unknown becomes known (observation added) – already covered by Test 1
        System.out.println("All tests passed.");
    }
}
