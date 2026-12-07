package capabilities;

import java.util.Objects;
import java.util.concurrent.*;

/**
 * Bounded controller interface connecting acoustic observations to per-creature actions.
 * Supports pluggable offline deterministic fixture controllers, timeout/invalid output
 * relaxation, and source distinction (learned/external/replay/random).
 */
public final class AcousticController {

    /** Source of the action. */
    public enum Source { LEARNED, EXTERNAL, REPLAY, RANDOM }

    /** Sound control parameters (bounded). */
    public record SoundAction(double frequency, double gain, double pan) {
        public SoundAction {
            if (!Double.isFinite(frequency)) throw new IllegalArgumentException("frequency must be finite");
            if (!Double.isFinite(gain)) throw new IllegalArgumentException("gain must be finite");
            if (!Double.isFinite(pan)) throw new IllegalArgumentException("pan must be finite");
            if (frequency < 20 || frequency > 12000) throw new IllegalArgumentException("frequency out of range [20,12000]");
            if (gain < 0 || gain > 1) throw new IllegalArgumentException("gain out of range [0,1]");
            if (pan < 0 || pan > 1) throw new IllegalArgumentException("pan out of range [0,1]");
        }
    }

    /** Motion control parameters (bounded speed). */
    public record MotionAction(double vx, double vy) {
        public MotionAction {
            if (!Double.isFinite(vx)) throw new IllegalArgumentException("vx must be finite");
            if (!Double.isFinite(vy)) throw new IllegalArgumentException("vy must be finite");
            double speed = Math.sqrt(vx * vx + vy * vy);
            if (speed > 100) throw new IllegalArgumentException("speed exceeds max 100");
        }
    }

    /** Combined action with source attribution. */
    public record Action(Source source, SoundAction sound, MotionAction motion) {
        public Action {
            Objects.requireNonNull(source);
            Objects.requireNonNull(sound);
            Objects.requireNonNull(motion);
        }
    }

    /** Pluggable controller interface. */
    public interface Controller {
        Action compute(AcousticObservation.Observation observation, SoundTerrarium.Creature creature);
    }

    private static final Action SAFE_ACTION = new Action(
        Source.EXTERNAL,
        new SoundAction(220.0, 0.0, 0.5),
        new MotionAction(0, 0)
    );

    /**
     * Compute action with timeout and safety fallback.
     *
     * @param controller    the controller to invoke
     * @param observation   the acoustic observation
     * @param creature      the target creature
     * @param timeoutMillis maximum wait in milliseconds (0 = no timeout)
     * @return action from controller, or safe action on timeout/exception
     */
    public static Action compute(Controller controller,
                                  AcousticObservation.Observation observation,
                                  SoundTerrarium.Creature creature,
                                  long timeoutMillis) {
        Objects.requireNonNull(controller);
        Objects.requireNonNull(observation);
        Objects.requireNonNull(creature);
        if (timeoutMillis < 0) throw new IllegalArgumentException("timeout must be non-negative");

        if (timeoutMillis == 0) {
            try {
                return controller.compute(observation, creature);
            } catch (Exception e) {
                return SAFE_ACTION;
            }
        }

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<Action> future = executor.submit(() -> controller.compute(observation, creature));
            return future.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            return SAFE_ACTION;
        } finally {
            executor.shutdownNow();
        }
    }

    /**
     * Deterministic fixture controller for offline testing.
     */
    public static class FixtureController implements Controller {
        private final Action fixedAction;

        public FixtureController(Action fixedAction) {
            this.fixedAction = Objects.requireNonNull(fixedAction);
        }

        @Override
        public Action compute(AcousticObservation.Observation observation,
                              SoundTerrarium.Creature creature) {
            return fixedAction;
        }
    }

    private AcousticController() {}
}
