import math
import random

import math

class BetaProbabilityEstimate:
    def __init__(self, prior_successes=1, prior_failures=1):
        """
        Initialize with a Beta prior.
        Default (1, 1) represents a uniform prior (equal initial belief across [0, 1]).
        """
        self.alpha = prior_successes
        self.beta = prior_failures

    def update(self, successes, failures):
        """Update belief state with observed trial counts."""
        self.alpha += successes
        self.beta += failures

    @property
    def total_trials(self):
        return self.alpha + self.beta

    @property
    def mean(self):
        """Expected value (center of mass) of the probability estimate."""
        return self.alpha / self.total_trials

    @property
    def variance(self):
        """Variance of the belief distribution."""
        a = self.alpha
        b = self.beta
        n = self.total_trials
        return (a * b) / ((n ** 2) * (n + 1))

    @property
    def std_dev(self):
        """Standard deviation (spread/uncertainty) of the probability estimate."""
        return math.sqrt(self.variance)

    def density_at(self, p):
        """
        Calculate probability density at a candidate value p in [0, 1].
        Evaluates: [p^(alpha-1) * (1-p)^(beta-1)] / B(alpha, beta)
        """
        if not (0 <= p <= 1):
            return 0.0
        
        # Scaling factor: Beta function B(alpha, beta) using Gamma functions
        # For integers: Gamma(k) = (k - 1)!
        log_beta_const = (
            math.lgamma(self.alpha) 
            + math.lgamma(self.beta) 
            - math.lgamma(self.total_trials)
        )
        
        # Unnormalized log-likelihood
        log_likelihood = (self.alpha - 1) * math.log(p) + (self.beta - 1) * math.log(1 - p)
        
        return math.exp(log_likelihood - log_beta_const)


class AccumulativeBetaProbabilityEstimate:
    def __init__(self, prior_successes=1, prior_failures=1):
        """Uniform prior by default: Beta(1, 1)."""
        self.alpha = prior_successes
        self.beta = prior_failures

    def update(self, outcome):
        """Update with a single outcome: 1 for Head, 0 for Tail."""
        if outcome == 1:
            self.alpha += 1
        elif outcome == 0:
            self.beta += 1

    @property
    def total_trials(self):
        return self.alpha + self.beta

    @property
    def mean(self):
        """Posterior mean: expected probability of the next flip being Heads (1)."""
        return self.alpha / self.total_trials

    @property
    def std_dev(self):
        """Standard deviation (epistemic uncertainty) of the probability estimate."""
        n = self.total_trials
        var = (self.alpha * self.beta) / ((n ** 2) * (n + 1))
        return math.sqrt(var)


class BayesianCoinPredictor:
    def __init__(self, prior_heads=1, prior_tails=1):
        self.model = AccumulativeBetaProbabilityEstimate(prior_heads, prior_tails)
        self.history = []

    def predict_next(self):
        """
        Under Squared Error Loss, the optimal Bayesian point prediction 
        for the next Bernoulli trial is the posterior mean.
        """
        return self.model.mean

    def observe_and_evaluate(self, actual_outcome):
        """
        1. Predict P(Heads) before seeing the outcome.
        2. Record loss against actual outcome (1 or 0).
        3. Update belief state.
        """
        predicted_p = self.predict_next()
        std_dev = self.model.std_dev

        # Clip predictions slightly to avoid log(0) in numerical evaluation
        p_clipped = max(1e-12, min(1 - 1e-12, predicted_p))
        
        # 1. Log Loss: -[y * log(p) + (1-y) * log(1-p)]
        log_loss = -(actual_outcome * math.log(p_clipped) + (1 - actual_outcome) * math.log(1 - p_clipped))

        # 2. Brier Score: (p - y)^2
        brier_score = (predicted_p - actual_outcome) ** 2

        # Record snapshot
        self.history.append({
            "trial": self.model.total_trials - 1,  # n observed so far
            "predicted_p": predicted_p,
            "std_dev": std_dev,
            "actual": actual_outcome,
            "log_loss": log_loss,
            "brier_score": brier_score,
        })

        # Bayesian update
        self.model.update(actual_outcome)

    @property
    def cumulative_log_loss(self):
        return sum(h["log_loss"] for h in self.history) / len(self.history) if self.history else 0.0

    @property
    def cumulative_brier_score(self):
        return sum(h["brier_score"] for h in self.history) / len(self.history) if self.history else 0.0


# --- Simulation Run ---
if __name__ == "__main__":
    #random.seed(42)

    # True physical bias of the coin (70% Heads)
    TRUE_P = 0.70
    NUM_FLIPS = 1000

    predictor = BayesianCoinPredictor(prior_heads=1, prior_tails=1)

    # Generate flip sequence: 1 = Heads, 0 = Tails
    flips = [1 if random.random() < TRUE_P else 0 for _ in range(NUM_FLIPS)]

    print(f"{'Trial':<6} | {'Pred P(H)':<10} | {'Uncertainty (StdDev)':<22} | {'Outcome':<8} | {'Log Loss':<10} | {'Brier Score':<11}")
    print("-" * 80)

    for idx, outcome in enumerate(flips):
        predictor.observe_and_evaluate(outcome)
        
        # Print progress snapshot at key intervals
        if idx in [0, 1, 2, 4, 9, 24, 49, 99]:
            last = predictor.history[-1]
            print(
                f"{last['trial']:<6} | "
                f"{last['predicted_p']:<10.4f} | "
                f"{last['std_dev']:<22.4f} | "
                f"{'Heads' if outcome == 1 else 'Tails':<8} | "
                f"{last['log_loss']:<10.4f} | "
                f"{last['brier_score']:<11.4f}"
            )

    print("-" * 80)
    print(f"Final Model Assessment over {NUM_FLIPS} flips:")
    print(f"  True Underlying Probability: {TRUE_P:.2f}")
    print(f"  Final Predicted P(Heads)   : {predictor.predict_next():.4f}")
    print(f"  Final Epistemic Uncertainty: {predictor.model.std_dev:.4f}")
    print(f"  Average Log Loss           : {predictor.cumulative_log_loss:.4f}")
    print(f"  Average Brier Score        : {predictor.cumulative_brier_score:.4f}")
