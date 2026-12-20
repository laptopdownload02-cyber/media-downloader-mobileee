# Media Downloader Android

Independent Android implementation of the user-owned Media Downloader desktop project (desktop baseline v8.44.66). The previous mobile app and repository are **not** used as the source. This is internal working source (the user-selected repository is public) for the first eventual complete version, 1.0.0. Do not deliver incremental builds or checkpoints as releases. It is not a stable APK or a public Alpha/Beta release.

## Build entirely on GitHub

The user-authorized repository is `laptopdownload02-cyber/media-downloader-mobileee`. The working branch is `internal-build`; the original mobile repo is unchanged. No official release is published. GitHub Actions provisions Android SDK 35, JDK 17 and Gradle 8.9, tests the Python supervisor and Java core, compiles/lints the Android app, and runs instrumented tests in an Android 10 emulator. Only if the complete job succeeds will temporary debug-signed ARM64/ARMv7 APKs and checksums be uploaded as internal artifacts. Stable requires durable signing, external provider and OPPO A54 tests, and applicable parity verification. Never commit credentials, keystores, cookies or private diagnostics.

No Android Studio installation is required. GitHub Actions availability and runtime depend on the account and hosted runner.

## New implementation

- Pure Java core for Android queue and storage validation, plus the exact portable PC v8.44.66 Python command policy and metadata parser. `desktop_core/PROVENANCE.json` records unchanged source hashes; `bridge.py` adapts paths, process supervision, authorized cookie snapshots, direct source audio extraction and exact live quality.
- Native Android Views, intentionally independent of the old mobile code. Low initial concurrency (one active transfer by default) for ordinary hardware; no background browser, idle polling, or automatic external providers.
- Upstream pinned yt-dlp/Python and FFmpeg libraries provide native runtime dependencies. The app owns an independent Python subprocess supervisor with bounded cancellation, signal escalation, parent-loss detection, and a per-operation cancel marker. There are no shell command strings assembled from media URLs.
- Preview uses the actual PC metadata parser on yt-dlp results, with bounded response and latest-only cancellation. Analysis is optional: direct Download always works from a valid URL, and errors retain safe diagnostic categories.
- Persisted task state with atomic storage, guarded transitions, interrupted-state recovery, duplicate suppression, history, retry and record removal. Any persisted queue error blocks further unsafe writes.
- Scoped native attempts: anonymous first, configured authorized cookies only on failure, then bounded native recovery and alternate native stream selection. External providers are not enabled; any third-party use must remain explicit and last-resort. Requested exact height is constrained on every video attempt and verified before publication; no automatic 720p substitute for 1080p.
- Per-task private staging; verify media tracks, duration and requested resolution using Android MediaExtractor. Copy to shared Downloads using MediaStore pending rows and a durable publication receipt. Recovered publication prevents automatic duplicate output. Completed media can be played via native VideoView and shared.
- Basic generic yt-dlp live stream mode and cancellation exists if analysis resolves a supported live source. Added portable public IDN/SHOWROOM/HLS room/manifest lookup from the user-owned desktop source, with strict exact-height selection, generic yt-dlp stream route and fallback. Added direct FFmpeg TS segment recording with HLS/room-bound TikTok FLV, reconnect and final MP4 remux with height verification. Optional SHOWROOM public chat saves locally for estimated replay. Real providers, reconnect behavior and long recording remain unverified; automatic watch/scheduler and other chat providers are missing.
- Separate Other Media queue/destination routing; shared finished history. Batch links and playlist expansion into up to 100 individually verified tasks. Native playback additions: persistent manual LRC import, actual media-clock synchronization, signed persisted lyric offset, typewriter/word animation, seek/speed/mute, and PNG snapshots. Local statistics and settings JSON backup/restore exclude private cookies. Actual site coverage depends on yt-dlp. Dedicated gallery/image route with pinned gallery-dl and native gallery viewer; local FFmpeg conversion, trim, remux, sync and audio tools are included but not device-tested.
- Studio Carbon/Paper native palette, original matrix launcher icon, compact navigation; settings for bounded concurrency, private cookie import/removal, local crash/event logs, diagnostics export and runtime check.
- Android 10+ target, compile/target SDK 35, ARM64 / ARMv7 physical APK splits and x86_64 emulator. OPPO A54 is the primary intended test device; actual Android version, OS ABI, storage and device playback remain unverified.
- Android 15 dataSync timeout callback stops active tasks. Android background limits and OEM battery behavior mean unattended recording cannot be promised. No unrestricted storage permission, overlay permission, remote control, or auto-provider fallback is requested.

## Validation

Performed locally on Linux:
- 52 pure Java policy/lyric/tool-plan checks (Java 21 compiler module, source/target 17).
- 26 Python tests including exact PC source provenance and policy contracts, process-supervisor, live and chat checks.
- Parsed Java syntax (29 files), XML resources, GitHub workflow YAML.
- Original generated one-second 720p/audio video fixture checked with FFprobe.

GitHub Actions run #3 (commit before the latest TikTok/comment/lyric persistence edits) passed compile, lint, Android 10 emulator smoke tests and ARM APK signature verification. The latest edits require a fresh run. No stable release has been published.

Not performed locally: Android/resource linking, lint on Android SDK, APK signing/build, emulator instrumentation, device runtime, external provider connections, performance or battery behavior. The GitHub workflow is supplied to run those checks. Instrumented tests cover actual packaged Python/yt-dlp and FFmpeg invocation, media quality validation with a generated video, MediaStore publication/recovery, and persistent queue behavior. They do not prove any external website works.

See `docs/PARITY.md` for remaining work. Only promote to stable after every applicable gate is passed. All downloads must be authorized by the source owner and user.

Latest internal changes use PC command generation for actual downloads, persistent download preferences snapshotted per task, native scoped companion-file publication for subtitles/artwork, file naming from PC output and format-aware verification. New emulator instrumentation downloads a real HTTPS video fixture and converts its audio to MP3; its outcome is pending CI. This is not proof of provider compatibility or complete feature parity.

PC appearance port: 13 exact PC theme palettes, bundled Geist regular/bold with OFL license and origin, 7x7 PC matrix arrow and 3x5 progress readout. Music Studio invokes the desktop search and format functions, queues verified audio downloads, optionally saves matching LRCLIB synced lyrics, and lists saved tracks. These additions need current CI runtime and real device/provider tests.
