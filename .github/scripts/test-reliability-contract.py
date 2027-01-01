#!/usr/bin/env python3
import unittest
import struct
from emulator_check import PACKAGE, active_jobs, launch_times, pss_kb, service_records, status_bar_contrast, title_matches, mobile_quality_target, audio_compatibility_target, platform_palette_signature, exact_color_pixels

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

    def test_status_bar_clock_requires_contrast_in_both_themes(self):
        w,h=400,800
        def fake(bg,ink,header):
            data=bytearray(bytes((bg,bg,bg,255))*(w*h))
            for y in range(12,24):
                for x in range(20,50):
                    at=(y*w+x)*4
                    data[at:at+4]=bytes((ink,ink,ink,255))
            return struct.pack("<III",w,h,1)+bytes(header-12)+data
        self.assertTrue(status_bar_contrast(fake(20,245,16),True))
        self.assertTrue(status_bar_contrast(fake(245,15,12),False))
        self.assertFalse(status_bar_contrast(fake(20,0,16),True))
        self.assertFalse(status_bar_contrast(fake(245,255,12),False))
        with self.assertRaises(ValueError): status_bar_contrast(b"broken",True)

    def test_grouped_title_merge_does_not_confuse_about_update_row(self):
        self.assertTrue(title_matches("About, App information", "About"))
        self.assertTrue(title_matches("About & updates", "About & updates"))
        self.assertFalse(title_matches("About & updates, Update check", "About"))
        self.assertFalse(title_matches("Playback & video", "Playback"))

    def test_palette_signature_and_matching_pixels(self):
        log="platform palette dark=true primary=AABBCC selected=223344 surface=171717 background=101010"
        self.assertEqual(("AABBCC","223344","171717","101010"),platform_palette_signature(log,True))
        self.assertIsNone(platform_palette_signature(log,False))
        data=struct.pack("<III",100,100,1)+bytes.fromhex("AABBCCFF")*10000
        self.assertGreater(exact_color_pixels(data,"AABBCC"),8)
        self.assertEqual(0,exact_color_pixels(data,"CCBBAA"))

    def test_audio_compatibility_targets_exact_button_not_explanatory_text(self):
        points = [("Audio compatibility", 80, 400),
                  ("Prefer AAC-LC or Opus only when supported", 80, 600)]
        self.assertIsNone(audio_compatibility_target(points, "Prefer AAC-LC"))
        self.assertEqual((160, 800), audio_compatibility_target(points + [("Prefer AAC-LC",160,800)], "Prefer AAC-LC"))
        self.assertIsNone(audio_compatibility_target(points + [("Prefer AAC-LC",160,800),("Prefer AAC-LC",320,800)], "Prefer AAC-LC"))
        self.assertIsNone(audio_compatibility_target([("Auto",160,800)], "Auto (default)"))

    def test_mobile_quality_target_rejects_same_wifi_label_and_overscroll(self):
        points = [("Video quality", 100, 100), ("480p", 150, 200),
                  ("Video quality on mobile data", 100, 500),
                  ("480p", 150, 600), ("Picture in picture, Small window", 100, 900)]
        self.assertEqual((150, 600), mobile_quality_target(points, "480p"))
        self.assertIsNone(mobile_quality_target(points[:3], "480p"))
        self.assertIsNone(mobile_quality_target(points[3:], "480p"))
        self.assertIsNone(mobile_quality_target(points + [("480p", 200, 650)], "480p"))

if __name__ == "__main__":
    unittest.main()
