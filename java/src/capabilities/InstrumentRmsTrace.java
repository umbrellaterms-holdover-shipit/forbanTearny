package capabilities;

/**
 * Compute RMS envelope of a signal using fixed-size windows with a hop step.
 * Output array length is capped at 1,048,576 to avoid unbounded memory use.
 * All input parameters must be positive; the input array is never modified.
 */
public final class InstrumentRmsTrace {
    private InstrumentRmsTrace() {
        // utility class, no instantiation
    }

    /**
     * Compute RMS for each complete window of the given length, starting at
     * indices 0, hop, 2*hop, ... until no full window fits.

     * @param x      input signal (must contain only finite values)
     * @param window window length (positive)
     * @param hop    step between successive window starts (positive)
     * @return array of RMS values, length = min(1_048_576, number of complete windows)
     * @throws IllegalArgumentException if window or hop is not positive
     */
    public static double[] trace(double[] x, int window, int hop) {
        if (window <= 0 || hop <= 0) {
            throw new IllegalArgumentException("window and hop must be positive");
        }
        int n = x.length;
        // No complete window possible
        if (n < window) {
            return new double[0];
        }
        // Maximum number of complete windows (int safe because n - window >= 0)
        int count = (n - window) / hop + 1;
        // Hard cap on output size
        final int MAX_OUT = 1_048_576;
        if (count > MAX_OUT) {
            count = MAX_OUT;
        }
        double[] result = new double[count];
        // For each window, compute RMS via direct summation
        for (int i = 0; i < count; i++) {
            int start = i * hop;
            // start + window - 1 <= n - 1 by construction of count
            double sum = 0.0;
            for (int j = 0; j < window; j++) {
                double v = x[start + j];
                sum += v * v;
            }
            result[i] = Math.sqrt(sum / window);
        }
        return result;
    }
}