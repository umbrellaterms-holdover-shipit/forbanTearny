package capabilities;

/**
 * Symmetric normalized zero-padded bit distance matrix for germarium genomes.
 * <p>
 * For each pair of genomes (byte arrays), compute the Hamming distance after
 * zero-padding to the longer array's length, then normalize by the total bits
 * compared (max length * 8).  The matrix is symmetric with zero diagonal.
 * </p>
 * <h2>Input bounds</h2>
 * <ul>
 *   <li>Number of genomes ≤ 128</li>
 *   <li>Total aggregate byte length ≤ 16 MiB (16 * 1024 * 1024)</li>
 * </ul>
 * @implNote Uses Integer.bitCount for fast popcount on XOR differences.
 *           No input mutation.  Normalization uses double division.
 */
public final class InstrumentGenomeMatrix {

    private static final int MAX_GENOMES = 128;
    private static final long MAX_AGGREGATE_BYTES = 16L * 1024 * 1024; // 16 MiB

    private InstrumentGenomeMatrix() {
        // utility class
    }

    /**
     * Compute the distance matrix.
     * @param x array of genome byte arrays (non‑null elements, non‑null array)
     * @return symmetric n×n matrix of normalized zero‑padded bit distances
     * @throws IllegalArgumentException if input is null, contains null,
     *         exceeds genome count or aggregate size limit
     */
    public static double[][] distances(byte[][] x) {
        // ---------- input validation ----------
        if (x == null) {
            throw new IllegalArgumentException("Input array must not be null");
        }
        int n = x.length;
        if (n > MAX_GENOMES) {
            throw new IllegalArgumentException("Number of genomes exceeds " + MAX_GENOMES
                    + ": " + n);
        }
        // Check for null elements and compute aggregate size in one pass.
        long totalBytes = 0;
        for (byte[] genome : x) {
            if (genome == null) {
                throw new IllegalArgumentException("Genome array must not be null");
            }
            totalBytes += genome.length;
            if (totalBytes > MAX_AGGREGATE_BYTES) {
                throw new IllegalArgumentException("Total aggregate byte size exceeds "
                        + MAX_AGGREGATE_BYTES + " bytes");
            }
        }

        // ---------- allocate result ----------
        double[][] matrix = new double[n][n];

        // ---------- compute pairwise distances ----------
        for (int i = 0; i < n; i++) {
            // diagonal already 0.0
            for (int j = i + 1; j < n; j++) {
                double d = zeroPaddedBitDistance(x[i], x[j]);
                matrix[i][j] = d;
                matrix[j][i] = d;
            }
        }
        return matrix;
    }

    /**
     * Compute normalized zero‑padded bit distance between two genomes.
     * <p>
     * The arrays are zero‑padded to the length of the longer array.
     * Distance = (number of differing bits) / (maxLen * 8).
     * </p>
     */
    private static double zeroPaddedBitDistance(byte[] a, byte[] b) {
        int lenA = a.length;
        int lenB = b.length;
        int maxLen = Math.max(lenA, lenB);
        if (maxLen == 0) {
            // both empty – no bits to compare, distance is 0
            return 0.0;
        }

        int diffBits = 0;
        for (int pos = 0; pos < maxLen; pos++) {
            byte va = (pos < lenA) ? a[pos] : 0;
            byte vb = (pos < lenB) ? b[pos] : 0;
            int xor = (va ^ vb) & 0xFF;   // unsigned byte
            diffBits += Integer.bitCount(xor);
        }

        int totalBits = maxLen * 8;
        return (double) diffBits / totalBits;
    }
}
