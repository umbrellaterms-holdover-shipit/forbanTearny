package capabilities;

/**
 * Public final class providing a static method to find the lag with highest
 * Pearson correlation between paired subsequences of an array.
 * 
 * <p>Design: For each lag L in [min, max], compute correlation between
 * x[0..n-L-1] and x[L..n-1]. Skip lags where either subsequence has zero
 * variance. Ties within 1e-12 favor the smaller lag. Return -1 if no valid
 * lag found.
 */
public final class SoundPeriod {
    private SoundPeriod() {
        // Utility class, no instantiation.
    }

    /**
     * Returns the lag {@code L} in {@code [min, max]} that maximizes the
     * Pearson correlation between the paired subsequences of {@code x} with
     * that shift. Ties (difference &le; 1e-12) are resolved in favour of the
     * smaller lag.
     *
     * @param x   input array; length &le; 4096, all elements finite
     * @param min minimum lag (&ge; 1)
     * @param max maximum lag ({@code < x.length})
     * @return the best lag, or -1 if no lag yields a valid correlation
     * @throws IllegalArgumentException if any precondition is violated
     */
    public static int strongestLag(double[] x, int min, int max) {
        // --- input validation ---
        if (x == null) throw new IllegalArgumentException("x must not be null");
        if (min < 1) throw new IllegalArgumentException("min must be >= 1");
        if (max < min) throw new IllegalArgumentException("max must be >= min");
        if (max >= x.length) throw new IllegalArgumentException("max must be < x.length");
        if (x.length > 4096) throw new IllegalArgumentException("x length must be <= 4096");
        for (double v : x) {
            if (!Double.isFinite(v)) throw new IllegalArgumentException("All elements must be finite");
        }

        int n = x.length;
        double bestCorr = -Double.MAX_VALUE;
        int bestLag = -1;

        // --- evaluate each lag ---
        for (int L = min; L <= max; L++) {
            int m = n - L;               // length of the two subsequences
            if (m < 2) continue;         // need at least 2 points for a meaningful variance

            // compute sums for Pearson correlation
            double sumX = 0, sumY = 0, sumXX = 0, sumYY = 0, sumXY = 0;
            for (int i = 0; i < m; i++) {
                double a = x[i];
                double b = x[i + L];
                sumX += a;
                sumY += b;
                sumXX += a * a;
                sumYY += b * b;
                sumXY += a * b;
            }

            double denomX = m * sumXX - sumX * sumX;
            double denomY = m * sumYY - sumY * sumY;

            // skip if either subsequence is constant (denominator zero or negative)
            if (denomX <= 0.0 || denomY <= 0.0) continue;

            double r = (m * sumXY - sumX * sumY) / Math.sqrt(denomX * denomY);

            // update best lag with tie‑break favouring smaller lag
            if (r > bestCorr + 1e-12) {
                bestCorr = r;
                bestLag = L;
            } else if (Math.abs(r - bestCorr) <= 1e-12 && L < bestLag) {
                bestLag = L;
            }
        }

        return bestLag;
    }
}