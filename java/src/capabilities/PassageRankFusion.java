package capabilities;

import java.util.*;

/**
 * Reciprocal Rank Fusion (RRF) for merging multiple ranked lists.
 * <p>
 * For each ranking list, each passage ID contributes {@code 1 / (k + rank)}
 * to its total score, where {@code rank} is the one‑based position of its
 * <em>first</em> occurrence in that ranking.  Scores are summed across all
 * rankings.  Results are sorted by descending score, then ascending
 * lexicographic ID.  The top {@code limit} IDs are returned; if
 * {@code limit == 0} all distinct IDs are returned (no limit).
 * <p>
 * Input lists are never mutated.
 */
public final class PassageRankFusion {

    private PassageRankFusion() {
        // utility class
    }

    /**
     * Fuse multiple ranked lists using reciprocal rank fusion.
     *
     * @param rankings list of rankings, each a list of passage IDs (may be empty)
     * @param k        RRF constant, must be &ge; 1
     * @param limit    maximum number of results to return, must be &ge; 0;
     *                 {@code 0} means return all distinct IDs
     * @return fused list of passage IDs in score‑descending, lexicographic order
     * @throws IllegalArgumentException if {@code k < 1} or {@code limit < 0}
     *                                  or {@code rankings} is {@code null}
     */
    public static List<String> fuse(List<List<String>> rankings, int k, int limit) {
        if (rankings == null) {
            throw new IllegalArgumentException("rankings must not be null");
        }
        if (k < 1) {
            throw new IllegalArgumentException("k must be >= 1, got " + k);
        }
        if (limit < 0) {
            throw new IllegalArgumentException("limit must be >= 0, got " + limit);
        }

        // Map from passage ID to accumulated RRF score.
        Map<String, Double> scores = new HashMap<>();

        for (List<String> ranking : rankings) {
            if (ranking == null) {
                continue; // skip null inner lists (defensive)
            }
            Set<String> seen = new HashSet<>();
            int rank = 1; // one‑based rank
            for (String id : ranking) {
                if (id == null) {
                    rank++;
                    continue;
                }
                // Only the first occurrence in this ranking contributes.
                if (seen.add(id)) {
                    scores.merge(id, 1.0 / (k + rank), Double::sum);
                }
                rank++;
            }
        }

        // Sort by score descending, then ID ascending.
        List<Map.Entry<String, Double>> entryList = new ArrayList<>(scores.entrySet());
        entryList.sort((a, b) -> {
            int cmp = Double.compare(b.getValue(), a.getValue()); // descending score
            if (cmp != 0) return cmp;
            return a.getKey().compareTo(b.getKey()); // ascending ID
        });

        // Apply limit (0 means no limit).
        if (limit > 0 && entryList.size() > limit) {
            entryList = entryList.subList(0, limit);
        }

        // Extract IDs.
        List<String> result = new ArrayList<>(entryList.size());
        for (Map.Entry<String, Double> e : entryList) {
            result.add(e.getKey());
        }
        return result;
    }
}
