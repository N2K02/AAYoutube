#!/usr/bin/env python3
"""Build the dependency-free Rust/JNI component. No downloads; CI installs pins."""
import argparse
import os
from pathlib import Path
import platform
import subprocess

HERE = Path(__file__).resolve().parent
RUST = "1.101.0"
NDK = "28.2.13676358"
ABIS = {
    "arm64-v8a": ("aarch64-linux-android", "aarch64-linux-android26"),
    "armeabi-v7a": ("armv7-linux-androideabi", "armv7a-linux-androideabi26"),
    "x86_64": ("x86_64-linux-android", "x86_64-linux-android26"),
    "x86": ("i686-linux-android", "i686-linux-android26"),
}


def run(*args):
    print("+", " ".join(map(str, args)), flush=True)
    subprocess.run([str(a) for a in args], cwd=HERE, check=True)


def cargo(target_dir, target=None):
    args = ["cargo", "+" + RUST, "build", "--release", "--locked", "--offline", "--features", "lean",
            "--target-dir", target_dir]
    if target:
        args += ["--target", target]
    run(*args)
    return target_dir / (target or "") / "release" / "libaay_timed_text.a"


def android(sdk, out, target_dir, abis=tuple(ABIS)):
    host = {"Linux": "linux-x86_64", "Darwin": "darwin-x86_64",
            "Windows": "windows-x86_64"}.get(platform.system())
    if not host:
        raise SystemExit("Unsupported Android NDK host")
    toolchain = sdk / "ndk" / NDK / "toolchains" / "llvm" / "prebuilt" / host
    exe = ".exe" if platform.system() == "Windows" else ""
    clang = toolchain / "bin" / ("clang" + exe)
    readelf = toolchain / "bin" / ("llvm-readelf" + exe)
    if not clang.is_file():
        raise SystemExit(f"Install Android NDK {NDK}: cannot find {clang}")
    for abi in abis:
        target, clang_target = ABIS[abi]
        archive = cargo(target_dir, target)
        folder = out / abi
        folder.mkdir(parents=True, exist_ok=True)
        library = folder / "libaay_timed_text.so"
        run(clang, "--target=" + clang_target, "-O2", "-shared", "-fPIC",
            "-Wall", "-Wextra", "-Werror", "-Wl,--no-undefined,--gc-sections,--exclude-libs,ALL",
            "-Wl,-z,max-page-size=16384,-z,common-page-size=16384,-s",
            HERE / "bridge.c", archive, "-ldl", "-lm", "-llog", "-o", library)
        report = subprocess.check_output([str(readelf), "-lW", str(library)], text=True)
        loads = [line.split() for line in report.splitlines() if line.strip().startswith("LOAD ")]
        if not loads or any(int(line[-1], 16) < 16384 for line in loads):
            raise SystemExit("Rust native library missing 16KiB load alignment: " + abi)
        symbols = subprocess.check_output([str(readelf), "--dyn-syms", "-W", str(library)], text=True)
        leaked = [line for line in symbols.splitlines() if " UND " in line and
                  ("rust_eh_personality" in line or "rust_begin_unwind" in line)]
        jni = [line for line in symbols.splitlines() if "Java_com_aayoutube_app_NativeTimedTextBridge_parsePacked" in line
               and " UND " not in line]
        policy = [line for line in symbols.splitlines() if "Java_com_aayoutube_app_NativeTimedTextBridge_performanceStep" in line and " UND " not in line]
        song = all(any("Java_com_aayoutube_app_NativeTimedTextBridge_" + method in line and " UND " not in line
                       for line in symbols.splitlines()) for method in ("songDecision", "songAverage"))
        state = any("Java_com_aayoutube_app_NativeTimedTextBridge_playerState" in line and " UND " not in line
                    for line in symbols.splitlines())
        diagnostic = any("Java_com_aayoutube_app_NativeTimedTextBridge_mediaVersionValid" in line and " UND " not in line
                         for line in symbols.splitlines())
        media_policy = any("Java_com_aayoutube_app_NativeTimedTextBridge_mediaPolicy" in line and " UND " not in line
                           for line in symbols.splitlines())
        media_clock = any("Java_com_aayoutube_app_NativeTimedTextBridge_mediaClock" in line and " UND " not in line
                          for line in symbols.splitlines())
        queue = any("Java_com_aayoutube_app_NativeTimedTextBridge_queueUnique" in line and " UND " not in line
                    for line in symbols.splitlines())
        library_keep = any("Java_com_aayoutube_app_NativeTimedTextBridge_libraryKeep" in line and " UND " not in line
                           for line in symbols.splitlines())
        removed_app_dispatch = any("Java_com_aayoutube_app_NativeTimedTextBridge_appDispatch" in line and " UND " not in line
                            for line in symbols.splitlines())
        if leaked or not jni or not policy or not song or not state or not diagnostic or not media_policy or not media_clock or not queue or not library_keep or removed_app_dispatch:
            raise SystemExit("Rust native loader symbol contract failed: " + abi)
        print(f"RUST-APK-LIB {abi} bytes={library.stat().st_size} LOAD alignment>=16KiB", flush=True)


def host(out, target_dir):
    if platform.system() != "Linux":
        raise SystemExit("Host JNI parity build is supported by Linux CI")
    java = Path(os.environ["JAVA_HOME"])
    archive = cargo(target_dir)
    out.mkdir(parents=True, exist_ok=True)
    library = out / "libaay_timed_text.so"
    run("cc", "-O2", "-shared", "-fPIC", "-Wall", "-Wextra", "-Werror",
        "-I" + str(java / "include"), "-I" + str(java / "include" / "linux"),
        "-Wl,--no-undefined,--gc-sections,--exclude-libs,ALL,-s", HERE / "bridge.c", archive,
        "-lpthread", "-ldl", "-lm", "-lrt", "-lutil", "-o", library)
    print(f"RUST-HOST-LIB bytes={library.stat().st_size}", flush=True)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--android-sdk", type=Path)
    p.add_argument("--host", action="store_true")
    p.add_argument("--abi", choices=tuple(ABIS), action="append", help="Limit Android ABI build; default all")
    p.add_argument("--output", type=Path, required=True)
    p.add_argument("--target-dir", type=Path, required=True)
    a = p.parse_args()
    if a.host == bool(a.android_sdk):
        p.error("Select exactly one build (host or Android SDK)")
    output, target = a.output.resolve(), a.target_dir.resolve()
    if a.host:
        host(output, target)
    else:
        android(a.android_sdk.resolve(), output, target, tuple(dict.fromkeys(a.abi or ABIS)))


if __name__ == "__main__":
    main()
