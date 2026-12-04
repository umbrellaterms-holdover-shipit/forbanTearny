import unittest

from pastoral_sim.config import Config
from pastoral_sim.models import make_sites, regenerate, season_for_day
from pastoral_sim.policies import NeverMovePolicy
from pastoral_sim.simulation import herd_loss, run


class ResourceTests(unittest.TestCase):
    def test_pasture_consumption(self):
        result = run(Config(days=1, initial_herd=10, pasture_per_animal=2), NeverMovePolicy())
        self.assertEqual(result.minimum_pasture["Spring"], 480)

    def test_water_consumption(self):
        result = run(Config(days=1, initial_herd=10, water_per_animal=3), NeverMovePolicy())
        self.assertEqual(result.minimum_water["Spring"], 370)

    def test_seasonal_regeneration_and_caps(self):
        for season, pasture, water in [("wet", 45, 140), ("dry", 12, 110)]:
            site = make_sites(Config())["Spring"]
            site.current_pasture = site.current_water = 0
            regenerate(site, season)
            self.assertEqual((site.current_pasture, site.current_water), (pasture, water))
            site.current_pasture = 499
            site.current_water = 399
            regenerate(site, season)
            self.assertEqual((site.current_pasture, site.current_water), (500, 400))

    def test_season_boundaries_and_wrap(self):
        config = Config()
        self.assertEqual([season_for_day(config, d) for d in (1, 120, 121, 365, 366)],
                         ["wet", "wet", "dry", "dry", "wet"])
        config.start_day_of_year = 121
        self.assertEqual(season_for_day(config, 1), "dry")

    def test_losses_use_worst_shortage_and_round_up(self):
        self.assertEqual(herd_loss(100, 0.5, 0.8, 0.1), 8)
        self.assertEqual(herd_loss(10, 0.1, 0, 0.1), 1)
        self.assertEqual(herd_loss(10, 1, 1, 0), 0)
        self.assertEqual(herd_loss(10, 0, 0, 0.1), 0)

    def test_shortages_and_failure(self):
        config = Config(days=5, shortage_loss_rate=1)
        config.sites[0].initial_water_fraction = 0
        config.sites[0].initial_pasture_fraction = 0
        result = run(config, NeverMovePolicy())
        self.assertEqual(result.final_herd, 0)
        self.assertEqual(result.days_completed, 1)
        self.assertEqual((result.pasture_shortage_days, result.water_shortage_days), (1, 1))
        self.assertFalse(result.survived)
        self.assertIn("FAILURE", result.events[-1])

    def test_exact_demand_is_exhaustion_without_shortage(self):
        result = run(Config(days=1, initial_herd=100, pasture_per_animal=5), NeverMovePolicy())
        self.assertEqual(result.minimum_pasture["Spring"], 0)
        self.assertEqual(result.pasture_shortage_days, 0)
        self.assertEqual(result.total_lost, 0)
