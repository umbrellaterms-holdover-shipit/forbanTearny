package capabilities;

/**
 * Utility to compute beat intervals from strictly increasing onset positions.
 * <p>Design: simple loop, no mutation of input, returns new array of successive
 * positive differences. Empty or singleton input yields empty output.</p>
 */
public final class InstrumentBeatIntervals {

    /**
     * Returns an array of successive strictly positive differences between
     * consecutive onset positions.
     *
     * @param onsets nonnegative strictly increasing positions, not mutated
     * @return int[] of length onsets.length - 1 if length >= 2, else empty array
     */
    public static int[] intervals(int[] onsets) {
        // Guard: empty or single element -> empty result
        if (onsets == null || onsets.length < 2) {
            return new int[0];
        }
        int n = onsets.length;
        int[] diffs = new int[n - 1];
        // Compute differences; invariant: onsets[i+1] > onsets[i] so diff > 0
        for (int i = 0; i < n - 1; i++) {
            diffs[i] = onsets[i + 1] - onsets[i];
        }
        return diffs;
    }
}