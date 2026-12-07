import capabilities.SparseEvidence;
import capabilities.SparseEvidence.Judgment;
import capabilities.SparseEvidence.QueryScore;
import java.util.List;

public class SparseEvidenceTest {
    public static void main(String[] args) {
        // Test entropy
        double[] probs = {0.5, 0.5};
        double h = SparseEvidence.entropy(probs);
        if (Math.abs(h - 1.0) > 1e-9) {
            throw new AssertionError("entropy([0.5,0.5]) should be 1.0, got " + h);
        }
        double[] probs3 = {0.25, 0.25, 0.5};
        double h3 = SparseEvidence.entropy(probs3);
        if (Math.abs(h3 - 1.5) > 1e-9) {
            throw new AssertionError("entropy([0.25,0.25,0.5]) should be 1.5, got " + h3);
        }
        // Test expectedBinaryInformation
        double info = SparseEvidence.expectedBinaryInformation(3, 2, 1);
        if (info <= 0.0) {
            throw new AssertionError("expectedBinaryInformation should be positive");
        }
        double infoZero = SparseEvidence.expectedBinaryInformation(0, 0, 0);
        if (infoZero != 0.0) {
            throw new AssertionError("expectedBinaryInformation(0,0,0) should be 0.0");
        }
        // Test knownPartitionUtility
        double pu = SparseEvidence.knownPartitionUtility(3, 2, 1, 4);
        if (pu <= 0.0) {
            throw new AssertionError("knownPartitionUtility should be positive");
        }
        double puZero = SparseEvidence.knownPartitionUtility(0, 0, 5, 5);
        if (puZero != 0.0) {
            throw new AssertionError("knownPartitionUtility(0,0,5,5) should be 0.0");
        }
        // Test sparseExplorationValue
        double ev = SparseEvidence.sparseExplorationValue(1, 1, 1, 7);
        double expectedEv = (7.0 / 10.0) / (1.0 + 2.0);
        if (Math.abs(ev - expectedEv) > 1e-12) {
            throw new AssertionError("sparseExplorationValue mismatch, got " + ev);
        }
        double evAllUnknown = SparseEvidence.sparseExplorationValue(0, 0, 0, 10);
        if (Math.abs(evAllUnknown - 10.0) > 1e-12) {
            throw new AssertionError("sparseExplorationValue(0,0,0,10) should be 10.0, got " + evAllUnknown);
        }
        // Test scoreQuery
        QueryScore qs = SparseEvidence.scoreQuery(42, 3, 2, 1, 4);
        if (qs.queryId() != 42 || qs.valid() != 3 || qs.invalid() != 2 || qs.uncertain() != 1 || qs.unknown() != 4) {
            throw new AssertionError("scoreQuery fields mismatch");
        }
        if (qs.utility() <= 0.0) {
            throw new AssertionError("scoreQuery utility should be positive");
        }
        // Test selectBestExperiment
        List<QueryScore> scores = List.of(
            new QueryScore(1, 0.8, 8, 1, 1, 0),
            new QueryScore(2, 0.6, 3, 2, 1, 4),
            new QueryScore(3, 0.9, 5, 3, 2, 0)
        );
        QueryScore best = SparseEvidence.selectBestExperiment(scores);
        if (best.queryId() != 2) {
            throw new AssertionError("selectBestExperiment should pick query 2, got " + best.queryId());
        }
        // Test with tie-breaking: same utility and exploration, lower queryId wins (negated comparison)
        List<QueryScore> tieScores = List.of(
            new QueryScore(10, 0.5, 2, 1, 1, 2),
            new QueryScore(20, 0.5, 2, 1, 1, 2)
        );
        QueryScore tieBest = SparseEvidence.selectBestExperiment(tieScores);
        if (tieBest.queryId() != 20) {
            throw new AssertionError("tie-breaking: higher queryId (20) should win, got " + tieBest.queryId());
        }
        // Test that scores with unknown=0 are skipped
        List<QueryScore> noUnknown = List.of(
            new QueryScore(1, 0.5, 5, 0, 0, 0),
            new QueryScore(2, 0.3, 2, 1, 1, 0)
        );
        try {
            SparseEvidence.selectBestExperiment(noUnknown);
            throw new AssertionError("expected IllegalArgumentException for no unknown scores");
        } catch (IllegalArgumentException e) {
            // expected
        }
        // Test empty list
        try {
            SparseEvidence.selectBestExperiment(List.of());
            throw new AssertionError("expected IllegalArgumentException for empty list");
        } catch (IllegalArgumentException e) {
            // expected
        }
        // Test Judgment enum
        if (Judgment.VALID.code() != 1) throw new AssertionError("VALID code wrong");
        if (Judgment.fromCode(0) != Judgment.INVALID) throw new AssertionError("fromCode(0) wrong");
        if (Judgment.fromCode(2) != Judgment.UNCERTAIN) throw new AssertionError("fromCode(2) wrong");
        try {
            Judgment.fromCode(99);
            throw new AssertionError("expected IllegalArgumentException for bad code");
        } catch (IllegalArgumentException e) {
            // expected
        }
        System.out.println("All SparseEvidenceTest checks passed.");
    }
}