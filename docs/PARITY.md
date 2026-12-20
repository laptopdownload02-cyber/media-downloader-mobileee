# Desktop v8.44.66 > Android 1.0.0 release gates

This is an internal engineering checklist, not a feature-parity claim. The desktop baseline contains roughly 36,785 lines of Python app modules, much of which is Windows/Qt-specific. The Android source is newly written, not the former mobile preview.

| Feature cluster | New Android checkpoint | Required before Stable |
|---|---|---|
| Main analyzer | Real metadata/format list, title, basic thumbnail, cancel old generation | Device/network tests, playlist expansion validation, platform-specific metadata, UI latency |
| Download | yt-dlp runtime adapter, exact selector, progress, verified output, private staging, MediaStore | Genuine device test across YouTube, TikTok, direct media; supported format/error handling including video-only and audio-only inputs |
| Native fallback | Strict anonymous > cookies > local recovery > alternate native, no external calls | Prove ordering using injectable/mock and actual provider failure cases; consent/availability gates for any external provider |
| Other Media | Separate queue and platform folders; common history | Photo/gallery and music extraction, full platform matrix, consented resolvers, per-platform validation |
| Live | Generic supported yt-dlp live link plus desktop-port public IDN/SHOWROOM/HLS lookup; user stop with process-group signal | Direct FFmpeg/HLS/FLV adapters, actual IDN/SHOWROOM device validation and TikTok resolver, configurable disconnect recovery, retain usable partial files, realistic background tests |
| Live chat | Not implemented | Capture, persistence, replay, optional floating chat with Android-safe UI/permissions |
| History and library | Atomic queue, search, retry, play, share, remove record without deleting media | Missing/moved file recovery, filters, rename/export/delete media with confirmation, file matching |
| Music | M4A extraction, native player with imported LRC media-clock sync, offset, animation, seek/speed/mute | Music studio/search, artwork/metadata, automatic lyrics lookup and persist sidecars, playback queue, validate timing and effects |
| Media tools | Basic PNG snapshot and playlist expansion | Conversion/cutting, repair and sync, subtitle management |
| Statistics | Local counts, known bytes, available files, by source | Local bytes and durations, history and site analytics, resource-safe sampling |
| Settings | Parallelism/logging/theme/cookies, settings backup/restore | Complete categories, full app-data backup, preferences and localization, hardware-aware optional features |
| UI | Native dark/light palette, original matrix icon, small navigation, native controls | Matrix progress/clock/animations, full English/Indonesian localization, accessible contrast and phone layout tests |
| Dynamic Island | Not implemented | Android-specific passive notification or optional overlay, independent lyric/download settings, platform restrictions |
| Diagnostics | Bounded local crash/event logs and export | More detailed process errors with redaction, behavior checks, no automatic uploads |
| Security and storage | HTTPS URL validation, no shell interpolation, scoped storage, no backups of credentials | Content authorization, storage-full and permission revocation tests; ensure proper cookie handling and partial cleanup |
| Build | GitHub Actions workflow written; user provided fresh repo; GitHub integration returned 403 for initial write; no run yet | Green compile, lint, JVM/supervisor checks, emulator smoke tests, actual signed device installs for chosen ABI |
| Real-world stability | Unverified | Repeated target-phone tests; background/foreground transitions; network disconnect, cancellation and restart; exact-quality test; resource measurements; signing continuity |
| Release | Not released | No public Alpha/Beta. Promote to version 1.0.0 Stable only after relevant implementation and verification gates pass; disclose any Android-imposed limits |

## External provider policy

Never run an external service after any successful verified native attempt. Never publish a video that silently mismatches the selected height. Access must be authorized. Provider failures must remain visible. Any optional network-provider fallback must be independently authorized by the user and reviewed before activation.

## Upstream reference

- Runtime packaging and ABI/API reference: upstream youtubedl-android 0.18.1, https://github.com/yausername/youtubedl-android/tree/0.18.1 (dependency only, no former mobile app code).
- Android foreground service time limits: https://developer.android.com/develop/background-work/services/fgs/timeout.
- Review native dependency licensing (including FFmpeg, yt-dlp and Android runtime dependencies) and comply with applicable terms before public distribution.
