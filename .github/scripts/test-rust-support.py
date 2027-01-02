#!/usr/bin/env python3
import struct
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile, ZIP_DEFLATED
from profile_rust_memory import parse_native_maps, rust_zip_span
from verify_profile_controls import verify
from verify_timed_text_apk import load_alignments, inspect, ABIS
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
    def test_complete_shared_updater_and_arne_abi_sets(self):
        def elf(abi):
            bits, machine = {"arm64-v8a":(2,183),"armeabi-v7a":(1,40),"x86_64":(2,62),"x86":(1,3)}[abi]
            data = bytearray(160)
            data[:6] = b"\x7fELF" + bytes((bits,1))
            struct.pack_into("<H", data, 18, machine)
            if bits == 1:
                struct.pack_into("<I", data, 28, 64)
                struct.pack_into("<HH", data, 42, 32, 1)
                struct.pack_into("<I", data, 64+28, 16384)
            else:
                struct.pack_into("<Q", data, 32, 64)
                struct.pack_into("<HH", data, 54, 56, 1)
                struct.pack_into("<Q", data, 64+48, 16384)
            struct.pack_into("<I", data, 64, 1)
            return data
        with TemporaryDirectory() as tmp:
            path = Path(tmp) / "app.apk"
            def fixture(missing=False):
                with ZipFile(path, "w", compression=ZIP_DEFLATED) as z:
                    for lib in ("libaay_timed_text.so", "libn2k02_network_jni.so", "libn2k02_updater_metadata.so"):
                        for abi in ABIS:
                            if missing and lib == "libn2k02_updater_metadata.so" and abi == "x86":
                                continue
                            z.writestr(f"lib/{abi}/{lib}", elf(abi))
            fixture()
            self.assertEqual(12, len(inspect(path)))
            fixture(missing=True)
            with self.assertRaisesRegex(ValueError, "wrong native ABI entries libn2k02_updater_metadata.so"):
                inspect(path)
    def test_generated_jni_uses_variant_api(self):
        build = (Path(__file__).resolve().parents[2] / "app/build.gradle.kts").read_text()
        self.assertIn("addGeneratedSourceDirectory(task, BuildRustTimedTextTask::jniOutput)", build)
        self.assertIn("@get:OutputDirectory abstract val jniOutput", build)
        self.assertNotIn('.jniLibs.srcDir(', build)
    def test_lean_link_rejects_undefined_symbols(self):
        script = (Path(__file__).resolve().parents[2] / "native/timed-text/build.py").read_text()
        self.assertEqual(2, script.count("--no-undefined"))
    def test_native_maps_require_named_library_or_executable_zip_span(self):
        # Other base.apk mappings or non-executable header mapping are not
        # evidence that our native library was actually loaded.
        span = (0x1000, 0x5000)
        self.assertFalse(parse_native_maps("700-800 r-xp 00009000 00:00 7 /app/base.apk", span))
        self.assertFalse(parse_native_maps("700-800 r--p 00001000 00:00 7 /app/base.apk", span))
        self.assertTrue(parse_native_maps("700-800 r-xp 00003000 00:00 7 /app/base.apk", span))
        self.assertTrue(parse_native_maps("700-800 r-xp 00000000 00:00 7 /app/lib/libaay_timed_text.so", None))
        self.assertIsNone(parse_native_maps("permission denied", span))
    def test_control_payload_and_native_span_contract(self):
        with TemporaryDirectory() as tmp:
            root=Path(tmp)
            files=[root / (n+".apk") for n in ("stable","resigned","candidate","omitted")]
            for i, f in enumerate(files):
                with ZipFile(f,"w") as z:
                    z.writestr("classes.dex", b"made-up-dex")
                    z.writestr("META-INF/CERT.RSA", bytes([i]))
                    if i == 2:
                        for abi in ("x86_64","x86","arm64-v8a","armeabi-v7a"):
                            z.writestr(f"lib/{abi}/libaay_timed_text.so", b"fake-elf")
            verify(*files)
            span=rust_zip_span(files[2],"x86_64")
            self.assertEqual(len(b"fake-elf"), span[1]-span[0])
            self.assertIsNone(rust_zip_span(files[3],"x86_64"))
            with ZipFile(files[3],"a") as z: z.writestr("unexpected",b"bad")
            with self.assertRaises(ValueError): verify(*files)
    def test_cpu_stat_with_weird_comm(self):
        rest = ["S"] + [str(i) for i in range(4, 25)]
        self.assertEqual((29,22), parse_cpu_stat("123 (fake process ) name) " + " ".join(rest)))
        self.assertIsNone(parse_cpu_stat("not a sample"))

if __name__ == "__main__":
    unittest.main()
