package capabilities;

import java.util.*;
import java.util.Locale;

/**
 * A comparison model for language tokenization: provides aligned token spans
 * covering the entire input text, distinguishing word, whitespace, punctuation,
 * and other character classes, plus optional sentence spans.
 */
public final class LanguageInspection {

    public enum TokenType {
        WORD, WHITESPACE, PUNCTUATION, OTHER, SENTENCE
    }

    /**
     * An immutable span with type annotation.
     */
    public record TokenSpan(int start, int end, String text, TokenType type) {
        public TokenSpan {
            if (start < 0) throw new IllegalArgumentException("start < 0");
            if (end < start) throw new IllegalArgumentException("end < start");
            Objects.requireNonNull(text);
            if (text.length() != end - start) throw new IllegalArgumentException("text length mismatch");
            Objects.requireNonNull(type);
        }
    }

    /**
     * Returns a list of non-overlapping TokenSpans that partition the entire input,
     * covering every character exactly once. Types are WORD, WHITESPACE, PUNCTUATION,
     * or OTHER for any remaining characters.
     */
    public static List<TokenSpan> tokenize(CharSequence input) {
        String s = input.toString();
        if (s.isEmpty()) return List.of();
        List<NativeLanguage.Span> wordSpans = NativeLanguage.wordTokens(s);
        List<NativeLanguage.Span> spaceSpans = NativeLanguage.whitespaceTokens(s);
        List<NativeLanguage.Span> punctSpans = NativeLanguage.punctuationTokens(s);
        Set<Integer> boundaries = new TreeSet<>();
        boundaries.add(0);
        boundaries.add(s.length());
        for (NativeLanguage.Span sp : wordSpans) { boundaries.add(sp.start()); boundaries.add(sp.end()); }
        for (NativeLanguage.Span sp : spaceSpans) { boundaries.add(sp.start()); boundaries.add(sp.end()); }
        for (NativeLanguage.Span sp : punctSpans) { boundaries.add(sp.start()); boundaries.add(sp.end()); }
        List<TokenSpan> result = new ArrayList<>();
        Iterator<Integer> it = boundaries.iterator();
        int prev = it.next();
        while (it.hasNext()) {
            int curr = it.next();
            if (curr == prev) continue;
            String text = s.substring(prev, curr);
            TokenType type = classify(s, prev, curr, wordSpans, spaceSpans, punctSpans);
            result.add(new TokenSpan(prev, curr, text, type));
            prev = curr;
        }
        return Collections.unmodifiableList(result);
    }

    private static TokenType classify(String s, int start, int end,
            List<NativeLanguage.Span> wordSpans,
            List<NativeLanguage.Span> spaceSpans,
            List<NativeLanguage.Span> punctSpans) {
        for (NativeLanguage.Span sp : wordSpans) {
            if (sp.start() <= start && sp.end() >= end) return TokenType.WORD;
        }
        for (NativeLanguage.Span sp : spaceSpans) {
            if (sp.start() <= start && sp.end() >= end) return TokenType.WHITESPACE;
        }
        for (NativeLanguage.Span sp : punctSpans) {
            if (sp.start() <= start && sp.end() >= end) return TokenType.PUNCTUATION;
        }
        return TokenType.OTHER;
    }

    /**
     * Returns sentence spans using the given locale.
     */
    public static List<TokenSpan> sentenceSpans(CharSequence input, Locale locale) {
        List<NativeLanguage.Span> spans = NativeLanguage.sentenceSpans(input, locale);
        List<TokenSpan> result = new ArrayList<>(spans.size());
        for (NativeLanguage.Span sp : spans) {
            result.add(new TokenSpan(sp.start(), sp.end(), sp.text(), TokenType.SENTENCE));
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Returns sentence spans using the default locale.
     */
    public static List<TokenSpan> sentenceSpans(CharSequence input) {
        return sentenceSpans(input, Locale.getDefault());
    }

    private LanguageInspection() {}
}
