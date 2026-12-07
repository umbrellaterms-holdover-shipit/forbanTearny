package capabilities;

import java.util.*;

/**
 * Computes shared distinct terms from two lists, sorted by descending minimum
 * frequency in both lists, then lexicographically. Returns an immutable list
 * of at most {@code limit} terms. Input lists are not mutated.
 */
public final class InstrumentCommonTerms {

    /**
     * @param a     first list of terms (non-null)
     * @param b     second list of terms (non-null)
     * @param limit maximum number of terms to return (non-negative)
     * @return unmodifiable list of shared distinct terms, sorted by descending
     *         min frequency, then natural order; size ≤ limit
     * @throws NullPointerException     if a or b is null
     * @throws IllegalArgumentException if limit < 0
     */
    public static List<String> common(List<String> a, List<String> b, int limit) {
        // Validate inputs
        Objects.requireNonNull(a, "a must not be null");
        Objects.requireNonNull(b, "b must not be null");
        if (limit < 0) {
            throw new IllegalArgumentException("limit must be non-negative: " + limit);
        }

        // Count frequencies in each list
        Map<String, Integer> freqA = new HashMap<>();
        for (String s : a) {
            freqA.merge(s, 1, Integer::sum);
        }
        Map<String, Integer> freqB = new HashMap<>();
        for (String s : b) {
            freqB.merge(s, 1, Integer::sum);
        }

        // Collect shared terms with min frequency
        List<Map.Entry<String, Integer>> shared = new ArrayList<>();
        for (Map.Entry<String, Integer> e : freqA.entrySet()) {
            String term = e.getKey();
            Integer fb = freqB.get(term);
            if (fb != null) {
                int minFreq = Math.min(e.getValue(), fb);
                shared.add(Map.entry(term, minFreq));
            }
        }

        // Sort: descending min frequency, then lexical
        shared.sort((e1, e2) -> {
            int cmp = Integer.compare(e2.getValue(), e1.getValue()); // descending
            if (cmp == 0) {
                cmp = e1.getKey().compareTo(e2.getKey()); // lexical ascending
            }
            return cmp;
        });

        // Apply limit
        int end = Math.min(limit, shared.size());
        List<String> result = new ArrayList<>(end);
        for (int i = 0; i < end; i++) {
            result.add(shared.get(i).getKey());
        }

        // Return immutable list
        return Collections.unmodifiableList(result);
    }
}