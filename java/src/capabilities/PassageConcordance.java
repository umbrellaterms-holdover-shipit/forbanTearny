package capabilities;

import java.util.ArrayList;

/**
 * Finds exact case-sensitive overlapping matches of a literal string within a text,
 * returning match positions with context windows.
 *
 * <p>Design notes:
 * <ul>
 *   <li>Overlapping matches are found by advancing the search start by one UTF-16
 *       code unit after each match, rather than skipping past the match.</li>
 *   <li>Context window boundaries are computed with {@code long} arithmetic to avoid
 *       integer overflow when {@code radius} is extreme.</li>
 *   <li>All numeric inputs are validated where the specification requires finite
 *       ranges ({@code limit} 0..65536, {@code literal} non-empty).</li>
 * </ul>
 */
public final class PassageConcordance {
    private PassageConcordance() {
        // prevent instantiation
    }

    /**
     * Finds occurrences of {@code literal} in {@code text} with context windows.
     *
     * @param text    the text to search (may be null or empty)
     * @param literal the non-empty string to find (case-sensitive)
     * @param radius  the number of UTF-16 units of context on each side of a match;
     *                context window is clamped to text boundaries
     * @param limit   maximum number of matches to return (0..65536); 0 returns empty array
     * @return array of rows {@code [matchStart, matchEnd, contextStart, contextEnd]},
     *         or empty array if no matches or limit is 0
     * @throws IllegalArgumentException if {@code literal} is null or empty,
     *                                  or {@code limit} is outside [0, 65536]
     */
    public static int[][] find(String text, String literal, int radius, int limit) {
        // --- input validation ---
        if (literal == null || literal.isEmpty()) {
            throw new IllegalArgumentException("literal must be non-empty");
        }
        if (limit < 0 || limit > 65536) {
            throw new IllegalArgumentException("limit must be between 0 and 65536 inclusive");
        }
        if (text == null) {
            return new int[0][0];
        }
        if (limit == 0) {
            return new int[0][0];
        }

        final int textLen = text.length();
        final int literalLen = literal.length();

        // Quick rejection: literal longer than text can never match
        if (literalLen > textLen) {
            return new int[0][0];
        }

        final ArrayList<int[]> matches = new ArrayList<>();
        int searchFrom = 0; // next start index for indexOf

        // Loop: find overlapping matches by advancing only one code unit each time
        while (matches.size() < limit) {
            final int matchStart = text.indexOf(literal, searchFrom);
            if (matchStart == -1) {
                break; // no more occurrences
            }

            final int matchEnd = matchStart + literalLen;

            // Context window: use long arithmetic to avoid overflow on extreme radius
            final int contextStart = (int) Math.max(0L, (long) matchStart - radius);
            final int contextEnd   = (int) Math.min((long) textLen, (long) matchEnd + radius);

            matches.add(new int[] { matchStart, matchEnd, contextStart, contextEnd });

            // Advance by one UTF-16 code unit to allow overlapping matches
            searchFrom = matchStart + 1;
            if (searchFrom >= textLen) {
                break; // no further positions possible
            }
        }

        return matches.toArray(new int[0][]);
    }
}
