package capabilities;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Java port of the word garden spelling experiment.
 * Generates invented spellings using character transition models.
 */
public final class NativeWordGarden {
    private static final Pattern LOWERCASE_WORD = Pattern.compile("[a-z]+");

    /**
     * Extract lowercase ASCII alphabetic words from text.
     */
    public static List<String> seedWords(String text) {
        List<String> result = new ArrayList<>();
        var matcher = LOWERCASE_WORD.matcher(text);
        while (matcher.find()) {
            result.add(matcher.group());
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Train character transitions with positive and negative spelling feedback.
     */
    public static Map<String, Map<String, Double>> wordModel(
            List<String> seeds,
            List<Map.Entry<String, Boolean>> feedback,
            int order,
            int boost) {
        if (order < 1 || order > 5) throw new IllegalArgumentException("order must be 1-5");
        if (boost < 1) throw new IllegalArgumentException("boost must be positive");

        Map<String, Map<String, Long>> positive = new HashMap<>();
        Map<String, Map<String, Long>> negative = new HashMap<>();

        for (String word : seeds) {
            if (!LOWERCASE_WORD.matcher(word).matches()) {
                throw new IllegalArgumentException("seeds must be lowercase ASCII words");
            }
            for (var entry : transitions(word, order)) {
                positive.computeIfAbsent(entry.getKey(), k -> new HashMap<>())
                        .merge(entry.getValue(), 1L, Long::sum);
            }
        }

        for (var fb : feedback) {
            String word = fb.getKey();
            boolean accepted = fb.getValue();
            if (!LOWERCASE_WORD.matcher(word).matches()) {
                throw new IllegalArgumentException("feedback words must be lowercase ASCII");
            }
            Map<String, Map<String, Long>> target = accepted ? positive : negative;
            long increment = accepted ? (long) boost : 1L;
            for (var entry : transitions(word, order)) {
                target.computeIfAbsent(entry.getKey(), k -> new HashMap<>())
                        .merge(entry.getValue(), increment, Long::sum);
            }
        }

        if (positive.isEmpty()) {
            throw new IllegalArgumentException("at least one seed or accepted word required");
        }

        Map<String, Map<String, Double>> model = new HashMap<>();
        for (var ctxEntry : positive.entrySet()) {
            String context = ctxEntry.getKey();
            Map<String, Double> probs = new HashMap<>();
            Map<String, Long> posCounts = ctxEntry.getValue();
            Map<String, Long> negCounts = negative.getOrDefault(context, Map.of());
            for (var charEntry : posCounts.entrySet()) {
                String ch = charEntry.getKey();
                long pv = charEntry.getValue();
                long nv = negCounts.getOrDefault(ch, 0L);
                double p = pv / (1.0 + nv);
                probs.put(ch, p);
            }
            model.put(context, Collections.unmodifiableMap(probs));
        }
        return Collections.unmodifiableMap(model);
    }
    private static List<Map.Entry<String, String>> transitions(String word, int order) {
        List<Map.Entry<String, String>> result = new ArrayList<>();
        String padded = "^".repeat(order) + word + "$";
        for (int i = order; i < padded.length(); i++) {
            String context = padded.substring(i - order, i);
            String ch = padded.substring(i, i + 1);
            result.add(new AbstractMap.SimpleEntry<>(context, ch));
        }
        return result;
    }

    /**
     * Return an unseen candidate or null after bounded attempts.
     */
    public static String proposeWord(
            Map<String, Map<String, Double>> model,
            Random rng,
            int minLength,
            int maxLength,
            Set<String> exclude,
            int attempts) {
        if (minLength < 1 || minLength > maxLength || attempts < 1) {
            throw new IllegalArgumentException("invalid length range or attempts");
        }
        if (model.isEmpty()) throw new IllegalArgumentException("empty model");
        int order = model.keySet().iterator().next().length();
        Set<String> excluded = new HashSet<>(exclude);
        for (int a = 0; a < attempts; a++) {
            String context = "^".repeat(order);
            StringBuilder word = new StringBuilder();
            for (int i = 0; i <= maxLength; i++) {
                Map<String, Double> choices = model.get(context);
                if (choices == null || choices.isEmpty()) break;
                // Weighted random selection
                double total = 0.0;
                for (double v : choices.values()) total += v;
                double r = rng.nextDouble() * total;
                double cumulative = 0.0;
                String chosen = null;
                for (var entry : choices.entrySet()) {
                    cumulative += entry.getValue();
                    if (r <= cumulative) {
                        chosen = entry.getKey();
                        break;
                    }
                }
                if (chosen == null) chosen = choices.keySet().iterator().next();
                if (chosen.equals("$")) {
                    if (word.length() >= minLength && word.length() <= maxLength
                            && !excluded.contains(word.toString())) {
                        return word.toString();
                    }
                    break;
                }
                if (word.length() == maxLength) break;
                word.append(chosen);
                context = (context + chosen).substring(1);
            }
        }
        return null;
    }

    /**
     * Convenience method without exclude set.
     */
    public static String proposeWord(
            Map<String, Map<String, Double>> model,
            Random rng,
            int minLength,
            int maxLength,
            int attempts) {
        return proposeWord(model, rng, minLength, maxLength, Set.of(), attempts);
    }

    private NativeWordGarden() {}
}
