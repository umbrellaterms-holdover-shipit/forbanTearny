package capabilities;

import java.util.List;

public final class SparseEvidence {

    public enum Judgment {
        INVALID(0),
        VALID(1),
        UNCERTAIN(2);

        private final int code;
        Judgment(int code) { this.code = code; }
        public int code() { return code; }
        public static Judgment fromCode(int code) {
            return switch (code) {
                case 0 -> INVALID;
                case 1 -> VALID;
                case 2 -> UNCERTAIN;
                default -> throw new IllegalArgumentException("Unknown code: " + code);
            };
        }
    }

    public enum ExperimentReason {
        EXPLORATION,
        QUERY_SELECTION,
        CANDIDATE_DISAMBIGUATION,
        EVALUATION,
        RECHECK
    }

    public record QueryScore(int queryId, double utility, int valid, int invalid, int uncertain, int unknown) {
        public QueryScore {
            if (valid < 0) throw new IllegalArgumentException("valid must be non-negative");
            if (invalid < 0) throw new IllegalArgumentException("invalid must be non-negative");
            if (uncertain < 0) throw new IllegalArgumentException("uncertain must be non-negative");
            if (unknown < 0) throw new IllegalArgumentException("unknown must be non-negative");
        }
    }

    public record LearningEvent(int sessionId, int step, int queryId, int wordId, String sentence,
                                 Judgment judgment, boolean cached, double utility, ExperimentReason reason) {}

    private SparseEvidence() {} // prevent instantiation

    public static double entropy(double[] probabilities) {
        double sum = 0.0;
        for (double p : probabilities) {
            if (p > 0.0) {
                sum -= p * (Math.log(p) / Math.log(2));
            }
        }
        return sum;
    }

    public static double expectedBinaryInformation(double validMass, double invalidMass, double uncertainMass) {
        double total = validMass + invalidMass + uncertainMass;
        if (total <= 0.0) {
            return 0.0;
        }
        return entropy(new double[]{validMass / total, invalidMass / total, uncertainMass / total});
    }

    public static double knownPartitionUtility(int valid, int invalid, int uncertain, int unknown) {
        if (valid < 0) throw new IllegalArgumentException("valid must be non-negative");
        if (invalid < 0) throw new IllegalArgumentException("invalid must be non-negative");
        if (uncertain < 0) throw new IllegalArgumentException("uncertain must be non-negative");
        if (unknown < 0) throw new IllegalArgumentException("unknown must be non-negative");
        long known = (long) valid + invalid;
        long total = known + uncertain + unknown;
        if (known == 0 || total == 0) {
            return 0.0;
        }
        return expectedBinaryInformation(valid, invalid, uncertain) * known / (double) total;
    }

    public static double sparseExplorationValue(int valid, int invalid, int uncertain, int unknown) {
        if (valid < 0) throw new IllegalArgumentException("valid must be non-negative");
        if (invalid < 0) throw new IllegalArgumentException("invalid must be non-negative");
        if (uncertain < 0) throw new IllegalArgumentException("uncertain must be non-negative");
        if (unknown < 0) throw new IllegalArgumentException("unknown must be non-negative");
        long known = (long) valid + invalid;
        long total = known + uncertain + unknown;
        if (total == 0) {
            return 0.0;
        }
        return ((double) unknown / (double) total) / (1.0 + known);
    }

    public static QueryScore scoreQuery(int queryId, int valid, int invalid, int uncertain, int unknown) {
        double utility = knownPartitionUtility(valid, invalid, uncertain, unknown);
        return new QueryScore(queryId, utility, valid, invalid, uncertain, unknown);
    }

    public static QueryScore selectBestExperiment(List<QueryScore> scores) {
        if (scores == null || scores.isEmpty()) {
            throw new IllegalArgumentException("scores list is null or empty");
        }
        QueryScore best = null;
        for (QueryScore s : scores) {
            if (s.unknown() == 0) continue;
            if (best == null || compareScores(s, best) > 0) {
                best = s;
            }
        }
        if (best == null) {
            throw new IllegalArgumentException("no scores with unknown > 0");
        }
        return best;
    }

    private static int compareScores(QueryScore a, QueryScore b) {
        if (a.utility() != b.utility()) {
            return Double.compare(a.utility(), b.utility());
        }
        double expA = sparseExplorationValue(a.valid(), a.invalid(), a.uncertain(), a.unknown());
        double expB = sparseExplorationValue(b.valid(), b.invalid(), b.uncertain(), b.unknown());
        if (expA != expB) {
            return Double.compare(expA, expB);
        }
        return Integer.compare(b.queryId(), a.queryId());
    }
}