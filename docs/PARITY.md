# Desktop v8.44.66 > Android 1.0.0 release gates

This is an internal engineering checklist, not a feature-parity claim. The desktop baseline contains roughly 36,785 lines of Python app modules, much of which is Windows/Qt-specific. The Android source is newly written, not the former mobile preview.

| Feature cluster | New Android checkpoint | Required before Stable |
|---|---|---|
| Main analyzer | Real metadata/format list, title, basic thumbnail, cancel old generation | Device/network tests, playlist expansion validation, platform-specific metadata, UI latency |
| Download | yt-dlp runtime adapter, exact selector, progress, verified output, private staging, MediaStore | Genuine device test across YouTube, TikTok, direct media; supported format/error handling including video-only and audio-only inputs |
| Native fallback | Strict anonymous > cookies > local recovery > alternate native, no external calls | Prove ordering using injectable/mock and actual provider failure cases; consent/availability gates for any external provider |
| Other Media | Separate queue and platform folders; common history | Pinned gallery-dl now provides image extraction and local gallery; verify each supported platform, music extraction and consented resolvers |
| Live | Public IDN/SHOWROOM/HLS and room-bound TikTok FLV lookup, FFmpeg TS segmentation and reconnect/finalize; generic yt-dlp fallback | Actual provider validation, exact-height and disconnect/finalization tests, realistic background tests |
| Live chat | Optional local SHOWROOM comment capture on direct live and estimated player replay | Validate on actual stream; add missing live sources, timing calibration and optional floating chat |
| History and library | Atomic queue, search, retry, play, share, remove record without deleting media | Missing/moved file recovery, filters, rename/export/delete media with confirmation, file matching |
| Music | M4A extraction, native player with saved imported LRC media-clock sync, offset, animation, seek/speed/mute | Music studio/search, artwork/metadata, automatic lyrics lookup and persist sidecars, playback queue, validate timing and effects |
| Media tools | PNG snapshot; FFmpeg conversion, clip, remux, shift audio and normalize | Real mobile codec/operation tests, subtitle management |
| Statistics | Local counts, known bytes, available files, by source | Local bytes and durations, history and site analytics, resource-safe sampling |
| Settings | Parallelism/logging/theme/cookies, settings backup/restore | Complete categories, full app-data backup, preferences and localization, hardware-aware optional features |
| UI | Native dark/light palette, original matrix icon, small navigation, dotted progress | Matrix progress/clock/animations, full English/Indonesian localization, accessible contrast and phone layout tests |
| Dynamic Island | Native ongoing foreground progress notification | Optional overlay, independent lyric/download settings, platform restrictions |
| Diagnostics | Bounded local crash/event logs and export | More detailed process errors with redaction, behavior checks, no automatic uploads |
| Security and storage | HTTPS URL validation, no shell interpolation, scoped storage, no backups of credentials | Content authorization, storage-full and permission revocation tests; ensure proper cookie handling and partial cleanup |
| Build | Authorized fresh repo internal-build: run #3 compiled, passed lint, emulator smoke and ARM signature verification; latest edits pending CI | Green compile, lint, JVM/supervisor checks, emulator smoke tests, actual signed device installs for chosen ABI |
| Real-world stability | Unverified | Repeated target-phone tests; background/foreground transitions; network disconnect, cancellation and restart; exact-quality test; resource measurements; signing continuity |
| Release | Not released | No public Alpha/Beta. Promote to version 1.0.0 Stable only after relevant implementation and verification gates pass; disclose any Android-imposed limits |

## External provider policy

Never run an external service after any successful verified native attempt. Never publish a video that silently mismatches the selected height. Access must be authorized. Provider failures must remain visible. Any optional network-provider fallback must be independently authorized by the user and reviewed before activation.

## Upstream reference

- Runtime packaging and ABI/API reference: upstream youtubedl-android 0.18.1, https://github.com/yausername/youtubedl-android/tree/0.18.1 (dependency only, no former mobile app code).
- Android foreground service time limits: https://developer.android.com/develop/background-work/services/fgs/timeout.
- Review native dependency licensing (including FFmpeg, yt-dlp and Android runtime dependencies) and comply with applicable terms before public distribution.

## Desktop-first correction after OPPO A54 report
The user reported that the prior CI APK did not function; no feature-specific log was provided. The new portable desktop_core copies exact user-owned PC v8.44.66 commands, models, settings, cookies, optionaltools, music and HLS metadata modules, extracts unchanged pure format parsers, and uses an Android bridge for actual command planning/execution. Native Android UI/storage/process APIs remain Android-specific. PC defaults that require browser-cookie access, desktop tools, third-party providers, background processing, or remote-control access stay disabled.

New implementation: direct Download without mandatory Analyze; actual PC selector, quality, naming and progress protocol; subtitle/language, audio format/language, speed, fragment and metadata preferences per queued task; safe companion-file publication; categorized engine diagnostics; native HTTPS preview + download + MP3 instrumented fixture test. Local source/provenance and policy tests passed, but GitHub CI and physical device/provider tests must pass before promotion. PC Windows UI, QProcess manager, browser/WebView2 and OS-level features require native adaptations; the remaining parity gates above are still open.

Additional desktop-first port after run #5 was started: 13 original palette constants, exact Geist font files and licensed origin, original matrix glyphs, Music Studio search/format/artwork using PC policy, exact-matching optional LRCLIB lyric lookup and player auto-load of saved LRC files, UI instrumentation test that validates a usable Download button without Analyze. These remain internal engineering changes until CI and physical-device verification.
