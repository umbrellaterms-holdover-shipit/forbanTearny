package capabilities;

/**
 * Compute RMS (root mean square) magnitude per frequency bin.
 * <p>
 * Given a magnitude spectrum (non‑negative finite values) and a
 * strictly increasing array of bin boundaries in [0, n] (n = magnitude length),
 * returns one RMS value for each half‑open interval [boundaries[i], boundaries[i+1]).
 * <p>
 * Input validation throws IllegalArgumentException if any condition is violated.
 * Input arrays are never mutated.
 */
public final class InstrumentSpectrumBands {

    private InstrumentSpectrumBands() {
        // utility class
    }

    /**
     * Compute RMS per bin.
     *
     * @param magnitude  non‑null, non‑negative finite values
     * @param boundaries non‑null, strictly increasing, length ≥ 2, each ∈ [0, magnitude.length]
     * @return double array of length boundaries.length - 1, each entry is sqrt(mean of squares)
     * @throws IllegalArgumentException if any input condition fails
     */
    public static double[] bands(double[] magnitude, int[] boundaries) {
        // --- null checks ---
        if (magnitude == null) {
            throw new IllegalArgumentException("magnitude array must not be null");
        }
        if (boundaries == null) {
            throw new IllegalArgumentException("boundaries array must not be null");
        }

        final int n = magnitude.length;

        // --- boundaries length ---
        if (boundaries.length < 2) {
            throw new IllegalArgumentException(
                    "boundaries must have at least two elements, got " + boundaries.length);
        }

        // --- check boundaries strictly increasing and inside [0, n] ---
        if (boundaries[0] < 0) {
            throw new IllegalArgumentException(
                    "first boundary " + boundaries[0] + " < 0");
        }
        if (boundaries[boundaries.length - 1] > n) {
            throw new IllegalArgumentException(
                    "last boundary " + boundaries[boundaries.length - 1] + " > n=" + n);
        }
        for (int i = 1; i < boundaries.length; i++) {
            if (boundaries[i] <= boundaries[i - 1]) {
                throw new IllegalArgumentException(
                        "boundaries not strictly increasing at index " + i
                                + ": " + boundaries[i - 1] + " >= " + boundaries[i]);
            }
        }

        // --- check magnitudes are finite and non‑negative ---
        for (int i = 0; i < n; i++) {
            double v = magnitude[i];
            if (!Double.isFinite(v) || v < 0.0) {
                throw new IllegalArgumentException(
                        "magnitude[" + i + "] = " + v + " is not finite and non‑negative");
            }
        }

        // --- compute RMS for each bin ---
        int numBins = boundaries.length - 1;
        double[] result = new double[numBins];

        for (int bin = 0; bin < numBins; bin++) {
            int start = boundaries[bin];
            int end = boundaries[bin + 1];
            int len = end - start; // >=1 because strictly increasing

            double sumSq = 0.0;
            for (int j = start; j < end; j++) {
                double v = magnitude[j];
                sumSq += v * v;
            }
            double meanSq = sumSq / len;
            result[bin] = Math.sqrt(meanSq);
        }

        return result;
    }
}