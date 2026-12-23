# Research — AlarmClockXtreme
Date: 2026-12-21 — replaces all prior research.

## Executive Summary
AlarmClockXtreme (`SysAdminDoc/AlarmClockXtreme`, Apache-2.0, `v1.17.0` + 72 unreleased commits on `main`, 63 stars, 16 forks) is an offline-first, zero-ad, zero-telemetry Android alarm clock for heavy sleepers built with Jetpack Compose, Room (v27), Hilt, WorkManager, and Media3 across two flavors (`play` and `fdroid`) plus a frozen Wear OS companion (`:wear`). Its strongest current shape is its wake-reliability engineering and breadth of local-first features: 19+ dismiss challenges (and chains), Direct Boot pre-unlock alarms, local Hue/IKEA DIRIGERA sunrise ramps, calendar/holiday auto-skip, Android 16 Live Updates countdowns, Keystore-encrypted integration secrets, and 263 test files with strict Gradle dependency locking. Its highest-value direction on 2026-12-21 is closing newly disclosed supply-chain security advisories, finishing Android 17 (API 37) audio/service parity before `targetSdk 37` (real users are already running GrapheneOS Android 17 on F-Droid builds), hardening CI against release-only R8 regressions (`#85`), and selectively adopting high-signal UX wins from the active 2026 FOSS and commercial ecosystem without bloating the F-Droid APK (9.8 MiB vs. 40 MiB budget).

Top opportunities in priority order:
1. **Patch active CRITICAL/HIGH transitive advisories (Rhino `1.9.3`, Jackson `2.18.13`/`2.21.10`, Guava `33.8.0-android`) and extend security auditing beyond OSV** — `Verified`. Play executes untrusted YouTube JS inside `org.mozilla:rhino:1.8.1`, which is vulnerable to two CRITICAL advisories (`GHSA-xgh8-rfvw-459v`, `GHSA-f4j5-jgvj-7xmv`) published `2026-12-11`; ACX's `minSdk = 26` unblocks `1.9.3` immediately.
2. **Upgrade Gradle wrapper `9.7.1` -> `9.9.4`** — `Verified`. Patches two CRITICAL (`GHSA-586q-8676-p43g`, `GHSA-3cfg-jpcr-gfp3`) and two HIGH (`GHSA-882j-w269-vr32`, `GHSA-99wf-vhq9-wm2x`) build-toolchain advisories.
3. **Close `DirectBootAlarmService` and `TimerAlarmService` audio-focus, WakeLock, and `USAGE_ALARM` vibration gaps** — `Verified`. Neither service calls `AlarmAudioFocus` (risking silent Android 17 `MediaPlayer` playback), and `TimerAlarmService`/`TimerExpiryReceiver` hold no `WakeLock` and omit `USAGE_ALARM` vibration attributes.
4. **Move `SleepSoundPlayer` into a `mediaPlayback` foreground service** — `Verified`. Android 17 enforces background audio hardening for *all* apps regardless of `targetSdk`, so plain-coroutine `USAGE_MEDIA` playback silences when the screen locks.
5. **Gate CI on R8 release constructor/size checks and Android Lint** — `Verified`. `.github/workflows/ci.yml` never runs `:app:verifyFdroidReleaseConstructors` or `:app:verifyFdroidReleaseSize`, the exact checks introduced after `#85`.
6. **Surface Keystore secret loss after Android Device-to-Device transfer** — `Verified`. `data_extraction_rules.xml` transfers `datastore/`, but hardware-backed Keystore keys do not transfer, causing silent `""` decryption for Hue, DIRIGERA, webhooks, and Google Routes.
7. **Add bottom-edge torch toggle to `BarcodeCameraView`, low-battery overnight failsafe, auto-snooze on timeout, and one-shot auto-delete** — `Verified`. Four compact, high-demand reliability/UX upgrades validated across multiple 2026 competitor trackers.
8. **Launch Weblate community localization and add World Clock time-zone converter slider** — `Likely`. Leverages ACX's existing 2,739-string `verifyLocalizedPrimaryScreens` discipline (`en` + `ja` only as of 2026-12-21) to serve European users already filing issues.

## Product Map
- **Core workflows**:
  - Alarm scheduling & dismissal: exact `AlarmManager` scheduling (`USE_EXACT_ALARM` on API 33+, `SCHEDULE_EXACT_ALARM` on API 31–32), Direct Boot pre-unlock fallback (`directboot/`), full-screen lock-screen firing (`AlarmFiringActivity`), 19+ dismiss challenges and chains (`ui/alarmfiring/challenges/`), snooze-challenge lock + silent early dismiss (`#84`), wake-up confirmation (`WakeConfirmActivity`), and Guardian Angel SMS/call escalation (`Both flavors`).
  - Wake environment & smart routines: smart-wake accelerometer window (`SmartAlarmService`), experimental ultrasonic sonar tracking (`SonarSleepService`), local Philips Hue & IKEA DIRIGERA sunrise fades (`integration/hue/`, `integration/dirigera/`), calendar first-meeting auto-alarm + Google Routes commute lead, holiday/calendar-tag skip, per-alarm pause until date, and HTTPS webhooks.
  - Audio & media wake sources: Media3 ExoPlayer + HLS internet radio (`Radio Browser`), bundled fallback bell tone, folder random ringtones, Spotify deep-link + play-resume (`#82`), and Play-only YouTube search/download (`NewPipeExtractor` + `youtubedl-android`).
  - Companion surfaces: Bedtime routine + DND `ConditionProviderService` + procedural sleep noise (`SleepSoundPlayer`), My Day dashboard (Open-Meteo weather/UV/AQI, NWS alerts, Windy radar WebView, calendar, RSS news), Timer (`TimerAlarmService` + `TimerFinishedActivity`), Stopwatch, World Clock, Night Clock, Stats, Glance widget, Quick Settings skip tile, and frozen Wear OS tile/complication (`:wear`).
- **User personas**: Heavy sleepers needing bypass-resistant dismiss challenges; privacy-conscious Android/GrapheneOS/F-Droid users avoiding ad-heavy or subscription alarm apps; smart-home tinkerers (Hue, DIRIGERA, Home Assistant/Tasker webhooks); shift/irregular-schedule workers using calendar/holiday/monthly rules.
- **Platforms and distribution**: Android phones, tablets, foldables (`minSdk 26`, `targetSdk 36`, `compileSdk 37`), plus frozen Wear OS companion (`:wear`). Distributed exclusively via GitHub Releases (`play` APK 83.6 MiB / AAB 92.2 MiB, `fdroid` APK 9.8 MiB, `wear` APK 1.76 MiB, `SHA256SUMS.txt`, `CERTIFICATE-FINGERPRINTS.txt`). F-Droid APK is the #1 downloaded artifact (`v1.17.0`: 332 F-Droid vs. 224 Play APK; `v1.16.0`: 400 vs. 293; `v1.15.35`: 770 vs. 505 — `Verified` via GitHub Releases API). Store listings (Google Play, F-Droid main repo, IzzyOnDroid) are explicitly out of scope per the local working notes.
- **Key integrations and data flows**: Local Room DB (`alarm_clock.db`, schema v27) + DataStore Preferences (`PreferenceSecretCipher` AES-256-GCM via Android Keystore for 4 secrets) + plain/AES-256 encrypted JSON backup (v22) + `acx://alarm` QR/link sharing + Fossify JSON import. Outbound HTTPS calls go directly from device to Open-Meteo, NWS, Nager.Date, Radio Browser, Windy, RSS feeds, user webhooks, Google Routes (opt-in key), GitHub Releases API (opt-in update check), and Play-only YouTube/Health Connect.

## Competitive Landscape
- **BlackyHawky/Clock** (`1,264` stars, GPL-3.0, active `2026-12-21`, `2.41` on `2026-12-01`) — `Verified`:
  - *Does well*: Rock-solid AOSP DeskClock lineage with extensive theming, screensaver polish, fast wake-lock regression fixes (`2.41` fixed premature WakeLock release on specific devices), multi-widget set, and broad translations.
  - *Learn from*: Rotating to another random ringtone after a track ends (`#812`), delete-after-dismiss for bounded alarms (`#828`), and flexible repeat intervals (`#791`).
  - *Avoid*: Legacy View/XML architecture and sprawling customization menus that bloat setup time.
- **FossifyOrg/Clock** (`745` stars, GPL-3.0, `1.6.0` on `2026-01-30`, 107 open issues) — `Verified`:
  - *Does well*: Clean minimalist suite, strong F-Droid/awesome-list visibility (`offa/android-foss`, `Psyhackological/AAA`), 40+ community languages.
  - *Learn from*: Real user pain points visible in its top issues — silent timer vibration/sound when phone is in vibrate/silent mode (`#253`, +16), cover-screen alarm display on folded flip phones (`#545`), and disabling an alarm once (`#13`, +18 — ACX already covers skip-next).
  - *Avoid*: Slow release cadence (no stable release since `2026-01-30`) and lack of dismiss challenges or wake-reliability diagnostics.
- **you-apps/ClockYou** (`722` stars, GPL-3.0, `v13.0` on `2026-12-11`, 20 open issues) — `Verified`:
  - *Does well*: Clean Material You Compose UI, fast community contributions, Weblate translations, configurable skip-alarm lead times.
  - *Learn from*: Automatic snooze when an alarm times out (`#680`), clear manual ordering (`#684`), and concise Material 3 Expressive visual rhythm.
  - *Avoid*: Dual-timer live notification flickering (`#670`) and sparse reliability tooling for aggressive OEMs.
- **vicolo-dev/chrono** (`1,834` stars, GPL-3.0, stalled since `2025-01-13`, 193 open issues) — `Verified`:
  - *Does well*: Popularized rich FOSS alarm features (directory random ringtones, card-matching challenges, multiselect) and accumulated a large userbase now stranded by abandonment (`#505`).
  - *Learn from*: Its top failure reports validate ACX's architecture — alarms failing to sound when another audio app holds focus (`#523`), screen-off missed alarms (`#383`), and app startup crashes preventing alarms (`#448`).
  - *Avoid*: Flutter overhead and unmaintained single-maintainer dependency rot.
- **sweakpl/qralarm-android** (`362` stars, GPL-3.0, active `2026-12-21`, `2.11.10` on `2026-12-21`) — `Verified`:
  - *Does well*: Laser-focused QR/barcode dismiss UX, reproducible build discipline (`#153`), continuous weekly releases.
  - *Learn from*: Bottom-edge, large-target flashlight toggle inside the barcode scanner (`#152`) and the opt-in low-battery overnight failsafe request (`#154`).
  - *Avoid*: Narrow single-challenge scope that requires a second app for routines or non-QR alarms.
- **riyadmondol2006/WakeNudge** (`21` stars, Apache-2.0, active `2026-12-21`, `v1.0.170` on `2026-12-09`) — `Verified`:
  - *Does well*: Direct-competitor mission-based FOSS alarm (math, QR, NFC, steps, squats, wake check), built-in self-update APK flow from GitHub Releases, Apache-2.0 license.
  - *Learn from*: Frictionless self-updating UX for GitHub-Releases-only users and NFC-triggered bedtime/sleep tracking (`#12`).
  - *Avoid*: Shipping an unsigned/rolling `WakeNudge.apk` without checksum transparency (ACX's `SHA256SUMS.txt` + `CERTIFICATE-FINGERPRINTS.txt` is stronger).
- **LeeRuMax/hass-clock** (`15` stars, active `2026-12-15`, `v0.8.3` on `2026-12-15`) — `Verified`:
  - *Does well*: Local-first Home Assistant integration (Music Assistant, direct local HA control without Node-RED, Doze-resilient pre-alarm Wi-Fi wake, graceful `onTimeout()` on FGS).
  - *Learn from*: Native local Home Assistant entity/script triggering using a long-lived access token alongside ACX's existing webhook/Hue/DIRIGERA stack.
  - *Avoid*: Coupling core alarm identity tightly to one smart-home platform.
- **anka1981/WeckMich** (`9` stars, active `2026-10-18`, `v1.6` on `2026-10-12`) — `Verified`:
  - *Does well*: Specialized scheduling rules absent from stock clocks (every Nth week / A-B weeks, Nth weekday of month like "1st Tuesday"), 7 European languages out of the box, local copying of custom sounds.
  - *Learn from*: Alternating-week and Nth-weekday-of-month recurrence, auto-delete one-shot alarms (`#2`), and low-battery failsafe (`#7`).
  - *Avoid*: Narrow scheduling-only UI without wake challenges or diagnostics.
- **yuriykulikov/AlarmClock** (`624` stars, pushed `2026-06-03`, 85 open issues) — `Verified`:
  - *Does well*: Long-standing reliability reputation on F-Droid/HN, gentle pre-alarm concept (`#803`, parked in ACX `Roadmap_Blocked.md` as `L-A10`).
  - *Learn from*: Relentless focus on background reliability and direct APK availability (`#701`).
  - *Avoid*: Legacy architecture and stalled feature velocity (no challenge system `#319`, no timers `#351`).
- **Alarmy** (Commercial, `alar.my`, freemium + subscription) — `Verified`:
  - *Does well*: Market leader (100M+ downloads) for heavy sleepers; polished mission UX (math, memory, typing, shake, squat, photo, barcode), Wake Up Check, morning streak visibility, sleep sounds.
  - *Learn from*: Zero-friction mission entry and aggressive anti-bypass defaults (which ACX already matches or exceeds locally without paywalls).
  - *Avoid*: Ads, subscription paywalls for Wake Up Check/missions, telemetry, and bloated social/content feeds.
- **Sleep as Android** (Commercial, Urbandroid, 7-day trial + Unlock/subscription) — `Verified`:
  - *Does well*: Power-user benchmark — sonar & wearable smart wake, CAPTCHA pack, configurable Wake Up Check repeat limit, Hue/IKEA sunrise, Health Connect HRV/respiratory tracking, AI snore/cough/talk classification.
  - *Learn from*: Configurable wake-check/auto-snooze depth, local-first smart-home depth, and non-judgmental sleep analytics.
  - *Avoid*: Overwhelming settings sprawl, proprietary cloud/AI add-ons, and clinical-adjacent apnea/sickness claims (explicitly out of bounds for ACX).
- **Samsung One UI 8 / 8.5 Clock & Google Clock** (Commercial OEMs) — `Verified`:
  - *Does well*: One UI 8.5 added a World Clock time-zone converter slider and live weather alarm backgrounds; Google Clock integrates tightly with Android 16/17 Live Updates.
  - *Learn from*: World Clock time-zone converter slider (high utility, low complexity).
  - *Avoid*: Google Clock's controversial 2025–2026 UI redesign (criticized on `r/androidapps` for cramped toggles and readability regressions) and One UI's stripped text-less floating nav bar that harms accessibility.
- **Adjacent ecosystem benchmarks** (`breezy-weather`, `Obtainium`, `dontkillmyapp.com`, `Apple AlarmKit`) — `Verified`:
  - *Learn from*: `breezy-weather`'s Hosted Weblate workflow for scaling to dozens of languages; `Obtainium`'s GitHub Releases APK pattern (ACX's consistent `*-fdroid-release.apk` / `*-play-release.apk` asset naming already plays cleanly with Obtainium); `dontkillmyapp.com`'s ongoing 5/5 killer ratings for Xiaomi, Samsung, OnePlus, and Huawei validating ACX's per-OEM battery checklist.

## Reported Issues
All **9 open issues** on `SysAdminDoc/AlarmClockXtreme` (`#63`, `#78`, `#79`, `#80`, `#81`, `#82`, `#83`, `#84`, `#85`) have fixes or implementations landed on `main` (72 commits since `v1.17.0`) and are awaiting the next release + reporter confirmation — `Verified` via `gh issue list` + `CHANGELOG.md`:
- **Bugs fixed on `main`, pending release & verification**:
  - `#85` (`2026-12-17` EST, Pixel 8 / GrapheneOS Android 17 API 37 / F-Droid APK): Home screen widget stuck on "Loading…" because R8 full mode stripped `androidx.work.OverwritingInputMerger.<init>()`, silently breaking every one-time WorkManager job (widget, Hue/DIRIGERA sunrise, webhook retries, boot reschedule). Fixed in `82a20ab` (WorkManager `2.12.0`) + `verifyFdroidReleaseConstructors` in `app/build.gradle.kts:183-250`. **Residual gap**: CI never runs `verifyFdroidReleaseConstructors`.
  - `#63` (`2026-11-02` EST): IKEA DIRIGERA `Test sunrise` worked in `v1.17.0`, but scheduled alarm sunrise failed in release builds due to the same `#85` WorkManager R8 stripping. Fixed on `main`; awaiting reporter confirmation after next release.
  - `#82` (`2026-12-14` EST): Spotify alarm opened playlist paused and fell back to backup tone. Fixed in `4ba8b94` (wait for firing screen before launching Spotify, send media play if paused); awaiting real-device confirmation from reporter.
  - `#79` (`2026-12-06` EST): Memory pattern challenge lit all squares at once instead of sequentially. Fixed on `main` (one-by-one playback + replay on scroll/wrong tap).
- **Feature/UX requests implemented on `main`, pending release**:
  - `#84` (`2026-12-17` EST): Silent early dismiss of a snoozed alarm by solving its challenge — implemented (`63144a3`).
  - `#83` (`2026-12-17` EST): Configurable Live Update countdown lead time (15m–24h or Off) — implemented (`e86d5b1`).
  - `#81` (`2026-12-06` EST): Dismiss/Snooze visible without scrolling on firing screen — implemented.
  - `#80` (`2026-12-06` EST): Per-alarm memory/Simon/emoji grid customization + unified Math difficulty — implemented.
  - `#78` (`2026-12-06` EST): Temporary mute during challenge interaction + idle re-ring (5–30 s) — implemented.
- **Open Discussions (5)** — `Verified`:
  - `#76` (`2026-12-01` EST): User asked for Play Store / F-Droid links (answered; confirms GitHub-only distribution needs clear README / Obtainium visibility).
  - `#51` & `#52` (`2026-08-30` EDT): Barcode scanner & Photo Match gallery questions (both resolved in earlier releases; gallery import remains intentionally disallowed for Photo Match to prevent bypassing the out-of-bed requirement).
  - `#45` & `#46` (`2026-07-30` EDT): Maintainer announcements/feedback threads (0 replies).
- **Stale / already-closed tracker items**: `#53`, `#59`–`#62`, `#64`–`#75` are closed and shipped; no open PRs exist. Note: existing `ROADMAP.md:172-177` ("A ring that another alarm takes over while it's still starting keeps starting") was already fixed in `ee831e2` (`2026-12-18`) and verified by December 18 device pass check (22) — removed from `ROADMAP.md` in this pass.

## Security, Privacy, and Reliability
- **Active supply-chain vulnerabilities missed by OSV (`Verified`)**:
  - Running OSV batch API over all 290 locked Maven artifacts in `app/gradle.lockfile` and `wear/gradle.lockfile` returned `0` hits on `2026-12-21`, **but** querying GitHub Security Advisories directly exposed **12 active advisories** hitting pinned versions:
    - **Play flavor — `org.mozilla:rhino:1.8.1`** (`app/build.gradle.kts:659-663`, active untrusted-JS execution path via `NewPipeExtractor`): `GHSA-xgh8-rfvw-459v` (**CRITICAL**, `2026-12-11`, ClassShutter sandbox bypass, `<= 1.9.2` -> `1.9.3`), `GHSA-f4j5-jgvj-7xmv` (**CRITICAL**, `2026-12-11`, unsafe serialization, `1.7R3..1.9.1` -> `1.9.2`), `GHSA-xw97-gmxq-pqhm` (**HIGH**, `2026-12-11`, `Error.rhinoException` Java object leak, `1.7.6..1.9.2` -> `1.9.3`). `NewPipeExtractor v0.27.2` only pins `1.8.1` because `1.9.0+` requires `minSdk >= 26`; ACX already sets `minSdk = 26`, so constraining `rhino`/`rhino-engine` to `1.9.3` is directly unblocked.
    - **Play flavor — `com.fasterxml.jackson.core:jackson-databind:2.18.11`** (`app/build.gradle.kts:641-652`): `GHSA-m8xf-2cr7-77ph` (**CRITICAL**, `CVE-2026-110879`, `2026-10-20`, fixed in `2.18.12`), `GHSA-6rrf-47c2-6jh9` (**MEDIUM**, `CVE-2026-150521`, `2026-12-13`, fixed in `2.18.13`), `GHSA-x6mh-m44j-q5vw` (**MEDIUM**, `CVE-2026-142548`, `2026-12-13`, fixed in `2.18.13`), `GHSA-wvjw-39xc-4jxc` (**MEDIUM**, `CVE-2026-142546`, `2026-12-13`, fixed in `2.21.10`/`2.23.1`; note Maven Central pairs `jackson-databind`/`jackson-core` `2.21.10` with `jackson-annotations:2.20`, since `jackson-annotations` froze at `2.20` for 2.20+).
    - **Build toolchain — Gradle `9.7.1`** (`gradle/wrapper/gradle-wrapper.properties:4`): `GHSA-586q-8676-p43g` (**CRITICAL**, `2026-12-10`), `GHSA-882j-w269-vr32` (**HIGH**, `2026-12-10`), `GHSA-3cfg-jpcr-gfp3` (**CRITICAL**, `2026-11-10`), `GHSA-99wf-vhq9-wm2x` (**HIGH**, `2026-11-19`) — all patched in Gradle `9.9.4` (`2026-12-10`).
    - **Both flavors — `com.google.guava:guava:33.7.2-android`** (`app/build.gradle.kts:669`): `GHSA-v5x9-67m3-7m56` (**LOW**, `CVE-2026-118042`, `2026-10-30`, hash flooding in `HashBiMap`/`LinkedHashMultimap`, fixed in `33.8.0-android`).
- **Wake & timer audio reliability bugs (`Verified`)**:
  - `directboot/DirectBootAlarmService.kt:157-161` and `ui/timer/TimerAlarmService.kt:252-268` **do not call `AlarmAudioFocus.request()`** (only `AlarmService.kt:1199` does). On Android 17, `MediaPlayer` playback from a background-started service risks silent `mutedState:opControlAudio` unless an audio-focus call refreshes the cached exact-alarm waiver.
  - `ui/timer/TimerExpiryReceiver.kt:9-21` and `ui/timer/TimerAlarmService.kt` **acquire no `PARTIAL_WAKE_LOCK`**, unlike `AlarmReceiver`/`AlarmService` and `DirectBootAlarmService`, creating a Doze sleep race when a countdown timer expires with the screen off.
  - `ui/timer/TimerAlarmService.kt:265` calls `vibrator.vibrate(effect)` **without `VibrationAttributes.USAGE_ALARM` / `AudioAttributes` (`USAGE_ALARM`)**, allowing DND or silent mode to suppress timer vibration (`FossifyOrg/Clock#253`).
  - `service/SleepSoundPlayer.kt:17-82` plays `USAGE_MEDIA` on an unbacked coroutine scope with **no foreground service**. Per `developer.android.com/about/versions/17/behavior-changes-all`, Android 17 enforces background audio hardening for *all* apps regardless of `targetSdk`, so sleep sounds will be silenced when the screen turns off on API 37 devices (`#85` proves users are already on API 37).
- **Android 17 `targetSdk 37` readiness (`Verified`)**:
  - `ACCESS_LOCAL_NETWORK` (under `NEARBY_DEVICES`) is enforced when `targetSdk >= 37` (`developer.android.com/about/versions/17/behavior-changes-17`); `util/LocalNetworkPermission.kt:19` currently checks `Build.VERSION.SDK_INT >= 37` instead of gating behavior cleanly or validating both `targetSdk 36` and `37` paths, and `AndroidManifest.xml:24-27` still has stale `tools:ignore="UnknownPermission"` comments from `compileSdk 36`.
  - Android 17 **Safer Native DCL—C** requires every native library loaded via `System.load()` to be read-only (`UnsatisfiedLinkError` otherwise) for `targetSdk >= 37` — directly impacting the Play flavor's `youtubedl-android` extraction (`app/build.gradle.kts:127-131`), while **Certificate Transparency** becomes enabled by default (verify Hue/DIRIGERA TOFU custom `X509TrustManager` is unaffected).
  - `service/SmartAlarmService.kt:281` already overrides `onTimeout(startId, fgsType)` for `dataSync` FGS — good.
- **Recovery & transfer gap (`Verified`)**:
  - `app/src/main/res/xml/data_extraction_rules.xml:37` includes `datastore/` in `device-transfer`, copying Keystore-encrypted `enc:v1:...` secrets (`PreferenceSecretCipher.kt`) to a new phone whose Keystore cannot decrypt them. `PreferenceSecretCipher.kt:98-106` silently returns `""`, leaving Hue, DIRIGERA, signed webhooks, and Google Routes broken with zero UI feedback.
- **Privacy & WebView posture (`Verified`)**:
  - `WindyRadarCard.kt:161-195` properly enforces `MIXED_CONTENT_NEVER_ALLOW`, `allowFileAccess = false`, `allowContentAccess = false`, third-party cookies disabled, and host-allowlisted navigation.
  - `PRIVACY_POLICY.html` is thorough and accurate on network endpoints, though its effective date (`2026-11-15`) predates `ACCESS_LOCAL_NETWORK` and Keystore encryption changes and should be bumped at next release.

## Architecture Assessment
- **Monolithic hot spots (`Verified`)**:
  - `service/AlarmService.kt` has grown to **2,969 lines** (up from 2,400 on `2026-09-04`; audio extraction already tracked in `ROADMAP.md`).
  - `ui/alarmfiring/challenges/ChallengeViews.kt` is **2,793 lines** (19+ challenges in one file) — prime refactor candidate to split by challenge family (`MathChallenges.kt`, `MemoryChallenges.kt`, `SensorChallenges.kt`, `CameraNfcChallenges.kt`, etc.).
  - `ui/alarmlist/AlarmListScreen.kt` (1,979 lines), `ui/settings/SettingsScreen.kt` (1,953 lines), `ui/alarmfiring/AlarmFiringScreen.kt` (1,790 lines), `ui/stats/StatsScreen.kt` (1,531 lines), and `domain/AlarmScheduler.kt` (1,363 lines) are secondary split candidates.
- **Code & build hygiene gaps (`Verified`)**:
  - Dead permission launchers in `ui/settings/SettingsScreen.kt:308-322` (`notificationPermissionLauncher`, `guardianSmsPermissionLauncher`, `guardianCallPermissionLauncher`) are registered on every composition and never called.
  - `app/build.gradle.kts:127-131` sets `jniLibs.useLegacyPackaging = true` globally for both flavors even though only `play` bundles `yt-dlp`; `fdroid` only ships `zxing-cpp` native `.so` libraries and pays unnecessary install-time extraction overhead (verify whether `androidComponents` flavor-scoped packaging or `extractNativeLibs` override is cleaner).
  - The local working notes have drifted from `main`: still lists `compileSdk 36`, DB `v23`, `SonarSleepService` lacking a wake lock, and Guardian SMS excluded from Play (actual: `compileSdk 37`, DB `v27`, `SonarSleepService` fixed, Guardian SMS in both flavors).
- **CI, testing & dependency runway (`Verified`)**:
  - `.github/workflows/ci.yml` runs debug unit tests, `verifyDependencyIntegrity`, and `verifyLocalizedPrimaryScreens`, but **omits** `:app:verifyFdroidReleaseConstructors`, `:app:verifyFdroidReleaseSize`, `:app:lintFdroidDebug`, and `scripts/osv_gradle_audit.py`.
  - Test suite has 263 files, strong JVM/Robolectric coverage, and drift guards (`BackupManagerSettingsDriftTest`), but still lacks instrumented/emulator suites and Baseline Profile (already tracked in `ROADMAP.md`).
  - **Dependency freshness (`2026-12-21`)**: `gradle` `9.7.1 -> 9.9.4` (security), `kotlin` `2.4.21 -> 2.5.0`, `ksp` `2.3.12 -> 2.3.16`, `agp` `9.3.3 -> 9.5.3` (note: KGP `2.5.0` officially supports AGP `8.8.2–9.4.1` and Gradle `8.14–9.8.1`), `compose-bom` `2026.06.00 -> 2026.12.00` (Material 3 `1.5.0`), `core-ktx` `1.18.0 -> 1.20.0`, `camera-*` `1.6.2 -> 1.7.0`, `navigation-compose` `2.8.5 -> 2.10.2`, `glance` `1.1.1 -> 1.2.0` (stable, unblocks `providePreview()`), `media3` `1.10.1 -> 1.11.2`, `room3` `3.0.3` (stable), `hilt` `2.60.1 -> 2.61`, `retrofit` `2.11.0 -> 3.0.0`, `NewPipeExtractor` `v0.26.5 -> v0.27.2` (Java 17 + `Description` record migration), `robolectric` `4.14.1 -> 4.18.1`, `mockk` `1.13.17 -> 1.14.13`.
- **Accessibility & i18n assessment (`Verified`)**:
  - Accessibility: 37 files use `semantics`, Dec 18 commits fixed 200% font-scaling clipping on firing/editor screens, and Material 3 `1.5.0` adds inset focus rings; 111 `contentDescription = null` call sites and full TalkBack/emulator checks remain covered by the existing Compose UI & accessibility suite item in `ROADMAP.md`.
  - i18n: `verifyLocalizedPrimaryScreens` + pseudolocales (`en-XA`, `ar-XB`) + 2,739 strings / 60 plurals make the codebase translation-ready, yet only `en` and `ja` ship (`locales_config.xml`).

## Rejected Ideas
- **Google Play, F-Droid main repo, or IzzyOnDroid store publishing** (Discussion `#76`, `offa/android-foss`) — Explicitly rejected by project philosophy; GitHub Releases (+ Obtainium compatibility) is the chosen distribution model.
- **Wear OS new feature expansion** (Sleep as Android, `Wear` module) — Explicitly frozen by the project owner; keep `:wear` compiling and compatible only.
- **Multi-user accounts, cloud sync, or cross-device alarm sync** (`r/androidapps`, Alarmy, `Roadmap_Blocked.md` `L-C1`/`L-H2`/`L-H5`) — Violates local-first, zero-account, zero-server privacy stance; `acx://alarm` QR/link sharing and SAF backups cover cross-device transfer without a backend.
- **Headphones-only alarm playback** (`yuriykulikov/AlarmClock#678`, `Roadmap_Blocked.md` `L-A5`) — Rejected by wake-safety principle: accidentally unplugged/dead headphones cause silent missed alarms.
- **Clinical sleep-stage / apnea / illness detection claims** (Sleep as Android, Sleep Cycle, `Roadmap_Blocked.md` `L-S1`/`L-S7`) — Violates non-medical accuracy boundary; phone microphones/accelerometers cannot validate clinical sleep staging or apnea.
- **Punitive / hard-locked no-snooze removal or power-button blocking** (`EmilMelgaard/pathwake`, `vicolo-dev/chrono#524`) — ACX already offers per-alarm `snoozeEnabled = false` and snooze-challenge locking (`#67`); overriding Android's power button or trapping users is hostile and blocked by modern Android security boundaries.
- **Full third-party plugin SDK** (Tasker plugin `Roadmap_Blocked.md`) — Maintaining a public IPC/plugin ABI expands attack and regression surface while HTTPS webhooks + `SET_ALARM`/`DISMISS_ALARM` intents already serve automation users.
- **Gallery image import for Photo Match challenge** (Discussion `#52`) — Intentionally disallowed because picking a saved photo from bed defeats the out-of-bed dismiss guarantee.
- **Google Clock-style stripped text-less floating nav bar or dense card redesign** (`r/androidapps`, One UI 8.5) — Community backlash confirms icon-only bars and dense toggles hurt half-asleep readability and accessibility.

## Sources

### Direct OSS Competitors
- https://github.com/BlackyHawky/Clock
- https://github.com/BlackyHawky/Clock/releases
- https://github.com/BlackyHawky/Clock/issues/791
- https://github.com/BlackyHawky/Clock/issues/812
- https://github.com/BlackyHawky/Clock/issues/828
- https://github.com/FossifyOrg/Clock
- https://github.com/FossifyOrg/Clock/issues/13
- https://github.com/FossifyOrg/Clock/issues/253
- https://github.com/FossifyOrg/Clock/issues/545
- https://github.com/you-apps/ClockYou
- https://github.com/you-apps/ClockYou/releases
- https://github.com/you-apps/ClockYou/issues/680
- https://github.com/vicolo-dev/chrono
- https://github.com/vicolo-dev/chrono/issues/383
- https://github.com/vicolo-dev/chrono/issues/505
- https://github.com/vicolo-dev/chrono/issues/523
- https://github.com/sweakpl/qralarm-android
- https://github.com/sweakpl/qralarm-android/issues/137
- https://github.com/sweakpl/qralarm-android/issues/141
- https://github.com/sweakpl/qralarm-android/issues/152
- https://github.com/sweakpl/qralarm-android/issues/154
- https://github.com/yuriykulikov/AlarmClock
- https://github.com/yuriykulikov/AlarmClock/issues/678
- https://github.com/riyadmondol2006/WakeNudge
- https://github.com/riyadmondol2006/WakeNudge/issues/12
- https://github.com/LeeRuMax/hass-clock
- https://github.com/anka1981/WeckMich
- https://github.com/anka1981/WeckMich/issues/2
- https://github.com/anka1981/WeckMich/issues/7
- https://github.com/izumisagirii/silent-alarm
- https://github.com/WrichikBasu/ShakeAlarmClock
- https://github.com/DarkAspect1/Lucid-Alarm
- https://github.com/rbouaf/material-clock

### Commercial & Adjacent Ecosystem
- https://alar.my/
- https://sleepcycle.com/the-app
- https://amdroidapp.com/
- https://developer.apple.com/documentation/AlarmKit
- https://dontkillmyapp.com/
- https://github.com/breezy-weather/breezy-weather
- https://github.com/ImranR98/Obtainium
- https://github.com/home-assistant/android
- https://github.com/offa/android-foss
- https://github.com/Psyhackological/AAA

### Platform Specs & Standards
- https://developer.android.com/about/versions/17/behavior-changes-all
- https://developer.android.com/about/versions/17/behavior-changes-17
- https://developer.android.com/about/versions/17/changes/bg-audio
- https://developer.android.com/about/versions/17/features
- https://kotlinlang.org/docs/gradle-configure-project.html

### Academic Research
- https://doi.org/10.1371/journal.pone.0215788
- https://doi.org/10.3390/clockssleep2020017
- https://doi.org/10.3390/clockssleep2040031
- https://doi.org/10.1007/s00421-014-2831-z
- https://doi.org/10.3109/07420528.2010.496912

### Dependency Releases & Changelogs
- https://developer.android.com/jetpack/androidx/releases/core
- https://developer.android.com/jetpack/androidx/releases/compose-material3
- https://developer.android.com/jetpack/androidx/releases/glance
- https://developer.android.com/jetpack/androidx/releases/media3
- https://developer.android.com/jetpack/androidx/releases/room
- https://developer.android.com/jetpack/androidx/releases/room3
- https://developer.android.com/build/releases/agp-9-5-0-release-notes
- https://github.com/gradle/gradle/releases
- https://github.com/google/ksp/releases
- https://github.com/TeamNewPipe/NewPipeExtractor/releases
- https://github.com/robolectric/robolectric/releases
- https://github.com/square/retrofit/releases
- https://github.com/zxing-cpp/zxing-cpp/releases

### Security Advisories
- https://github.com/mozilla/rhino/security/advisories/GHSA-xgh8-rfvw-459v
- https://github.com/mozilla/rhino/security/advisories/GHSA-f4j5-jgvj-7xmv
- https://github.com/mozilla/rhino/security/advisories/GHSA-xw97-gmxq-pqhm
- https://github.com/FasterXML/jackson-databind/security/advisories/GHSA-m8xf-2cr7-77ph
- https://github.com/FasterXML/jackson-databind/security/advisories/GHSA-6rrf-47c2-6jh9
- https://github.com/FasterXML/jackson-databind/security/advisories/GHSA-x6mh-m44j-q5vw
- https://github.com/FasterXML/jackson-databind/security/advisories/GHSA-wvjw-39xc-4jxc
- https://github.com/gradle/gradle/security/advisories/GHSA-586q-8676-p43g
- https://github.com/gradle/gradle/security/advisories/GHSA-882j-w269-vr32
- https://github.com/gradle/gradle/security/advisories/GHSA-3cfg-jpcr-gfp3
- https://github.com/gradle/gradle/security/advisories/GHSA-99wf-vhq9-wm2x
- https://github.com/google/guava/security/advisories/GHSA-v5x9-67m3-7m56

### Project Tracker
- https://github.com/SysAdminDoc/AlarmClockXtreme/issues/63
- https://github.com/SysAdminDoc/AlarmClockXtreme/issues/78
- https://github.com/SysAdminDoc/AlarmClockXtreme/issues/79
- https://github.com/SysAdminDoc/AlarmClockXtreme/issues/80
- https://github.com/SysAdminDoc/AlarmClockXtreme/issues/81
- https://github.com/SysAdminDoc/AlarmClockXtreme/issues/82
- https://github.com/SysAdminDoc/AlarmClockXtreme/issues/83
- https://github.com/SysAdminDoc/AlarmClockXtreme/issues/84
- https://github.com/SysAdminDoc/AlarmClockXtreme/issues/85
- https://github.com/SysAdminDoc/AlarmClockXtreme/discussions/76

## Open Questions
1. **Release cut timing for `v1.18.0`**: 72 commits (including fixes for all 9 open issues `#63`, `#78`–`#85`) sit on `main`. Should the P0 Rhino/Jackson/Guava/Gradle security patches land before cutting `v1.18.0`, or ship immediately as `v1.18.1`?
2. **Rhino `1.9.3` runtime compatibility with `NewPipeExtractor v0.26.5` / `v0.27.2`**: NewPipe pins `1.8.1` only because of `minSdk < 26`, and ACX requires `minSdk 26`, but `1.9.3` needs a live Play-flavor YouTube search + signature-decoding smoke test (`Needs live validation`) before locking.
3. **Weblate hosting & reviewer cadence**: Setting up Hosted Weblate (free for Apache-2.0) requires maintainer sign-off on PR auto-merge vs. periodic review for community translations.
4. **Name collision (`Roadmap_Blocked.md` `L-N1`)**: Still awaiting maintainer decision on adding a one-line "Not affiliated with AVG Labs' Alarm Clock Xtreme & Timer" note under the README title.
