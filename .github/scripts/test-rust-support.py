#!/usr/bin/env python3
import struct
import unittest
from pathlib import Path
from verify_timed_text_apk import load_alignments
from measure_rust_baseline import parse_cpu_stat

class RustSupportTest(unittest.TestCase):
    def test_elf32_and_elf64_alignment(self):
        for bits in (1, 2):
            elf = bytearray(160)
            elf[:6] = b"\x7fELF" + bytes((bits,1))
            if bits == 1:
                struct.pack_into("<I", elf, 28, 64)
                struct.pack_into("<HH", elf, 42, 32, 1)
                struct.pack_into("<I", elf, 64+28, 16384)
            else:
                struct.pack_into("<Q", elf, 32, 64)
                struct.pack_into("<HH", elf, 54, 56, 1)
                struct.pack_into("<Q", elf, 64+48, 16384)
            struct.pack_into("<I", elf, 64, 1)
            self.assertEqual([16384], load_alignments(elf))
    def test_generated_jni_uses_variant_api(self):
        build = (Path(__file__).resolve().parents[2] / "app/build.gradle.kts").read_text()
        self.assertIn("addGeneratedSourceDirectory(task, BuildRustTimedTextTask::jniOutput)", build)
        self.assertIn("@get:OutputDirectory abstract val jniOutput", build)
        self.assertNotIn('.jniLibs.srcDir(', build)
    def test_lean_link_rejects_undefined_symbols(self):
        script = (Path(__file__).resolve().parents[2] / "native/timed-text/build.py").read_text()
        self.assertEqual(2, script.count("--no-undefined"))
    def test_cpu_stat_with_weird_comm(self):
        rest = ["S"] + [str(i) for i in range(4, 25)]
        self.assertEqual((29,22), parse_cpu_stat("123 (fake process ) name) " + " ".join(rest)))
        self.assertIsNone(parse_cpu_stat("not a sample"))

if __name__ == "__main__":
    unittest.main()
