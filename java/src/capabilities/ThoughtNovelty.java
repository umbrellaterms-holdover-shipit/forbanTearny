package capabilities;

import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Tracks local novelty and ancestry for thought breeding.
 * Normalizes exact duplicates, provides near-duplicate heuristic,
 * maintains bounded recent history, and allows explicit revisits.
 */
public final class ThoughtNovelty {
    private final int maxRecentHistory;
    private final double nearDuplicateThreshold;
    private final GenomeLineage lineage;
    private final LinkedHashSet<String> recentIds;
    private final Map<String, String> thoughtToId;
    private final Map<String, String> idToThought;

    /**
     * @param maxLineageSize maximum specimens in the lineage
     * @param maxRecentHistory maximum recently visited IDs to retain
     * @param nearDuplicateThreshold Jaccard similarity threshold [0,1] for near-duplicate detection
     */
    public ThoughtNovelty(int maxLineageSize, int maxRecentHistory, double nearDuplicateThreshold) {
        if (maxLineageSize < 1) throw new IllegalArgumentException("maxLineageSize must be >= 1");
        if (maxRecentHistory < 1) throw new IllegalArgumentException("maxRecentHistory must be >= 1");
        if (nearDuplicateThreshold < 0.0 || nearDuplicateThreshold > 1.0)
            throw new IllegalArgumentException("threshold must be in [0,1]");
        this.maxRecentHistory = maxRecentHistory;
        this.nearDuplicateThreshold = nearDuplicateThreshold;
        this.lineage = new GenomeLineage(maxLineageSize);
        this.recentIds = new LinkedHashSet<>();
        this.thoughtToId = new HashMap<>();
        this.idToThought = new HashMap<>();
    }

    /**
     * Result of registering a thought.
     */
    public static final class NoveltyResult {
        private final String id;
        private final boolean exactDuplicate;
        private final Optional<String> nearDuplicateReason;
        private final boolean novel;

        public NoveltyResult(String id, boolean exactDuplicate, Optional<String> nearDuplicateReason, boolean novel) {
            this.id = id;
            this.exactDuplicate = exactDuplicate;
            this.nearDuplicateReason = nearDuplicateReason;
            this.novel = novel;
        }

        public String id() { return id; }
        public boolean isExactDuplicate() { return exactDuplicate; }
        public Optional<String> nearDuplicateReason() { return nearDuplicateReason; }
        public boolean isNovel() { return novel; }
    }

    /**
     * Register a thought with explicit parent IDs.
     * @return novelty result
     */
    public NoveltyResult register(String thought, List<String> parentIds, String source, String recipe, int seed) {
        Objects.requireNonNull(thought);
        String existingId = thoughtToId.get(thought);
        if (existingId != null) {
            addToRecent(existingId);
            return new NoveltyResult(existingId, true, Optional.empty(), false);
        }

        Optional<String> nearReason = Optional.empty();
        for (String recentId : recentIds) {
            String recentThought = idToThought.get(recentId);
            if (recentThought != null) {
                Optional<String> reason = nearDuplicateReason(thought, recentThought);
                if (reason.isPresent()) {
                    nearReason = reason;
                    break;
                }
            }
        }

        byte[] bytes = thought.getBytes(StandardCharsets.UTF_8);
        GenomeLineage.Specimen spec;
        if (parentIds.isEmpty()) {
            spec = lineage.addRoot(bytes, source, recipe, seed);
        } else {
            spec = lineage.addSpecimen(bytes, parentIds, source, recipe, seed);
        }
        String id = spec.id();
        thoughtToId.put(thought, id);
        idToThought.put(id, thought);
        addToRecent(id);
        return new NoveltyResult(id, false, nearReason, true);
    }

    /**
     * Register a thought with no parents (root specimen).
     */
    public NoveltyResult register(String thought, String source, String recipe, int seed) {
        return register(thought, Collections.emptyList(), source, recipe, seed);
    }

    /**
     * Explicitly revisit an existing thought by ID, updating recent history.
     * @return true if the ID was known
     */
    public boolean revisit(String id) {
        if (!idToThought.containsKey(id)) return false;
        addToRecent(id);
        return true;
    }

    /**
     * Returns a reason if two thoughts are near-duplicates according to the threshold.
     */
    public Optional<String> nearDuplicateReason(String a, String b) {
        if (a.equals(b)) return Optional.empty();
        List<NativeLanguage.Span> tokensA = NativeLanguage.wordTokens(a);
        List<NativeLanguage.Span> tokensB = NativeLanguage.wordTokens(b);
        Set<String> setA = new HashSet<>();
        for (NativeLanguage.Span s : tokensA) setA.add(s.text().toLowerCase());
        Set<String> setB = new HashSet<>();
        for (NativeLanguage.Span s : tokensB) setB.add(s.text().toLowerCase());
        if (setA.isEmpty() && setB.isEmpty()) return Optional.empty();
        Set<String> intersection = new HashSet<>(setA);
        intersection.retainAll(setB);
        Set<String> union = new HashSet<>(setA);
        union.addAll(setB);
        double jaccard = (double) intersection.size() / union.size();
        if (jaccard >= nearDuplicateThreshold) {
            return Optional.of(String.format("Near-duplicate: %.0f%% token overlap", jaccard * 100));
        }
        return Optional.empty();
    }

    private void addToRecent(String id) {
        recentIds.remove(id);
        recentIds.add(id);
        if (recentIds.size() > maxRecentHistory) {
            Iterator<String> it = recentIds.iterator();
            it.next();
            it.remove();
        }
    }

    public List<String> recentIds() {
        return List.copyOf(recentIds);
    }

    public Set<String> allIds() {
        return new HashSet<>(thoughtToId.values());
    }

    public GenomeLineage lineage() {
        return lineage;
    }

    public Optional<String> thoughtForId(String id) {
        return Optional.ofNullable(idToThought.get(id));
    }
}
