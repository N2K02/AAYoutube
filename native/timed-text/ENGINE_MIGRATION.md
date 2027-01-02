# AAYouTube native application engine

The existing single native library now contains an instance-scoped Rust state
engine, alongside the native parsing, media and performance policies. JNI is
the platform boundary; the direct buffer is owned by the Android adapter and
Rust owns its state transitions. No native global singleton or long-lived JNI
reference is introduced.

State migrated in this commit:
- terminal Pause/Stop command and acknowledgement serial;
- cookie reset phase and request serial;
- WebHost playback intent, retry window and recovery deadline;
- audio-focus waiting and interruption flags.

The adapter serializes calls and preserves state when switching to managed
fallback. Existing Android scheduling, AudioFocusRequest and WebView operations
remain in Kotlin and must obey Android threading and lifecycle rules.

Remaining work for a full Rust-owned engine: persistent library and settings
storage (with backward-compatible data import), WebView command and event
orchestration beyond the migrated intent, media session and service lifecycle
execution, remaining playback and renderer state. No claim of complete
migration or performance gains until device regression testing.
