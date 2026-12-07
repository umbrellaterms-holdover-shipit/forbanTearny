package capabilities;

/**
 * Utility for finding zero-crossing indices in finite double arrays.
 * <p>
 * A zero crossing at index {@code i} (1 ≤ i ≤ n-1) occurs when the sign
 * of the sample changes from negative to non‑negative, or from positive
 * to non‑positive.  Zero values do not constitute a crossing on their own;
 * the preceding sample must be strictly negative or strictly positive.
 * <p>
 * This class provides a single static method to locate the nearest such
 * crossing within a given index radius, with ties broken toward the lower
 * index.  It is intended for waveform sample snapping in resonance editing.
 */
public final class InstrumentZeroCross {

    private InstrumentZeroCross() {
        // utility class, no instantiation
    }

    /**
     * Find the index of the nearest zero crossing within {@code radius}
     * of {@code index}.
     *
     * @param x      finite double array (no NaN or infinity)
     * @param index  reference index (0 ≤ index < x.length)
     * @param radius maximum allowed distance from index (non‑negative)
     * @return the index of the nearest crossing, or -1 if none found
     */
    public static int nearest(double[] x, int index, int radius) {
        // defensive: null will throw NPE naturally, but we keep explicit for clarity
        if (x == null || radius < 0 || index < 0 || index >= x.length) {
            return -1;
        }

        int bestIndex = -1;
        int bestDist = Integer.MAX_VALUE;

        // Define search window clamped to valid crossing indices [1, x.length-1]
        int low = Math.max(1, index - radius);
        int high = Math.min(x.length - 1, index + radius);

        for (int i = low; i <= high; i++) {
            // Check crossing condition: sign change with strict inequality on the earlier sample
            if ((x[i - 1] < 0 && x[i] >= 0) || (x[i - 1] > 0 && x[i] <= 0)) {
                int dist = Math.abs(i - index);
                // Prefer smaller index when distances are equal
                if (bestIndex == -1 || dist < bestDist || (dist == bestDist && i < bestIndex)) {
                    bestIndex = i;
                    bestDist = dist;
                }
            }
        }
        return bestIndex;
    }
}
