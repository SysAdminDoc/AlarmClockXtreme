# Research — AlarmClockXtreme

Date: 2026-12-22 — replaces all prior research.

Confidence labels: **Verified** (read in the source or the cited page), **Likely** (strong evidence, not proven in this app), **Assumption**, **Needs live validation** (owed a run on an emulator or a phone). Nothing was run on a device for this pass. Code paths are under `app/src/main/java/com/sysadmindoc/alarmclock/` unless they start with a repo folder.

## Executive Summary

AlarmClockXtreme already gives away most of what paid alarm apps charge for, and I found no open-source rival with the same mix of challenges, light control and wake checks (Likely). The weak spot is the part people trust most: a few paths where an alarm rings at the wrong time, rings after it was switched off, or doesn't ring at all, without telling anyone. Most of them come from one design choice. A skipped, snoozed or moved alarm is stored only as a different next time, so a later recalculation can't tell why the time was different. Fix those first. After that, the best return is in honest status messages, screen reader support and a handful of small features people have asked rivals for.

Top opportunities, in order:

1. Recalculate correctly after a time-zone change. A 7:00 AM alarm rings at 4:00 AM after flying from New York to Los Angeles (Verified in code).
2. Remember a skipped day, and stop smart wake from ringing an alarm that was switched off or moved (Verified in code).
3. Close the ways a ring can be silent: the last-resort screen has no sound, an ended radio stream has no backup, and a start in the first minute after boot can be refused (code Verified, behavior Needs live validation).
4. Give the "swipe" control mode a way to dismiss when "Hold to dismiss" is also on (Verified in code).
5. Save vacation dates as local days, and skip only nationwide holidays (Verified).
6. Ring late or say so when an alarm came due while the phone was off, and bring back a ring that a restart cut short (gap Verified).
7. Protect people's data: backups that can't be reopened, restores that wipe integrations, and shared links that carry a contact's phone number (Verified in code).
8. Make the ringing screen, wake check and challenges usable with TalkBack and at large font sizes (Verified in code, clipping Needs live validation).
9. Get CI green for the first time, then finish the Kotlin, test library and targetSdk 37 steps (Verified).
10. Add the most supported features: a clock limit on snoozing, vibration before sound, and a one-time change to the next ring (absence Verified).

## Product Map

**Core workflows**
- Set an alarm (one-time, dated, weekly, every few weeks, monthly, shift rotation, solar offset), then trust that it rings.
- Wake up: ring, optional challenge chain, snooze rules, wake check, and an emergency contact if nobody answers.
- Adjust without deleting: skip next, pause, vacation, holiday and calendar skips.
- Wind down: bedtime reminder, sleep sounds, breathing, night clock, sleep summaries.
- Quick timing: timers, stopwatch, world clocks.

**Personas:** heavy sleepers, shift workers, people who share a bed, deaf and hard of hearing people, and people who left another app over ads or trials.

**Platforms and distribution:** Android 8.0 and later (`minSdk` 26, `targetSdk` 36), phones, tablets and foldables, English and Japanese. Two phone builds with one alarm engine. Signed APKs on GitHub Releases. v1.17.0 (2026-12-06) is current.

**Integrations and data flows:** everything is stored on the phone. Outbound calls happen only for features someone turns on: Open-Meteo, Nager.Date, the US National Weather Service, Windy, RSS, internet radio, Spotify, webhooks, Philips Hue, IKEA DIRIGERA, Home Assistant, Google Routes, YouTube audio in one build, and an update check on GitHub that's off by default. Backups are files the user saves, encrypted or not. Inbound: Android's set-alarm intents, `acx://alarm` links and QR codes.

## Competitive Landscape

GitHub figures were read on 2026-12-22.

- **BlackyHawky/Clock** (1,267 stars, 2.41). Does well: fixes maker-specific problems from users' logs, and made its alarm broadcasts public in 2.40. Learn: use Android's alarm-clock call for anything that rings, and add Motorola's cover-display permission. Avoid: leaving an old scheduling call behind that overrides the new one, which cost them a test round in #774.
- **Fossify Clock** (747 stars, 1.6.0 from January 2026, 107 open). Does well: simple and trusted. Learn: add time to a running timer (#321) and put world clocks in a widget (#39). Avoid: a timer that's silent in vibrate mode (#253, 16 reactions).
- **ClockYou** (722 stars, v13.0). Does well: fresh ringing screens and day intervals. Learn: promote only one timer to the status bar (#670). Avoid: ringing again a few seconds after Dismiss (#649, still open).
- **chrono** (1,834 stars). Does well: lets people pick the audio channel. Avoid: going quiet. Its last release was in January 2025 and its late-alarm report has 58 comments (#183).
- **qralarm-android** (364 stars, 2.11.10). Does well: one job, done cleanly. Learn: keep the code-scan path short.
- **WakeNudge** (21 stars, v1.0.170). Moves fastest: every-N-weeks and days-on, days-off repeats. Learn: custom cycles. Avoid: release notes that are commit lists.
- **hass-clock** (15 stars, v0.8.3). Does well: two-way Home Assistant sync. Learn: warm up the network and retry before calling the hub.
- **medTimer** (701 stars, v1.26.11). Not an alarm clock, but it has the same must-fire problem. Learn: a user proved on an OPPO phone that the weaker exact-alarm call runs minutes off (#1798).
- **`alarm` for Flutter** (gdelataillade/alarm). Best public write-up of the boot-time start refusal (#424) and of what to do with an alarm that came due while off (#418).
- **Alarmy.** Does well: missions, and an escape that costs more effort each time it's used. Learn: that escape, and reading the label aloud. Avoid: ads, paid tiers for basics, and an update that lost alarm settings (26.13.2).
- **Sleep as Android.** Does well: total snooze limit, delayed sound, a one-time change to the next alarm, wake-check settings. Learn: all four. Avoid: tracking every other day after the trial.
- **Google Clock 8.5.** Does well: a plain choice between tap and swipe to dismiss, added in January 2026, and a screen that brightens for 15 minutes before the alarm. Learn: say what each control does in a few words.
- **Samsung Clock (One UI 9 and 9.5).** Mostly visual changes. Learn: it made the Dismiss button bigger.
- **Apple AlarmKit.** Gives any iPhone app a real system alarm with snooze. It raises what people expect from third-party alarms.

## Reported Issues

Nine issues are open, and all nine are fixed or built on `main`, waiting for the next release and the reporter (Verified). No pull requests are open. Nothing below needs a new roadmap item except where noted.

- #85, widget stuck on "Loading": background jobs were stripped from release builds. Fixed. CI now checks release builds for this, but no run has got that far yet (roadmap: "Get CI past dependency verification").
- #63, DIRIGERA sunrise worked in the test but not on a schedule: same cause as #85. Fixed.
- #82, Spotify opened paused: fixed, needs the reporter's phone to confirm.
- #79, memory pattern lit all at once: fixed.
- #78, #80, #81, #83, #84: mute while solving a challenge, per-alarm grid sizes, buttons without scrolling, Live Update lead time, silent early dismiss. All built.
- Discussions #45, #46, #51, #52 and #76 are answered or are announcements. #52 asked for Photo Match from the gallery, which has shipped.

What people report to other projects, checked against this code:

| Report elsewhere | Here |
|---|---|
| Alarm minutes late or early on HyperOS and ColorOS (BlackyHawky #774, medTimer #1798) | Exposed when the status-icon switch is off, and for wake-check re-rings. New item |
| Alarm lost in the first minute after boot (alarm #424) | Exposed. New item |
| Alarm due while the phone was off (alarm #418) | Exposed. New item |
| No ringing screen on HyperOS (ClockYou #617) | Guidance is incomplete. New item |
| Alarm missed during a phone call (BlackyHawky #832) | Exposed. New item |
| Ringing notification swiped away (Upupup #6) | Exposed, minor. New item |
| Clock change gaps, stopwatch across restarts, wake locks | Handled, with tests |

## Security, Privacy, and Reliability

**Bugs with paths** (all Verified by reading, each has a roadmap item)
- Wrong time after a zone change: `domain/AlarmScheduler.kt:633-646`.
- Skipped day comes back: `domain/AlarmScheduler.kt:647-654`, `ui/alarmlist/AlarmListViewModel.kt:642-676`.
- Smart wake ignores a switched-off alarm: `domain/AlarmScheduler.kt:1400-1414`, `service/SmartAlarmService.kt`.
- No way to dismiss with swipe plus hold: `ui/alarmfiring/AlarmFiringScreen.kt:209`, `:737-752`.
- Vacation stored in UTC: `ui/settings/SettingsViewModel.kt:912-926`.
- Silent fallback screen: `service/AlarmFullScreenFallback.kt`. Silent end of a stream: `service/AlarmService.kt:1431`.
- Setting text that's wrong about scheduling: `app/src/main/res/values/strings.xml:845` against `domain/AlarmScheduler.kt:1066-1077`.
- Any photo passes when the saved one can't be read: `util/PhotoMatcher.kt:63`.
- Emergency contact still alerted after another alarm takes over: `service/AlarmService.kt:2914-2952`.

**Privacy**
- A shared alarm link carries the contact's phone number, dismiss location, Wi-Fi name and webhook: `data/share/AlarmShareCodec.kt`.
- A backup from someone else can point each dismissal at their webhook, even with integrations declined: `data/backup/BackupManager.kt`.
- `PRIVACY_POLICY.html` leaves out Home Assistant and the audio engine download.

**Dependencies**
- 296 resolved packages checked against OSV and GitHub advisories: none reported (Verified, 2026-12-22).
- The YouTube engine library bundles older parts that lockfile scans can't see. The yt-dlp advisories found don't apply to the options this app passes. Its certificate list is likely older than the emSign removal (Likely).

**Missing guardrails and recovery**
- No record or notice when an alarm came due while the phone was off.
- Backup success is reported without reading the file back.
- Failed Home Assistant calls leave no trace.
- Do Not Disturb muting alarms is one lost point in the readiness score, with no name beside it.
- Sensitive settings are encrypted, the one web view has file access off, and hub connections pin their own trust. No change needed there.

## Architecture Assessment

- **Next-time storage.** `nextTriggerTime` stands for the schedule, a snooze, a skip and a one-time move all at once. Store the reason beside the time. Later items build on it, so do "Remember a skipped occurrence" early.
- **Oversized files.** `service/AlarmService.kt` is 3,267 lines and was touched in 46 of the last 200 commits. `AlarmFiringScreen()` is a 1,282-line function, `SettingsScreen()` 1,051, `BedtimeScreen()` 862, `AlarmListScreen()` 646. Split a piece out when an item touches it, not as a project of its own. Start with the takeover, call and radio paths in the service.
- **Repeated logic.** Skip is written twice (list and notification) and the two can pick different days. Ringing controls are compared with a translated word. Theme and motion settings are read separately by each activity.
- **Test gaps.** 75 main files have no name in any JVM test. The ones that matter: `ui/settings/SettingsViewModel.kt` (1,390 lines), `ui/alarmfiring/WakeConfirmActivity.kt`, `worker/GuardianWorker.kt`, `ui/bedtime/BedtimeScreen.kt`, and all of `data/remote/`. Five instrumented test files exist and nothing runs them on a schedule. Some tests hide bugs: vacation tests run in UTC, and the broadcast test pins the wrong target.
- **Build and CI.** Checksums were recorded on a warm Windows cache, so a clean Linux runner fails before lint. Kotlin 2.4.21 is behind the Android plugin and Gradle versions in use.
- **Observability.** The local incident log, exit reasons and support bundle are good. They lack pause, vacation, Do Not Disturb and alarm volume. No remote reporting, by design.
- **Localization.** Japanese is complete. Time order, distances and the voice challenge still assume US English, and right-to-left layouts have nine fixed chevrons.
- **Upgrades and migration.** The database is at version 30 and backups at version 28. Room 3 would mean rewriting 29 migrations for no visible gain today.
- **Documentation.** README and the privacy policy have drifted from the code. No issue template exists.

Not covered, by owner decision: other distribution channels, watch features, accounts and multi-user use, and a plugin SDK.

## Rejected Ideas

- Room 3 now: 29 migrations to rewrite and WorkManager still brings in Room 2. Look again when 3.1.0 is stable (https://developer.android.com/jetpack/androidx/releases/room3).
- Android Gradle plugin 9.5 now: Kotlin 2.5.0 is tested only up to 9.4.1 (https://kotlinlang.org/docs/gradle-configure-project.html).
- Dropping yt-dlp for NewPipeExtractor alone: waits on an unmerged change (https://github.com/TeamNewPipe/NewPipeExtractor/pull/1568).
- Open broadcasts of every alarm event: any app could read alarm names. Send to one chosen app instead (https://github.com/BlackyHawky/Clock/releases/tag/2.40).
- A longer or shorter default sunrise: the studies are small and disagree (https://pubmed.ncbi.nlm.nih.gov/38534801/, https://pubmed.ncbi.nlm.nih.gov/37679265/).
- Health claims for snoozing, chimes or low tones: too little evidence for healthy adults at home (https://pubmed.ncbi.nlm.nih.gov/33118526/).
- Choosing the audio channel per alarm: wrong choices make silent alarms (https://github.com/BlackyHawky/Clock/issues/832). Quieter sound during calls solves the actual complaint.
- A separate snooze volume and a stopwatch widget: thin demand, one request and four reactions (https://github.com/BlackyHawky/Clock/issues/815, https://github.com/BlackyHawky/Clock/issues/168).
- Moving a wake time a few minutes a day: one person's request (https://news.ycombinator.com/item?id=47747415).
- Blocking the power button: Android doesn't allow it, and bringing the ring back after a restart covers the need (https://alarmy-android.zendesk.com/hc/en-us/articles/4426309959321).
- AI item hunts for challenges: needs a model or a server. Rotating saved targets gets the same benefit (https://alar.my/en).
- Headphones-only playback: a dead or unplugged headset means a missed alarm.
- Sleep-stage, apnea or illness detection: a phone can't support the claim.
- Cloud sync and accounts: conflicts with keeping everything on the phone. Backups and alarm links cover moving devices.
- Icon-only navigation: harder to read half asleep.

## Sources

**Open-source projects**
- https://github.com/BlackyHawky/Clock
- https://github.com/BlackyHawky/Clock/releases/tag/2.40
- https://github.com/BlackyHawky/Clock/releases/tag/2.41
- https://github.com/BlackyHawky/Clock/issues/168
- https://github.com/BlackyHawky/Clock/issues/372
- https://github.com/BlackyHawky/Clock/issues/774
- https://github.com/BlackyHawky/Clock/issues/779
- https://github.com/BlackyHawky/Clock/issues/791
- https://github.com/BlackyHawky/Clock/issues/815
- https://github.com/BlackyHawky/Clock/issues/832
- https://github.com/BlackyHawky/Clock/pull/837
- https://github.com/FossifyOrg/Clock
- https://github.com/FossifyOrg/Clock/issues/39
- https://github.com/FossifyOrg/Clock/issues/253
- https://github.com/FossifyOrg/Clock/issues/321
- https://github.com/you-apps/ClockYou
- https://github.com/you-apps/ClockYou/releases/tag/v13.0
- https://github.com/you-apps/ClockYou/issues/617
- https://github.com/you-apps/ClockYou/issues/649
- https://github.com/you-apps/ClockYou/issues/670
- https://github.com/vicolo-dev/chrono
- https://github.com/vicolo-dev/chrono/issues/183
- https://github.com/sweakpl/qralarm-android
- https://github.com/riyadmondol2006/WakeNudge
- https://github.com/riyadmondol2006/WakeNudge/releases/tag/v1.0.170
- https://github.com/LeeRuMax/hass-clock
- https://github.com/LeeRuMax/hass-clock/releases/tag/v0.8.1
- https://github.com/Futsch1/medTimer
- https://github.com/Futsch1/medTimer/issues/1798
- https://github.com/gdelataillade/alarm/issues/418
- https://github.com/gdelataillade/alarm/issues/424
- https://github.com/EmilMelgaard/pathwake/pull/8
- https://github.com/Purgator/Upupup/issues/6
- https://github.com/yuriykulikov/AlarmClock
- https://github.com/urbandroid-team/dont-kill-my-app/issues/3800

**Commercial apps and press**
- https://alar.my/en
- https://alarmy-android.zendesk.com/hc/en-us/articles/4426309959321
- https://alarmy-android.zendesk.com/hc/en-us/articles/55299912148121
- https://alarmy-android.zendesk.com/hc/en-us/articles/58112457594393
- https://alarmy-android.zendesk.com/hc/en-us/articles/900001614846
- https://www.wakeupbroo.com/blog/is-alarmy-free
- https://github.com/urbandroid-team/sleep-docs/blob/HEAD/hugo/content/alarms/alarm_settings.md
- https://github.com/urbandroid-team/sleep-docs/blob/HEAD/hugo/content/alarms/captcha.md
- https://github.com/urbandroid-team/sleep-docs/blob/HEAD/hugo/content/alarms/snooze.md
- https://github.com/urbandroid-team/sleep-docs/blob/HEAD/hugo/content/getting_started/plan.md
- https://support.google.com/clock/?hl=en
- https://9to5google.com/2026/01/22/google-clock-alarm-swipe-dismiss/
- https://www.sammobile.com/news/one-ui-9-slight-changes-alarms-timer-design/
- https://www.sammyfans.com/2026/11/06/samsung-clock-in-one-ui-9-5-introduces-new-ui-changes/
- https://developer.apple.com/tutorials/data/documentation/alarmkit.json
- https://www.androidauthority.com/google-clock-alternatives-android-alarm-apps-3661128/

**Community**
- https://news.ycombinator.com/item?id=39753474
- https://news.ycombinator.com/item?id=47747415
- https://news.ycombinator.com/item?id=50812142
- https://android.stackexchange.com/questions/256501
- https://android.stackexchange.com/questions/256791
- https://softwarerecs.stackexchange.com/questions/82900
- https://www.reddit.com/r/deaf/comments/1cbzpeg/wake_up_alarms/
- https://www.reddit.com/r/hardofhearing/comments/yxb4pa/what_is_the_best_alarm_for_someone_that_is_hard/

**Studies**
- https://pubmed.ncbi.nlm.nih.gov/19125029/
- https://pubmed.ncbi.nlm.nih.gov/33118526/
- https://pubmed.ncbi.nlm.nih.gov/37679265/
- https://pubmed.ncbi.nlm.nih.gov/38534801/
- https://pubmed.ncbi.nlm.nih.gov/40389592/

**Android platform**
- https://developer.android.com/about/versions/14/behavior-changes-all
- https://developer.android.com/about/versions/15/behavior-changes-15
- https://developer.android.com/about/versions/17/behavior-changes-17
- https://developer.android.com/about/versions/17/behavior-changes-all
- https://developer.android.com/about/versions/17/changes/bg-audio
- https://developer.android.com/about/versions/17/changes/messagequeue
- https://developer.android.com/about/versions/17/qpr2/release-notes
- https://developer.android.com/about/versions/18/features-and-changes
- https://developer.android.com/develop/background-work/services/fgs/service-types
- https://developer.android.com/privacy-and-security/local-network-permission
- https://developer.android.com/reference/android/content/ContentResolver
- https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-17.0.0_r1/core/java/android/content/ContentResolver.java
- https://dontkillmyapp.com/motorola
- https://dontkillmyapp.com/tecno

**Dependencies and services**
- https://developer.android.com/jetpack/androidx/releases/compose-material3
- https://developer.android.com/jetpack/androidx/releases/room3
- https://developer.android.com/jetpack/androidx/releases/test
- https://kotlinlang.org/docs/gradle-configure-project.html
- https://github.com/google/ksp/releases/tag/2.3.16
- https://github.com/TeamNewPipe/NewPipeExtractor/pull/1568
- https://github.com/TeamNewPipe/NewPipeExtractor/releases/tag/v0.27.2
- https://github.com/yausername/youtubedl-android/blob/d725d5c/library/src/main/java/com/yausername/youtubedl_android/YoutubeDL.kt
- https://contributors.home-assistant.io/core/internals/rest-api/
- https://date.nager.at/api/v3/PublicHolidays/2027/US

**Security advisories**
- https://github.com/advisories/GHSA-6q48-6c7w-9gw2
- https://api.github.com/repos/yt-dlp/yt-dlp/security-advisories
- https://openssl-library.org/news/vulnerabilities-3.5/

**This project**
- https://github.com/SysAdminDoc/AlarmClockXtreme/issues
- https://github.com/SysAdminDoc/AlarmClockXtreme/discussions
- https://github.com/SysAdminDoc/AlarmClockXtreme/actions/runs/51222213722

## Open Questions

1. Does the next release wait for the P0 list? Fixes for all nine open issues are already on `main`. Recommend releasing after the seven P0 items: most are small, and each one can make an alarm ring when it shouldn't, stay silent or refuse to stop. If that takes more than a few days, release what's there first.
