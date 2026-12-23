# AlarmClockXtreme Roadmap

Actionable work only. Historical and completed roadmap material is archived in CHANGELOG.md; blocked work is kept in Roadmap_Blocked.md.

## Research-Driven Additions

Added 2026-09-04 from the research pass recorded in RESEARCH.md.

Cross-reference, not a new item: the Android 17 sleep-audio check in `Roadmap_Blocked.md` ("Confirm non-alarm (sleep) audio") gains a concrete target: `service/SleepSoundPlayer.kt` drives an `AudioTrack` with `USAGE_MEDIA` from a plain coroutine scope with no foreground service behind it, so it is the path Android 17 background-audio hardening will silence first.

### P2

- [ ] P2: Wake check prompt stays in the shade instead of opening full screen over the lock screen
  Why: v1.17.0 emulator run (API 36, forced deep idle, screen off, keyguard up): the WAKE_CONFIRM_PROMPT exact alarm fired on time and posted notification 500002 on `wake_confirm_channel` (importance 4, `USE_FULL_SCREEN_INTENT` allowed), but `WakeConfirmActivity` never started. 60 s later the refire rang the alarm and `AlarmFiringActivity` did open full screen. Someone who dozed off still gets the alarm back, but never sees the "Are you actually up?" screen while locked.
  Evidence: logcat 2026-12-05 22:35:42 (notification posted, no START for WakeConfirmActivity) vs 22:36:44 (AlarmFiringActivity START via SystemUI, BAL_ALLOW_NON_APP_VISIBLE_WINDOW). Prompt builder `receiver/WakeConfirmReceiver.kt` ~line 340 uses `setFullScreenIntent(pi, true)` from a BroadcastReceiver; the alarm's FSI comes from the AlarmService foreground notification.
  Next: rerun on the S22 with the screen off (no ring involved until the refire, so stop at the prompt), compare `dumpsys notification` FSI flags for 500002 vs 1001, check `WakeConfirmActivity` for `showWhenLocked`/`turnScreenOn`, and enable SystemUI's interruption decision logging.
  Touches: `receiver/WakeConfirmReceiver.kt`, `ui/alarmfiring/WakeConfirmActivity.kt`, manifest entry.

### P3

## Toolchain

Moved from Roadmap_Blocked.md on 2026-11-12. Nothing outside the repo blocks these.

- [ ] P3: Room 3 SQLiteDriver migration runway (2026-12-21 note: `androidx.room3:room3-runtime:3.0.3` reached stable on 2026-12-18; `3.1.0-rc01` is in RC)
  Complexity: M

### Android 17 follow-ons

Moved from Roadmap_Blocked.md on 2026-11-14. Its "needs an API 37 emulator" blocker no longer holds (android-37.0 and android-37.1 images are installed). The app has compiled against SDK 37 since 2026-12-18.

- [ ] P1: Android 17 local-network runtime permission migration (smoke only) (2026-12-21 note: official Android 17 docs confirm `ACCESS_LOCAL_NETWORK` is enforced for `targetSdk >= 37` under `NEARBY_DEVICES`, while `LocalNetworkPermission.isRuntimeRequired()` currently gates on `SDK_INT >= 37`; verify both `targetSdk 36` and `37` behavior on the API 37 emulator)
  Status: v1.14.11 declared `ACCESS_LOCAL_NETWORK`, added Settings request/recovery UI, gates local webhook/Hue tests. Keep open for targetSdk 37 / API 37 device smoke.
  Complexity: S (verification only)

- [ ] P2: Android 17 native-loading smoke for Play YouTube engine (2026-12-21 note: official Android 17 Safer Native DCL—C enforces read-only permissions on every file loaded via `System.load()` for `targetSdk >= 37`, throwing `UnsatisfiedLinkError` otherwise)
  Why: Android 17 hardens native dynamic loading. Needs API 37 smoke test before targetSdk bump.
  Complexity: S

- [ ] P3: Confirm non-alarm (sleep) audio survives Android 17 background-audio rules (2026-12-21 note: `SleepSoundService` now hosts `SleepSoundPlayer` inside a `mediaPlayback` foreground service; only API 37 emulator smoke remains)
  Why: `SleepSoundPlayer` uses `USAGE_MEDIA` under a `mediaPlayback` FGS. Likely fine, but verify it before the targetSdk 37 bump.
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
  Why: `app/schemas/` holds 4-6 and 8-25, so `AlarmDatabaseMigrationTest` starts at 4 and the three oldest upgrade paths plus 7 have never been validated.
  Needs two things, not one. The obvious one is that `runMigrationsAndValidate` is an instrumented test and needs a device or emulator. The one that actually stops the work is that a Room schema JSON carries an `identityHash` the annotation processor derives from the entity definition, and `runMigrationsAndValidate` compares against it. Hand-writing those four files from the migration SQL cannot produce a correct hash, and a file with a wrong one fails in a way that looks like a broken migration. The only sound route is to check out the commit where the database was at each of those versions and let KSP emit the export, which means building a 2026-03-era source tree with the current toolchain.
  Note: the item's original acceptance said "to 23"; the database is at 25 now.
  Acceptance: `runMigrationsAndValidate` from 1 and from 7 to the current version passes.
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

- [ ] P3: Geofence "don't fire here" alarm suppression (opt-in, risk-gated)
  Why: L effort, complex risk gating, needs device testing.
  Complexity: L

## Research-Driven Additions, 2026-11-14

Added from the 2026-11-14 research pass in RESEARCH.md. Reported problems come first: the first item answers Discussion #52, which has been waiting since 2026-08-30.

Cross-references, not new items:

- Media3 (P3 "Bump Media3 to 1.11.0" above): aim for 1.11.1 now.
- "Confirm non-alarm (sleep) audio survives Android 17 background-audio rules" says `SleepSoundPlayer` runs under a `mediaPlayback` foreground service. It doesn't: `service/SleepSoundPlayer.kt` sets `USAGE_MEDIA`, never calls `startForeground`, and is only started from `ui/bedtime/BedtimeViewModel.kt`. The note at the top of the 2026-09-04 section has it right. The test switch is `adb shell cmd audio set-enable-hardening enable` on an API 37 emulator. `enable` also drops the waiver for alarm streams, so alarm audio failing under it is expected and not a bug (https://developer.android.com/about/versions/17/changes/bg-audio).
- Audio focus (P2 "Request and monitor audio focus" above) should land before the targetSdk 37 bump, not after it. On an API 37 emulator (2026-11-06, AOSP `android-17.0.0_r1`), alarm-stream sound from a `MediaPlayer` in a service started in the background was muted even though the documentation says the exact alarm permission waives the rule. The waiver reads a cached permission that's refreshed by focus and volume calls, and a `MediaPlayer` plays from mediaserver, so the cache never refreshes on its own. Requesting audio focus with alarm attributes before playing fixed it. This app plays alarm audio through `MediaPlayer` at `service/AlarmService.kt:1515`, `:1606` and `:1691`, `directboot/DirectBootAlarmService.kt:140` and `ui/timer/TimerAlarmService.kt:232`, and never requests focus. Add to that item's acceptance: with a targetSdk 37 build on an API 37 emulator, an alarm fired while the app hasn't been opened since boot logs no `mutedState:opControlAudio` line (Needs live validation for this app's own paths).

### P2

### P3

- [ ] P2: The full-screen fallback and the wake-up check prompt can still be grouped silent on Android 16
  Why: Android 16 (first release) auto-groups an app's notifications once it has several and marks each grouped one silent, and SystemUI never launches a silent notification's full-screen intent. The ringing notifications avoid it as colorized foreground-service posts, but `AlarmFullScreenFallback` (used when the service can't start) and the wake-up check prompt post with plain `notify()`, so colour can't exempt them.
  Evidence: `service/AlarmFullScreenFallback.kt:92`, `worker/WakeConfirmWorker.kt:308-332`. Raised by the review of the ringing-screen fix. Not yet seen failing on a device.
  Touches: those two posts. Find what keeps a plain post out of the auto-group on Android 16 (an explicit group of its own, or a short-lived foreground service), and check it on an API 36 emulator with several of the app's notifications showing.
  Acceptance: with at least four of the app's notifications showing and the screen asleep on a PIN-locked API 36 emulator, each of the two posts gets an "FSI allowed" decision in SystemUI's NotifInterruptLog and opens its screen.
  Complexity: M

## Research-Driven Additions, 2026-12-21

Added from the 2026-12-21 research pass in RESEARCH.md. (Note: the previously listed `startAlarm` stale-takeover item was removed because commit `ee831e2` landed the code fix on 2026-12-18 and its device verification is already check (22) of the December 18 pass above.)

Cross-reference, not a duplicate: "Confirm non-alarm (sleep) audio survives Android 17 background-audio rules" above is superseded in scope by the P1 `SleepSoundPlayer` foreground-service item below, because `developer.android.com/about/versions/17/behavior-changes-all` confirms background audio hardening applies to all apps on Android 17 regardless of `targetSdk`.

### P2

### P3

- [ ] P3 — Migrate Play flavor to `NewPipeExtractor v0.27.2` and refresh stable AndroidX/Compose/Retrofit/MockK dependencies
  Why: `NewPipeExtractor v0.27.2` (`2026-12-19`) carries YouTube extractor fixes, Jsoup `1.24.1`, and initial Kotlin migration, but `v0.27.0` moved to Java 17 and converted `Description` to a Java record requiring a small API pass. Meanwhile `compose-bom` `2026.12.00` (Material 3 `1.5.0` with inset focus rings), `core-ktx` `1.20.0`, `camera-*` `1.7.0`, `navigation-compose` `2.10.2`, `hilt` `2.61`, `kotlin` `2.5.0`, `retrofit` `3.0.0`, and `mockk` `1.14.13` are all stable on `2026-12-21`.
  Evidence: `app/build.gradle.kts:531-698`, `build.gradle.kts:15-24`, live Google Maven / Maven Central / GitHub Releases verified `2026-12-21`.
  Touches: `build.gradle.kts`, `app/build.gradle.kts`, `wear/build.gradle.kts`, Play-flavor NewPipe adapter call sites, `app/gradle.lockfile`, `wear/gradle.lockfile`, `gradle/verification-metadata.xml`.
  Acceptance: All stable bumps pass `verifyDependencyIntegrity`, all three unit suites, and R8 release builds (both flavors), and a live Play-flavor YouTube search + download succeeds against `NewPipeExtractor v0.27.2`.
  Complexity: M
