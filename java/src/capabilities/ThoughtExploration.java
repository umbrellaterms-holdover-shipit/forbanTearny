package capabilities;

import java.io.IOException;
import java.util.*;
import java.util.function.BooleanSupplier;

/**
 * Offline thought exploration: selects two source-backed fragments from separate parents
 * using deterministic genome seeds, returns candidate prompts and visible ancestry,
 * and distinguishes juxtaposition from a generated third idea.
 *
 * <p>All operations are deterministic given the same genome and corpus. No paid API calls
 * or invented semantic output are used. The generated third idea is produced by searching
 * the corpus with the juxtaposition of the two fragments, yielding an actual corpus fragment.</p>
 */
public final class ThoughtExploration {
    private ThoughtExploration() {}

    /**
     * Result of an exploration operation.
     */
    public static final class ExplorationResult {
        private final PassageMaterial fragmentA;
        private final PassageMaterial fragmentB;
        private final String sourceA;
        private final String sourceB;
        private final List<String> candidatePrompts;
        private final Optional<PassageMaterial> generatedThirdIdea;
        private final String generatedThirdIdeaSource;
        private final boolean exhausted;

        ExplorationResult(PassageMaterial fragmentA, PassageMaterial fragmentB,
                          String sourceA, String sourceB,
                          List<String> candidatePrompts,
                          Optional<PassageMaterial> generatedThirdIdea,
                          String generatedThirdIdeaSource,
                          boolean exhausted) {
            this.fragmentA = fragmentA;
            this.fragmentB = fragmentB;
            this.sourceA = sourceA;
            this.sourceB = sourceB;
            this.candidatePrompts = candidatePrompts;
            this.generatedThirdIdea = generatedThirdIdea;
            this.generatedThirdIdeaSource = generatedThirdIdeaSource;
            this.exhausted = exhausted;
        }

        public PassageMaterial fragmentA() { return fragmentA; }
        public PassageMaterial fragmentB() { return fragmentB; }
        public String sourceA() { return sourceA; }
        public String sourceB() { return sourceB; }
        public List<String> candidatePrompts() { return candidatePrompts; }
        public Optional<PassageMaterial> generatedThirdIdea() { return generatedThirdIdea; }
        public String generatedThirdIdeaSource() { return generatedThirdIdeaSource; }
        public boolean isExhausted() { return exhausted; }
    }

    /**
     * Perform offline thought exploration.
     *
     * @param corpus   indexed corpus to search
     * @param genome   deterministic seed material (byte array)
     * @param passage  source passage to derive initial terms
     * @param limit    maximum results per neighborhood search (clamped 1..40)
     * @param cancelled cancellation check
     * @return exploration result, never null
     * @throws IOException if corpus search fails
     */
    public static ExplorationResult explore(
            KnowledgeSearch corpus,
            byte[] genome,
            String passage,
            int limit,
            BooleanSupplier cancelled) throws IOException {
        // Step 1: Get genome-driven neighborhood results
        List<Map<String, Object>> results = GenomeNeighborhood.explore(corpus, genome, passage, limit, null, cancelled);
        if (results.size() < 2) {
            return exhaustedResult();
        }

        // Step 2: Select two fragments from different sources deterministically
        Map<String, Object> first = null;
        Map<String, Object> second = null;
        String sourceFirst = null;
        String sourceSecond = null;
        for (Map<String, Object> r : results) {
            String src = (String) r.get("source");
            if (src == null || src.isEmpty()) continue;
            if (first == null) {
                first = r;
                sourceFirst = src;
            } else if (!src.equals(sourceFirst)) {
                second = r;
                sourceSecond = src;
                break;
            }
        }
        if (first == null || second == null) {
            return exhaustedResult();
        }

        PassageMaterial fragA = PassageMaterial.fromMap(corpus.read(first,cancelled));
        PassageMaterial fragB = PassageMaterial.fromMap(corpus.read(second,cancelled));

        // Step 3: Build candidate prompts (individual fragments and juxtaposition)
        String textA = fragA.originalText();
        String textB = fragB.originalText();
        String juxtaposition = textA + " " + textB;
        List<String> prompts = List.of(textA, textB, juxtaposition);

        // Step 4: Generate third idea by searching with juxtaposition, excluding selected IDs
        Set<String> excludeIds = new HashSet<>();
        excludeIds.add(String.valueOf(first.get("id")));
        excludeIds.add(String.valueOf(second.get("id")));
        List<Map<String, Object>> thirdResults = GenomeNeighborhood.explore(corpus, genome, juxtaposition, limit, excludeIds, cancelled);
        PassageMaterial thirdIdea = null;
        String thirdSource = null;
        if (!thirdResults.isEmpty()) {
            Map<String, Object> third = thirdResults.get(0);
            thirdIdea = PassageMaterial.fromMap(corpus.read(third,cancelled));
            thirdSource = (String) third.get("source");
        }

        return new ExplorationResult(
                fragA, fragB,
                sourceFirst, sourceSecond,
                prompts,
                Optional.ofNullable(thirdIdea),
                thirdSource,
                false
        );
    }

    /**
     * Convenience overload without cancellation.
     */
    public static ExplorationResult explore(KnowledgeSearch corpus, byte[] genome, String passage, int limit) throws IOException {
        return explore(corpus, genome, passage, limit, () -> false);
    }

    private static ExplorationResult exhaustedResult() {
        return new ExplorationResult(null, null, null, null, List.of(), Optional.empty(), null, true);
    }
}