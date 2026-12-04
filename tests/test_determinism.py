import copy
import unittest

from pastoral_sim.config import Config
from pastoral_sim.policies import GreedyMobilityPolicy, NeverMovePolicy
from pastoral_sim.simulation import run


class DeterminismTests(unittest.TestCase):
    def test_repeated_runs_and_initial_state_isolation(self):
        config = Config(seed=42)
        original = copy.deepcopy(config)
        for policy in (NeverMovePolicy(), GreedyMobilityPolicy()):
            first = run(config, policy)
            run(config, NeverMovePolicy())
            self.assertEqual(first, run(config, policy))
            self.assertEqual(sum(first.days_at_site.values()), first.days_completed)
        self.assertEqual(config, original)

    def test_exactly_six_sites_required(self):
        config = Config()
        config.sites.pop()
        with self.assertRaises(ValueError):
            run(config, NeverMovePolicy())
