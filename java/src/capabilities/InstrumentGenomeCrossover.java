package capabilities;

/**
 * Germarium two-parent crossover: prefix from parent a, suffix from parent b,
 * output length = max(a.length, b.length), missing bytes zeroed.
 */
public final class InstrumentGenomeCrossover {

    private InstrumentGenomeCrossover() {
        // utility class
    }

    /**
     * Perform one-point crossover between two byte arrays.
     *
     * @param a     first parent genome (prefix source)
     * @param b     second parent genome (suffix source)
     * @param split index at which to switch from a prefix to b suffix;
     *              must be in [0, max(a.length, b.length)] (caller's responsibility)
     * @return byte array of length max(a.length, b.length);
     *         out[0..split-1] = a[0..split-1] (or zero if a shorter),
     *         out[split..]    = b[split..]    (or zero if b shorter)
     */
    public static byte[] cross(byte[] a, byte[] b, int split) {
        int outLen = Math.max(a.length, b.length);
        byte[] out = new byte[outLen];
        for (int i = 0; i < outLen; i++) {
            if (i < split) {
                out[i] = (i < a.length) ? a[i] : 0;
            } else {
                out[i] = (i < b.length) ? b[i] : 0;
            }
        }
        return out;
    }
}
