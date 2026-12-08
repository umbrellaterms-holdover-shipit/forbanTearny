package capabilities;

import java.io.IOException;
import java.util.*;
import java.util.function.BooleanSupplier;

/**
 * Deterministic genome-driven lexical neighborhood exploration over a shared corpus.
 * Uses genome bytes to rank actual passage words, then searches the corpus for
 * those terms via exact lexical matching. Results carry trace information
 * (seed terms, genome-derived flag) to distinguish from semantic similarity.
 * Supports optional exclusion of recently visited IDs and cancellation.
 */
public final class GenomeNeighborhood {
    private GenomeNeighborhood() {}

    /**
     * Select up to {@code maxTerms} terms from passage words, ranked by
     * genome-derived score. The selection is deterministic: same genome and
     * passage always produce the same ordered list. Uses the first component
     * of {@link NativeKeflex#vector} as the score.
     *
     * @param genome  genome byte array (deterministic seed material)
     * @param passage source text to extract words from
     * @param maxTerms maximum number of terms to return (clamped 1..8)
     * @return ordered list of selected terms, never null
     */
    public static List<String> selectTerms(byte[] genome, String passage, int maxTerms) {
        List<String> words = CorpusExploration.passageWords(passage, 32);
        if (words.isEmpty()) return List.of();
        int cap = Math.max(1, Math.min(8, maxTerms));
        Map<String, Double> scores = new LinkedHashMap<>();
        for (String word : words) {
            double[] vec = NativeKeflex.vector(genome, word, 1, 0);
            scores.put(word, vec[0]);
        }
        return scores.entrySet().stream()
            .sorted(Comparator.<Map.Entry<String, Double>>comparingDouble(Map.Entry::getValue)
                .reversed()
                .thenComparing(Map.Entry::getKey))
            .limit(cap)
            .map(Map.Entry::getKey)
            .toList();
    }

    /**
     * Explore lexical neighborhood: select genome-driven terms from passage,
     * run bounded corpus searches, return results with trace metadata.
     * Optionally excludes IDs present in {@code excludeIds}.
     *
     * @param corpus     indexed corpus to search
     * @param genome     genome byte array for deterministic term selection
     * @param passage    source text to extract candidate words from
     * @param limit      maximum results to return (clamped 1..40)
     * @param excludeIds set of result IDs to exclude (may be null)
     * @param cancelled  cancellation check
     * @return list of result maps, each with at least "id", "seed_terms",
     *         "genome_derived" keys
     * @throws IOException if corpus search fails
     */
    public static List<Map<String, Object>> explore(
            KnowledgeSearch corpus,
            byte[] genome,
            String passage,
            int limit,
            Set<String> excludeIds,
            BooleanSupplier cancelled) throws IOException {
        List<String> terms = selectTerms(genome, passage, 3);
        if (terms.isEmpty()) return List.of();
        List<Map<String, Object>> results = CorpusExploration.neighborhood(corpus, terms, limit, cancelled);
        if (excludeIds != null && !excludeIds.isEmpty()) {
            results = results.stream()
                .filter(r -> !excludeIds.contains(String.valueOf(r.get("id"))))
                .toList();
        }
        // Attach trace metadata
        String seedTrace = String.join(",", terms);
        for (Map<String, Object> r : results) {
            r.put("seed_terms", seedTrace);
            r.put("genome_derived", true);
        }
        return results;
    }

    /** Convenience overload without exclusion or cancellation. */
    public static List<Map<String, Object>> explore(
            KnowledgeSearch corpus,
            byte[] genome,
            String passage,
            int limit) throws IOException {
        return explore(corpus, genome, passage, limit, null, () -> false);
    }
}
