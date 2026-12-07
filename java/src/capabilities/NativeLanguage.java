package capabilities;

import java.text.BreakIterator;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Reusable native Java language primitives: typed immutable spans,
 * word tokens matching NativeCorpus token boundaries, whitespace tokens,
 * punctuation tokens, and locale-selectable BreakIterator sentence spans.
 */
public final class NativeLanguage {
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}\\p{M}]+");
    private static final Pattern SPACE = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern PUNCT = Pattern.compile("\\p{P}+");
    private static final int MAX_LENGTH = 1_000_000;

    /**
     * An immutable span identified by UTF-16 code-unit indices and exact text.
     */
    public record Span(int start, int end, String text) {
        public Span {
            if (start < 0) throw new IllegalArgumentException("start < 0");
            if (end < start) throw new IllegalArgumentException("end < start");
            Objects.requireNonNull(text);
            if (text.length() != end - start) throw new IllegalArgumentException("text length mismatch");
        }
    }

    /**
     * Returns word tokens matching Unicode letter, number, and mark characters.
     */
    public static List<Span> wordTokens(CharSequence input) {
        return tokens(input, WORD);
    }

    /**
     * Returns whitespace tokens (Unicode whitespace sequences).
     */
    public static List<Span> whitespaceTokens(CharSequence input) {
        return tokens(input, SPACE);
    }

    /**
     * Returns punctuation tokens (Unicode punctuation sequences).
     */
    public static List<Span> punctuationTokens(CharSequence input) {
        return tokens(input, PUNCT);
    }

    private static List<Span> tokens(CharSequence input, Pattern pattern) {
        String s = input.toString();
        if (s.isEmpty()) return List.of();
        if (s.length() > MAX_LENGTH) throw new IllegalArgumentException("text too long");
        List<Span> result = new ArrayList<>();
        var matcher = pattern.matcher(s);
        while (matcher.find()) {
            result.add(new Span(matcher.start(), matcher.end(), matcher.group()));
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Returns sentence spans using a JDK BreakIterator with the given locale.
     */
    public static List<Span> sentenceSpans(CharSequence input, Locale locale) {
        String s = input.toString();
        if (s.isEmpty()) return List.of();
        if (s.length() > MAX_LENGTH) throw new IllegalArgumentException("text too long");
        BreakIterator bi = BreakIterator.getSentenceInstance(locale);
        bi.setText(s);
        List<Span> result = new ArrayList<>();
        int start = bi.first();
        int end;
        while ((end = bi.next()) != BreakIterator.DONE) {
            result.add(new Span(start, end, s.substring(start, end)));
            start = end;
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Returns sentence spans using the default locale.
     */
    public static List<Span> sentenceSpans(CharSequence input) {
        return sentenceSpans(input, Locale.getDefault());
    }

    private NativeLanguage() {}
}
