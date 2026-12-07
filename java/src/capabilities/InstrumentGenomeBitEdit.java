package capabilities;

import java.util.HashSet;
import java.util.Set;

public final class InstrumentGenomeBitEdit {
    /**
     * Toggle bits at specified positions (MSB-first) in a copy of the given byte array.
     * Duplicate positions cancel out (even number of toggles = no change).
     * Validates all positions are within [0, totalBits-1] before any modification.
     *
     * @param x         original byte array (not modified)
     * @param positions array of bit positions to toggle (may contain duplicates)
     * @return a new byte array with toggled bits
     * @throws IndexOutOfBoundsException if any position is out of range
     */
    public static byte[] toggle(byte[] x, long[] positions) {
        // Compute total number of bits
        long totalBits = (long) x.length * 8;

        // Validate all positions are in range before any modification
        for (long pos : positions) {
            if (pos < 0 || pos >= totalBits) {
                throw new IndexOutOfBoundsException("Bit position out of range: " + pos);
            }
        }

        // Use a set to track positions that need toggling (odd count)
        // Duplicates cancel: if already present, remove it
        Set<Long> toggles = new HashSet<>();
        for (long pos : positions) {
            if (!toggles.add(pos)) {
                toggles.remove(pos);
            }
        }

        // Clone the original array to preserve it
        byte[] result = x.clone();

        // Apply toggles
        for (long pos : toggles) {
            int byteIndex = (int) (pos / 8);
            int bitIndex = (int) (pos % 8);
            // MSB-first: bit 0 is most significant (0x80)
            int mask = 0x80 >> bitIndex;
            result[byteIndex] ^= (byte) mask;
        }

        return result;
    }
}