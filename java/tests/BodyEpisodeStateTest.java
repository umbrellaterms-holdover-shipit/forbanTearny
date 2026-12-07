package capabilities;

public final class BodyEpisodeStateTest {
    public static void main(String[] args) {
        // Test default constructor
        BodyEpisodeState state = new BodyEpisodeState();
        assert state.episode() == 0 : "Default episode should be 0";
        assert state.sequence() == 0 : "Default sequence should be 0";
        assert !state.active() : "Default should be inactive";

        // Test parameterized constructor
        BodyEpisodeState state2 = new BodyEpisodeState(5, 10);
        assert state2.episode() == 5 : "Episode should be 5";
        assert state2.sequence() == 10 : "Sequence should be 10";
        assert state2.active() : "Should be active";

        // Test invalid constructor
        try {
            new BodyEpisodeState(-1, 0);
            throw new AssertionError("Should have thrown for negative episode");
        } catch (IllegalArgumentException e) {
            // expected
        }

        try {
            new BodyEpisodeState(0, -1);
            throw new AssertionError("Should have thrown for negative sequence");
        } catch (IllegalArgumentException e) {
            // expected
        }

        // Test nextSequence
        BodyEpisodeState s = new BodyEpisodeState(0, 0);
        assert s.nextSequence() == 1 : "First sequence should be 1";
        assert s.sequence() == 1 : "Sequence should be 1";
        assert s.nextSequence() == 2 : "Second sequence should be 2";

        // Test nextEpisode
        assert s.nextEpisode() == 1 : "First next episode should be 1";
        assert s.episode() == 1 : "Episode should be 1";
        assert s.sequence() == 0 : "Sequence should reset to 0";
        assert s.nextEpisode() == 2 : "Second next episode should be 2";

        // Test activate/deactivate
        BodyEpisodeState s2 = new BodyEpisodeState();
        assert !s2.active() : "Should be inactive";
        s2.activate();
        assert s2.active() : "Should be active after activate";
        s2.deactivate();
        assert !s2.active() : "Should be inactive after deactivate";

        // Test reset
        BodyEpisodeState s3 = new BodyEpisodeState(3, 7);
        s3.activate();
        s3.reset();
        assert s3.episode() == 0 : "Episode should reset to 0";
        assert s3.sequence() == 0 : "Sequence should reset to 0";
        assert !s3.active() : "Should be inactive after reset";

        // Test equals and hashCode
        BodyEpisodeState a = new BodyEpisodeState(1, 2);
        BodyEpisodeState b = new BodyEpisodeState(1, 2);
        assert a.equals(b) : "Equal states should be equal";
        assert a.hashCode() == b.hashCode() : "Equal states should have same hash";
        BodyEpisodeState c = new BodyEpisodeState(1, 3);
        assert !a.equals(c) : "Different sequence should not be equal";

        // Test toString
        String str = new BodyEpisodeState(2, 5).toString();
        assert str.contains("episode=2") : "toString should contain episode";
        assert str.contains("sequence=5") : "toString should contain sequence";

        System.out.println("All BodyEpisodeState tests passed.");
    }
}
