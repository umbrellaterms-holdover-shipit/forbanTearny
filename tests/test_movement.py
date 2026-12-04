import unittest

from pastoral_sim.config import Config
from pastoral_sim.models import make_sites
from pastoral_sim.policies import GreedyMobilityPolicy, NeverMovePolicy, score
from pastoral_sim.simulation import run


class MovementTests(unittest.TestCase):
    def test_only_neighbors_considered(self):
        config = Config()
        sites = make_sites(config)
        for name, site in sites.items():
            if name != "Upland":
                site.current_pasture = site.current_water = 0
        self.assertEqual(GreedyMobilityPolicy().choose("Spring", sites, config), "Spring")

    def test_illegal_policy_move_rejected(self):
        class IllegalPolicy:
            def choose(self, current, sites, config):
                return "Upland"
        with self.assertRaisesRegex(ValueError, "Illegal move"):
            run(Config(), IllegalPolicy())

    def test_travel_cost_changes_choice(self):
        config = Config()
        sites = make_sites(config)
        sites["Spring"].current_pasture = 250
        policy = GreedyMobilityPolicy()
        self.assertEqual(policy.choose("Spring", sites, config), "Crossroads")
        config.travel_weight = 10
        self.assertEqual(policy.choose("Spring", sites, config), "Spring")
        self.assertAlmostEqual(score(sites["Well"], 0.15, config), 0.5)

    def test_stay_then_alphabetical_ties(self):
        config = Config(travel_weight=0)
        sites = make_sites(config)
        policy = GreedyMobilityPolicy()
        self.assertEqual(policy.choose("Spring", sites, config), "Spring")
        sites["Spring"].current_pasture = 0
        self.assertEqual(policy.choose("Spring", sites, config), "Crossroads")
        config.sites[0].neighbors = dict(reversed(list(config.sites[0].neighbors.items())))
        self.assertEqual(policy.choose("Spring", sites, config), "Crossroads")

    def test_move_adds_water_demand_at_destination(self):
        config = Config(days=1)
        config.sites[0].initial_pasture_fraction = 0
        result = run(config, GreedyMobilityPolicy())
        self.assertEqual(result.moves, 1)
        self.assertEqual(result.days_at_site["Crossroads"], 1)
        self.assertAlmostEqual(result.minimum_water["Crossroads"], 250 - 108)
        self.assertEqual(sum(result.days_at_site.values()), 1)

    def test_stationary_stays(self):
        result = run(Config(), NeverMovePolicy())
        self.assertEqual(result.moves, 0)
        self.assertEqual(result.days_at_site["Spring"], 365)
