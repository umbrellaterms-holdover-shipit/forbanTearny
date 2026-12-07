package capabilities;

import java.util.Arrays;

/**
 * Population selection utilities for Genefall.
 * <p>
 * Provides elite selection (top-k by fitness, descending, ties broken by lower index)
 * and tournament selection (best among a given set of candidates).
 * All numeric inputs are validated to be finite where applicable.
 * Caller inputs are not modified.
 */
public final class PlayPopulationSelection {
    private PlayPopulationSelection() {}

    /**
     * Selects the indices of the {@code count} highest fitness values in descending order.
     * Ties are resolved by preferring the lower index.
     * No index appears more than once.
     *
     * @param fitness array of fitness values (must be finite)
     * @param count   number of indices to select, 0 .. fitness.length
     * @return array of length {@code count} containing the selected indices
     * @throws IllegalArgumentException if any fitness value is NaN or infinite,
     *                                  or if count is out of range
     */
    public static int[] elite(double[] fitness, int count) {
        // Validate fitness array
        if (fitness == null) {
            throw new IllegalArgumentException("fitness array must not be null");
        }
        for (double v : fitness) {
            if (!Double.isFinite(v)) {
                throw new IllegalArgumentException("fitness values must be finite, got: " + v);
            }
        }
        // Validate count
        if (count < 0 || count > fitness.length) {
            throw new IllegalArgumentException(
                "count must be between 0 and fitness.length, got: " + count);
        }
        if (count == 0) {
            return new int[0];
        }
        // Build array of indices and sort by fitness descending, then index ascending
        Integer[] indices = new Integer[fitness.length];
        for (int i = 0; i < fitness.length; i++) {
            indices[i] = i;
        }
        Arrays.sort(indices, (a, b) -> {
            int cmp = Double.compare(fitness[b], fitness[a]); // descending
            if (cmp != 0) return cmp;
            return Integer.compare(a, b); // lower index first
        });
        // Take first count
        int[] result = new int[count];
        for (int i = 0; i < count; i++) {
            result[i] = indices[i];
        }
        return result;
    }

    /**
     * Returns the index among {@code candidates} with the highest fitness.
     * Ties are resolved by preferring the lower index.
     *
     * @param fitness    array of fitness values (must be finite)
     * @param candidates array of valid indices into {@code fitness} (must be non‑empty)
     * @return the winning index
     * @throws IllegalArgumentException if any fitness value is NaN or infinite,
     *                                  if candidates is null or empty,
     *                                  or if any candidate is out of bounds
     */
    public static int tournament(double[] fitness, int[] candidates) {
        // Validate fitness array
        if (fitness == null) {
            throw new IllegalArgumentException("fitness array must not be null");
        }
        for (double v : fitness) {
            if (!Double.isFinite(v)) {
                throw new IllegalArgumentException("fitness values must be finite, got: " + v);
            }
        }
        // Validate candidates
        if (candidates == null || candidates.length == 0) {
            throw new IllegalArgumentException("candidates must be non‑empty");
        }
        for (int c : candidates) {
            if (c < 0 || c >= fitness.length) {
                throw new IllegalArgumentException(
                    "candidate index out of bounds: " + c + " (fitness length " + fitness.length + ")");
            }
        }
        // Find best
        int bestIdx = candidates[0];
        double bestFit = fitness[bestIdx];
        for (int i = 1; i < candidates.length; i++) {
            int idx = candidates[i];
            double fit = fitness[idx];
            if (fit > bestFit || (fit == bestFit && idx < bestIdx)) {
                bestFit = fit;
                bestIdx = idx;
            }
        }
        return bestIdx;
    }
}