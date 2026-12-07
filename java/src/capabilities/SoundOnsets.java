package capabilities;

/**
 * Sound onset detection using RMS energy increase over non-overlapping windows.
 * <p>
 * Computes RMS for each complete window of length {@code window}, then detects
 * onsets where the RMS increase from the previous window is at least {@code threshold}
 * and the start index is at least {@code minGap} away from the last accepted onset.
 * The first window is compared against an initial previous RMS of 0.0.
 * Only complete windows are processed; trailing partial samples are ignored.
 * </p>
 */
public final class SoundOnsets {

    /**
     * Detect onset indices in the given signal.
     *
     * @param x         the input signal samples, must be non-null and all finite
     * @param window    positive window length (number of samples per RMS block)
     * @param threshold positive minimum energy increase to trigger an onset
     * @param minGap    non-negative minimum gap (in sample index) between accepted onsets
     * @return array of onset indices (window start positions), in increasing order
     * @throws NullPointerException     if {@code x} is null
     * @throws IllegalArgumentException if any sample is NaN or infinite, or if
     *                                  {@code window <= 0}, {@code threshold <= 0}, or {@code minGap < 0}
     */
    public static int[] detect(double[] x, int window, double threshold, int minGap) {
        // Validate inputs
        if (x == null) {
            throw new NullPointerException("x must not be null");
        }
        if (window <= 0) {
            throw new IllegalArgumentException("window must be positive, got " + window);
        }
        if (threshold <= 0) {
            throw new IllegalArgumentException("threshold must be positive, got " + threshold);
        }
        if (minGap < 0) {
            throw new IllegalArgumentException("minGap must be non-negative, got " + minGap);
        }
        for (int i = 0; i < x.length; i++) {
            if (!Double.isFinite(x[i])) {
                throw new IllegalArgumentException(
                    "x[" + i + "] is not finite: " + x[i]);
            }
        }

        // Number of complete windows
        int numWindows = x.length / window;
        // Use a list to collect accepted onsets; unknown final size
        java.util.ArrayList<Integer> onsetList = new java.util.ArrayList<>();

        double prevRms = 0.0; // initial preceding window RMS
        int lastAccepted = -window - minGap - 1; // sentinel: guarantee first onset passes gap check

        for (int i = 0; i < numWindows; i++) {
            int start = i * window;

            // Compute RMS of this window
            double sumSq = 0.0;
            for (int j = start; j < start + window; j++) {
                double v = x[j];
                sumSq += v * v;
            }
            double curRms = Math.sqrt(sumSq / window);

            // Onset condition: sufficient energy increase
            if (curRms - prevRms >= threshold) {
                // Gap condition: enough distance from last accepted onset
                if (start - lastAccepted >= minGap) {
                    onsetList.add(start);
                    lastAccepted = start;
                }
            }

            prevRms = curRms;
        }

        // Convert to primitive array
        int[] result = new int[onsetList.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = onsetList.get(i);
        }
        return result;
    }

    // Private constructor to prevent instantiation
    private SoundOnsets() {
        throw new UnsupportedOperationException("Utility class");
    }
}