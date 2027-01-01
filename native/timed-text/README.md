# Native timed-text metadata

AAYouTube keeps its WebView playback, Android audio focus and transition logic unchanged. This module accelerates parsing timestamped **already supplied text** (for example LRC metadata); it neither accesses the network nor decodes, extracts or changes audio or video. Kotlin's original parser is the fallback when loading the Rust library or validating its result fails. The 512,000 UTF-16-unit input cap applies to both paths. Android ICU uses Unicode regex whitespace and digits, unlike the host JVM defaults: the Rust scanner detects whitespace mode and delegates non-ASCII decimal digits to the original Kotlin parser on Unicode runtimes. The device smoke checks both normal and Unicode-space results. The native wire format shares row text across equal/multiple timestamps, avoiding text amplification.

The native library loads lazily when text is parsed, a real playback pressure/recovery decision occurs, or the About page checks synthetic fixtures. Cold NORMAL sessions use the managed fast path. The APK retains all four Android ABIs. Rust 1.101.0, Android NDK 28.2.13676358 and Cargo.lock are pinned. Rust has no external crates or standard library in release builds; it uses C-owned bounded scratch, performs checked allocation-free parsing and allocation-free sorting, and keeps UTF-16 row text compact. C is a tiny JNI ABI adapter, Android and host builds are separate; no native binaries are committed.

For a local build, install Python 3, rustup, the pinned toolchain and Android targets (`aarch64-linux-android armv7-linux-androideabi x86_64-linux-android i686-linux-android`), and NDK 28.2.13676358 in the Android SDK. Gradle calls `build.py`, links with --no-undefined (including the abort-only personality referenced by precompiled core), and verifies the library LOAD alignment; release CI validates actual APK ABIs and page alignment. The About page checks actual JNI parsing of made-up metadata in the release-emulator run.

Tests: `cargo +1.101.0 test --manifest-path native/timed-text/Cargo.toml --locked`. CI also runs Kotlin/JNI parity on deterministic synthetic strings and randomized malformed UTF-16, with warmed interleaved parser timings for realistic and larger batches. It measures the prior stable and new APK's size, startup, app PSS and idle process CPU on one emulator, using offline idle (isolated Chromium renderer excluded). These are component/idle measurements, not a claim of smoother WebView playback or physical battery improvement.

The original Rust adaptive performance decision evaluates bounded scalar thermal, battery, memory, CPU, drop and buffering signals with the existing precedence, immediate escalation and one-level-at-a-time recovery hysteresis. Android keeps the clocks, state, scheduling, rendering and user controls. A missing/invalid native result uses the exact managed policy. Host parity tests compare 8,000 synthetic transitions against the managed reference and About verifies both Rust entry points in the packaged application. No playback extraction, new background work or physical battery-saving claim.

The same static core now owns bounded Smart Song signal evaluation and return-time learning (not media extraction or transport). It returns a packed result for existing diagnostic wording and native-independent Kotlin fallback. Visible phone playback retains the cold managed fast path. Tests exhaust all 512 flag combinations, return-learning edge cases and native parity; the same signed About fixture exercises the native policy. No changes to player scheduling, renderer handoff, user settings, audio capture or network traffic.

### Existing player-state metadata
Large canonical app-owned WebView state reports now pass through one
dependency-free Rust UTF-16 scan (maximum 65,536 units, at most 40 retained
queue entries). Rust returns checked source ranges and scalar flags; Kotlin
retains the original Snap model, numeric conversion, renderer generation,
position/hand-over, and UI/platform logic. Small, escaped, noncanonical,
unsupported, malformed or unavailable-native inputs continue through the
original JSONObject decoder. No media access, transfer, extraction or play
control was added. Cold empty/small reports do not map the native engine.
Host JNI parity: 600 generated reports, default/malformed/escaped/coercion
fallback, capped queues, invalid native result; existing About verified
synthetic check invokes the real decoder in the signed R8 candidate. Warm
JDK21/Rust1.101.0 comparison, 24 alternating 1,000-report batches, synthetic
709-character/8-entry and 2,593-character/40-entry state reports:
- 8 entries: median 12.29→1.61 us/report; Java thread allocation
  14,144→3,144 bytes/report.
- 40 entries: median 39.82→4.13 us/report; Java thread allocation
  50,088→11,960 bytes/report.
Native call-local buffer/UTF16 access not included in Java allocation figures;
these are host fixture measurements, not a physical-device CPU/battery claim.
