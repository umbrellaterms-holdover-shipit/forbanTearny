package capabilities;

/**
 * InstrumentGenomeTransitions provides a static method to compute
 * consecutive unsigned-byte pair counts after quantization.
 * 
 * <p>Quantization: floor(unsigned * bins / 256) for each byte.
 * bins must be in [1, 256].
 * 
 * <p>No input mutation; returns a fresh long[bins][bins] matrix.
 */
public final class InstrumentGenomeTransitions {

    // Private constructor to prevent instantiation (utility class)
    private InstrumentGenomeTransitions() {}

    /**
     * Counts consecutive unsigned-byte pairs after quantization.
     *
     * @param x    input byte array (interpreted as unsigned values 0..255)
     * @param bins number of quantization bins, 1..256
     * @return long[bins][bins] matrix where result[q1][q2] is the count
     *         of pairs whose quantized values are (q1, q2)
     * @throws NullPointerException     if x is null
     * @throws IllegalArgumentException if bins is not in [1, 256]
     */
    public static long[][] counts(byte[] x, int bins) {
        // Validate input bounds as documented
        if (bins < 1 || bins > 256) {
            throw new IllegalArgumentException("bins must be in [1, 256], got " + bins);
        }
        if (x == null) {
            throw new NullPointerException("x must not be null");
        }

        long[][] result = new long[bins][bins];

        // Iterate over consecutive pairs
        for (int i = 0; i < x.length - 1; i++) {
            int u1 = x[i] & 0xFF;          // unsigned value of first byte
            int u2 = x[i + 1] & 0xFF;      // unsigned value of second byte

            // Quantize: floor(u * bins / 256)
            int q1 = u1 * bins / 256;
            int q2 = u2 * bins / 256;

            result[q1][q2]++;
        }

        return result;
    }
}