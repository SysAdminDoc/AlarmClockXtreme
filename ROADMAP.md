# AlarmClockXtreme Roadmap

Actionable work only. Historical and completed roadmap material is archived in CHANGELOG.md; blocked work is kept in Roadmap_Blocked.md.

## Research-Driven Additions

Added 2026-09-04 from the research pass recorded in RESEARCH.md.

### P2

- [ ] P2: Wake check prompt stays in the shade instead of opening full screen over the lock screen
  Why: v1.17.0 emulator run (API 36, forced deep idle, screen off, keyguard up): the WAKE_CONFIRM_PROMPT exact alarm fired on time and posted notification 500002 on `wake_confirm_channel` (importance 4, `USE_FULL_SCREEN_INTENT` allowed), but `WakeConfirmActivity` never started. 60 s later the refire rang the alarm and `AlarmFiringActivity` did open full screen. Someone who dozed off still gets the alarm back, but never sees the "Are you actually up?" screen while locked.
  Evidence: logcat 2026-12-05 22:35:42 (notification posted, no START for WakeConfirmActivity) vs 22:36:44 (AlarmFiringActivity START via SystemUI, BAL_ALLOW_NON_APP_VISIBLE_WINDOW). Prompt builder `receiver/WakeConfirmReceiver.kt` ~line 340 uses `setFullScreenIntent(pi, true)` from a BroadcastReceiver; the alarm's FSI comes from the AlarmService foreground notification.
  Note, 2026-12-22: the prompt now has its own notification group and its screen its own task on `main` (b4fcc1d). Only the device check is left.
  Next: rerun on the S22 with the screen off (no ring involved until the refire, so stop at the prompt), compare `dumpsys notification` FSI flags for 500002 vs 1001, check `WakeConfirmActivity` for `showWhenLocked`/`turnScreenOn`, and enable SystemUI's interruption decision logging.
  Touches: `receiver/WakeConfirmReceiver.kt`, `ui/alarmfiring/WakeConfirmActivity.kt`, manifest entry.

## Toolchain

### Android 17 follow-ons

Moved from Roadmap_Blocked.md on 2026-11-14. Its "needs an API 37 emulator" blocker no longer holds (android-37.0 and android-37.1 images are installed). The app has compiled against SDK 37 since 2026-12-18.

- [ ] P1: Android 17 local-network runtime permission migration (smoke only) (2026-12-21 note: official Android 17 docs confirm `ACCESS_LOCAL_NETWORK` is enforced for `targetSdk >= 37` under `NEARBY_DEVICES`, while `LocalNetworkPermission.isRuntimeRequired()` currently gates on `SDK_INT >= 37`; verify both `targetSdk 36` and `37` behavior on the API 37 emulator)
  Note, 2026-12-22: the targetSdk 36 half is answered: the app no longer declares the permission, so Android 17 grants it on install. A look at a clean API 37 install is still owed. The targetSdk 37 half belongs to "Raise targetSdk to 37".
  Status: v1.14.11 declared `ACCESS_LOCAL_NETWORK`, added Settings request/recovery UI, gates local webhook/Hue tests. Keep open for targetSdk 37 / API 37 device smoke.
  Complexity: S (verification only)

- [ ] P2: Android 17 native-loading smoke for Play YouTube engine (2026-12-21 note: official Android 17 Safer Native DCL—C enforces read-only permissions on every file loaded via `System.load()` for `targetSdk >= 37`, throwing `UnsatisfiedLinkError` otherwise)
  Note, 2026-12-22: neither the app nor the engine library calls `System.load`, and the engine runs as its own process, so expect this to pass.
  Why: Android 17 hardens native dynamic loading. Needs API 37 smoke test before targetSdk bump.
  Complexity: S

- [ ] P3: Confirm non-alarm (sleep) audio survives Android 17 background-audio rules (2026-12-21 note: `SleepSoundService` now hosts `SleepSoundPlayer` inside a `mediaPlayback` foreground service; only API 37 emulator smoke remains)
  Why: `SleepSoundPlayer` uses `USAGE_MEDIA` under a `mediaPlayback` FGS. Likely fine, but verify it before the targetSdk 37 bump.
  Note, 2026-12-22: the switch is `adb shell cmd audio set-enable-hardening enable` on an API 37 emulator. It also drops the waiver for alarm streams, so a muted alarm under it isn't a bug. Android 18 Beta 2 adds memory limits for apps playing with no visible screen, so also run sleep sounds and Sonar under `adb shell am memory-limiter manual <pid> 120MB` (https://developer.android.com/about/versions/18/features-and-changes).
  Complexity: S

## Emulator-run work

Moved from Roadmap_Blocked.md on 2026-11-14. Each was parked as "needs a device or emulator", and that doesn't hold: this machine has API 32, 36 and 37 images, tablet and foldable AVDs, and google_apis images with Play services and built-in Health Connect. Run them on a headless `-no-audio` emulator.

- [ ] P2: Device pass for the December 18 drain fixes
  Why: these shipped to `main` with Robolectric coverage but haven't run on a device yet.
  Checks: (1) Editor: edit an alarm's time, open Photo Match's camera, `am kill` the app, take the photo and return. The editor shows the edited time and the new photo, saving keeps both, and a cancel in the same flow keeps the old photo with no "no photo" message. (2) Timer: PIN-locked API 34+ emulator, screen asleep, a timer finishes. The finished screen opens over the lock screen, Stop works without unlocking, Restart starts it again, and the screen closes when the notification's Stop is used. (3) Photo Match: register a reference of one spot, then try it later in different light and from a step to the side (passes), and against a different spot with similar colors (fails). Record the scores next to `PhotoMatcher.MATCH_THRESHOLD`. (4) Notification icons: each family shows its own glyph in the status bar. (5) Guardian on a Play build: with SMS allowed, the escalation text sends itself. (6) Reboot with a snoozed one-time alarm dismissed early: nothing rings at the old snooze time before or after unlock. (7) Ringing screen at font size 200% on a 360 dp wide screen: the alarm name and the date wrap between words, under the chip and the clock when there isn't room beside them. (8) Snooze notification: the text names the ring time ("Rings again at 7:40") from the first second, and the chronometer counts down. (9) Editor: a switched-off one-time alarm given a new time saves switched on and rings. (10) Memory challenge on a phone-size screen: let the order play below the fold, scroll to the board, and the order plays again from the start. The same for Simon Says and emoji memory. (11) Play build on NewPipeExtractor v0.26.5: a YouTube search returns results and a picked video plays as an alarm sound, and an internet radio station streams. (12) zxing-cpp 3.2.2: the barcode challenge reads a printed code through the camera. (13) Ringing screen after the required steps are done: with snooze switched off, and again with the snooze limit used up, the card at the top says to dismiss without offering a snooze, in both the tap and the hold-to-dismiss wording. (14) Pre-unlock backup alarm: unlock the phone while it rings. The message changes from "the phone is locked" to saying the regular alarms are set up again, and Stop still works. (15) Japanese: the alarm list, the editor's next-ring line, the snooze notification and the history read dates and times in Japanese order (month before day, 午前 or 午後 before the time), and English reads exactly as before. (16) Editor: add Barcode, Wi-Fi, Photo Match, Steps and Squats as chain steps on an alarm whose main type is Math. Each step's field shows, can be set, and the alarm saves without a missing-value warning. (17) Editor at font size 200% on a 360 dp wide screen: "Challenge type" and the other row labels stay whole words, with the value underneath when it doesn't fit beside. (18) Japanese: the stopwatch and breathing exercise Pause button, the memory challenge's Repeat and the welcome screen's Enable read as their own verbs, not the alarm list's 停止 or the share screen's noun. (19) Bedtime: opening the screen and coming back to it shows no green microphone dot. Tapping the room card shows "Listening…", then "Checked at …", and the dot shows only for that second. (20) App closures: start a test alarm, `am kill` the app while it rings, reopen Settings. The closures card says that alarm was ringing when the app closed. (21) Bundled tone: give an alarm a custom tone URI that no longer exists and clear the default alarm sound (`settings put system alarm_alert ''`) on a headless `-no-audio` emulator. The alarm still reaches a playing state, and the incident log shows `BUNDLED_FALLBACK_TONE_STARTED`. (22) Two alarms set for the same minute on an API 36 emulator: one notification, one ringing screen and one audio stream, all for the alarm that started last, and the incident log shows the first one as preempted. This is the acceptance for the takeover entry below, whose code fix is already in. (23) Pause alarms for 1 day on a headless `-no-audio` emulator, then move the clock past the end of that day (`adb shell date`, auto time off) without opening the app: each alarm rings at its next time, and a reboot in the middle of the pause keeps it. (24) Pause until a date: from a repeating alarm's menu, pick a day two days out. The card reads "Paused, rings" with the first ring on or after that day, nothing rings before it, a reboot keeps it, it rings on the day by itself, and "End pause" before then puts the card back on the next ring. Japanese shows the same in Japanese. (25) Pocket guard: turn on "Ignore taps while covered", ring a test alarm on an emulator and cover the sensor (`adb emu sensor set proximity 0`). The chip says taps are paused and Dismiss and Snooze do nothing. Uncover it (`proximity 5`) and both work again.
  Touches: nothing unless a check fails.

- [ ] Audit: Health Connect, YouTube engine update and NewPipe search against a live network
  Why: all three are code-traced. Each depends on a remote service answering, and two of them are play-flavor only. Rhino 1.9.3, Jackson 2.23.1, and Guava 33.8.0-android (moved 2026-12-21, OSV + GitHub Advisories clean) ride the YouTube and NewPipe paths, so this run is also that bump's live check.
  Needs: a google_apis emulator with Play services and network (Health Connect is built in from API 34).
  Complexity: M

- [ ] Audit: Tablet and foldable layouts (NavigationRail, the 840 dp list/detail split)
  Why: `ui/adaptive/AdaptiveLayoutPolicy.kt` was read and its threshold is unit tested, but no wide window has ever rendered the two-pane arrangement.
  Needs: a run on the tablet or foldable AVD.
  Complexity: S

- [ ] Audit: Android 12 / 12L behaviour
  Why: the exact-alarm permission work is reasoned from code and platform semantics, not observed. API 31 and 32 changed exactly that area.
  Needs: a run on an API 32 AVD (one is installed).
  Complexity: S

- [ ] P3: Room schema exports for versions 1, 2, 3 and 7
  Why: `app/schemas/` holds 4-6 and 8-30, so `AlarmDatabaseMigrationTest` starts at 4 and the three oldest upgrade paths plus 7 have never been validated.
  Needs two things, not one. The obvious one is that `runMigrationsAndValidate` is an instrumented test and needs a device or emulator. The one that actually stops the work is that a Room schema JSON carries an `identityHash` the annotation processor derives from the entity definition, and `runMigrationsAndValidate` compares against it. Hand-writing those four files from the migration SQL cannot produce a correct hash, and a file with a wrong one fails in a way that looks like a broken migration. The only sound route is to check out the commit where the database was at each of those versions and let KSP emit the export, which means building a 2026-03-era source tree with the current toolchain.
  Note, 2026-12-22: the database is at 30. Version 3 can be exported from commit e178f5a (v0.8.1). No commit ever held 1, 2 or 7, so those three can't be recreated from history: cover them with hand-built SQL databases that don't check the hash, or drop them.
  Acceptance: `runMigrationsAndValidate` from 3 to the current version passes, and hand-built databases at 1, 2 and 7 upgrade and keep their alarms.
  Complexity: M

- [ ] P1: Alarm fire reliability smoke matrix
  Why: No automated on-device proof that exact alarm reaches receiver, FGS, FSI/notification fallback. Needs emulator.
  Complexity: L

- [ ] P2: Critical edge-case regression test expansion (instrumented paths)
  Why: Permission-denied alarm flows, reboot/timezone/date reschedule behavior, Guardian flavor behavior and timer/process-death recovery all need an emulator.
  Complexity: M

- [ ] P2: Baseline Profile for app startup
  Why: No Baseline Profile exists. Needs `connectedBenchmarkAndroidTest` on device.
  Complexity: M

- [ ] P2: Compose UI and accessibility regression smoke suite
  Why: No rendered UI test suite. Needs instrumentation + emulator.
  Complexity: M

## Research-Driven Additions, 2026-11-14

Added from the 2026-11-14 research pass in RESEARCH.md.

### P2

- [ ] P2: The full-screen fallback and the wake-up check prompt can still be grouped silent on Android 16
  Why: Android 16 (first release) auto-groups an app's notifications once it has several and marks each grouped one silent, and SystemUI never launches a silent notification's full-screen intent. The ringing notifications avoid it as colorized foreground-service posts, but `AlarmFullScreenFallback` (used when the service can't start) and the wake-up check prompt post with plain `notify()`, so colour can't exempt them.
  Evidence: `service/AlarmFullScreenFallback.kt:92`, `worker/WakeConfirmWorker.kt:308-332`. Raised by the review of the ringing-screen fix. Not yet seen failing on a device.
  Note, 2026-12-22: both posts now carry a group of their own on `main` (b4fcc1d). Only the acceptance run below is left.
  Touches: those two posts. Find what keeps a plain post out of the auto-group on Android 16 (an explicit group of its own, or a short-lived foreground service), and check it on an API 36 emulator with several of the app's notifications showing.
  Acceptance: with at least four of the app's notifications showing and the screen asleep on a PIN-locked API 36 emulator, each of the two posts gets an "FSI allowed" decision in SystemUI's NotifInterruptLog and opens its screen.
  Complexity: M

## Research-Driven Additions, 2026-12-21

Added from the 2026-12-21 research pass in RESEARCH.md. (Note: the previously listed `startAlarm` stale-takeover item was removed because commit `ee831e2` landed the code fix on 2026-12-18 and its device verification is already check (22) of the December 18 pass above.)

### P3

- [ ] P3 — Migrate Play flavor to `NewPipeExtractor v0.27.2` and refresh stable AndroidX/Compose/Retrofit/MockK dependencies
  Why: `NewPipeExtractor v0.27.2` (`2026-12-19`) carries YouTube extractor fixes, Jsoup `1.24.1`, and initial Kotlin migration, but `v0.27.0` moved to Java 17 and converted `Description` to a Java record requiring a small API pass. Meanwhile `compose-bom` `2026.12.00` (Material 3 `1.5.0` with inset focus rings), `core-ktx` `1.20.0`, `camera-*` `1.7.0`, `navigation-compose` `2.10.2`, `hilt` `2.61`, `kotlin` `2.5.0`, `retrofit` `3.0.0`, and `mockk` `1.14.13` are all stable on `2026-12-21`.
  Note, 2026-12-22: everything listed except Kotlin 2.5.0 compiles together (Kotlin has its own item below). The three unit suites pass apart from one random `AlarmStreamVolumeTest` failure, which has its own item too. Release builds and the live search are still to run. Material 3 1.5.0 changes the bottom sheets: Back can take two presses, and the keyboard can cover the search field in `RadioStationSearchSheet.kt`, `RingtonePickerSheet.kt`, `TemplatePickerSheet.kt` and the picker in `AlarmEditSupport.kt`. Fix both in this item. Also check that AM and PM aren't clipped in the time picker at 200% font, and that a half swipe on an alarm card doesn't delete it.
  Evidence: `app/build.gradle.kts:531-698`, `build.gradle.kts:15-24`, live Google Maven / Maven Central / GitHub Releases verified `2026-12-21`.
  Touches: `build.gradle.kts`, `app/build.gradle.kts`, `wear/build.gradle.kts`, Play-flavor NewPipe adapter call sites, `app/gradle.lockfile`, `wear/gradle.lockfile`, `gradle/verification-metadata.xml`.
  Acceptance: All stable bumps pass `verifyDependencyIntegrity`, all three unit suites, and R8 release builds (both flavors), and a live Play-flavor YouTube search + download succeeds against `NewPipeExtractor v0.27.2`.
  Complexity: M

## Research-Driven Additions, 2026-12-22

Added from the 2026-12-22 research pass in RESEARCH.md. Paths are under `app/src/main/java/com/sysadmindoc/alarmclock/` unless they start with a repo folder. Defects come before features. Ring checks run on a headless `-no-audio` emulator.

### P2

- [ ] P2 — Update the test libraries before targetSdk 37
  Why: Android 17's new message queue breaks Espresso before 3.7.0 at target 37, and no unit test runs on SDK 36 or 37 today.
  Evidence: `app/build.gradle.kts:748`, `:766-769`, `wear/build.gradle.kts:89`, a stale comment and `sdk=35` in `app/src/test/resources/robolectric.properties`. https://developer.android.com/about/versions/17/changes/messagequeue, https://developer.android.com/jetpack/androidx/releases/test
  Touches: those files, both lockfiles, `gradle/verification-metadata.xml`.
  Acceptance: androidx.test core and runner 1.7.0, ext-junit 1.3.0 and Espresso 3.7.0. Unit suites pass on SDK 37 with a small set kept on 26 and 35.
  Complexity: M

- [ ] P2 — Move to Kotlin 2.5.0 and KSP 2.3.16, then AGP 9.4.1
  Why: the pinned Kotlin 2.4.21 is tested only up to AGP 9.3.1 and Gradle 9.7.0, and the repo is past both. Kotlin 2.5.0 is tested up to AGP 9.4.1 and Gradle 9.8.1, so only AGP 9.5 has to wait.
  Evidence: https://kotlinlang.org/docs/gradle-configure-project.html, https://github.com/google/ksp/releases/tag/2.3.16, `build.gradle.kts:15-22`. This narrows "AGP 9.5 and KSP 2.3.14" in `Roadmap_Blocked.md`.
  Touches: `build.gradle.kts`, both lockfiles, `gradle/verification-metadata.xml`, `Roadmap_Blocked.md` (AGP 9.5 only). Two commits, after the open dependency bump lands.
  Acceptance: all three unit suites and minified builds of both flavors pass after each commit, and one alarm rings from the minified build.
  Complexity: M

- [ ] P2 — Raise targetSdk to 37
  Why: the remaining blocker with its own item is the test libraries.
  Evidence: https://developer.android.com/about/versions/17/behavior-changes-17, `app/build.gradle.kts:25`, `wear/build.gradle.kts:19`.
  Touches: both build files, `app/src/main/AndroidManifest.xml` (list `ACCESS_LOCAL_NETWORK` again, `LocalNetworkManifestTest` fails until it is), `scripts/verify_api37_release.py` (grant it again), `ui/settings/SettingsIntegrationSections.kt` (ask for local-network access when a LAN feature is turned on).
  Acceptance: those three items and the Android 17 checks above are done. On an API 37 emulator an alarm rings, sleep sounds keep playing in the background, and turning on a LAN webhook asks once.
  Complexity: M
