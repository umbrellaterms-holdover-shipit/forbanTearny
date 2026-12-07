package capabilities;

/**
 * Shannon entropy and information gain for long count arrays.
 * Zero counts are ignored; total zero returns zero; negative counts rejected.
 * All operations are overflow-safe using double arithmetic.
 * Per-class conservation is enforced in gain.
 */
public final class PlayEvidenceEntropy {

    private static final double LOG2 = Math.log(2.0);

    private PlayEvidenceEntropy() { throw new AssertionError("Utility class"); }

    /**
     * Compute Shannon entropy in bits for the given count array.
     * @param counts non-null array of non-negative long counts
     * @return entropy in bits (log2)
     * @throws IllegalArgumentException if any count is negative
     */
    public static double entropy(long[] counts) {
        // Compute total as double to avoid overflow when summing many large longs
        double total = 0.0;
        for (long v : counts) {
            if (v < 0) {
                throw new IllegalArgumentException("Negative count: " + v);
            }
            total += v;
        }
        if (total == 0.0) {
            return 0.0;
        }
        double sum = 0.0;
        for (long v : counts) {
            if (v > 0) {
                double p = v / total;
                // log2(p) = ln(p)/ln(2)
                sum += p * (Math.log(p) / LOG2);
            }
        }
        // Entropy is -sum(p_i log2 p_i)
        return -sum;
    }

    /**
     * Compute information gain: parent entropy minus weighted average child entropy.
     * Requires exact per-class conservation: for each index i,
     * sum over partitions of partitions[j][i] equals parent[i].
     * @param parent count array for parent distribution
     * @param partitions array of child count arrays (each same length as parent)
     * @return information gain in bits
     * @throws IllegalArgumentException if any count is negative,
     *         if child array lengths differ from parent, or if conservation fails
     */
    public static double gain(long[] parent, long[][] partitions) {
        // Validate and compute parent total (double for overflow safety)
        double parentTotal = 0.0;
        for (long v : parent) {
            if (v < 0) {
                throw new IllegalArgumentException("Negative parent count: " + v);
            }
            parentTotal += v;
        }

        if (partitions == null) {
            throw new IllegalArgumentException("Partitions array is null");
        }

        // Validate children arrays and check per-class conservation
        // Use long sums for exact equality check
        long[] conservation = new long[parent.length];
        for (int j = 0; j < partitions.length; j++) {
            long[] child = partitions[j];
            if (child == null) {
                throw new IllegalArgumentException("Child array at index " + j + " is null");
            }
            if (child.length != parent.length) {
                throw new IllegalArgumentException(
                    "Child array length " + child.length + " != parent length " + parent.length);
            }
            for (int i = 0; i < parent.length; i++) {
                long v = child[i];
                if (v < 0) {
                    throw new IllegalArgumentException("Negative child count: " + v);
                }
                conservation[i] += v; // may overflow, but we will compare using long equality
            }
        }

        // Check per-class conservation using long arithmetic.
        // If parent total is zero, conservation must also be all zero (checked by exact equality).
        for (int i = 0; i < parent.length; i++) {
            if (conservation[i] != parent[i]) {
                throw new IllegalArgumentException(
                    "Per-class conservation failed at index " + i +
                    ": sum of child counts " + conservation[i] +
                    " != parent count " + parent[i]);
            }
        }

        // If parent total is zero, all children totals are zero (due to conservation),
        // so all entropies are zero and gain is zero.
        if (parentTotal == 0.0) {
            return 0.0;
        }

        double parentEntropy = entropy(parent);

        double weightedChildEntropy = 0.0;
        for (long[] child : partitions) {
            double childTotal = 0.0;
            for (long v : child) {
                childTotal += v;
            }
            if (childTotal > 0.0) {
                double childEntropy = entropy(child);
                weightedChildEntropy += (childTotal / parentTotal) * childEntropy;
            }
            // childTotal == 0 => entropy(child) = 0, contribution is zero
        }

        return parentEntropy - weightedChildEntropy;
    }
}
