## Experimental

- Added: Playback diagnostics list hardware support for AVC, HEVC, VP9 and AV1 on Android 10 and later.
- Changed: The decoder check runs once per app process after sustained frame drops.
- Improved: The check runs off the playback thread without changing video quality or selecting a decoder.

## Stable
- Improved: Smart Song Mode and sharp video restoration when returning from background playback.
- Fixed: Playback recovery after focus interruptions, explicit pauses and player changes.
- Added: Optional AAC-LC or Opus audio compatibility preference for supported phone WebViews.
- Improved: Background playback resource handling and diagnostics.
- Changed: Settings use grouped cards, neutral dark colors and clearer search suggestions.
