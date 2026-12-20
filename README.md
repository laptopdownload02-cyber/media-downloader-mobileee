# Media Downloader Android

Independent Android implementation of the user-owned Media Downloader desktop project (desktop baseline v8.44.66). The previous mobile app and repository are **not** used as the source. This is private working source for the first eventual complete version, 1.0.0. Do not deliver incremental builds or checkpoints as releases. It is not a stable APK or a public Alpha/Beta release.

## Build entirely on GitHub

1. Create a new empty GitHub repository (recommended private) such as `media-downloader-android`. Keep the old mobile repository unchanged.
2. Extract the source archive and upload the **project contents** to the repository root: `app/`, `core/`, `tests/`, `docs/`, `settings.gradle`, `build.gradle`, `gradle.properties`, `.gitignore` and `.github/`. GitHub's web uploader may omit hidden directories. Manually create `.github/workflows/android-ci.yml` from the supplied file if necessary.
3. In the repository, choose Actions > Android CI > Run workflow. Pushes to the default main/master branch also run CI. Enable Actions if prompted.
4. CI provisions Android SDK 35, JDK 17 and Gradle 8.9, tests the Python supervisor and Java core, compiles/lints the Android application, and runs instrumented tests in an Android 10 x86_64 emulator.
5. Only following a successful CI run, the temporary `media-downloader-android-ci` artifact contains individually debug-signed ARM64 and ARMv7 APKs plus SHA-256 checksums. These are internal device-test builds, not released Stable builds. Choose the ABI supported by your phone. Install/test on the actual target device before any release. The old Android app has a different application ID.
6. A durable private release signing key, release signing configuration, full parity verification, and device test acceptance are required before publishing a stable release. Never commit credentials, keystores or cookies.

No Android Studio installation is required. GitHub Actions availability and runtime depend on the account and hosted runner.

## New implementation

- Pure Java core for immutable request policy, exact resolution selectors, validation, transition rules, destination routing, and duplicate keys.
- Native Android Views, intentionally independent of the old mobile code. Low initial concurrency (one active transfer by default) for ordinary hardware; no background browser, idle polling, or automatic external providers.
- Upstream pinned yt-dlp/Python and FFmpeg libraries provide native runtime dependencies. The app owns an independent Python subprocess supervisor with bounded cancellation, signal escalation, parent-loss detection, and a per-operation cancel marker. There are no shell command strings assembled from media URLs.
- Preview fetches actual metadata and reported resolution choices; optional bounded thumbnail fetch; latest-only analysis cancellation.
- Persisted task state with atomic storage, guarded transitions, interrupted-state recovery, duplicate suppression, history, retry and record removal. Any persisted queue error blocks further unsafe writes.
- Scoped native attempts: anonymous first, configured authorized cookies only on failure, then bounded native recovery and alternate native stream selection. External providers are not implemented. Requested exact height is constrained on every video attempt and verified before publication; no automatic 720p substitute for 1080p.
- Per-task private staging; verify media tracks, duration and requested resolution using Android MediaExtractor. Copy to shared Downloads using MediaStore pending rows and a durable publication receipt. Recovered publication prevents automatic duplicate output. Completed media can be played via native VideoView and shared.
- Basic generic yt-dlp live stream mode and cancellation exists if analysis resolves a supported live source. Added portable public IDN/SHOWROOM/HLS room/manifest lookup from the user-owned desktop source, with strict exact-height selection, generic yt-dlp stream route and fallback. Direct FFmpeg live recording, reconnect, verified graceful live recording, live chat and automatic watch/scheduler are not yet implemented or validated. Partial data remains in private staging on stop or error.
- Separate Other Media queue/destination routing; shared finished history. Batch links and playlist expansion into up to 100 individually verified tasks. Native playback additions: manual LRC import, actual media-clock synchronization, signed persisted lyric offset, typewriter/word animation, seek/speed/mute, and PNG snapshots. Local statistics and settings JSON backup/restore exclude private cookies. Actual site coverage depends on yt-dlp. Dedicated gallery/image routes are not part of this checkpoint.
- Studio Carbon/Paper native palette, original matrix launcher icon, compact navigation; settings for bounded concurrency, private cookie import/removal, local crash/event logs, diagnostics export and runtime check.
- Android 10+ target, compile/target SDK 35, ARM64 / ARMv7 physical APK splits and x86_64 emulator. OPPO A54 is the primary intended test device; actual Android version, OS ABI, storage and device playback remain unverified.
- Android 15 dataSync timeout callback stops active tasks. Android background limits and OEM battery behavior mean unattended recording cannot be promised. No unrestricted storage permission, overlay permission, remote control, or auto-provider fallback is requested.

## Validation

Performed locally on Linux:
- 44 pure Java policy/lyric checks (Java 21 compiler module, source/target 17).
- 11 Python tests: 4 process-supervisor integration tests (including descendant-process cancellation) and 7 portable live resolver tests using fixture manifests.
- Parsed Java syntax (20 files), XML resources, GitHub workflow YAML.
- Original generated one-second 720p/audio video fixture checked with FFprobe.

The fresh repository is authorized. The internal-build branch is for compilation and instrumentation only; no public stable release has been published.

Not performed locally: Android/resource linking, lint on Android SDK, APK signing/build, emulator instrumentation, device runtime, external provider connections, performance or battery behavior. The GitHub workflow is supplied to run those checks. Instrumented tests cover actual packaged Python/yt-dlp and FFmpeg invocation, media quality validation with a generated video, MediaStore publication/recovery, and persistent queue behavior. They do not prove any external website works.

See `docs/PARITY.md` for remaining work. Only promote to stable after every applicable gate is passed. All downloads must be authorized by the source owner and user.
