package capabilities;

/**
 * Utility class for finding maximal equal-byte spans in a byte array.
 * <p>
 * This class provides a single static method {@link #runs(byte[])} that
 * returns an array of runs, each represented as [startInclusive, endExclusive, unsignedByte].
 * The input is capped at 1 MiB (1,048,576 bytes); any excess bytes are ignored.
 * </p>
 */
public final class GenomeRuns {

    private GenomeRuns() {
        // Prevent instantiation
    }

    /**
     * Returns maximal equal-byte spans in order.
     *
     * @param x the input byte array (may be empty, must not be null)
     * @return an array of runs, each row [startInclusive, endExclusive, unsignedByte];
     *         empty input yields an empty array
     * @throws NullPointerException if x is null
     */
    public static int[][] runs(byte[] x) {
        // Validate input: null check
        if (x == null) {
            throw new NullPointerException("Input byte array must not be null");
        }

        // Cap input at 1 MiB (1,048,576 bytes)
        final int maxLength = 1 << 20; // 1 MiB
        int len = x.length;
        if (len > maxLength) {
            len = maxLength;
        }

        // Handle empty input
        if (len == 0) {
            return new int[0][];
        }

        // First pass: count runs to allocate exact array size
        // Two-pass approach avoids dynamic resizing and is efficient for up to 1 MiB.
        int runCount = 1; // at least one run
        for (int i = 1; i < len; i++) {
            if (x[i] != x[i - 1]) {
                runCount++;
            }
        }

        // Allocate result array
        int[][] result = new int[runCount][3];

        // Second pass: fill runs
        int runIndex = 0;
        int start = 0;
        byte currentByte = x[0];
        for (int i = 1; i <= len; i++) {
            // Check if we reached end of array or byte changed
            if (i == len || x[i] != currentByte) {
                // Output run [start, i, unsignedByte]
                result[runIndex][0] = start;
                result[runIndex][1] = i;
                result[runIndex][2] = currentByte & 0xFF; // unsigned value
                runIndex++;
                if (i < len) {
                    // Start new run
                    start = i;
                    currentByte = x[i];
                }
            }
        }

        return result;
    }
}
