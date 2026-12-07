package capabilities;

import java.util.Objects;

/**
 * Tracks the episode state for a body protocol connection.
 * Each connection has a monotonically increasing episode number
 * and a sequence counter within the episode.
 */
public final class BodyEpisodeState {
    private int episode;
    private long sequence;
    private boolean active;

    public BodyEpisodeState() {
        this.episode = 0;
        this.sequence = 0;
        this.active = false;
    }

    public BodyEpisodeState(int episode, long sequence) {
        if (episode < 0) throw new IllegalArgumentException("Episode must be non-negative");
        if (sequence < 0) throw new IllegalArgumentException("Sequence must be non-negative");
        this.episode = episode;
        this.sequence = sequence;
        this.active = true;
    }

    public int episode() { return episode; }
    public long sequence() { return sequence; }
    public boolean active() { return active; }

    public void activate() { active = true; }
    public void deactivate() { active = false; }

    public long nextSequence() {
        return ++sequence;
    }

    public int nextEpisode() {
        episode++;
        sequence = 0;
        return episode;
    }

    public void reset() {
        episode = 0;
        sequence = 0;
        active = false;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof BodyEpisodeState that)) return false;
        return episode == that.episode && sequence == that.sequence && active == that.active;
    }

    @Override
    public int hashCode() {
        return Objects.hash(episode, sequence, active);
    }

    @Override
    public String toString() {
        return "BodyEpisodeState[episode=" + episode + ", sequence=" + sequence + ", active=" + active + "]";
    }
}
