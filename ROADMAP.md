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

Moved from Roadmap_Blocked.md on 2026-11-12. Nothing outside the repo blocks these.

- [ ] P3: Room 3 SQLiteDriver migration runway (2026-12-22 note: 3.0.3 went stable on 2026-09-09 and 3.1.0-rc01 came out on 2026-12-18. Wait for 3.1.0 stable, which can recover from a database that won't open. The move rewrites 29 migrations and 93 `execSQL` calls, and WorkManager still brings in Room 2)
  Complexity: M

### Android 17 follow-ons

Moved from Roadmap_Blocked.md on 2026-11-14. Its "needs an API 37 emulator" blocker no longer holds (android-37.0 and android-37.1 images are installed). The app has compiled against SDK 37 since 2026-12-18.

- [ ] P1: Android 17 local-network runtime permission migration (smoke only) (2026-12-21 note: official Android 17 docs confirm `ACCESS_LOCAL_NETWORK` is enforced for `targetSdk >= 37` under `NEARBY_DEVICES`, while `LocalNetworkPermission.isRuntimeRequired()` currently gates on `SDK_INT >= 37`; verify both `targetSdk 36` and `37` behavior on the API 37 emulator)
  Note, 2026-12-22: the targetSdk 36 half is answered and needs a code change, see "Stop declaring the local-network permission until the app targets SDK 37" below. The targetSdk 37 half belongs to "Raise targetSdk to 37".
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

- [ ] P3: Geofence "don't fire here" alarm suppression (opt-in, risk-gated)
  Why: L effort, complex risk gating, needs device testing.
  Complexity: L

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

### P0

- [ ] P0 — Recalculate alarms after a time-zone change instead of keeping the old zone's time
  Why: flying west, every alarm rings early. A daily 7:00 AM alarm set in New York rings at 4:00 AM in Los Angeles, because any stored time earlier than the new one is taken for a live snooze.
  Evidence: `domain/AlarmScheduler.kt:633-646`, reached from `receiver/BootReceiver.kt:88-95` with `forceRecalculate = true`. The same comparison sits in `rescheduleCalendarTaggedAlarms`. `AlarmSchedulerTest.forceRecalculatePreservesLiveSnoozeTrigger` covers only the snooze.
  Touches: `domain/AlarmScheduler.kt`, `service/AlarmRuntimeState.kt` (its stored snooze time decides what is a live snooze), `worker/BootRescheduleWorker.kt`.
  Acceptance: a unit test stores a trigger in America/New_York, recalculates in America/Los_Angeles and gets 7:00 AM Pacific. The live-snooze test still passes unchanged. On an emulator, changing the zone updates the next alarm.
  Complexity: S

- [ ] P0 — Remember a skipped occurrence so a reschedule can't bring it back
  Why: "Skip next" exists only as a later stored time. A clock correction, zone change, pause or vacation change, holiday setting or exact-alarm grant arms the skipped day again. Skipping from the list can also land on a holiday or vacation day, which the notification's skip already avoids.
  Evidence: `domain/AlarmScheduler.kt:647-654`, `ui/alarmlist/AlarmListViewModel.kt:642-676` (raw calculator plus `scheduleAt`) against `receiver/SkipNextReceiver.kt` (`schedule` with `notBeforeMillis`).
  Touches: `domain/AlarmScheduler.kt`, `ui/alarmlist/AlarmListViewModel.kt`, `receiver/SkipNextReceiver.kt`, `service/SkipNextAlarmTileService.kt`. Store a per-alarm "skipped through" time the way `domain/CalendarSkipMarks.kt` keeps its marks, pass it as `notBeforeMillis`, clear it once passed or when the alarm is edited.
  Acceptance: tests for skip then `rescheduleAll(forceRecalculate = true)`, and for skipping the day before a holiday from the list, both leave the alarm on the next allowed day. Undo clears the mark.
  Complexity: M

- [ ] P0 — Stop smart wake from ringing an alarm that was switched off, skipped or moved
  Why: once the smart window opens, switching the alarm off cancels only the pending start. The running service still rings it on the next light movement, and removes the exact alarm just set for the new time.
  Evidence: `domain/AlarmScheduler.kt:1400-1414`, `service/SmartAlarmService.kt:~255`, no `isEnabled` check in `service/AlarmService.kt`.
  Touches: `domain/AlarmScheduler.kt`, `service/SmartAlarmService.kt`.
  Acceptance: Robolectric tests start the service, then disable, skip, move and pause the alarm. No ring starts and the moved exact alarm stays armed.
  Complexity: M

- [ ] P0 — Show the hold button when ringing controls are set to swipe only
  Why: "Swipe" hides every button, and "Hold to dismiss" refuses the swipe, so the ringing screen has no way to dismiss. With a challenge set, the notification has no Dismiss either.
  Evidence: `ui/alarmfiring/AlarmFiringScreen.kt:209`, `:360-361`, `:737-752`, `ui/alarmfiring/AlarmFiringActivity.kt:868`. `AlarmFiringScreenLayoutTest` runs only "hybrid".
  Touches: `ui/alarmfiring/AlarmFiringScreen.kt`.
  Acceptance: a Compose test with mode "swipe", hold on and `canDismiss = true` finds the hold button and its callback fires.
  Complexity: S

- [ ] P0 — Save vacation dates as local days
  Why: the date picker's UTC midnight is stored as is. In US Eastern, Dec 24 to 28 becomes Dec 23 7 PM to Dec 27 7 PM: an alarm on the last day off rings and one the evening before is skipped.
  Evidence: `ui/settings/SettingsReadinessSections.kt:740`, `:775`, `ui/settings/SettingsViewModel.kt:912-926`, `domain/VacationAlarmPolicy.kt:40-50`. `ui/alarmedit/AlarmEditSupport.kt:1122-1142` already converts correctly. `VacationAlarmPolicyTest` uses UTC, so it can't see this.
  Touches: those files, plus a one-time conversion of saved values that are an exact UTC midnight. An end date on or before the start should say why it was refused.
  Acceptance: tests in America/New_York and Asia/Tokyo for the first morning, last morning and last evening. The screen shows the dates that were picked.
  Complexity: M

- [ ] P0 — Give the last-resort alarm screen a sound
  Why: when Android refuses the ring service, the fallback opens the ringing screen from a channel that is silent and has no vibration on purpose, and that screen never starts the ring. Someone asleep gets a lit, silent phone.
  Evidence: `service/AlarmFullScreenFallback.kt`, channel at `service/AlarmService.kt:222-234`, the only service starts in `ui/alarmfiring/AlarmFiringActivity.kt` are snooze, dismiss and ducking (`:911`, `:956`, `:1097`). Code Verified, behavior Needs live validation.
  Touches: `ui/alarmfiring/AlarmFiringActivity.kt` (start the ring service when it opens for a fire with no active ring), `service/AlarmFullScreenFallback.kt` (own channel with the alarm tone and vibration).
  Acceptance: a test opens the screen from the fallback and sees the ring service started. On an emulator with the service start refused, the audio log shows an alarm player.
  Complexity: M

- [ ] P0 — Fall back to a tone when a radio stream ends
  Why: a station that closes the connection, or a link to a finite file, leaves the alarm silent until auto-silence.
  Evidence: `service/AlarmService.kt:1431` passes `onEnded = {}`, and the backup sound near `:965` waits for `alarmPlayback == null`.
  Touches: `service/AlarmService.kt`.
  Acceptance: a unit test ends the stream and gets the fallback tone and an incident row, as a stream error does today.
  Complexity: S

### P1

- [ ] P1 — Keep an alarm's sound and notification in the first minute after a restart
  Why: Android 15 and later refuse a media-playback foreground service while an app runs on its boot allowance, which was about the first 45 seconds after boot on a Pixel 8a. This app logs the refusal and plays on with no notification and no protected service, which Android 17 can mute. The pre-unlock service doesn't catch the refusal at all.
  Evidence: `app/src/main/AndroidManifest.xml:331-341` declares only `mediaPlayback` for both services, `service/AlarmService.kt:750-760`, `:1045-1057`, `directboot/DirectBootAlarmService.kt:69`, `:88`, `:118`. https://github.com/gdelataillade/alarm/issues/424, https://developer.android.com/about/versions/15/behavior-changes-15. The rule is Verified, the effect in this app Needs live validation.
  Touches: those files and `service/AlarmFullScreenFallback.kt`. Add the `systemExempted` type and its permission, which Android allows for apps holding `USE_EXACT_ALARM` (https://developer.android.com/develop/background-work/services/fgs/service-types). Pass that type alone when starting on Android 14 and later, because a start that includes `mediaPlayback` is still refused. Post the full-screen fallback when a start is refused anyway.
  Acceptance: a unit test refuses the start and finds the fallback posted, for both services. On API 36 and 37 emulators with `adb shell am compat enable FGS_BOOT_COMPLETED_RESTRICTIONS <package>`, an alarm due 30 seconds after boot has a foreground service, an alarm player in the audio log and its ringing screen.
  Complexity: S

- [ ] P1 — Ring or report an alarm that came due while the phone was off
  Why: after a boot the missed ring is recalculated without a word, even when it's one minute late, and a dated alarm is just switched off. An overnight update restart is enough. The Flutter `alarm` plugin settled on ringing up to 15 minutes late and dropping anything older.
  Evidence: `receiver/BootReceiver.kt:66-76`, `domain/AlarmScheduler.kt:648-654`, `directboot/DirectBootAlarmCache.kt:127-132` (drops every past trigger). Missed events are written only inside `service/AlarmService.kt`. https://github.com/gdelataillade/alarm/issues/418
  Touches: `worker/BootRescheduleWorker.kt`, `domain/AlarmScheduler.kt`, `directboot/DirectBootAlarmCache.kt`, the missed-alarm notification. Needs the first-minute item above, since a late ring starts inside that window. Build it with "Bring a ring back after the phone restarts".
  Acceptance: boot tests with a trigger 1 and 14 minutes old ring once. At 16 minutes and 3 hours they record one MISSED event and post one notice. A trigger older than 24 hours posts nothing.
  Complexity: M

- [ ] P1 — Bring a ring back after the phone restarts
  Why: restarting mid-ring ends the alarm for good, which covers a dead battery, a crash and a known dodge. Wake checks already survive a restart, the ring doesn't.
  Evidence: `service/AlarmRuntimeState.kt:222-228` drops the record after a reboot, `receiver/BootReceiver.kt:66-76` clears the missed state. https://news.ycombinator.com/item?id=39753474 describes the dodge.
  Touches: `receiver/BootReceiver.kt`, `service/AlarmRuntimeState.kt`, `directboot/DirectBootAlarmCache.kt`. If the ring began under 60 minutes ago, wasn't dismissed or snoozed and the alarm still exists, re-arm it with the same fire ID, snooze count and challenge, as `WakeConfirmReceiver.restorePending` does.
  Acceptance: tests for a young, old, dismissed, snoozed and deleted ring across a boot. On an emulator, a reboot mid-ring rings again for a dated, an undated and a repeating alarm.
  Complexity: M

- [ ] P1 — Correct the status-icon switch, and use the strongest alarm call for re-rings
  Why: turning off "Show next-alarm status icon" moves every alarm to a weaker system call, while the switch says scheduling doesn't change. That call ran 2 to 5 minutes late on HyperOS 3 and 2 to 3 minutes early on an OPPO. Both were on time with the stronger one.
  Evidence: `res/values/strings.xml:845`, `domain/AlarmScheduler.kt:1066-1077`. The wake check's re-ring (`receiver/WakeConfirmReceiver.kt:284`), "Test now" (`service/AlarmTestRun.kt:166`) and the welcome test (`ui/onboarding/OnboardingTestAlarm.kt:115`) always use the weaker one. https://github.com/BlackyHawky/Clock/issues/774, https://github.com/Futsch1/medTimer/issues/1798. Wrong timing in this app is Likely.
  Touches: those files and the Japanese strings.
  Acceptance: the switch says alarms can be a few minutes off on some phones when it's off, and the readiness list repeats it. Tests find the re-ring and both test rings set as alarm-clock alarms. The wake check's first prompt stays off the phone's next-alarm display, so `WakeConfirmReceiverTest` passes unchanged. Timers don't change.
  Complexity: S

- [ ] P1 — Keep a dated alarm switched on through a global pause
  Why: pausing everything turns off a one-time alarm dated inside the pause. Ending the pause early doesn't turn it back on, so Thursday's flight alarm never rings.
  Evidence: `domain/AlarmScheduler.kt:158-178`.
  Touches: `domain/AlarmScheduler.kt`, the pause toast in `ui/alarmlist/`.
  Acceptance: a test pauses past a dated alarm, ends the pause early and finds the alarm armed for its date. One whose date passes during the pause is switched off and named in a notice.
  Complexity: S

- [ ] P1 — Only skip nationwide holidays, with an optional region
  Why: Holiday skip silences alarms on other states' holidays. The 2027 US list has 17 entries, 11 of them national. Friday, March 26, 2027 (Good Friday, 10 states) is skipped everywhere.
  Evidence: `data/remote/HolidayApi.kt` drops `global`, `counties` and `types`. https://date.nager.at/api/v3/PublicHolidays/2027/US.
  Touches: `data/remote/HolidayApi.kt`, `data/repository/HolidayRepository.kt` (new cache version, clear the memory cache when the country changes), the holiday setting.
  Acceptance: parser and repository tests with regional and national rows. Only `global` public holidays are skipped unless a region is picked, and the skip notice names the holiday.
  Complexity: M

- [ ] P1 — Make "set an alarm for 7" always produce an alarm for the next 7:00
  Why: the assistant request reuses any enabled alarm with the same time and label, even one dated next month or on an off week, and says nothing.
  Evidence: `platform/AlarmClockIntentHandler.kt:78-88`.
  Touches: `platform/AlarmClockIntentHandler.kt`.
  Acceptance: tests with a dated, a monthly, an every-other-week and a paused alarm at the same time each create a new alarm. An identical plain alarm whose next ring matches is still reused.
  Complexity: S

- [ ] P1 — Speak the morning announcement on the alarm stream
  Why: it plays at media volume, which is Android's default for speech. With media volume at zero overnight the alarm rings and the announcement is silent.
  Evidence: `service/MorningAnnouncement.kt:100` sets no audio attributes. `service/AlarmAudioRouting.kt:19-34` sends everything else to the alarm stream. It also speaks after the ring service stops, which Android 17 may mute (https://developer.android.com/about/versions/17/changes/bg-audio, Needs live validation).
  Touches: `service/MorningAnnouncement.kt` (alarm usage with speech content, short audio focus, the app's language).
  Acceptance: a test sees alarm usage set before `speak`. On an API 37 emulator with media volume 0, the audio log shows the announcement playing on the alarm stream after dismissal.
  Complexity: S

- [ ] P1 — Stop declaring the local-network permission until the app targets SDK 37
  Why: on Android 17 the permission comes free with INTERNET below target 37, but only when the app doesn't declare it. This app does, so Hue, DIRIGERA, Home Assistant and LAN webhooks are off on Android 17 until someone grants it in Settings, and the skipped calls say nothing. v1.17.0 has the same pair.
  Evidence: `app/src/main/AndroidManifest.xml:22`, `targetSdk = 36` at `app/build.gradle.kts:25`. "For these lower target SDKs, don't add ACCESS_LOCAL_NETWORK to your manifest" (https://developer.android.com/privacy-and-security/local-network-permission). Verified in the documentation and the Android 17 source, device effect Needs live validation.
  Touches: `app/src/main/AndroidManifest.xml`, `scripts/verify_api37_release.py:24-34`. Keep the recovery screen: someone who already denied it stays denied.
  Acceptance: on an API 37 emulator a clean install reaches a LAN webhook with no prompt. An update from 1.17.0 does too, unless the permission was denied before. The line comes back in the targetSdk 37 commit.
  Complexity: S

- [ ] P1 — Truncate and read back a saved backup
  Why: saving over a larger backup leaves its old tail behind, and import then rejects the file. The success message comes from memory, so nobody finds out until they need it.
  Evidence: `data/backup/BackupManager.kt:761`, `:780` open with no mode. With no mode Android passes "w", which may or may not truncate depending on the storage app (https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-17.0.0_r1/core/java/android/content/ContentResolver.java, https://developer.android.com/reference/android/content/ContentResolver).
  Touches: `data/backup/BackupManager.kt` (build the text first, open with "wt", parse the file back before reporting success), `ui/settings/SettingsBackupSections.kt` (dated file name).
  Acceptance: a test saves a long backup, then a short one to the same URI, and imports it. A failed export leaves the old file as it was.
  Complexity: S

- [ ] P1 — Keep this phone's integrations when a restore leaves them out
  Why: with "Restore integrations" off, the import writes blanks over the current webhook, Home Assistant, Hue, DIRIGERA, Routes key and feed settings. Per-alarm webhooks come in anyway, so a file from someone else can send each dismissal to them.
  Evidence: `data/backup/BackupManager.kt:516-545`, `:1085`, and `prepareForImport` near `:1215`, which strips only Guardian fields. `BackupManagerImportConsentTest` starts from blank settings.
  Touches: `data/backup/BackupManager.kt`, the import preview and export warning in `ui/settings/SettingsBackupSections.kt`.
  Acceptance: a test imports with integrations declined onto a phone that has them set and finds every value unchanged. `dismissActionType` and `dismissActionPayload` are dropped and listed in the preview.
  Complexity: S

- [ ] P1 — Leave private fields out of shared alarm links
  Why: a shared link carries the Guardian phone number, dismiss location, Wi-Fi name, NFC and barcode values, webhook and radio addresses. Only the person receiving it is offered to strip them.
  Evidence: `ui/alarmlist/AlarmListScreen.kt:1781`, `data/share/AlarmShareCodec.kt:46`, `:119`.
  Touches: `ui/alarmlist/AlarmListScreen.kt`, `data/share/AlarmShareCodec.kt`.
  Acceptance: a test decodes a shared link from an alarm with all of them set and finds none, unless the sender switched on "Include private details".
  Complexity: S

- [ ] P1 — Cancel the emergency contact alert when another alarm takes over
  Why: alarm B replaces ringing alarm A, the person gets up and dismisses B, and the contact is still texted or called for A.
  Evidence: `service/AlarmService.kt:2914-2952` doesn't cancel `guardian_<id>`, every other ending does (`:2326`, `:2529`, `:2639`, `:2725`), and `worker/GuardianWorker.kt:40` checks no state.
  Touches: `service/AlarmService.kt`.
  Acceptance: a takeover test finds A's work cancelled. If only A had a contact, its remaining delay moves to B.
  Complexity: S

- [ ] P1 — Substitute a challenge when Photo Match can't read its saved photo
  Why: a missing or damaged reference counts as a perfect match, so any photo dismisses the alarm.
  Evidence: `util/PhotoMatcher.kt:63` (`?: return 1f`). A blank reference already gets a math challenge (`ui/alarmfiring/AlarmFiringViewModel.kt:217`).
  Touches: `util/PhotoMatcher.kt`, `ui/alarmfiring/AlarmFiringViewModel.kt`.
  Acceptance: tests with a missing and a zero-byte file get the math challenge and a notice.
  Complexity: S

- [ ] P1 — Stop a sampler failure in the bedtime reminder from crashing the app
  Why: the noise sampler runs in a scope with no error handler, so a microphone failure ends the process. It also makes `AlarmStreamVolumeTest` fail at random with `UncaughtExceptionsBeforeTest` (one failure in 1,602 on 2026-12-22).
  Evidence: `receiver/BedtimeReceiver.kt:~271`, `service/BedtimeNoiseBaselineSampler.kt:58` (`getMinBufferSize` outside `runCatching`).
  Touches: those two files.
  Acceptance: a test makes the sampler throw. The reminder still posts and nothing reaches the uncaught handler.
  Complexity: S

- [ ] P1 — Make the ringing screen usable with TalkBack, Switch Access and Voice Access
  Why: someone on swipe-only controls gets no Dismiss or Snooze button under TalkBack. In Japanese the switch to buttons half works, because a translated word is compared with "buttons". Hold to dismiss has no accessible action.
  Evidence: `ui/alarmfiring/AlarmFiringScreen.kt:204-208`, `:1627-1735`. `ui/nightclock/NightClockActivity.kt:181` shows the right pattern.
  Touches: `ui/alarmfiring/AlarmFiringScreen.kt`, `res/values*/strings.xml` (`alarmfiring_buttons` goes away).
  Acceptance: a pure `effectiveControlMode(mode, touchExploration)` returns buttons for every mode when touch exploration is on. A Compose test performs `OnLongClick` on the hold button. One TalkBack ring on a phone, muted.
  Complexity: S

- [ ] P1 — Say when a filter hides alarms, and clear it when its group is gone
  Why: delete the last alarm in a filtered group and the list says "No alarms yet" while the others still ring. The filter chips are gone too, so it can't be cleared.
  Evidence: `ui/alarmlist/AlarmListViewModel.kt:122-157`, `:275-279`, `ui/alarmlist/AlarmListScreen.kt:424`, `:481-501`.
  Touches: those two files.
  Acceptance: a ViewModel test filters to a group, deletes its only alarm and sees the rest. An empty filtered list offers "Clear filter", and the header counts every alarm.
  Complexity: S

- [ ] P1 — Show "Paused until vacation ends" only on alarms vacation moved
  Why: the label appears on one-time alarms that will ring, and on any alarm when vacation is off but old dates remain.
  Evidence: `ui/alarmlist/AlarmListViewModel.kt:190-195`, `ui/alarmlist/AlarmListScreen.kt:666-671`, `:778-783`, `domain/VacationAlarmPolicy.kt:30`.
  Touches: those files.
  Acceptance: unit tests for recurring or one-time crossed with vacation on or off. Only recurring with vacation on and an occurrence skipped shows the label.
  Complexity: S

- [ ] P1 — Start new installs without a live 6:00 AM alarm
  Why: first launch arms a weekday 6:00 AM alarm and never mentions it. Someone who only looks around in the evening gets woken.
  Evidence: `AlarmClockApp.kt:370-398`. No `onboarding_*` string or README line says so.
  Touches: `AlarmClockApp.kt`, `ui/onboarding/OnboardingScreen.kt`.
  Acceptance: the seeded alarm is switched off, and the last onboarding step offers to turn it on with the time shown. Existing installs don't change.
  Complexity: S

- [ ] P1 — Name each failing readiness check, and check the three that are missing
  Why: Settings shows "7 of 9 ready" without saying which two. Do Not Disturb muting alarms, the most serious cause, is one missing point. A blocked Alarms channel is never checked, notifications turned off before Android 13 count as fine, and the daily health check ignores full-screen access.
  Evidence: `ui/settings/SettingsReadinessSections.kt:463-491`, `ui/settings/SettingsViewModel.kt:1325-1385`, `worker/AlarmHealthWorker.kt`. README says this screen explains which switches matter.
  Touches: those files. Build the list once and derive the count from it.
  Acceptance: a test per failing input gives a named row with its own fix button, Do Not Disturb first. The worker warns on a blocked channel and on missing full-screen access.
  Complexity: M

- [ ] P1 — Write YouTube engine updates where the engine is read from
  Why: the checksum-verified fallback saves the new engine to a folder the library never opens, then reports success. The bundled engine is from November 2025, so when YouTube breaks it the fallback changes nothing.
  Evidence: `app/src/play/java/com/sysadmindoc/alarmclock/service/PlayYouTubeAudioDownloader.kt:164`, `:263` use `getDir`, the library uses `noBackupFilesDir` (https://github.com/yausername/youtubedl-android/blob/d725d5c/library/src/main/java/com/yausername/youtubedl_android/YoutubeDL.kt). The "below minimum safe version" warning in `data/support/SupportDiagnosticsFormatter.kt:446` can't fire: a blank version is skipped and "yt-dlp 2026..." sorts above the digits it's compared with.
  Touches: those files, `service/YouTubeAudioDownloader.kt:77`. Build the path from the library's own constants, try the verified download first, store digits only.
  Acceptance: a JVM test with a fake release server finds the new bytes in the library's path, and fails on today's code. Version tests cover blank, "yt-dlp 2026.12.12" and "2025.11.12".
  Complexity: M

- [ ] P1 — Get CI past dependency verification and keep it there
  Why: no CI run has reached lint, R8 or the unit suites on `main`. Checksums were written from a warm Windows cache, so a clean Linux runner misses files.
  Evidence: run 51222213722 (2026-12-22): `guava-parent-33.4.0-jre.pom`, `junit-bom-5.10.2.module`, `junit-bom-5.11.0-M2.module`, `kotlinx-coroutines-bom-1.8.0.pom`. `gradle/verification-metadata.xml:4456` has only the Windows `aapt2` jar.
  Touches: `gradle/verification-metadata.xml`, `scripts/update-dependency-integrity.ps1` (run the exact CI tasks and resolve the Linux `aapt2`), `.github/workflows/ci.yml` (60 minute limit, upload lint and test reports on failure), `scripts/osv_gradle_audit.py:153` (full path to `gradlew.bat`, it fails with WinError 2 without `--from-lockfiles`).
  Acceptance: generated once on Linux with an empty Gradle home, every added hash reviewed against its repository, and a CI run on `main` is green to the last step.
  Complexity: M

### P2

- [ ] P2 — Apply restored settings to the alarms already on the phone
  Why: a restore changes vacation, pause, holiday and low-battery settings but nothing recalculates until the next event or restart.
  Evidence: `ui/settings/SettingsViewModel.kt:1117-1160`. Needs the P0 time-zone and skip items first, since a forced pass has those bugs.
  Touches: `ui/settings/SettingsViewModel.kt`.
  Acceptance: a test appends a backup with a vacation covering tomorrow. An existing repeating alarm moves past it, and the low-battery check is armed.
  Complexity: S

- [ ] P2 — Skip the next alarm from the tile without a broadcast
  Why: from Android 17 QPR2 a broadcast an app sends itself doesn't keep it running and can be delayed or lost. Tap Skip, close the shade, and the alarm might still ring.
  Evidence: `service/SkipNextAlarmTileService.kt:63-73`, https://developer.android.com/about/versions/17/qpr2/release-notes. Effect in this app Likely.
  Touches: `service/SkipNextAlarmTileService.kt`, `receiver/SkipNextReceiver.kt` (one shared function that both call).
  Acceptance: a test skips through the tile's path with no broadcast and the tile shows the new time once, without the 600 ms wait.
  Complexity: S

- [ ] P2 — Cap unanswered auto-snoozes
  Why: with auto-snooze on and snoozes unlimited, an alarm in an empty home repeats until the battery dies.
  Evidence: `domain/SnoozeCapPolicy.kt:62-84`, `0 = unlimited` in `data/model/Alarm.kt:38`.
  Touches: `domain/SnoozeCapPolicy.kt`, `service/AlarmRuntimeState.kt`.
  Acceptance: after 5 rounds in a row with no touch the alarm ends as missed. A manual snooze resets the count.
  Complexity: S

- [ ] P2 — End the wake check's screen when its time is up, and log each prompt once
  Why: the prompt keeps the screen on after its deadline, and one prompt can log two "opened" incidents.
  Evidence: `ui/alarmfiring/WakeConfirmActivity.kt:177`, `:218`, `:~264`. Comments on notification grouping at `receiver/WakeConfirmReceiver.kt:387` and `service/AlarmFullScreenFallback.kt:56` are also wrong.
  Touches: those files.
  Acceptance: a virtual-time test sees the activity finish at the deadline. Recreating it adds no second incident.
  Complexity: S

- [ ] P2 — Publish widget previews again after a reboot
  Why: Android 15 keeps generated previews in memory only, but a saved stamp blocks publishing them again. The stamp also travels in backups to a new phone.
  Evidence: `widget/WidgetUpdater.kt:54-85`, `app/src/main/res/xml/data_extraction_rules.xml`, `backup_rules.xml`.
  Touches: `widget/WidgetUpdater.kt` (ask `generatedPreviewCategories` instead of the stamp), both rule files.
  Acceptance: with a matching stamp and no published preview, the updater publishes. On an API 36 emulator the preview is back after a reboot.
  Complexity: S

- [ ] P2 — Let Tasker and MacroDroid receive the app's broadcasts
  Why: alarm events and the "Broadcast" dismiss action are sent only to this app itself, though the README and the editor promise automation apps. The action still reports success.
  Evidence: `service/DismissActionExecutor.kt:197`, `service/AlarmBroadcastContract.kt:34`, README lines 67 and 175. `DismissActionExecutorTest` pins the wrong package, so that test is itself wrong. BlackyHawky 2.40 made its alarm start and end broadcasts public for the same apps (https://github.com/BlackyHawky/Clock/releases/tag/2.40).
  Touches: both files, a "Send alarm events to" app setting, README. Keep the broadcast explicit: an open one would show alarm names to every app.
  Acceptance: the executor accepts `package/ACTION` and targets that package. A receiver in a test package gets fired, snoozed and dismissed events.
  Complexity: M

- [ ] P2 — Show whether Home Assistant accepted the last call, and let a service name its target
  Why: failed calls leave no trace, and "domain.service" sends an empty body, so `light.turn_on` does nothing.
  Evidence: `integration/homeassistant/HomeAssistantClient.kt:100-153`, `:228-267`, hint at `res/values/strings.xml:2668`. https://contributors.home-assistant.io/core/internals/rest-api/
  Touches: `integration/homeassistant/HomeAssistantClient.kt`, `ui/settings/SettingsIntegrationSections.kt`.
  Acceptance: `light.turn_on light.bedroom` posts that entity ID. A call that can't connect is tried twice more within 10 seconds. Settings shows the last call's time and result, and Test checks that each named service exists.
  Complexity: M

- [ ] P2 — Play the alarm quietly during a phone call instead of muting it
  Why: on a call the sound drops to zero and only the vibration and the screen are left, so someone who dozes off on the phone can sleep through it.
  Evidence: `service/AlarmPlaybackPlayer.kt:30`, `service/AlarmService.kt:181-184`, `:3235-3253`. A BlackyHawky user misses alarms this way (https://github.com/BlackyHawky/Clock/issues/832), pathwake plays at 1/8 volume (https://github.com/EmilMelgaard/pathwake/pull/8).
  Touches: `service/AlarmPlaybackPlayer.kt` and its tests. Internet calls already keep full volume and stay that way.
  Acceptance: a unit test finds 1/8 of the current level during a call and the full level after it. On an emulator, `adb emu gsm call` during a ring lowers the player and hanging up restores it.
  Complexity: S

- [ ] P2 — Give the YouTube engine the phone's certificate list
  Why: the engine's bundled Python carries its own September 2025 root list, from before certifi dropped the emSign root over stolen keys. Updating the engine doesn't replace that list.
  Evidence: https://github.com/advisories/GHSA-6q48-6c7w-9gw2 (2026-10-20). That the bundled list predates the fix is Likely, from the library's September 2025 build. The app only asks the engine for a stream address, which limits the harm.
  Touches: `app/src/play/java/com/sysadmindoc/alarmclock/service/PlayYouTubeDownloadInitializer.kt` (after each `init`, rewrite the list from Android's system store through a temporary file).
  Acceptance: first confirm the bundled list holds an emSign root, and close the item if it doesn't. A unit test writes and parses the list. On an emulator the file has no emSign entry after start and one preview still resolves.
  Complexity: M

- [ ] P2 — Keep buttons reachable on the wake check, timer finished and welcome screens
  Why: none of them scroll, so a large font, landscape or a cover screen can push the buttons off. An unanswered wake check rings again.
  Evidence: no `verticalScroll` in `ui/alarmfiring/WakeConfirmActivity.kt`, `ui/timer/TimerFinishedActivity.kt`, `ui/onboarding/OnboardingScreen.kt`, `ui/onboarding/OnboardingTestAlarm.kt`. Clipping Needs live validation.
  Touches: those files.
  Acceptance: layout tests at 200% font on 360x360 dp find every button on screen and at least 56 dp tall.
  Complexity: S

- [ ] P2 — Fix challenges that clip or can't be told apart on a 360 dp phone
  Why: Stroop needs 318 dp and gets 268, so the fourth color is a sliver. The chess board overflows and its squares barely differ. Spot the difference can show the same blue twice.
  Evidence: `ui/alarmfiring/challenges/PuzzleChallengeViews.kt:376-388` (four 72 dp pads), `:180-257`, `BoardWordChallengeViews.kt:406-413` (`AccentBlue` and the theme's primary), `:572-604` (31 dp squares), `ChallengeGenerator.kt:599-610`.
  Touches: those files.
  Acceptance: layout tests at 360 and 320 dp find every choice fully visible. A generator test finds the changed tile's color different in 1,000 puzzles. Chess squares contrast at least 1.5:1 and show coordinates.
  Complexity: M

- [ ] P2 — Use readable text on bright challenge colors
  Why: "Submit guess" is 1.94:1, Wordle letters are 1.62:1 on green and 1.43:1 on yellow. WCAG AA asks for 4.5:1.
  Evidence: `ui/alarmfiring/challenges/BoardWordChallengeViews.kt:326-364`, `:393`, `MathChallengeViews.kt:~569`, ratios computed from `ui/theme/Color.kt`. `ui/theme/AccentContrast.kt:28` already picks a readable color.
  Touches: those files.
  Acceptance: a unit test computes each pair from the theme constants and finds at least 4.5:1 for text and 3:1 for maze walls and the off switch.
  Complexity: S

- [ ] P2 — Mark section titles as headings
  Why: there are no headings anywhere in the app, so a screen reader user has to step through every row of Settings and the editor.
  Evidence: zero `heading()` calls under `ui/`. `ui/components/AppComponents.kt:217`, `:440` cover most screens.
  Touches: `ui/components/AppComponents.kt`.
  Acceptance: a semantics test finds a heading per settings section. TalkBack heading navigation works on a phone.
  Complexity: S

- [ ] P2 — Open app settings when a permission has been denied twice
  Why: after two denials the welcome screen's and calendar toggle's buttons do nothing.
  Evidence: `ui/onboarding/OnboardingScreen.kt:316`, `:413`. `ui/permissions/PermissionRequestButton.kt:43-72` already handles it.
  Touches: `ui/onboarding/OnboardingScreen.kt`, `ui/settings/SettingsScreen.kt` (calendar toggle), `PermissionHelper.kt`.
  Acceptance: deny twice on an emulator, tap again, and app settings open.
  Complexity: S

- [ ] P2 — Make challenges solvable without sight, and offer the bypass when a screen reader is on
  Why: Memory, Emoji memory, Simon and Maze say nothing useful to TalkBack, wrong answers aren't announced, and the bypass is off and hidden in Settings.
  Evidence: `ui/alarmfiring/challenges/MemoryChallengeViews.kt:204-227`, `:280-290`, `:386-413`, `PuzzleChallengeViews.kt:133-152`, `ChallengePrimitives.kt:134-150` (no live region), `data/preferences/PreferencesManager.kt:207`.
  Touches: those files, `ui/alarmfiring/AlarmFiringViewModel.kt:562-577`, the challenge picker.
  Acceptance: in order: a live region on `ChallengeNotice`, the bypass shown whenever touch exploration is on, a "Works with TalkBack" note in the picker, labels on Memory, Emoji and Simon. Semantics tests for each, then one TalkBack pass.
  Complexity: M

- [ ] P2 — Add Xiaomi's lock-screen permission and Motorola's cover-display list to the phone-maker steps
  Why: on HyperOS a ClockYou user hears the alarm but gets no ringing screen, and the switches suggested there ("Show on Lock screen", pop-ups from the background) aren't in this app's Xiaomi steps. Motorola flip phones hide the cover display from an app until it's allowed, and Motorola has no entry at all.
  Evidence: `util/ManufacturerCompat.kt:112-222`, https://github.com/you-apps/ClockYou/issues/617, https://github.com/BlackyHawky/Clock/pull/837 (`com.motorola.intent.action.MANAGE_APP_CLI_ACCESSES`), https://dontkillmyapp.com/motorola, https://dontkillmyapp.com/tecno. Menu names Need live validation.
  Touches: `util/ManufacturerCompat.kt`, `res/values*/strings.xml`. Add a Tecno, Infinix and Itel entry in the same pass. Their app freezer spares package names containing "alarm" or "clock" (https://github.com/urbandroid-team/dont-kill-my-app/issues/3800), so never rename the application ID.
  Acceptance: `ManufacturerCompatTest` covers each new maker, and the Motorola button shows only when that screen exists on the phone.
  Complexity: S

- [ ] P2 — Give "An alarm didn't ring?" its own page
  Why: the missed-alarm notification does nothing when tapped, diagnostics show a raw reason code, and there's no link to the issue tracker or an issue template. The support bundle leaves out pause, vacation, Do Not Disturb and alarm volume, the usual causes.
  Evidence: `service/AlarmService.kt:3044-3071`, `ui/settings/SettingsReadinessSections.kt:262-279`, `data/support/SupportExportManager.kt`, no `.github/ISSUE_TEMPLATE`.
  Touches: those files, a new settings page, `.github/ISSUE_TEMPLATE/`.
  Acceptance: tapping the notification opens the page with the last outcome in plain words, "Share bundle" and "Open an issue". A bundle test finds the new on/off fields and no keys, addresses or phone numbers.
  Complexity: M

- [ ] P2 — Update the privacy policy and README facts
  Why: the policy is dated 2026-11-15. Neither it nor the README mentions Home Assistant or `ACCESS_LOCAL_NETWORK`, and the policy leaves out the Play build's audio engine download from GitHub. README says SDK 36 and thirty challenge types (the picker lists 28), and the What's New link points at a README section that doesn't exist.
  Evidence: `PRIVACY_POLICY.html`, `README.md:61`, `:78`, `:101`, `app/src/play/java/com/sysadmindoc/alarmclock/service/PlayYouTubeAudioDownloader.kt:501-506`, `MainActivity.kt:97`.
  Touches: `PRIVACY_POLICY.html`, `README.md`, `MainActivity.kt`.
  Acceptance: every host in `di/NetworkModule.kt`, `integration/` and the Play downloader appears in the policy. README matches `app/build.gradle.kts` and the picker, and the link opens a real section.
  Complexity: S

- [ ] P2 — Add "+1 minute" and Pause to a running timer's notification
  Why: a running timer's notification has no buttons, and with two timers both ask to be the phone's Live Update, so they swap places.
  Evidence: `ui/timer/TimerNotifications.kt:176`, `:262`, the only buttons are Restart at `:343` and `:354`. https://github.com/FossifyOrg/Clock/issues/321 (8 reactions), https://github.com/you-apps/ClockYou/issues/670.
  Touches: `ui/timer/TimerNotifications.kt`, `ui/timer/TimerPersistence.kt` and the timer receiver.
  Acceptance: tests tap each button and find the stored end time and the system alarm moved together. With two timers only the one ending first asks for promotion.
  Complexity: S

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
  Why: the remaining blockers have their own items: the local-network permission, the morning announcement and the test libraries.
  Evidence: https://developer.android.com/about/versions/17/behavior-changes-17, `app/build.gradle.kts:25`, `wear/build.gradle.kts:19`.
  Touches: both build files, `app/src/main/AndroidManifest.xml`, `ui/settings/SettingsIntegrationSections.kt` (ask for local-network access when a LAN feature is turned on).
  Acceptance: those three items and the Android 17 checks above are done. On an API 37 emulator an alarm rings, sleep sounds keep playing in the background, and turning on a LAN webhook asks once.
  Complexity: M

- [ ] P2 — Limit snoozing by the clock
  Why: the only cap is a count, and each snooze can be hours. Sleep as Android has a maximum total snooze time and can refuse snoozing past the alarm time.
  Evidence: `domain/SnoozeCapPolicy.kt`, https://github.com/urbandroid-team/sleep-docs/blob/HEAD/hugo/content/alarms/snooze.md. In more than 3 million logged nights, 55.6% ended with a snooze (https://pubmed.ncbi.nlm.nih.gov/40389592/).
  Touches: `data/model/Alarm.kt` and its migration, `domain/SnoozeCapPolicy.kt`, `ui/alarmedit/AlarmEditDismissSections.kt`, the snooze choices, backup and share fields.
  Acceptance: "No snoozing after 7:30" trims the last snooze and hides choices that overshoot. Policy tests cover midnight, progressive snooze, "Snooze until" and auto-snooze.
  Complexity: M

- [ ] P2 — Vibrate or flash first, start the sound later
  Why: only the opposite exists (a delay on the vibration). It helps people who share a bed and hard of hearing people with the phone under the pillow.
  Evidence: `service/AlarmHapticController.kt:37-40`, `service/AlarmService.kt:802`. Sleep as Android's Delayed Sound runs 30 seconds to 24 minutes (https://github.com/urbandroid-team/sleep-docs/blob/HEAD/hugo/content/alarms/alarm_settings.md). Asked for at https://android.stackexchange.com/questions/256501.
  Touches: `data/model/Alarm.kt` and its migration, `service/AlarmService.kt`, `ui/alarmedit/AlarmEditSoundSections.kt`, backup and share fields.
  Acceptance: virtual-time tests: sound starts after the delay, snooze and dismiss cancel it, the backup sound counts from the delay's end, and sound starts at once when vibration can't run.
  Complexity: M

- [ ] P2 — Change only the next ring
  Why: moving tomorrow's 7:00 to 6:15 means editing every day and changing it back. The widget's plus and minus 10 minutes is the only one-off move.
  Evidence: `widget/NextAlarmWidget.kt:160-186`. Sleep as Android's Next Alarm Date "automatically reverts afterward" (same settings page as above).
  Touches: `ui/alarmlist/`, `domain/AlarmScheduler.kt` (`scheduleAt`). Needs the P0 skip item, since a later one-off time is lost the same way.
  Acceptance: the card reads "Once at 6:15, then 7:00", with Undo. It survives a reboot and a zone change, rings once, then returns to 7:00. The cancellation lock applies.
  Complexity: M

- [ ] P2 — Add an exit from place-bound challenges that costs effort
  Why: barcode, NFC, photo and Wi-Fi challenges can't be finished away from home. The bypass is global and off by default.
  Evidence: `ui/alarmfiring/AlarmFiringViewModel.kt:562-578`, `:970`, `:1030`. Sleep as Android skips the code when the phone is 2.5 to 5 km from home (https://github.com/urbandroid-team/sleep-docs/blob/HEAD/hugo/content/alarms/captcha.md).
  Touches: `ui/alarmfiring/AlarmFiringViewModel.kt`, the four challenge views, a per-alarm off switch, Stats.
  Acceptance: "I can't get to it" swaps in a typed sentence, one more each time it's used that month, and keeps the chain's position. No location is read. Tests cover each type and the monthly reset.
  Complexity: M

- [ ] P2 — Let the wake check's answer time and rounds be set
  Why: both are fixed at 60 seconds and 3 rounds. Sleep as Android lets people set the number of rounds.
  Evidence: `worker/WakeConfirmWorker.kt:72-75`, the captcha page above.
  Touches: `data/model/Alarm.kt` and its migration, `worker/WakeConfirmWorker.kt`, `receiver/WakeConfirmReceiver.kt`, `ui/alarmedit/AlarmEditDismissSections.kt`.
  Acceptance: 30 seconds to 5 minutes and 1 to 10 rounds, defaults unchanged. Tests cover the last round and a reboot between rounds.
  Complexity: M

- [ ] P2 — Repeat every N days and in custom on/off cycles
  Why: five fixed rotations exist, but not every other day or 2 on, 2 off. Asked for at https://softwarerecs.stackexchange.com/questions/82900 and https://github.com/BlackyHawky/Clock/issues/791.
  Evidence: `data/model/ShiftPattern.kt`, `domain/NextAlarmCalculator.kt`.
  Touches: those files, `ui/alarmedit/AlarmEditScheduleSections.kt`. The existing column can hold a custom pattern, so no migration.
  Acceptance: calculator tests for every 2 days and 2-2-3 across a clock change, year end, vacation and a holiday skip. An older app importing the backup drops the pattern without failing.
  Complexity: M

### P3

- [ ] P3 — Fix wording that's wrong or built in code
  Why: buttons-only mode still says "swipe", "up to 1 more times" and "1 minutes" have no plurals, emoji memory says 8 pairs when it's 4 to 10, and a few labels skip translation.
  Evidence: `ui/alarmfiring/AlarmFiringScreen.kt:319-331`, `res/values/strings.xml:141-144`, `:264`, `:300`, `:1949`, `:2544`, `ui/alarmfiring/challenges/PuzzleChallengeViews.kt:447`, `:557`, `ui/bedtime/BedtimeScreen.kt:514`, `ui/stats/StatsScreen.kt:1518`.
  Touches: those files and the Japanese strings.
  Acceptance: a test per control mode finds no "swipe" in buttons-only mode. The placeholder and localized-screen checks pass.
  Complexity: S

- [ ] P3 — Follow the phone's time, distance and language settings everywhere
  Why: AM and PM always come after the time, which is wrong in Japanese. History titles and one tip are always 24-hour. Distances are in meters for everyone. The voice challenge listens in the phone's language for an English phrase.
  Evidence: `ui/alarmfiring/AlarmFiringScreen.kt:293-295`, `ui/nightclock/NightClockActivity.kt:129`, `ui/alarmlist/AlarmListScreen.kt:702`, `:797`, `ui/alarmlist/AlarmListViewModel.kt:232`, `res/values/strings.xml:162`, `:409`, `:542`, `:2242`, `:3108-3109`, `ui/alarmfiring/challenges/MathChallengeViews.kt:295`.
  Touches: those files. `AlarmTimeFormatter` already does times correctly.
  Acceptance: tests in en-US, en-GB and ja-JP for the ringing screen, night clock, history and location text. The recognizer asks for en-US while the phrases are English.
  Complexity: S

- [ ] P3 — Put the ringing notification back when it's swiped away
  Why: since Android 14 an ongoing notification can be swiped away on an unlocked phone. The alarm keeps ringing with nothing in the shade, and the way back is to open the app.
  Evidence: `service/AlarmService.kt:1130` sets ongoing, and nothing in the app calls `setDeleteIntent`. https://developer.android.com/about/versions/14/behavior-changes-all, https://github.com/Purgator/Upupup/issues/6.
  Touches: `service/AlarmService.kt`, `ui/timer/TimerAlarmService.kt`.
  Acceptance: a test fires the delete intent during a ring and finds the notification posted again, silently. After dismissal it does nothing.
  Complexity: S

- [ ] P3 — Mirror chevrons and pin the puzzle grids in right-to-left languages
  Why: Arabic and Hebrew phones mirror the layout already, but nine chevrons still point right and "Right-hand grid" ends up on the left.
  Evidence: `ui/alarmedit/AlarmEditSupport.kt:455`, `:558`, `ui/alarmlist/AlarmListScreen.kt:1060`, `:2044`, `ui/settings/SettingsScreen.kt:1346`, `:1658`, `:1798`, `ui/alarmfiring/challenges/BoardWordChallengeViews.kt:427-448`.
  Touches: those files, `ui/settings/SettingsReadinessSections.kt:542`, `TemplatePickerSheet.kt:176`.
  Acceptance: a right-to-left layout test finds the chevrons mirrored and the changed grid on the right.
  Complexity: S

- [ ] P3 — Enlarge the snooze buttons and keep the timer's Start on screen
  Why: quick snooze buttons are 44 dp and pressed half asleep. Start sits below the fold once a timer is running.
  Evidence: `ui/alarmfiring/AlarmFiringScreen.kt:1901`, `ui/timer/TimerScreen.kt:155-215`, `:437-447`, `assets/screenshots/timer.png`.
  Touches: those files.
  Acceptance: snooze buttons are at least 56 dp. A layout test at 360x740 dp with one timer running finds Start without scrolling.
  Complexity: S

- [ ] P3 — Add "Check now" to the update setting
  Why: updates come only from GitHub, the check is off by default, and nothing mentions it. That's how people stay on an old build.
  Evidence: `data/preferences/PreferencesManager.kt:222`, no matching string in `res/values/strings.xml`.
  Touches: `ui/settings/SettingsScreen.kt`, `worker/`, `ui/onboarding/OnboardingScreen.kt`.
  Acceptance: "Check now" shows the result and the time of the last check. The end of onboarding offers the switch, still off by default.
  Complexity: S

- [ ] P3 — Add a low-pitched buzzer tone, and drop the chime's grogginess claim
  Why: a 520 Hz square wave woke 92% of hard of hearing adults at 75 dBA against 56% for a high-pitched alarm. The chime is described as "designed to reduce morning grogginess", which a review of twelve studies doesn't support.
  Evidence: https://pubmed.ncbi.nlm.nih.gov/19125029/, https://pubmed.ncbi.nlm.nih.gov/33118526/, `res/values/strings.xml:2650`. Those studies used proper speakers, so on a phone it Needs live validation.
  Touches: `res/raw/`, `service/AlarmToneFallback.kt`, `ui/ringtone/RingtonePickerSheet.kt`, `res/values*/strings.xml`.
  Acceptance: "Low tone" is in the picker with no effectiveness claim, survives backup and share, and its spectrum peaks at 520 Hz. The chime reads "Built-in gentle rising chime".
  Complexity: S

- [ ] P3 — Let every screen follow the accent and Reduce motion settings
  Why: the ringing screen and night clock ignore the accent. The wake check, morning briefing and timer screens ignore both, and menus and dialogs fall back to Material's purple-gray.
  Evidence: `MainActivity.kt:60-64`, `ui/alarmfiring/AlarmFiringActivity.kt:373`, `ui/nightclock/NightClockActivity.kt:91`, no `surfaceContainer` or `inverse` roles in `ui/theme/Theme.kt`.
  Touches: `ui/theme/Theme.kt`, every activity, `ui/navigation/AppNavigation.kt`, `ui/components/AppComponents.kt:282`.
  Acceptance: one wrapper reads both settings and every activity uses it. A theme test finds all surface roles set, and transitions are off when Reduce motion is on.
  Complexity: M

- [ ] P3 — Replace the remaining confirm dialogs with Undo
  Why: alarm delete, bulk delete and timer stop already act and offer Undo. Six other actions still ask first.
  Evidence: `ui/alarmedit/AlarmEditScreen.kt:442`, `ui/settings/SettingsReadinessSections.kt:296`, `ui/settings/SettingsScreen.kt:985`, `ui/settings/SettingsIntegrationSections.kt:689`, `ui/stats/StatsScreen.kt:505`, `ui/worldclock/WorldClockScreen.kt:195`.
  Touches: those files.
  Acceptance: each acts at once and Undo restores the data exactly, with a test for each.
  Complexity: M

- [ ] P3 — Find a setting or an alarm by typing
  Why: Settings has about 57 rows over 6 panes and no search. The alarm list's search skips times and profiles, forgets the query on rotation, and hides itself at three alarms while still filtering.
  Evidence: `ui/settings/SettingsScreen.kt`, `ui/alarmlist/AlarmListScreen.kt:183`, `:344-357`, `:448`.
  Touches: those files, one list of settings labels and panes.
  Acceptance: a test finds every settings label in the index. "6:30" finds a 6:30 alarm, the query survives rotation, and the field stays while a query is set.
  Complexity: M

- [ ] P3 — Pick a different saved barcode, photo or tag each morning
  Why: a fixed target can be copied and kept by the bed.
  Evidence: `data/references/SavedReferences.kt:48` already holds up to 200, each alarm uses one.
  Touches: `ui/alarmfiring/AlarmFiringViewModel.kt`, `ui/alarmedit/AlarmEditDismissSections.kt`.
  Acceptance: "Surprise me" picks one of two or more saved targets when the alarm rings, never yesterday's, and shows its name. A deleted target falls back to the alarm's own.
  Complexity: M

- [ ] P3 — Add a world clock widget
  Why: the app keeps world clocks, but the only widget is the next alarm.
  Evidence: `widget/` holds only `NextAlarmWidget`, `ui/worldclock/WorldClockViewModel.kt`. https://github.com/FossifyOrg/Clock/issues/39 (9 reactions), https://github.com/BlackyHawky/Clock/issues/372 (6 reactions, 23 comments).
  Touches: `widget/`, `app/src/main/AndroidManifest.xml`, `res/xml/`, `ui/worldclock/`.
  Acceptance: the widget shows up to four saved cities, follows the 12 or 24-hour setting, and keeps time without waking the app. A test covers a city whose date differs from the phone's.
  Complexity: M

- [ ] P3 — Say the alarm's name while it rings
  Why: speech runs only after dismissal and timers never speak. Alarmy charges for reading the label aloud.
  Evidence: `service/MorningAnnouncement.kt`. Usefulness Needs live validation.
  Touches: `service/AlarmService.kt`, `service/MorningAnnouncement.kt`, `ui/timer/TimerAlarmService.kt`, the editor.
  Acceptance: off by default, on-device voice, once a minute with the tone lowered. Silent when the label is blank or hidden on the lock screen.
  Complexity: M
