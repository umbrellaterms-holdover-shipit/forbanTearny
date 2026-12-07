package capabilities;

/**
 * Germarium repeated pattern visualization.
 * Provides a static tiling operation that repeats a source byte array
 * starting from a floorMod-adjusted offset.
 */
public final class InstrumentGenomeTile {

    /**
     * Tiles the source byte array to produce a new array of the specified length.
     * The output is formed by repeating the source array starting at index
     * {@code Math.floorMod(offset, x.length)} and wrapping around as needed.
     *
     * @param x      the source byte array (non-null, non-empty when length > 0)
     * @param offset the starting index in the source, adjusted via floorMod
     * @param length the desired output length (0..1048576)
     * @return a new byte array of the given length, containing repeated bytes from x
     * @throws IllegalArgumentException if length is out of bounds, or if x is empty and length > 0
     * @throws NullPointerException     if x is null
     */
    public static byte[] tile(byte[] x, int offset, int length) {
        // Validate length bounds: 0 to 1048576 inclusive
        if (length < 0 || length > 1048576) {
            throw new IllegalArgumentException("length out of bounds: " + length);
        }
        // Zero length returns empty array immediately
        if (length == 0) {
            return new byte[0];
        }
        // Source must be non-null and non-empty to produce non-empty output
        if (x == null) {
            throw new NullPointerException("source array is null");
        }
        if (x.length == 0) {
            throw new IllegalArgumentException("source array is empty but length > 0");
        }
        // Compute start index using floorMod to handle negative offsets correctly
        int start = Math.floorMod(offset, x.length);
        byte[] result = new byte[length];
        // Fill result by repeating the source array with wrap-around
        for (int i = 0; i < length; i++) {
            result[i] = x[(start + i) % x.length];
        }
        return result;
    }
}