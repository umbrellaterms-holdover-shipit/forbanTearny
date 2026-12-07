package capabilities;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Bridges the existing {@link NativeBooleanQuery} evaluator to explicitly selected
 * actual corpus passages without inventing a second index.
 * <p>
 * Supports AND, OR, NOT, parentheses, and quoted phrases over a bounded set of
 * {@link PassageMaterial} instances. Preserves passage IDs, provenance, and provides
 * the parsed query expression for display. Cancellation is supported via a
 * {@link BooleanSupplier}.
 * <p>
 * Evaluation is relative only to the provided passages – NOT does not claim global
 * corpus completeness.
 */
public final class CorpusBooleanAdapter {

    private CorpusBooleanAdapter() {
        // utility class
    }

    /**
     * Parses the given Boolean query and returns its string representation
     * (including implied AND operators and grouping). Useful for display and debugging.
     *
     * @param query the Boolean query string
     * @return the parsed expression in normalized form
     * @throws IllegalArgumentException if the query is invalid
     */
    public static String parseQuery(String query) {
        Objects.requireNonNull(query, "query must not be null");
        NativeBooleanQuery.BooleanExpr expr = NativeBooleanQuery.parse(query);
        return expr.toString();
    }

    /**
     * Evaluates the query against a single passage.
     *
     * @param query    the Boolean query string
     * @param passage  the passage to test
     * @param cancelled cancellation checker; may be null
     * @return a {@link BooleanResult} with the match outcome
     */
    public static BooleanResult evaluate(String query, PassageMaterial passage, BooleanSupplier cancelled) {
        return evaluate(query, Collections.singletonList(passage), cancelled).get(0);
    }

    /**
     * Evaluates the query against a list of passages. The query is parsed once;
     * each passage is checked sequentially. Cancellation is checked before every
     * passage evaluation.
     *
     * @param query    the Boolean query string
     * @param passages the bounded set of passages to test
     * @param cancelled cancellation checker; may be null
     * @return a list of {@link BooleanResult} in the same order as the input passages
     * @throws IllegalArgumentException if query is null or passages is null
     * @throws java.util.concurrent.CancellationException if cancelled becomes true
     */
    public static List<BooleanResult> evaluate(String query, List<PassageMaterial> passages, BooleanSupplier cancelled) {
        Objects.requireNonNull(query, "query must not be null");
        Objects.requireNonNull(passages, "passages must not be null");
        NativeBooleanQuery.BooleanExpr expr = NativeBooleanQuery.parse(query);
        String exprString = expr.toString();

        List<BooleanResult> results = new ArrayList<>(passages.size());
        for (PassageMaterial passage : passages) {
            if (cancelled != null && cancelled.getAsBoolean()) {
                throw new java.util.concurrent.CancellationException("Boolean evaluation cancelled");
            }
            NativeBooleanQuery.QueryResult qr = NativeBooleanQuery.evaluate(expr, passage.originalText());
            results.add(new BooleanResult(passage, qr.matched(), qr.matchedTerms(), exprString));
        }
        return results;
    }

    /**
     * Immutable result of evaluating a Boolean query against a single passage.
     *
     * @param passage     the passage evaluated
     * @param matched     whether the passage satisfied the query
     * @param matchedTerms the set of terms from the query that were found in the passage
     * @param expression  the normalized string representation of the parsed query
     */
    public record BooleanResult(
            PassageMaterial passage,
            boolean matched,
            Set<String> matchedTerms,
            String expression
    ) {
        public BooleanResult {
            Objects.requireNonNull(passage);
            Objects.requireNonNull(matchedTerms);
            Objects.requireNonNull(expression);
        }
    }
}