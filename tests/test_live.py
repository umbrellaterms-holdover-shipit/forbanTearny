import unittest
from unittest.mock import call, patch

from pastoral_sim.config import Config
from pastoral_sim.policies import NeverMovePolicy
from pastoral_sim.simulation import run


class LiveTests(unittest.TestCase):
    def test_events_delivered_before_daily_pause_and_results_unchanged(self):
        baseline = run(Config(days=3), NeverMovePolicy())
        events = []
        events_at_pause = []
        with patch("pastoral_sim.simulation.time.sleep",
                   side_effect=lambda seconds: events_at_pause.append(list(events))) as sleep:
            result = run(Config(days=3, live_mode=True, live_delay_seconds=0.25),
                         NeverMovePolicy(), on_event=events.append)
        self.assertEqual(sleep.call_args_list, [call(0.25)] * 3)
        self.assertEqual(events_at_pause[0], ["Day 1: SEASON wet"])
        self.assertEqual(events, result.events)
        self.assertEqual(result, baseline)

    def test_normal_mode_does_not_sleep(self):
        with patch("pastoral_sim.simulation.time.sleep") as sleep:
            run(Config(days=3), NeverMovePolicy())
        sleep.assert_not_called()

    def test_extinction_emitted_before_final_pause(self):
        config = Config(days=3, live_mode=True, shortage_loss_rate=1)
        config.sites[0].initial_water_fraction = 0
        events = []
        with patch("pastoral_sim.simulation.time.sleep") as sleep:
            result = run(config, NeverMovePolicy(), on_event=events.append)
        sleep.assert_called_once_with(config.live_delay_seconds)
        self.assertEqual(events[-1], "Day 1: FAILURE herd extinct")
        self.assertEqual(result.days_completed, 1)

    def test_invalid_delay(self):
        for delay in (-1, float("nan"), float("inf")):
            with self.subTest(delay=delay), self.assertRaisesRegex(ValueError, "Live delay"):
                run(Config(live_delay_seconds=delay), NeverMovePolicy())
