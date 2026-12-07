package capabilities;

import java.util.*;

/**
 * Pure population/episode ledger for accepted versus candidate body/brain pairs.
 * Tracks bounded specimen IDs, graph checkpoint references and immutable parent lineage.
 * Pairs only same-condition completed episodes via {@link GenefallEpisodeComparison}.
 * Preserves accepted parent on invalid/missing comparison and exposes measured deltas.
 * Never fabricates fitness values.
 */
public final class GenefallPopulation {

    public static final int DEFAULT_MAX_SPECIMENS = 1024;
    public static final int ABSOLUTE_MAX = 65536;

    /** Creates a Gene for testing (no pool registration). */
    public static Genefall.Gene createGene(byte[] data) {
        return new Genefall.Gene(data, -1, -1, -1);
    }

    /**
     * An accepted or candidate specimen: a body/brain gene pair with episodes,
     * an immutable parent reference and an optional checkpoint label.
     */
    public record Specimen(
        int id,
        Genefall.Gene body,
        Genefall.Gene brain,
        List<GenefallEpisodeComparison.Episode> episodes,
        int parentId,
        String checkpointRef
    ) {
        public Specimen {
            if (id < 0 || id >= DEFAULT_MAX_SPECIMENS) {
                throw new IllegalArgumentException("Specimen id out of range: " + id);
            }
            Objects.requireNonNull(body, "body gene must not be null");
            Objects.requireNonNull(brain, "brain gene must not be null");
            episodes = List.copyOf(episodes);
            if (parentId < -1 || parentId >= DEFAULT_MAX_SPECIMENS) {
                throw new IllegalArgumentException("Invalid parentId: " + parentId);
            }
        }
    }

    /** Result of evaluating a candidate against the current accepted specimen. */
    public record ComparisonResult(
        boolean accepted,
        int acceptedId,
        List<GenefallEpisodeComparison.Pair> pairs,
        int unmatched,
        int incomplete
    ) {
        public ComparisonResult {
            pairs = List.copyOf(pairs);
        }
    }

    private final int maxSpecimens;
    private final Map<Integer, Specimen> ledger = new LinkedHashMap<>();
    private int nextId = 0;
    private int currentAcceptedId = -1;

    /** Creates a population with the default maximum number of specimens. */
    public GenefallPopulation() {
        this(DEFAULT_MAX_SPECIMENS);
    }

    /** Creates a population with the given maximum number of specimens. */
    public GenefallPopulation(int maxSpecimens) {
        if (maxSpecimens < 1 || maxSpecimens > ABSOLUTE_MAX) {
            throw new IllegalArgumentException("maxSpecimens must be between 1 and " + ABSOLUTE_MAX);
        }
        this.maxSpecimens = maxSpecimens;
    }

    /** Returns the maximum number of specimens this population can hold. */
    public int maxSpecimens() {
        return maxSpecimens;
    }

    /** Returns an unmodifiable view of the ledger. */
    public Map<Integer, Specimen> ledger() {
        return Collections.unmodifiableMap(ledger);
    }

    /** Returns the current accepted specimen id, or -1 if none. */
    public int currentAcceptedId() {
        return currentAcceptedId;
    }

    /** Returns the current accepted specimen, or null if none. */
    public Specimen currentAccepted() {
        if (currentAcceptedId == -1) return null;
        return ledger.get(currentAcceptedId);
    }

    /**
     * Evaluates a candidate body/brain pair with its episodes and optional checkpoint reference.
     * Compares against the current accepted specimen using {@link GenefallEpisodeComparison#compare}.
     * If no accepted exists, the candidate becomes accepted immediately.
     * If the candidate has a positive mean score delta, it replaces the current accepted.
     * Otherwise the current accepted is preserved (rejection).
     *
     * @return a {@link ComparisonResult} with acceptance flag, resulting accepted id, and episode deltas.
     * @throws IllegalStateException if the population is full.
     */
    public ComparisonResult evaluateCandidate(
        Genefall.Gene body,
        Genefall.Gene brain,
        List<GenefallEpisodeComparison.Episode> episodes,
        String checkpointRef
    ) {
        if (nextId >= maxSpecimens) {
            throw new IllegalStateException("Population full: " + maxSpecimens + " specimens already allocated");
        }
        int candidateId = nextId++;
        int parentId = currentAcceptedId;
        Specimen candidate = new Specimen(candidateId, body, brain, episodes, parentId, checkpointRef);

        if (currentAcceptedId == -1) {
            ledger.put(candidateId, candidate);
            currentAcceptedId = candidateId;
            return new ComparisonResult(true, candidateId, List.of(), 0, 0);
        }

        Specimen current = ledger.get(currentAcceptedId);
        GenefallEpisodeComparison.Summary summary =
            GenefallEpisodeComparison.compare(current.episodes(), episodes);

        // Always add candidate to ledger even if rejected
        ledger.put(candidateId, candidate);

        double meanDelta = summary.meanScoreDelta();
        boolean accepted;
        int newAcceptedId;
        if (Double.isNaN(meanDelta) || meanDelta <= 0.0) {
            // Reject: preserve current accepted
            accepted = false;
            newAcceptedId = currentAcceptedId;
        } else {
            // Accept: candidate becomes current accepted
            accepted = true;
            newAcceptedId = candidateId;
            currentAcceptedId = candidateId;
        }

        return new ComparisonResult(accepted, newAcceptedId, summary.pairs(), summary.unmatched(), summary.incomplete());
    }
}
