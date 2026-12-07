package capabilities;

/**
 * PlayMuscleSignal: a simple muscle tension model for pull-only actuation.
 * <p>
 * Effective rest length shortens with activation:
 * {@code effectiveRest = rest * (1 - clamp(activation, 0, 1))}.
 * Tension is proportional to stretch beyond effective rest, capped by maxForce:
 * {@code tension = min(maxForce, max(0, actual - effectiveRest) * stiffness)}.
 * <p>
 * All numeric inputs must be finite; rest, actual, stiffness, and maxForce must be
 * nonnegative.  Caller inputs are not modified.
 */
public final class PlayMuscleSignal {
    private PlayMuscleSignal() {
        // utility class
    }

    /**
     * Compute muscle tension for given state and parameters.
     *
     * @param rest      resting length (nonnegative, finite)
     * @param actual    current length (nonnegative, finite)
     * @param activation neural activation in [0,1] (finite, clamped internally)
     * @param stiffness stiffness coefficient (nonnegative, finite)
     * @param maxForce  maximum force output (nonnegative, finite)
     * @return tension force (nonnegative)
     * @throws IllegalArgumentException if any input is NaN, infinite, or
     *                                  if rest/actual/stiffness/maxForce are negative
     */
    public static double tension(double rest, double actual, double activation,
                                 double stiffness, double maxForce) {
        // Validate finite (covers NaN and infinities)
        if (!Double.isFinite(rest) || !Double.isFinite(actual) ||
            !Double.isFinite(activation) || !Double.isFinite(stiffness) ||
            !Double.isFinite(maxForce)) {
            throw new IllegalArgumentException(
                "All inputs must be finite: rest=" + rest +
                " actual=" + actual + " activation=" + activation +
                " stiffness=" + stiffness + " maxForce=" + maxForce);
        }
        // Enforce nonnegative lengths, stiffness, and force cap
        if (rest < 0 || actual < 0 || stiffness < 0 || maxForce < 0) {
            throw new IllegalArgumentException(
                "rest, actual, stiffness, maxForce must be nonnegative: " +
                "rest=" + rest + " actual=" + actual +
                " stiffness=" + stiffness + " maxForce=" + maxForce);
        }
        // Clamp activation to [0,1]
        double clampedActivation = Math.max(0, Math.min(1, activation));
        // Effective rest length shortens with activation
        double effectiveRest = rest * (1 - clampedActivation);
        // Displacement beyond effective rest (only positive contributes to pull)
        double displacement = actual - effectiveRest;
        double tension = Math.max(0, displacement) * stiffness;
        // Cap force
        tension = Math.min(maxForce, tension);
        return tension;
    }
}
