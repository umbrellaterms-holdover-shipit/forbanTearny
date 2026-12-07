package capabilities;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class PassageOverlap {

    /**
     * Computes the Jaccard similarity coefficient between two lists of tokens.
     * Case-sensitive set intersection over union. Both empty => 1.0.
     *
     * @param a first list of tokens
     * @param b second list of tokens
     * @return Jaccard similarity
     * @throws NullPointerException if either list is null or contains null tokens
     */
    public static double jaccard(List<String> a, List<String> b) {
        // Reject null lists
        if (a == null || b == null) {
            throw new NullPointerException("lists must not be null");
        }
        // Reject null tokens
        for (String s : a) {
            if (s == null) throw new NullPointerException("null token not allowed");
        }
        for (String s : b) {
            if (s == null) throw new NullPointerException("null token not allowed");
        }
        // Convert to sets
        Set<String> setA = new HashSet<>(a);
        Set<String> setB = new HashSet<>(b);
        // Both empty => 1.0
        if (setA.isEmpty() && setB.isEmpty()) {
            return 1.0;
        }
        // Compute intersection size
        int intersectionSize = 0;
        // Iterate over smaller set for efficiency
        if (setA.size() <= setB.size()) {
            for (String s : setA) {
                if (setB.contains(s)) {
                    intersectionSize++;
                }
            }
        } else {
            for (String s : setB) {
                if (setA.contains(s)) {
                    intersectionSize++;
                }
            }
        }
        int unionSize = setA.size() + setB.size() - intersectionSize;
        return (double) intersectionSize / unionSize;
    }

    /**
     * Returns the unique intersection of two token lists in the order of first occurrence in list a.
     * The returned list is immutable.
     *
     * @param a first list of tokens
     * @param b second list of tokens
     * @return unmodifiable list of shared tokens in order of a
     * @throws NullPointerException if either list is null or contains null tokens
     */
    public static List<String> shared(List<String> a, List<String> b) {
        // Reject null lists
        if (a == null || b == null) {
            throw new NullPointerException("lists must not be null");
        }
        // Reject null tokens
        for (String s : a) {
            if (s == null) throw new NullPointerException("null token not allowed");
        }
        for (String s : b) {
            if (s == null) throw new NullPointerException("null token not allowed");
        }
        // Build set of b for fast lookup
        Set<String> setB = new HashSet<>(b);
        // Result list
        List<String> result = new ArrayList<>();
        // Track added tokens to ensure uniqueness
        Set<String> added = new HashSet<>();
        for (String s : a) {
            if (setB.contains(s) && added.add(s)) {
                result.add(s);
            }
        }
        return Collections.unmodifiableList(result);
    }
}