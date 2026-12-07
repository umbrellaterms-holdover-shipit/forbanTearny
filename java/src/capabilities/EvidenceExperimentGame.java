package capabilities;

import java.util.*;
import capabilities.SparseEvidence.Judgment;

public class EvidenceExperimentGame {

    public interface Oracle {
        Judgment judge(int queryId, int wordId);
    }

    public static class ExperimentResult {
        public final int queryId;
        public final int wordId;
        public final Judgment judgment;
        public final String reason;
        public final int candidatesBefore;
        public final int candidatesAfter;
        public final int knownObservationsBefore;
        public final int knownObservationsAfter;

        public ExperimentResult(int queryId, int wordId, Judgment judgment, String reason,
                                int candidatesBefore, int candidatesAfter,
                                int knownObservationsBefore, int knownObservationsAfter) {
            this.queryId = queryId;
            this.wordId = wordId;
            this.judgment = judgment;
            this.reason = reason;
            this.candidatesBefore = candidatesBefore;
            this.candidatesAfter = candidatesAfter;
            this.knownObservationsBefore = knownObservationsBefore;
            this.knownObservationsAfter = knownObservationsAfter;
        }
    }

    private final int seed;
    private final List<Integer> candidateWordIds;
    private final List<Integer> queryIds;
    private final Map<String, Judgment> observations;
    private final Oracle oracle;
    private int stepCount;

    public EvidenceExperimentGame(int seed, List<Integer> candidateWordIds, List<Integer> queryIds, Oracle oracle) {
        // Reject duplicate IDs
        checkNoDuplicates(candidateWordIds, "candidateWordIds");
        checkNoDuplicates(queryIds, "queryIds");
        this.seed = seed;
        this.candidateWordIds = new ArrayList<>(candidateWordIds);
        this.queryIds = new ArrayList<>(queryIds);
        this.observations = new HashMap<>();
        this.oracle = oracle;
        this.stepCount = 0;
    }

    public ExperimentResult step() {
        // Build scores for all queries
        List<SparseEvidence.QueryScore> scores = new ArrayList<>();
        for (int queryId : queryIds) {
            int valid = 0, invalid = 0, uncertain = 0, unknown = 0;
            for (int wordId : candidateWordIds) {
                Judgment j = observations.get(key(queryId, wordId));
                if (j == null) {
                    unknown++;
                } else {
                    switch (j) {
                        case VALID: valid++; break;
                        case INVALID: invalid++; break;
                        case UNCERTAIN: uncertain++; break;
                    }
                }
            }
            scores.add(SparseEvidence.scoreQuery(queryId, valid, invalid, uncertain, unknown));
        }

        SparseEvidence.QueryScore best = SparseEvidence.selectBestExperiment(scores);
        int selectedQueryId = best.queryId();

        // Find an unknown word for this query, preferring least observed overall
        int selectedWordId = -1;
        int minObservations = Integer.MAX_VALUE;
        for (int wordId : candidateWordIds) {
            if (observations.containsKey(key(selectedQueryId, wordId))) continue;
            int totalObs = 0;
            for (int qid : queryIds) {
                if (observations.containsKey(key(qid, wordId))) totalObs++;
            }
            if (totalObs < minObservations || (totalObs == minObservations && wordId < selectedWordId)) {
                minObservations = totalObs;
                selectedWordId = wordId;
            }
        }
        if (selectedWordId == -1) {
            throw new IllegalStateException("No unknown word for query " + selectedQueryId);
        }

        int candidatesBefore = candidateWordIds.size();
        int knownObservationsBefore = observations.size();

        Judgment judgment = oracle.judge(selectedQueryId, selectedWordId);
        if (judgment == null) {
            throw new IllegalArgumentException("Oracle returned null judgment");
        }
        observations.put(key(selectedQueryId, selectedWordId), judgment);
        stepCount++;

        int candidatesAfter = candidateWordIds.size();
        int knownObservationsAfter = observations.size();

        double exploration = SparseEvidence.sparseExplorationValue(
                best.valid(), best.invalid(), best.uncertain(), best.unknown());
        String reason = String.format("Selected query %d (utility=%.4f, exploration=%.4f) and word %d (least observed unknown)",
                selectedQueryId, best.utility(), exploration, selectedWordId);

        return new ExperimentResult(selectedQueryId, selectedWordId, judgment, reason,
                candidatesBefore, candidatesAfter, knownObservationsBefore, knownObservationsAfter);
    }

    private static String key(int queryId, int wordId) {
        return queryId + ":" + wordId;
    }
    private static void checkNoDuplicates(Collection<Integer> ids, String name) {
        Set<Integer> seen = new HashSet<>();
        for (int id : ids) {
            if (!seen.add(id)) {
                throw new IllegalArgumentException(name + " contains duplicate: " + id);
            }
        }
    }

    public int getStepCount() {
        return stepCount;
    }

    /** Returns an immutable point-in-time snapshot of observations. */
    public Map<String, Judgment> getObservations() {
        return Collections.unmodifiableMap(new HashMap<>(observations));
    }
}
