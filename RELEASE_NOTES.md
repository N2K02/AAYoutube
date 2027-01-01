## Experimental
- Improved: Frequent playback-intent and focus reads now use lightweight Android state, without direct-buffer JNI copies.
- Improved: Typed session-reset and terminal-command state keeps stale callback rejection and recovery limits.
- Changed: Removed the unused native application-state ABI while retaining the Rust media and timed-text processing engines.

## Stable
- Improved: Smart Song Mode and sharp video restoration when returning from background playback.
- Fixed: Playback recovery after focus interruptions, explicit pauses and player changes.
- Added: Optional AAC-LC or Opus audio compatibility preference for supported phone WebViews.
- Improved: Background playback resource handling and diagnostics.
- Changed: Settings follow the system palette with grouped cards, neutral dark surfaces and clearer search suggestions.
