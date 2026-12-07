package capabilities;

/** PlaySensorHistory: windowing of sensor data.
 *  Implements complete chronological overlapping windows with output value capping.
 *  All numeric inputs validated for finiteness; caller inputs preserved. */
public final class PlaySensorHistory {
    private PlaySensorHistory() {}

    /** Compute overlapping windows from the given data array.
     * @param x  input data array, all elements must be finite
     * @param width  positive window length
     * @param hop  positive step between window starts
     * @return 2D array where each row is a window of length {@code width},
     *         in chronological order. Only complete windows are included.
     *         Each output value is clamped to [-1048576, 1048576].
     * @throws IllegalArgumentException if width or hop ≤ 0, or if any element
     *         of x is NaN or infinite */
    public static double[][] windows(double[] x, int width, int hop) {
        if (width <= 0)
            throw new IllegalArgumentException("width must be positive");
        if (hop <= 0)
            throw new IllegalArgumentException("hop must be positive");
        // Validate all elements are finite
        for (double d : x) {
            if (!Double.isFinite(d))
                throw new IllegalArgumentException("Input array contains non-finite value: " + d);
        }

        int n;
        if (x.length < width) {
            n = 0;
        } else {
            n = (x.length - width) / hop + 1;
        }

        double[][] result = new double[n][width];
        final double cap = 1048576.0;
        for (int i = 0; i < n; i++) {
            int start = i * hop;
            for (int j = 0; j < width; j++) {
                double val = x[start + j];
                // Clamp to [-cap, cap]; input is already finite, so Math.min/max work
                result[i][j] = Math.min(Math.max(val, -cap), cap);
            }
        }
        return result;
    }
}