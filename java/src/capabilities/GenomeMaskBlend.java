package capabilities;

import java.util.Objects;

/**
 * Blends two byte arrays under a bitwise mask.
 * <p>
 * The result length is the maximum of the two parent arrays. For indices beyond
 * a parent's length, missing bytes are treated as zero. The mask is cycled
 * repeatedly (nonempty required). For each bit position, if the corresponding
 * mask bit is 1 the result bit is taken from parent {@code a}, otherwise from
 * parent {@code b}.
 * <p>
 * Caller inputs are not modified.
 */
public final class GenomeMaskBlend {

    private GenomeMaskBlend() {
        // utility class
    }

    /**
     * Blends two byte arrays using a cyclic bit mask.
     *
     * @param a    first parent (null treated as empty)
     * @param b    second parent (null treated as empty)
     * @param mask cyclic mask, must be non-null and non-empty
     * @return blended byte array
     * @throws IllegalArgumentException if mask is null or empty
     */
    public static byte[] blend(byte[] a, byte[] b, byte[] mask) {
        // treat null parents as zero-length
        if (a == null) a = new byte[0];
        if (b == null) b = new byte[0];
        if (mask == null || mask.length == 0) {
            throw new IllegalArgumentException("mask must be non-null and non-empty");
        }

        int len = Math.max(a.length, b.length);
        byte[] result = new byte[len];
        int maskLen = mask.length;

        for (int i = 0; i < len; i++) {
            // parent bytes at this index (0 if beyond length)
            int aByte = i < a.length ? (a[i] & 0xFF) : 0;
            int bByte = i < b.length ? (b[i] & 0xFF) : 0;
            int maskByte = mask[i % maskLen] & 0xFF;

            // combine bit by bit
            int resByte = 0;
            for (int bit = 0; bit < 8; bit++) {
                int maskBit = (maskByte >> bit) & 1;
                int srcBit = (maskBit == 1) ? (aByte >> bit) & 1 : (bByte >> bit) & 1;
                resByte |= (srcBit << bit);
            }
            result[i] = (byte) resByte;
        }
        return result;
    }
}
