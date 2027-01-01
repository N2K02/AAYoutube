# Audio playback

Playback uses Chromium's native media output without app-owned sound processing or a system-mix audio effect. Validate playback, interruptions, Android Auto and Bluetooth on hardware.

## Adaptive background decoder policy

The independent **Suspend background video decoding** setting defaults to on. The low background quality setting remains a separate choice. The phone player first attempts track deselection if the WebView exposes independently selectable video and enabled audio tracks. Otherwise it can try Chromium's hidden-page optimization once playback is settled. No secondary audio stream, media extraction, custom codec or modified WebView is introduced. Visible video, PiP, mini player, ads, live streams and car projection retain existing safeguards; Android Auto retained audio is not forced into hidden-page suspension because its projection lifecycle is distinct.

Chromium owns its codecs. Its [background optimization implementation](https://chromium.googlesource.com/chromium/src/+/HEAD/third_party/blink/renderer/platform/media/web_media_player_impl.cc) checks stream characteristics and playback state; it can decline suspension and transitions may cause a brief audio gap. Media3 [track selection](https://developer.android.com/reference/androidx/media3/common/TrackSelectionParameters.Builder) can disable video for an app-owned supported source, but cannot configure Chromium's codec. A separate native player or custom WebView is not a drop-in replacement and is not included.

Acceptance on a physical phone: compare screen-on background and screen-off playback, next track, explicit pause/resume, network interruption and foreground/PiP/car return. Require advancing media clock, valid same-stream counters and zero observed video frames across repeated stable windows. PERF logs expose decoderMode, frameCountersValid, clockProgressMs and decodedFrames (-1 means unavailable). The browser counter is evidence, not a hardware-codec release proof. Compare ADB CPU/thermal samples before and after, without treating one sample as an average.
