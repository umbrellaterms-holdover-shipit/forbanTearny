package capabilities;

/**
 * InstrumentGenomeSample: provides a static sample method to downsample a byte array
 * to a given count using evenly spaced indices (floor(i*(n-1)/(count-1))) with endpoints
 * included for count >= 2. For count == 1 returns first byte; for count == 0 returns empty.
 * Input bounds: count must be non-negative and <= x.length.
 * No input mutation; uses Java 17 standard library only.
 */
public final class InstrumentGenomeSample {

    private InstrumentGenomeSample() {
        // prevent instantiation
    }

    /**
     * Sample byte array x to produce a new byte array of length count.
     * @param x input byte array, not null
     * @param count desired output length, 0 <= count <= x.length
     * @return new byte array of length count with sampled bytes
     * @throws IllegalArgumentException if count < 0 or count > x.length
     */
    public static byte[] sample(byte[] x, int count) {
        // Validate input bounds as documented
        if (count < 0) {
            throw new IllegalArgumentException("count must be non-negative");
        }
        if (count > x.length) {
            throw new IllegalArgumentException("count must not exceed input length");
        }

        // Trivial cases
        if (count == 0) {
            return new byte[0];
        }
        if (count == 1) {
            return new byte[]{x[0]};
        }

        // General case: count >= 2, x.length >= count >= 2
        // Use floor(i * (n-1) / (count-1)) to compute index
        int n = x.length;
        int denom = count - 1;
        // numerator will be i * (n-1), use long to avoid overflow
        byte[] result = new byte[count];
        for (int i = 0; i < count; i++) {
            int index = (int)((long)i * (n - 1) / denom);
            result[i] = x[index];
        }
        return result;
    }
}