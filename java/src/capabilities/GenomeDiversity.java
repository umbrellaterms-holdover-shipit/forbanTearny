package capabilities;

/**
 * Germarium: Genome diversity calculations.
 * 
 * Provides static method to compute mean normalized zero-padded bit distances
 * between genomes represented as byte arrays.
 * 
 * Constraints:
 * - Population capped at 128 genomes
 * - Total input size capped at 16 MiB
 * - Input arrays are not modified
 * 
 * Design: pairwise symmetric computation to avoid redundant work;
 * bit distance uses Integer.bitCount after masking to unsigned byte
 * to handle Java's signed byte promotion correctly.
 */
public final class GenomeDiversity {
    
    private GenomeDiversity() {
        // Prevent instantiation
    }
    
    /**
     * Compute mean normalized zero-padded bit distance for each genome to all others.
     * 
     * For each genome, computes the average Hamming distance (at the bit level)
     * to all other genomes, after zero-padding to the maximum length, normalized
     * by the number of bits compared (maxLen * 8).
     * 
     * @param genomes array of genomes, each a byte array
     * @return array of mean distances, one per genome
     * @throws IllegalArgumentException if genomes is null, any genome is null,
     *         population exceeds 128, or total input exceeds 16 MiB
     */
    public static double[] meanDistances(byte[][] genomes) {
        // Validate input
        if (genomes == null) {
            throw new IllegalArgumentException("genomes must not be null");
        }
        
        int n = genomes.length;
        if (n > 128) {
            throw new IllegalArgumentException("population exceeds 128");
        }
        
        // Check for null genomes and compute total size
        long totalSize = 0;
        for (int i = 0; i < n; i++) {
            if (genomes[i] == null) {
                throw new IllegalArgumentException("genome at index " + i + " is null");
            }
            totalSize += genomes[i].length;
        }
        
        if (totalSize > 16 * 1024 * 1024) {
            throw new IllegalArgumentException("total input exceeds 16 MiB");
        }
        
        // Handle edge cases
        if (n == 0) {
            return new double[0];
        }
        if (n == 1) {
            return new double[]{0.0};
        }
        
        // Precompute lengths for efficiency
        int[] lengths = new int[n];
        for (int i = 0; i < n; i++) {
            lengths[i] = genomes[i].length;
        }
        
        double[] result = new double[n];
        
        // Compute pairwise distances (symmetric, compute once for each pair)
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                double dist = bitDistance(genomes[i], genomes[j], lengths[i], lengths[j]);
                result[i] += dist;
                result[j] += dist;
            }
        }
        
        // Divide by (n-1) to get mean
        double inv = 1.0 / (n - 1);
        for (int i = 0; i < n; i++) {
            result[i] *= inv;
        }
        
        return result;
    }
    
    /**
     * Compute normalized zero-padded bit distance between two genomes.
     * 
     * Shorter genome is implicitly zero-padded to the length of the longer.
     * Result is number of differing bits divided by total bits compared,
     * giving a value in [0, 1].
     * 
     * @param a first genome
     * @param b second genome
     * @param lenA length of a
     * @param lenB length of b
     * @return normalized bit distance in [0, 1]
     */
    private static double bitDistance(byte[] a, byte[] b, int lenA, int lenB) {
        int maxLen = Math.max(lenA, lenB);
        if (maxLen == 0) {
            return 0.0;
        }
        
        int diffBits = 0;
        for (int i = 0; i < maxLen; i++) {
            byte ba = i < lenA ? a[i] : 0;
            byte bb = i < lenB ? b[i] : 0;
            // XOR bytes, mask to unsigned (0-255) to avoid sign extension
            // affecting Integer.bitCount
            diffBits += Integer.bitCount((ba ^ bb) & 0xFF);
        }
        
        return (double) diffBits / (maxLen * 8.0);
    }
}
