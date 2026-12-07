package capabilities;

/**
 * Standalone test for AcousticController.
 * Verifies bounded input/output, fixture controller, timeout/invalid relaxation,
 * and source distinction. No JUnit, no new dependencies.
 */
public final class AcousticControllerTest {

    public static void main(String[] args) {
        testFixtureController();
        testTimeoutFallback();
        testExceptionFallback();
        testBounds();
        testSourceDistinction();
        System.out.println("All AcousticController tests passed.");
    }

    // ---- Fixture controller returns fixed action ----
    private static void testFixtureController() {
        var sound = new AcousticController.SoundAction(440.0, 0.5, 0.3);
        var motion = new AcousticController.MotionAction(10.0, -5.0);
        var expected = new AcousticController.Action(
            AcousticController.Source.LEARNED, sound, motion);
        var fixture = new AcousticController.FixtureController(expected);

        var obs = new AcousticObservation.Observation(
            new AcousticObservation.Features(0.1, 440.0, 1000.0, false),
            new AcousticObservation.Controls(440.0, 0.5, 0.3));
        var creature = new SoundTerrarium.Creature(
            0, new float[100], 100.0, 100.0, 0.0, 0.0, 0, new int[0]);

        var result = AcousticController.compute(fixture, obs, creature, 0);
        if (!result.source().equals(AcousticController.Source.LEARNED))
            throw new AssertionError("Expected LEARNED source");
        if (result.sound().frequency() != 440.0)
            throw new AssertionError("Expected frequency 440.0");
        if (result.motion().vx() != 10.0)
            throw new AssertionError("Expected vx 10.0");
        System.out.println("PASS: testFixtureController");
    }

    // ---- Timeout returns safe action ----
    private static void testTimeoutFallback() {
        var controller = new AcousticController.Controller() {
            @Override
            public AcousticController.Action compute(
                    AcousticObservation.Observation obs,
                    SoundTerrarium.Creature creature) {
                try { Thread.sleep(5000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                return new AcousticController.Action(
                    AcousticController.Source.LEARNED,
                    new AcousticController.SoundAction(440.0, 0.5, 0.5),
                    new AcousticController.MotionAction(10, 10));
            }
        };
        var obs = new AcousticObservation.Observation(
            new AcousticObservation.Features(0.1, 440.0, 1000.0, false),
            new AcousticObservation.Controls(440.0, 0.5, 0.5));
        var creature = new SoundTerrarium.Creature(
            0, new float[100], 100.0, 100.0, 0.0, 0.0, 0, new int[0]);

        var result = AcousticController.compute(controller, obs, creature, 10);
        if (!result.source().equals(AcousticController.Source.EXTERNAL))
            throw new AssertionError("Expected EXTERNAL (safe) source on timeout");
        if (result.sound().gain() != 0.0)
            throw new AssertionError("Expected gain 0.0 on timeout");
        System.out.println("PASS: testTimeoutFallback");
    }

    // ---- Exception returns safe action ----
    private static void testExceptionFallback() {
        var controller = new AcousticController.Controller() {
            @Override
            public AcousticController.Action compute(
                    AcousticObservation.Observation obs,
                    SoundTerrarium.Creature creature) {
                throw new RuntimeException("controller error");
            }
        };
        var obs = new AcousticObservation.Observation(
            new AcousticObservation.Features(0.1, 440.0, 1000.0, false),
            new AcousticObservation.Controls(440.0, 0.5, 0.5));
        var creature = new SoundTerrarium.Creature(
            0, new float[100], 100.0, 100.0, 0.0, 0.0, 0, new int[0]);

        var result = AcousticController.compute(controller, obs, creature, 0);
        if (!result.source().equals(AcousticController.Source.EXTERNAL))
            throw new AssertionError("Expected EXTERNAL (safe) source on exception");
        System.out.println("PASS: testExceptionFallback");
    }

    // ---- Bounds enforcement ----
    private static void testBounds() {
        // Valid bounds
        try {
            new AcousticController.SoundAction(20.0, 0.0, 0.0);
            new AcousticController.SoundAction(12000.0, 1.0, 1.0);
            new AcousticController.MotionAction(0, 0);
            new AcousticController.MotionAction(100, 0);
        } catch (Exception e) {
            throw new AssertionError("Valid bounds should not throw: " + e);
        }

        // Invalid frequency
        try {
            new AcousticController.SoundAction(10.0, 0.5, 0.5);
            throw new AssertionError("Expected exception for frequency < 20");
        } catch (IllegalArgumentException e) { /* expected */ }

        // Invalid gain
        try {
            new AcousticController.SoundAction(440.0, 1.5, 0.5);
            throw new AssertionError("Expected exception for gain > 1");
        } catch (IllegalArgumentException e) { /* expected */ }

        // Invalid speed
        try {
            new AcousticController.MotionAction(200, 0);
            throw new AssertionError("Expected exception for speed > 100");
        } catch (IllegalArgumentException e) { /* expected */ }

        System.out.println("PASS: testBounds");
    }

    // ---- Source distinction ----
    private static void testSourceDistinction() {
        var sources = AcousticController.Source.values();
        if (sources.length != 4)
            throw new AssertionError("Expected 4 source values");
        boolean hasLearned = false, hasExternal = false, hasReplay = false, hasRandom = false;
        for (var s : sources) {
            switch (s) {
                case LEARNED -> hasLearned = true;
                case EXTERNAL -> hasExternal = true;
                case REPLAY -> hasReplay = true;
                case RANDOM -> hasRandom = true;
            }
        }
        if (!hasLearned || !hasExternal || !hasReplay || !hasRandom)
            throw new AssertionError("Missing source values");
        System.out.println("PASS: testSourceDistinction");
    }
}
