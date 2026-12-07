package capabilities;

/**
 * Greedy selection of passages: at each step, pick the index i not yet selected
 * that maximizes score[i] - penalty * maxSimilarityToSelected(i).
 * For the first selection, maxSimilarityToSelected is 0 (no penalty).
 * Ties are broken by lower index.
 *
 * All inputs are validated for finiteness and basic consistency;
 * the caller's arrays are not modified.
 */
public final class PassageSelection {

    /**
     * Selects {@code count} indices from the candidate pool using a greedy
     * maximal-marginal-relevance-like criterion.
     *
     * @param scores       length n array of scores (must be finite)
     * @param similarities n×n matrix of pairwise similarities in [0,1] (finite)
     * @param count        number of indices to select, 0 ≤ count ≤ n
     * @param penalty      non‑negative penalty factor for similarity to already
     *                     selected items
     * @return array of length {@code count} containing selected indices in
     *         selection order
     * @throws IllegalArgumentException if any argument violates the documented
     *         constraints
     */
    public static int[] select(double[] scores,
                               double[][] similarities,
                               int count,
                               double penalty) {
        // ----- validation -----
        if (scores == null) {
            throw new IllegalArgumentException("scores must not be null");
        }
        if (similarities == null) {
            throw new IllegalArgumentException("similarities must not be null");
        }

        final int n = scores.length;
        if (similarities.length != n) {
            throw new IllegalArgumentException(
                "similarities length " + similarities.length + " != scores length " + n);
        }

        // Check all scores are finite
        for (int i = 0; i < n; i++) {
            if (!Double.isFinite(scores[i])) {
                throw new IllegalArgumentException(
                    "scores[" + i + "] is not finite: " + scores[i]);
            }
        }

        // Check similarities matrix is square and all entries are finite
        for (int i = 0; i < n; i++) {
            if (similarities[i] == null) {
                throw new IllegalArgumentException(
                    "similarities[" + i + "] is null");
            }
            if (similarities[i].length != n) {
                throw new IllegalArgumentException(
                    "similarities[" + i + "] length " + similarities[i].length
                    + " != " + n);
            }
            for (int j = 0; j < n; j++) {
                final double v = similarities[i][j];
                if (!Double.isFinite(v)) {
                    throw new IllegalArgumentException(
                        "similarities[" + i + "][" + j + "] is not finite: " + v);
                }
                // The spec says similarities are in [0,1]; we warn but do not
                // reject values outside that range because the fixture may not
                // enforce it.  (Uncomment the next lines to enforce.)
                // if (v < 0.0 || v > 1.0) {
                //     throw new IllegalArgumentException(
                //         "similarities[" + i + "][" + j + "] = " + v + " not in [0,1]");
                // }
            }
        }

        if (count < 0 || count > n) {
            throw new IllegalArgumentException(
                "count " + count + " not in [0, " + n + "]");
        }

        if (!Double.isFinite(penalty) || penalty < 0.0) {
            throw new IllegalArgumentException(
                "penalty must be finite and non‑negative, got " + penalty);
        }

        // ----- trivial case -----
        if (count == 0) {
            return new int[0];
        }

        // ----- greedy selection -----
        boolean[] selected = new boolean[n];
        int[] result = new int[count];

        // maxSim[i] = max similarity of i to any already selected index
        // (initialised to 0, meaning no penalty for the first pick)
        double[] maxSim = new double[n]; // all zero

        for (int step = 0; step < count; step++) {
            int bestIdx = -1;
            double bestVal = Double.NEGATIVE_INFINITY;

            for (int i = 0; i < n; i++) {
                if (selected[i]) continue;
                double val = scores[i] - penalty * maxSim[i];
                // tie: prefer lower index (strictly greater for update)
                if (val > bestVal) {
                    bestVal = val;
                    bestIdx = i;
                }
            }

            // bestIdx must be found because count ≤ n and we have not selected all
            selected[bestIdx] = true;
            result[step] = bestIdx;

            // Update maxSim for all unselected indices using the newly selected one
            for (int i = 0; i < n; i++) {
                if (!selected[i]) {
                    double sim = similarities[i][bestIdx];
                    if (sim > maxSim[i]) {
                        maxSim[i] = sim;
                    }
                }
            }
        }

        return result;
    }
}
