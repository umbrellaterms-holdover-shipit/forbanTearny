package tests;

import capabilities.AnchoredPassage;
import capabilities.NativeQuoteAnchors;
import java.util.List;

/**
 * Standalone test fixture for AnchoredPassage.
 * Tests: unique, missing, ambiguous, context, content change detection,
 * repeated/multiline source, and revision mismatch.
 */
public final class AnchoredPassageTest {
    public static void main(String[] args) {
        // --- Unique match ---
        String sourceId = "doc1";
        String sourceText = "The quick brown fox jumps over the lazy dog.";
        String quote = "brown fox";
        AnchoredPassage ap = AnchoredPassage.fromQuote(sourceId, sourceText, quote);
        assert ap.isUnique() : "Expected unique match";
        assert !ap.isMissing() : "Expected not missing";
        assert !ap.isAmbiguous() : "Expected not ambiguous";
        assert ap.sourceId().equals(sourceId) : "sourceId mismatch";
        assert ap.quote().equals(quote) : "quote mismatch";
        assert ap.matchedText().equals(quote) : "matchedText mismatch";
        assert ap.startOffset() == 10 : "Expected startOffset 10, got " + ap.startOffset();
        assert ap.endOffset() == 19 : "Expected endOffset 19, got " + ap.endOffset();
        assert ap.startLine() == 1 : "Expected startLine 1, got " + ap.startLine();
        assert ap.endLine() == 1 : "Expected endLine 1, got " + ap.endLine();
        assert ap.sourceTextDigest() != null : "digest must not be null";
        System.out.println("PASS: unique match");

        // --- Missing match ---
        AnchoredPassage missing = AnchoredPassage.fromQuote(sourceId, sourceText, "nonexistent");
        assert missing.isMissing() : "Expected missing";
        assert !missing.isUnique() : "Expected not unique";
        assert !missing.isAmbiguous() : "Expected not ambiguous";
        assert missing.matchedText() == null : "matchedText should be null for missing";
        try {
            missing.startOffset();
            throw new AssertionError("Expected IllegalStateException for missing.startOffset()");
        } catch (IllegalStateException e) {
            // expected
        }
        try {
            missing.context(0, 0);
            throw new AssertionError("Expected IllegalStateException for missing.context()");
        } catch (IllegalStateException e) {
            // expected
        }
        System.out.println("PASS: missing match");

        // --- Ambiguous match (multiple occurrences) ---
        String repeatedText = "apple banana apple cherry apple";
        String repeatedQuote = "apple";
        AnchoredPassage ambig = AnchoredPassage.fromQuote(sourceId, repeatedText, repeatedQuote);
        assert ambig.isAmbiguous() : "Expected ambiguous";
        assert !ambig.isMissing() : "Expected not missing";
        assert !ambig.isUnique() : "Expected not unique";
        assert ambig.allMatches().size() == 3 : "Expected 3 matches, got " + ambig.allMatches().size();
        // First match selected
        assert ambig.startOffset() == 0 : "Expected first match startOffset 0, got " + ambig.startOffset();
        assert ambig.matchedText().equals("apple") : "matchedText mismatch";
        System.out.println("PASS: ambiguous match");

        // --- Explicit missing factory ---
        AnchoredPassage explicitMissing = AnchoredPassage.missing(sourceId, sourceText, "ghost");
        assert explicitMissing.isMissing() : "Expected missing from factory";
        assert explicitMissing.sourceId().equals(sourceId) : "sourceId mismatch";
        assert explicitMissing.quote().equals("ghost") : "quote mismatch";
        System.out.println("PASS: explicit missing factory");

        // --- Explicit ambiguous factory ---
        List<NativeQuoteAnchors.QuoteMatch> matches = List.of(
            new NativeQuoteAnchors.QuoteMatch(0, 5, 1, 1, "apple"),
            new NativeQuoteAnchors.QuoteMatch(12, 17, 1, 1, "apple")
        );
        AnchoredPassage explicitAmbiguous = AnchoredPassage.ambiguous(sourceId, repeatedText, "apple", matches);
        assert explicitAmbiguous.isAmbiguous() : "Expected ambiguous from factory";
        assert explicitAmbiguous.allMatches().size() == 2 : "Expected 2 matches";
        System.out.println("PASS: explicit ambiguous factory");

        // --- Context ---
        String multilineText = "line one\nline two\nline three\nline four\nline five";
        AnchoredPassage ctxAp = AnchoredPassage.fromQuote(sourceId, multilineText, "line three");
        NativeQuoteAnchors.ContextWindow ctx = ctxAp.context(1, 1);
        assert ctx.beforeContext().contains("line two") : "beforeContext should contain line two";
        assert ctx.matchLine().contains("line three") : "matchLine should contain line three";
        assert ctx.afterContext().contains("line four") : "afterContext should contain line four";
        assert ctx.truncatedBefore() : "Expected truncatedBefore (line one exists before context)";
        assert ctx.truncatedAfter() : "Expected truncatedAfter (line five exists after context)";
        System.out.println("PASS: context");

        // --- Content change detection ---
        String original = "original content";
        String modified = "modified content";
        AnchoredPassage changeAp = AnchoredPassage.fromQuote(sourceId, original, "original");
        assert !changeAp.contentChanged(changeAp.sourceTextDigest()) : "Should not detect change with same digest";
        assert changeAp.contentChangedFromText(modified) : "Should detect change with different text";
        assert !changeAp.contentChangedFromText(original) : "Should not detect change with same text";
        System.out.println("PASS: content change detection");

        // --- Multiline source with repeated quote ---
        String multiRepeat = "first\nsecond\nfirst\nthird\nfirst";
        AnchoredPassage multiAp = AnchoredPassage.fromQuote(sourceId, multiRepeat, "first");
        assert multiAp.isAmbiguous() : "Expected ambiguous for repeated multiline";
        assert multiAp.allMatches().size() == 3 : "Expected 3 matches, got " + multiAp.allMatches().size();
        // Check offsets: first at 0-5, second after "first\nsecond\n" = 13-18, third after "first\nsecond\nfirst\nthird\n" = 25-30
        assert multiAp.allMatches().get(0).startOffset() == 0 : "First match offset 0";
        assert multiAp.allMatches().get(1).startOffset() == 13 : "Second match offset 13, got " + multiAp.allMatches().get(1).startOffset();
        assert multiAp.allMatches().get(2).startOffset() == 25 : "Third match offset 25, got " + multiAp.allMatches().get(2).startOffset();
        System.out.println("PASS: multiline repeated quote");

        // --- Revision mismatch (contentChanged) ---
        String revOriginal = "version one text";
        String revModified = "version two text";
        AnchoredPassage revAp = AnchoredPassage.fromQuote(sourceId, revOriginal, "version");
        assert revAp.contentChangedFromText(revModified) : "Should detect revision change";
        assert !revAp.contentChangedFromText(revOriginal) : "Should not detect change with same text";
        System.out.println("PASS: revision mismatch");

        // --- Equality ---
        AnchoredPassage ap1 = AnchoredPassage.fromQuote(sourceId, sourceText, quote);
        AnchoredPassage ap2 = AnchoredPassage.fromQuote(sourceId, sourceText, quote);
        assert ap1.equals(ap2) : "Equal passages should be equal";
        assert ap1.hashCode() == ap2.hashCode() : "Hash codes should match";
        System.out.println("PASS: equality");

        // --- toString ---
        String str = ap1.toString();
        assert str.contains("unique") : "toString should contain 'unique'";
        assert str.contains(sourceId) : "toString should contain sourceId";
        assert str.contains(quote) : "toString should contain quote";
        System.out.println("PASS: toString");

        System.out.println("ALL TESTS PASSED");
    }
}
