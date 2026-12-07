package capabilities;

import java.util.Objects;

/**
 * Circular bit rotation across a byte array in MSB-first (big-endian) order.
 * <p>
 * The array is treated as a single unsigned integer with the most significant
 * bit (MSB) at bit 7 of byte 0.  A left rotation moves bits toward more
 * significant positions; bits that fall off the MSB end reappear at the LSB
 * end.  Negative {@code bits} values produce a right rotation.
 * <p>
 * Design: decompose the rotation into a whole‑byte circular shift followed
 * by an intra‑byte bit shift.  This avoids per‑bit loops and works in O(n)
 * with simple byte operations.
 */
public final class GenomeRotation {

    private GenomeRotation() {
        // utility class – no instances
    }

    /**
     * Circularly rotate the bits of {@code x} left by {@code bits} positions.
     *
     * @param x    the input byte array; not null, may be empty.
     * @param bits number of left‑rotation positions (negative = right).
     * @return a new byte array containing the rotated result.
     * @throws NullPointerException if {@code x} is null.
     */
    public static byte[] rotate(byte[] x, int bits) {
        Objects.requireNonNull(x, "x must not be null");

        final int n = x.length;
        if (n == 0) {
            return new byte[0];               // empty in, empty out
        }

        final int totalBits = n * 8;
        // Normalise shift to [0, totalBits-1] (positive modulo).
        int shift = bits % totalBits;
        if (shift < 0) {
            shift += totalBits;
        }

        if (shift == 0) {
            return x.clone();                 // preserve caller's array
        }

        // Decompose into byte and bit parts.
        final int byteShift = shift / 8;      // whole bytes to shift left
        final int bitShift  = shift % 8;      // remaining bits (0..7)

        // Step 1: circular left shift of whole bytes.
        //   temp[i] = x[(i + byteShift) % n]
        byte[] temp = new byte[n];
        for (int i = 0; i < n; i++) {
            temp[i] = x[(i + byteShift) % n];
        }

        // Step 2: if there is a remaining bit shift, apply it across byte
        // boundaries.  Otherwise temp is already the final result.
        if (bitShift == 0) {
            return temp;
        }

        byte[] result = new byte[n];
        final int rShift = 8 - bitShift;      // complementary right shift
        for (int i = 0; i < n; i++) {
            int hi = (temp[i] & 0xFF) << bitShift;
            int lo = (temp[(i + 1) % n] & 0xFF) >>> rShift;
            result[i] = (byte) (hi | lo);
        }
        return result;
    }
}
