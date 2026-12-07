package capabilities;

/**
 * Mixes multitrack audio clips into a single output buffer.
 * Each clip is multiplied by its gain and placed at a possibly negative offset.
 * Samples that fall outside the output range [0, length) are discarded.
 * Input arrays are not mutated.
 * <p>
 * Preconditions (not enforced in production but guaranteed by caller):
 * <ul>
 *   <li>{@code clips.length == offsets.length == gains.length} (equal track counts)</li>
 *   <li>All values in clips and gains are finite doubles</li>
 *   <li>{@code 0 <= length <= 1_048_576}</li>
 * </ul>
 */
public final class InstrumentClipMix {

    /** Not instantiable. */
    private InstrumentClipMix() {}

    /**
     * Mixes the given clips into a new double array of the specified length.
     *
     * @param clips  2D array where each row is a clip (sample sequence).
     * @param offsets start position (sample index) for each clip; may be negative.
     * @param gains   gain factor for each clip.
     * @param length  desired output length (0 to 1_048_576 inclusive).
     * @return a new double array of length {@code length} containing the mixed signal.
     */
    public static double[] mix(double[][] clips, int[] offsets, double[] gains, int length) {
        // Output buffer, initially zero.
        double[] out = new double[length];

        // Iterate over tracks.
        int trackCount = clips.length;               // same as offsets.length, gains.length
        for (int t = 0; t < trackCount; t++) {
            double[] clip = clips[t];
            int offset = offsets[t];
            double gain = gains[t];

            // For each sample in the clip, compute output index.
            // Skip entire clip if it's fully outside the output range.
            int clipLen = clip.length;
            int startOut = offset;
            int endOut = offset + clipLen;   // exclusive

            // Compute intersection with [0, length)
            int copyStart = Math.max(0, startOut);
            int copyEnd = Math.min(length, endOut);
            if (copyStart >= copyEnd) {
                continue; // no overlap
            }

            // Corresponding clip indices
            int clipStart = copyStart - offset;
            int clipEnd = copyEnd - offset; // exclusive

            // Accumulate into output
            for (int s = clipStart; s < clipEnd; s++) {
                out[copyStart + (s - clipStart)] += clip[s] * gain;
            }
        }
        return out;
    }
}