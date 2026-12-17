import os
import unittest
from unittest.mock import patch

import simulator


class SimulatorTests(unittest.TestCase):
    def test_load_config_requires_credentials(self):
        with patch.dict(os.environ, {}, clear=True):
            with self.assertRaises(SystemExit) as ctx:
                simulator.load_config()
            self.assertEqual(ctx.exception.code, 1)

    def test_load_config_clamps_interval_and_normalizes_invalid_mode(self):
        env = {
            "SIM_USERNAME": "sim-agent",
            "SIM_PASSWORD": "test-password",
            "SIM_INTERVAL_SECONDS": "0.05",
            "SIM_MODE": "invalid_mode",
            "SIM_TARGET_SERVICE": "payment_gw",
            "SIM_API_URL": "http://api:8080/",
        }
        with patch.dict(os.environ, env, clear=True):
            cfg = simulator.load_config()

        self.assertEqual(cfg["interval"], 0.2)
        self.assertEqual(cfg["mode"], "mixed")
        self.assertEqual(cfg["target_service"], "PAYMENT_GW")
        self.assertEqual(cfg["api_url"], "http://api:8080")

    def test_build_event_normal_mode(self):
        event = simulator.build_event("normal", "BOOKING_SYNC")
        self.assertIn(event["serviceCode"], simulator.SERVICES)
        self.assertEqual(event["eventType"], "SUCCESS")
        self.assertEqual(event["httpStatus"], 200)
        self.assertGreaterEqual(event["latencyMs"], 60)

    def test_build_event_error_spike_targets_selected_service(self):
        event = simulator.build_event("error_spike", "PAYMENT_GW")
        self.assertEqual(event["serviceCode"], "PAYMENT_GW")
        self.assertIn(event["eventType"], {"ERROR", "TIMEOUT", "INVALID_PAYLOAD"})
        self.assertIn(event["httpStatus"], {500, 504, 422})

    def test_build_event_high_latency_mode(self):
        event = simulator.build_event("high_latency", "NOTIFY_EMAIL")
        self.assertEqual(event["eventType"], "WARNING")
        self.assertEqual(event["httpStatus"], 200)
        self.assertGreaterEqual(event["latencyMs"], 1500)
        self.assertLessEqual(event["latencyMs"], 4500)


if __name__ == "__main__":
    unittest.main()