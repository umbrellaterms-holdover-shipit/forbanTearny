package capabilities;

/**
 * GenomeBitPlanes: eight rows of width counts per bit (row 0 LSB).
 * <p>
 * For each byte in the input array, each set bit increments the count
 * in the row corresponding to that bit position, at the column given by
 * {@code (byte index) % width}.  Width must be in [1, 4096].
 * </p>
 * <p>
 * Design note: simple double loop over bytes and bits; no external
 * dependencies.  Validation throws {@link IllegalArgumentException} for
 * out-of-range width, and lets {@code null} input produce the natural
 * {@link NullPointerException} (caller's responsibility).
 * </p>
 */
public final class GenomeBitPlanes {

    private GenomeBitPlanes() {
        // utility class, no instances
    }

    /**
     * Compute bit-plane counts.
     *
     * @param x     byte array, not null (caller ensures)
     * @param width column count, 1..4096 inclusive
     * @return int[8][width] where result[bit][col] = number of bytes
     *         whose index % width == col and whose bit {@code bit} is set
     * @throws IllegalArgumentException if width is not in [1, 4096]
     */
    public static int[][] planes(byte[] x, int width) {
        if (width < 1 || width > 4096) {
            throw new IllegalArgumentException(
                "width must be between 1 and 4096 inclusive, got " + width);
        }
        // result rows: 0 = LSB, 7 = MSB
        int[][] result = new int[8][width];
        for (int i = 0; i < x.length; i++) {
            int col = i % width;
            byte b = x[i];
            // iterate over the eight bits of this byte
            for (int bit = 0; bit < 8; bit++) {
                if ((b & (1 << bit)) != 0) {
                    result[bit][col]++;
                }
            }
        }
        return result;
    }
}