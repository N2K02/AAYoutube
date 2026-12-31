#!/usr/bin/env python3
import unittest
from emulator_check import PACKAGE, active_jobs, launch_times, pss_kb, service_records

class ReliabilityParserTest(unittest.TestCase):
    def test_cold_start(self):
        self.assertEqual(launch_times("Status: ok\nTotalTime: 456\nWaitTime: 489\n"), {"totaltime":456,"waittime":489})
        self.assertEqual(launch_times("not available"), {})
    def test_process_pss(self):
        self.assertEqual(pss_kb("TOTAL PSS: 1042\nTOTAL PSS: 322\n"),1364)
        self.assertIsNone(pss_kb("No process found"))
    def test_quit_resources(self):
        self.assertEqual(service_records("No services match"), [])
        self.assertTrue(service_records(f"* ServiceRecord{{abc u0 {PACKAGE}/.PlaybackService}}"))
        self.assertFalse(active_jobs(f"Registered jobs:\n{PACKAGE}/.worker\nActive jobs:\nPending jobs:\n{PACKAGE}/.worker"))
        self.assertTrue(active_jobs(f"Active jobs:\n{PACKAGE}/.worker\nPending jobs:"))
        self.assertIsNone(active_jobs("unrecognized job state"))

if __name__ == "__main__":
    unittest.main()
