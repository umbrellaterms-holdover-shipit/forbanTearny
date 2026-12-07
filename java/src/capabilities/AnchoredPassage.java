package capabilities;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Composes quote anchoring and shared corpus provenance into a usable exact evidence object.
 * Distinguishes missing, ambiguous and unique matches. Provides context and content change detection.
 * No fuzzy substitute or arbitrary duplicate selection.
 */
public final class AnchoredPassage {

    private final String sourceId;
    private final String sourceText;
    private final String sourceTextDigest;
    private final String quote;
    private final List<NativeQuoteAnchors.QuoteMatch> matches;
    private final boolean missing;
    private final boolean ambiguous;
    private final NativeQuoteAnchors.QuoteMatch selectedMatch;

    private AnchoredPassage(String sourceId, String sourceText, String quote,
                            List<NativeQuoteAnchors.QuoteMatch> matches,
                            boolean missing, boolean ambiguous,
                            NativeQuoteAnchors.QuoteMatch selectedMatch) {
        this.sourceId = Objects.requireNonNull(sourceId, "sourceId must not be null");
        this.sourceText = Objects.requireNonNull(sourceText, "sourceText must not be null");
        this.sourceTextDigest = sha256(sourceText);
        this.quote = Objects.requireNonNull(quote, "quote must not be null");
        this.matches = matches;
        this.missing = missing;
        this.ambiguous = ambiguous;
        this.selectedMatch = selectedMatch;
    }

    /**
     * Creates an AnchoredPassage by searching for the exact quote in the source text.
     * Distinguishes missing (no matches), ambiguous (multiple matches), and unique (single match).
     * When ambiguous, the first match is selected but the ambiguous flag is set.
     */
    public static AnchoredPassage fromQuote(String sourceId, String sourceText, String quote) {
        try {
            NativeQuoteAnchors.FindResult result = NativeQuoteAnchors.find(sourceId, sourceText, quote);
            List<NativeQuoteAnchors.QuoteMatch> matches = result.matches();
            if (matches.isEmpty()) {
                return new AnchoredPassage(sourceId, sourceText, quote, matches, true, false, null);
            } else if (matches.size() == 1) {
                return new AnchoredPassage(sourceId, sourceText, quote, matches, false, false, matches.get(0));
            } else {
                // ambiguous: multiple matches, select first but mark ambiguous
                return new AnchoredPassage(sourceId, sourceText, quote, matches, false, true, matches.get(0));
            }
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    /** Creates a missing AnchoredPassage explicitly. */
    public static AnchoredPassage missing(String sourceId, String sourceText, String quote) {
        return new AnchoredPassage(sourceId, sourceText, quote, List.of(), true, false, null);
    }

    /** Creates an ambiguous AnchoredPassage with given matches. */
    public static AnchoredPassage ambiguous(String sourceId, String sourceText, String quote,
                                            List<NativeQuoteAnchors.QuoteMatch> matches) {
        if (matches == null || matches.size() < 2) {
            throw new IllegalArgumentException("Ambiguous requires at least 2 matches");
        }
        return new AnchoredPassage(sourceId, sourceText, quote, matches, false, true, matches.get(0));
    }

    // --- Status queries ---

    public boolean isMissing() { return missing; }
    public boolean isAmbiguous() { return ambiguous; }
    public boolean isUnique() { return !missing && !ambiguous; }

    // --- Accessors ---

    public String sourceId() { return sourceId; }
    public String sourceTextDigest() { return sourceTextDigest; }
    public String quote() { return quote; }
    public String matchedText() {
        if (missing) return null;
        return selectedMatch.matchedText();
    }
    public int startOffset() {
        if (missing) throw new IllegalStateException("No match when missing");
        return selectedMatch.startOffset();
    }
    public int endOffset() {
        if (missing) throw new IllegalStateException("No match when missing");
        return selectedMatch.endOffset();
    }
    public int startLine() {
        if (missing) throw new IllegalStateException("No match when missing");
        return selectedMatch.startLine();
    }
    public int endLine() {
        if (missing) throw new IllegalStateException("No match when missing");
        return selectedMatch.endLine();
    }
    public List<NativeQuoteAnchors.QuoteMatch> allMatches() { return matches; }

    // --- Context ---

    /**
     * Returns context window around the selected match.
     * @param linesBefore number of context lines before the matched span
     * @param linesAfter number of context lines after the matched span
     */
    public NativeQuoteAnchors.ContextWindow context(int linesBefore, int linesAfter) {
        if (missing) {
            throw new IllegalStateException("Cannot get context for missing passage");
        }
        return NativeQuoteAnchors.context(sourceText, selectedMatch.startOffset(),
                                          selectedMatch.endOffset(), linesBefore, linesAfter, ambiguous);
    }

    // --- Change detection ---

    /**
     * Detects if the source text content has changed by comparing digests.
     * @param otherDigest the digest to compare against
     * @return true if digests differ (content changed)
     */
    public boolean contentChanged(String otherDigest) {
        return !sourceTextDigest.equals(otherDigest);
    }

    /**
     * Detects if the source text content has changed by recomputing digest from a new source text.
     * @param newSourceText the new source text to compare against
     * @return true if digests differ (content changed)
     */
    public boolean contentChangedFromText(String newSourceText) {
        return !sourceTextDigest.equals(sha256(newSourceText));
    }

    // --- Equality and hashing ---

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof AnchoredPassage that)) return false;
        return Objects.equals(sourceId, that.sourceId)
            && Objects.equals(sourceTextDigest, that.sourceTextDigest)
            && Objects.equals(quote, that.quote)
            && missing == that.missing
            && ambiguous == that.ambiguous;
    }

    @Override
    public int hashCode() {
        return Objects.hash(sourceId, sourceTextDigest, quote, missing, ambiguous);
    }

    @Override
    public String toString() {
        if (missing) {
            return "AnchoredPassage{missing, sourceId=" + sourceId + ", quote='" + quote + "'}";
        }
        return "AnchoredPassage{" + (ambiguous ? "ambiguous, " : "unique, ")
            + "sourceId=" + sourceId + ", quote='" + quote + "'"
            + ", offsets=[" + startOffset() + "," + endOffset() + "]"
            + ", lines=[" + startLine() + "," + endLine() + "]"
            + "}";
    }

    // --- Internal ---

    private static String sha256(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}
