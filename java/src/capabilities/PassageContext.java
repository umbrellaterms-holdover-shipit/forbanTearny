package capabilities;

import java.util.Objects;

/**
 * Provides static method to expand a half-open UTF-16 range by at most
 * a given number of Unicode code points on each side, never splitting
 * surrogate pairs.
 */
public final class PassageContext {
    private PassageContext() { /* utility class */ }

    /**
     * Expands the half-open range {@code [from, to)} by at most {@code radius}
     * Unicode code points on each side. The resulting range is guaranteed not
     * to split surrogate pairs.
     *
     * @param text   the string containing the range (non-null)
     * @param from   start index of the range (inclusive)
     * @param to     end index of the range (exclusive)
     * @param radius maximum number of code points to expand on either side
     * @return an int array of length 2: {@code [start, end]} of the expanded range
     * @throws NullPointerException      if text is null
     * @throws StringIndexOutOfBoundsException if from, to are not within bounds
     * @throws IllegalArgumentException  if radius is negative
     */
    public static int[] expand(String text, int from, int to, int radius) {
        // Validate inputs
        Objects.requireNonNull(text, "text must not be null");
        if (from < 0 || from > to || to > text.length()) {
            throw new StringIndexOutOfBoundsException(
                "Invalid range: from=" + from + ", to=" + to + ", length=" + text.length());
        }
        if (radius < 0) {
            throw new IllegalArgumentException("radius must be non-negative: " + radius);
        }

        // Compute new start index by expanding left up to radius code points
        int codePointsBeforeFrom = text.codePointCount(0, from);
        int startCodePointOffset = Math.max(0, codePointsBeforeFrom - radius);
        int start = text.offsetByCodePoints(0, startCodePointOffset);

        // Compute new end index by expanding right up to radius code points
        int totalCodePoints = text.codePointCount(0, text.length());
        int codePointsBeforeTo = text.codePointCount(0, to);
        int codePointsAfterTo = totalCodePoints - codePointsBeforeTo;
        int endCodePointOffset = Math.min(radius, codePointsAfterTo);
        int end = text.offsetByCodePoints(to, endCodePointOffset);

        // Ensure start is not inside a surrogate pair.
        // If start points to a low surrogate preceded by a high surrogate,
        // move it to the next code point boundary (reducing left expansion).
        if (start > 0 && start < text.length()
                && Character.isLowSurrogate(text.charAt(start))
                && Character.isHighSurrogate(text.charAt(start - 1))) {
            start = text.offsetByCodePoints(start, 1);
        }

        // Ensure end is not inside a surrogate pair.
        // If end points to a low surrogate preceded by a high surrogate,
        // move it left to the high surrogate (reducing right expansion).
        if (end > 0 && end < text.length()
                && Character.isLowSurrogate(text.charAt(end))
                && Character.isHighSurrogate(text.charAt(end - 1))) {
            end = end - 1;
        }

        // Final sanity: start should not exceed end (could happen with degenerate inputs)
        // but we trust the caller provides a valid range.
        return new int[]{start, end};
    }
}
