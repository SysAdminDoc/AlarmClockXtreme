# Roadmap — Blocked Items

Items moved from ROADMAP.md that require human decisions, external credentials,
physical device/emulator verification, or are gated on another blocked item.
Move back to ROADMAP.md when the blocker is resolved.

Re-checked 2026-12-18 (issue drain): 40 entries, none unblocked by a GitHub report. Every entry now ends with a Recommendation for Matt's call. L-U2 turned out to be done already (the Material You accent), so only its L-U3 half remains. The device entries still need hardware this machine lacks (a Pixel QPR build, Matter lights, a BLE bed shaker, a recorded night of sonar audio) or a platform flag Google hasn't documented.

---

## Requires Human Decision

- [ ] L-A3 — Voice-memo ringtone (in-app 30-second recorder)
  Why: A recorder needs an explicit microphone-consent, interruption, encoding,
  retention, backup, and Direct Boot contract. App-private recordings also need
  a defined recovery path when a backup is restored on another device.
  Blocked on: recording UX, storage/retention policy, backup behavior, and
  pre-unlock playback decision.
  Recommendation: Build it with recordings kept in app storage, carried in the app's own backup file, and copied to device-protected storage so the pre-unlock backup alarm can play them, because that's the pattern Photo Match references already follow. Risk: a microphone permission on an alarm app. If no: users can record elsewhere and pick the file as a custom sound, which works today.
  Complexity: M

- [ ] L-A10 — Pre-alarm low-volume gentle wake
  Why: A separate 30-minute trigger changes the wake-critical schedule and
  needs clear interaction with smart/weather early fire, snooze/dismiss, reboot,
  and the main alarm's volume/vibration/fade settings.
  Blocked on: pre-alarm scheduling, cancellation, audio/haptic, and recurrence
  semantics.
  Recommendation: Build it as part of the main alarm's occurrence, not a second schedule: a quiet 60-second ring 5 to 30 minutes before, no challenge, cancelled when the occurrence is skipped, dismissed early or moved, because one occurrence keeps reboot, skip and smart-wake rules in one place. Risk: a second sound some users won't expect, so it's off by default. If no: the volume fade-in already covers a gentle start.
  Complexity: M

- [ ] L-D4 — Birthday auto-alarm from Contacts
  Why: Contacts birthdays vary by provider and locale, and an automatic alarm
  requires a trigger time, recurrence, duplicate suppression, deleted-contact
  behavior, and a sensitive contacts-permission/privacy surface.
  Blocked on: source-field policy, alarm-time/recurrence decision, and consent
  UX.
  Recommendation: Don't build it, because the calendar auto-alarm already reads Google's Birthdays calendar and a Contacts permission is a big ask for a once-a-year alarm. If yes anyway: read birthdays through CalendarContract, not Contacts, so no new permission is needed.
  Complexity: M

- [ ] L-D7 — Calendar OOO-aware “skip tomorrow?” suggestion
  Why: Calendar availability, out-of-office, all-day events, work calendars,
  and time zones do not have one reliable interpretation. A suggestion also
  needs a defined non-destructive action for recurring alarms.
  Blocked on: calendar status/source policy, matching rules, copy, and skip-one
  occurrence semantics.
  Recommendation: Build it narrowly: the evening before, an all-day event whose title matches a user keyword list (vacation, PTO, OOO by default) posts one notification with the existing Skip next action, because keywords are predictable and skip-next is already non-destructive for repeating alarms. Risk: missed events with other titles, which only means no suggestion. If no: vacation mode covers planned time off.
  Complexity: M

- [ ] L-P7 — Charging-only alarm variant
  Why: “Charging-only” is ambiguous when the device is unplugged at fire time:
  defer until power returns, skip the occurrence, or fire anyway are materially
  different wake guarantees. Each path also needs reboot/Doze and notification
  behavior.
  Blocked on: unplugged-fire policy and wake-critical scheduling decision.
  Recommendation: When the phone isn't charging at ring time, skip that occurrence and post a quiet "skipped, the phone wasn't charging" notification, because deferring rings at an unpredictable time and ringing anyway makes the option pointless. Risk: someone relies on it and unplugs by accident, so the editor says what happens. If no: drop the item.
  Complexity: M

- [ ] L-U8 — Roman-numeral / additional analog Night Clock faces
  Why: The current Night Clock is a digital bedside surface. Adding analog
  faces requires a selected face set, low-light/burn-in behavior, 12/24-hour
  treatment, exit affordance, and a persisted preference.
  Blocked on: visual direction and Night Clock preference/interaction decision.
  Recommendation: Add one analog face (hour and minute hands, plain ticks, no seconds hand, same dimming and red mode as the digital face) as a Night Clock style choice, because a single face tests interest without a face library and no seconds hand keeps burn-in low. If no: drop it, the digital face covers the use.
  Complexity: M

- [ ] L-X4 — Pure-black / mono-color WCAG AAA high-contrast theme
  Why: ACX uses app-wide custom surface, text, semantic-accent, overlay, and
  translucent-gradient tokens in addition to Material color roles. A credible
  AAA mode needs an approved palette and a rendered contrast audit for every
  state, including alarm firing, lock-screen surfaces, widgets, and Night Clock.
  Blocked on: palette/semantic-color decision and device screenshot contrast
  validation.
  Recommendation: Build it with this palette: background #000000, text #FFFFFF, secondary text #E0E0E0 (15.3:1), one accent #FFD54F (13.6:1), error #FF8A80 (9.4:1), no translucent gradients, then audit screenshots of the firing, lock screen, widget and Night Clock states on the API 36 emulator, because every pair clears 7:1 on black and the audit can run here. Risk: semantic colors (snooze yellow, dismiss green) collapse to one accent, so state needs icons or text too. If no: keep the AMOLED theme.
  Complexity: M

- [ ] L-H2 — Paired-phone LAN sync / L-C2 — encrypted paired-phone sync
  Why: A LAN-only protocol still needs an explicit pairing/authentication
  model, conflict semantics, and a privacy threat model before a sync endpoint
  can safely mutate alarm state on another phone.
  Blocked on: maintainer decision on pairing UX, trust lifetime, conflict
  resolution, and the exact partner-dismiss command surface.
  Recommendation: Don't build it, because pairing, trust and conflict rules make it an L with real security risk, while the share code and QR import already move an alarm between phones. If yes anyway: start one-way (send an alarm to a paired phone that asks before saving), never remote dismiss.
  Complexity: L

- [ ] L-H3 — Kid-friendly green-light mode
  Why: The roadmap names the outcome but not the wake schedule, color/animation
  behavior, parent lock, or accessibility contract. Those choices affect alarm
  semantics and require product direction.
  Blocked on: product definition for schedule, controls, and visual behavior.
  Recommendation: Build it as a Night Clock mode tied to one alarm: dim red until that alarm's time, green after, leaving it takes a long press, because Night Clock already has the dimmed full-screen surface and the alarm already holds the schedule. Risk: little, it's display only. If no: drop it.
  Complexity: M

- [ ] L-H6 — Synchronized alarm groups
  Why: Propagating edits across alarms that share a label needs an explicit
  conflict policy for divergent times, repeat days, sounds, and one-shot rows.
  Blocked on: group identity and conflict-resolution decision.
  Recommendation: Don't sync by label. Extend the alarm list's bulk selection with "change time, days or sound for selected" that writes only the fields you changed, because an explicit bulk edit needs no hidden conflict policy. If no: the existing bulk enable, pause and delete stay as they are.
  Complexity: M

- [ ] L-R1 / L-R2 / L-R3 — Dismiss-time journal, hydration, and mood capture
  Why: These are user-facing personal-health/routine records, but the roadmap
  does not define retention, export/backup, privacy surface, or whether the
  prompt belongs on the firing screen or the post-dismiss briefing.
  Blocked on: product and privacy decision for the record model and UX.
  Recommendation: Build one optional 1 to 5 "how did you sleep?" tap on the post-dismiss briefing, stored in the local history database, included in backups and cleared by the existing history delete, because the briefing already exists and one tap keeps the firing screen clean. Hydration and journal stay out. If no: drop all three.
  Complexity: M

- [ ] L-R4 — Obsidian / Notion / Markdown daily-note append
  Why: Markdown append can use SAF, while Notion requires an OAuth/account
  integration and Obsidian has multiple URI/plugin conventions. One unified
  contract cannot be inferred safely from the roadmap.
  Blocked on: supported target(s), authentication boundary, and append format.
  Recommendation: Markdown only: append one line per dismiss ("- 07:02 dismissed Work, 2 snoozes") to a file picked through the system file picker, because that needs no account, works with an Obsidian vault as plain files, and Notion would need OAuth and a hosted app. If no: the webhook already feeds automation tools.
  Complexity: M

- [ ] L-R5 — Health Connect weight / BP / mood quick-entry
  Why: This adds sensitive health records and needs a precise data-type,
  permission, retention, and Play/F-Droid distribution decision.
  Blocked on: health-data scope and store-policy decision.
  Recommendation: Don't build it, because it's off mission for an alarm clock and adds health write permissions that Play reviews closely. No fallback needed.
  Complexity: S

- [ ] L-R7 / L-R8 — Achievement badge definitions / share-card design
  Why: Badge thresholds and a share-card visual system are product/brand
  decisions; the privacy boundary rules out inferring public sharing behavior.
  Blocked on: maintainer decision on thresholds, copy, and visual treatment.
  Recommendation: Don't build badges, because Stats already shows the dismiss streak and badges add design and copy upkeep for little gain. If yes anyway: a plain text "share my streak" line, no image card.
  Complexity: S

- [ ] L-A1 — Binaural / isochronic delta tone generator
  Why: The safe audio contract needs a chosen synthesis method, volume/frequency
  limits, sleep-sound integration, and non-medical copy before implementation.
  Blocked on: audio-safety and UX decisions.
  Recommendation: Build it only as a sleep sound: a 200 Hz carrier with a fixed 2 to 4 Hz beat, capped at the sleep-sound volume, 60-minute auto-off, copy that says it's for relaxation with no health claim, because sleep sounds already have the player and timer. If no: drop it.
  Complexity: M

- [ ] L-A4 — Podcast latest-episode alarm source
  Why: Reliable alarm playback needs a feed/provider contract, caching policy,
  download licensing boundary, and offline fallback behavior.
  Blocked on: supported provider/feed policy and distribution decision.
  Recommendation: Support one pasted RSS feed per alarm, download the newest episode at bedtime over Wi-Fi, and ring the alarm's tone when no episode is on the phone, because downloading ahead removes the network from ring time. Risk: feed formats vary, so unknown feeds just fall back. If no: internet radio already covers spoken audio.
  Complexity: M

- [ ] L-A5 — Per-alarm Bluetooth sink
  Why: Android does not expose one reliable app-owned profile for every A2DP,
  hearing-aid, and LE Audio target; claiming delivery needs target hardware and
  routing semantics.
  Blocked on: target device/protocol selection and hardware validation.
  Recommendation: Don't build it, because Android plays the alarm stream on the speaker on purpose so headphones can't silence an alarm, and per-alarm routing would bring that risk back. No fallback needed.
  Complexity: M

- [ ] L-A6 / L-A7 — Chromecast/Nest Hub and UPnP/DLNA alarm targets
  Why: These add separate discovery, authentication, playback, and target-loss
  contracts, with external SDK/protocol and physical-device verification.
  Blocked on: target ecosystem/support decision and test hardware.
  Recommendation: Don't build them, because the Cast SDK is proprietary (it can't ship in the F-Droid build) and a speaker that drops off Wi-Fi is a silent alarm. If yes anyway: Play flavor only, with the phone ringing too.
  Complexity: L

- [ ] L-D1 / L-D2 / L-D3 — Prayer, multi-calendar, and astronomical alarms
  Why: Calculation methods, locale defaults, and third-party data sources are
  correctness-sensitive and cannot be selected without product/domain input.
  Blocked on: calculation/source/locale policy and validation target.
  Recommendation: Sunrise and sunset alarms already exist (SolarCalculator), so D3 is covered. For prayer times use the open Adhan calculation (MIT, offline) with the method chosen by the user and no default guessed from the locale, because it's well tested and needs no network. Skip multi-calendar alarms. If no: drop D1 and D2.
  Complexity: L

- [ ] L-D5 — Menstrual-cycle-aware alarm
  Why: This is sensitive health guidance. A safe implementation needs a precise
  Health Connect data contract, consent/copy, and non-medical behavior policy.
  Blocked on: health-data and safety review.
  Recommendation: Don't build it, because it's sensitive health data for a narrow use and would need a medical-copy review. No fallback needed.
  Complexity: M

- [ ] L-P3 / L-P4 — Multi-party and location-based escalation
  Why: Contact ordering, automatic call/siren behavior, location retention, and
  safety fallbacks are human-impacting escalation decisions.
  Blocked on: escalation policy, consent UX, and retention/safety review.
  Recommendation: Extend Guardian Angel to up to three contacts texted in order, a set number of minutes apart, text only with no automatic calls, location off unless switched on per alarm, because the single-contact text already works and an ordered list is the smallest step. Risk: more texts if the user forgets to dismiss, which the editor spells out. If no: one contact stays.
  Complexity: M

- [ ] L-P5 — Android Auto car-mode alarm integration
  Why: The requested in-car alarm control is not a stable public contract in
  this project and requires the current Android Auto API plus compatible car or
  emulator verification.
  Blocked on: stable API documentation and target-device validation.
  Recommendation: Don't build it, because Android for Cars has no alarm app category (media, messaging, navigation, points of interest, IoT and weather only), so Play wouldn't accept it. No fallback needed.
  Complexity: S

- [ ] L-C1 / L-U7 — Cloud backup and passkey-gated cloud backup
  Why: The current privacy stance has no cloud provider, account, or server
  contract. Credential Manager alone cannot define storage or recovery.
  Blocked on: opt-in cloud provider, threat model, and account/recovery policy.
  Recommendation: No cloud provider. Add a scheduled export of the existing backup file to a folder picked through the system file picker, because Drive, Nextcloud and other document providers show up there, giving cloud backup with no account code. If no: manual export stays.
  Complexity: M

- [ ] L-SH1 — Matter dynamic-lighting sunrise
  Why: Matter 1.6/DLE support requires a selected Android commissioning/control
  path, SDK/dependency boundary, and real Matter lighting hardware.
  Blocked on: supported controller/API and physical-device validation.
  Recommendation: Hold until Matter lights are here to test with, because the Hue sunrise already covers the most common setup and the Home Assistant webhook covers the rest. Fallback: point users at the webhook.
  Complexity: L

- [ ] L-U1 / L-U6 — AOD-aware night clock / Ultra-HDR sunrise
  Why: The referenced AOD contract is for watch faces, while Ultra HDR needs a
  concrete asset/rendering pipeline and compatible display verification.
  Blocked on: supported phone/display APIs and visual/asset decisions.
  Recommendation: Drop both, because the AOD API is for watch faces and an HDR sunrise is cosmetic. No fallback needed.
  Complexity: M

- [ ] L-U2 / L-U3 — Wallpaper-accent color / interactive onboarding
  Why: Both require product/visual decisions that are not specified by the
  roadmap and affect the app-wide theme/onboarding navigation model.
  Blocked on: approved visual system and onboarding content map.
  Recommendation: U2 is done (Material You accent from the wallpaper, Android 12 and newer). For U3, don't build an interactive tour, because the welcome pages plus the test alarm already walk a new user through setup. If yes anyway: one coach mark on the first alarm card.
  Complexity: M

- [ ] L-H5 — Remote parental alarm set
  Why: This requires a trusted remote transport/account or a Family Link
  integration; ACX has no server, account, or managed-device contract.
  Blocked on: external service credentials/contract and privacy review.
  Recommendation: Don't build it, because it needs a server or Family Link access, and a parent can already set an alarm on a child's phone by scanning a share code. No fallback needed.
  Complexity: L

- [ ] L-S1 - TFLite REM-stage classifier
  Why: The actionable work needs a concrete licensed/validated sleep-stage
  model plus a downloadable-model strategy that preserves offline-first use and
  the F-Droid size budget. The current codebase explicitly treats local
  actigraphy as non-clinical, so shipping a REM classifier without model
  selection and validation would overclaim the feature.
  Blocked on: model/license selection, validation target, and downloadable
  packaging decision.
  Recommendation: Don't build it, because there's no open, validated phone-actigraphy REM model, and the app's sleep data stays non-clinical on purpose. If one appears with a license and published validation, revisit.
  Complexity: L

- [ ] L-S3 - On-device ML snore/sound-detection
  Why: ACX now has a local threshold-based snore/loud-sound event timeline, but
  cough, sleep-talk, baby, and snore classification needs a concrete licensed
  TFLite audio model or a trained local model with validation data. Shipping a
  placeholder classifier would overstate accuracy and risks the F-Droid APK
  size budget.
  Blocked on: model/license selection, validation corpus, class taxonomy, and
  downloadable packaging decision.
  Recommendation: Try YAMNet as an optional download, because it's Apache 2.0, about 4 MB, and already labels snoring, coughing, speech and a baby crying. Risk: the TensorFlow Lite runtime adds roughly 1.5 MB to the APK, so check the F-Droid size gate first. If no: keep the threshold timeline.
  Complexity: L

- [ ] L-S5 - Lullaby soundscapes with motion-auto-off
  Why: The roadmap explicitly requires downloadable soundscape add-ons rather
  than bundled media. Implementation needs licensed audio content, hosting or
  SAF/import packaging, and a distribution boundary that preserves the F-Droid
  size budget.
  Blocked on: audio content license/source, download/install packaging, and
  user-facing content policy.
  Recommendation: Let users import their own audio files as sleep sounds, with the motion auto-off, and host nothing, because that removes licensing and hosting at once. If no: the built-in sleep sounds stay.
  Complexity: M

- [ ] L-S7 - Apnea event flagging
  Why: Apnea flags are medical-adjacent even with screening disclaimers. ACX
  needs a concrete validated signal path, Play/F-Droid flavor decision, and
  legal/store copy before adding user-facing apnea event claims.
  Blocked on: validation target, disclaimer/legal wording, model/signal method,
  and Play flavor policy decision.
  Recommendation: Don't build it, because any apnea flag is a medical claim that phone audio can't back up. No fallback needed.
  Complexity: L

- [ ] L-S9 - Local AI sleep coach
  Why: The privacy boundary requires fully local inference, but no small model,
  prompt contract, APK/download strategy, or safety envelope has been selected.
  Shipping generic advice without those decisions would overclaim capability
  and risk the F-Droid size budget.
  Blocked on: local model selection, downloadable packaging, safety copy, and
  summary/prompt policy.
  Recommendation: Don't build it now, because a useful local model is a 1 to 2 GB download for generic advice. Revisit if Android opens an on-device model API to every app without a Play dependency.
  Complexity: L

- [ ] P3 — Bluetooth bed-shaker / vibration device pairing
  Why: Bed-shaker devices do not expose a single Android-standard BLE vibration
  GATT profile. Implementation needs a target device/protocol choice plus
  physical hardware validation before ACX can claim reliable alarm triggering.
  Evidence: roadmap research links for deaf/HoH bed-shaker demand; proposed
  code paths were `BedShakerManager.kt`, `AlarmService.kt`, `AlarmEditScreen.kt`,
  and `SettingsScreen.kt`.
  Blocked on: target hardware/protocol selection + BLE device test hardware.
  Recommendation: Wait for a user who owns a specific BLE shaker to ask, then target that one device, because there's no common protocol and most shakers today plug into a bedside clock. Meanwhile vibration and the flashlight strobe cover silent wake. If no: drop it.
  Complexity: L

- [ ] L-R6 - Tasker / MacroDroid / Home Assistant recipe library
  Why: The roadmap calls for 5-10 flows under `docs/integrations/`, but the
  current file-hygiene rule forbids creating new markdown files and this repo
  has no existing `docs/` integration-doc surface.
  Blocked on: maintainer decision to allow integration docs or fold recipes
  into an existing allowed document.
  Recommendation: Put the recipes on the GitHub wiki and link it once from the README, because the wiki lives outside the repo tree (no new markdown files here) and users can edit it. If no: answer recipe questions in Discussions.
  Complexity: S

- [ ] L-SH2 - Home Assistant blueprint kit
  Why: The roadmap calls for 5-10 ready-made flows under `docs/integrations/`,
  but the current file-hygiene rule forbids creating new markdown files and
  this repo has no existing integration-doc surface.
  Blocked on: maintainer decision to allow integration docs or fold blueprints
  into an existing allowed document.
  Recommendation: Same as L-R6, a wiki page with the blueprint YAML inline, because Home Assistant users import blueprints from a URL anyway. If no: Discussions.
  Complexity: S

- [ ] L-DOC1 - VMware shared-folder MAX_PATH contributor documentation
  Why: The roadmap targets a new `CONTRIBUTING.md`, but current repo hygiene
  explicitly forbids creating new markdown files outside the allowed set.
  Blocked on: maintainer decision to allow `CONTRIBUTING.md` or place the
  guidance into an existing allowed document.
  Recommendation: Put a short "Building on Windows" page on the GitHub wiki, because no new markdown file can go in the repo and the README stays short. If no: leave it, since only one contributor setup has hit it.
  Complexity: S

- [ ] L-N1: Name collision with "Alarm Clock Xtreme & Timer" by AVG Labs
  Why: Google Play lists "Alarm Clock Xtreme & Timer" by AVG Labs
  (com.alarmclock.xtreme.free) with 50M+ downloads (checked 2026-11-14).
  Anyone searching this project's name lands on that app first, and reviews or
  forum posts that say "Alarm Clock Xtreme" are almost always about it.
  Options run from a one-line "not affiliated with AVG's Alarm Clock Xtreme"
  note near the top of the README to a full rename (`app_name`, repo name,
  release asset names). The package id `com.sysadmindoc.alarmclock` doesn't
  collide and can stay, so existing installs keep updating.
  Blocked on: product and identity decision. Researched 2026-11-14, see
  RESEARCH.md Open Questions.
  Recommendation: Add a one-line "Not affiliated with AVG's Alarm Clock Xtreme & Timer" under the README title and keep the name, because it costs nothing, while a rename breaks links, release asset names and the search history the project has. Revisit a rename only if confused reports show up in issues.
  Complexity: S for the README note, L for a rename

## Requires External Credentials / Actions

- [ ] P2 — Register Hosted Weblate project and onboard initial European locales (`de`, `fr`)
  Why: ACX already enforces strict string externalization (`verifyLocalizedPrimaryScreens`, `scripts/verify_string_placeholders.py` now running in CI on both `:app` and `:wear`), pseudolocales, and an in-app per-app language picker, yet ships only `en` and `ja`.
  Blocked on: Creating and approving an external Hosted Weblate project account for `SysAdminDoc/AlarmClockXtreme` (requires maintainer GitHub/Weblate credentials and webhook setup). The local CI XML + printf placeholder parity gate (`scripts/verify_string_placeholders.py`) is already built and enabled in `.github/workflows/ci.yml`.
  Recommendation: Apply for free Apache-2.0 Hosted Weblate hosting pointing at `app/src/main/res/values/strings.xml` and `wear/src/main/res/values/strings.xml`, add the Weblate badge to `README.md`, and add each locale to `locales_config.xml` once community translation crosses ~80% (CI's placeholder validator will automatically block broken format specifiers in Weblate PRs).
  Complexity: S

- [ ] L-P1 - Power-off alarm (Qualcomm / Samsung / Xiaomi HAL)
  Why: Power-off alarms require OEM firmware/HAL or privileged partner-program
  support; there is no public Android app API for an indie implementation.
  Blocked on: OEM privileged partner program access and target-device firmware
  integration.
  Recommendation: Drop it, because there's no public API and OEM partner programs aren't open to independent apps. No fallback needed.
  Complexity: L

## Blocked on Dependency Chain

- [ ] P3 — Room 3 SQLiteDriver migration runway (moved 2026-12-31)
  Why: Room 2 gets fixes only, and the move to Room 3 rewrites every migration (30 now) and 93 `execSQL` calls. WorkManager still brings in Room 2 as well.
  Blocked on: Room 3.1.0 stable, the first version that can recover from a database that won't open. Google's Maven listed `3.1.0-rc01` as the newest on 2026-12-31.
  Recommendation: Start once 3.1.0 is stable, behind the migration tests that now cover every shipped schema version. Nothing is lost by waiting, because Room 2.8.5 is current.
  Complexity: M

- [ ] P3: AGP 9.5 and KSP 2.3.14 (moved 2026-12-22)
  Why: The repo is on AGP 9.3.3, Kotlin 2.4.21, and KSP 2.3.12. AGP 9.5.3, KSP 2.3.16, and Kotlin 2.5.0 are stable as of 2026-12-22, but Kotlin 2.5.0's official compatibility matrix only supports AGP up to 9.4.1 (not 9.5.x). The item's acceptance explicitly requires waiting until a Kotlin release lists AGP 9.5.
  Blocked on: Upstream Kotlin release listing AGP 9.5.x support.
  Recommendation: Hold on AGP 9.3.3 / KSP 2.3.12 until a Kotlin 2.5.x release officially lists AGP 9.5, then bump AGP, Kotlin, and KSP together and verify all three unit suites plus both R8 release builds.
  Complexity: S

- [ ] P3 — Evaluate Android 17 hybrid Post-Quantum (PQC) APK signing for GitHub Releases (moved 2026-12-22)
  Why: Android 17's APK Signature Scheme v3.2 requires dual classical + ML-DSA-65/87 keys, Java JDK 24+ (`keytool -keyalg ML-DSA`), and an implicit key rotation from the existing release keystore. Installed `build-tools/37.0.0/apksigner` exposes no stable PQC signing flags yet, AGP has no native v3.2 hybrid signing DSL, this repo pins JDK 21 for Gradle 9.9.4, and rotating the GitHub Releases signing lineage requires Matt's release keystore and approval.
  Blocked on: Stable AGP / `apksigner` v3.2 hybrid signing support, JDK 24+ keystore tooling, and maintainer signing-key rotation decision + keystore access.
  Recommendation: Wait until AGP adds native APK Signature Scheme v3.2 hybrid signing DSL (or `apksigner` ships documented stable v3.2 flags) and Matt approves rotating the release signing lineage with a new ML-DSA-65 + EC companion keystore; keep the current classical signing key untouched so existing sideloaded installs keep upgrading cleanly without breaking `CERTIFICATE-FINGERPRINTS.txt`.
  Complexity: S

## Requires Device / Emulator (Non-API-37)

- [ ] Android 16 Pixel “missed alarm — unknown reason” regression follow-up
  Why: Current Android 16/QPR release notes do not identify or close the
  reported Pixel alarm regression. ACX's code-side path is audited: exact alarm
  delivery reaches `AlarmReceiver`, foreground-service promotion is synchronous,
  the receiver-to-service handoff has a bounded wake lock, and the post-fire
  watchdog covers a silent delivery. The remaining confirmation requires a
  Pixel/QPR build smoke, or an upstream issue/update that identifies the fix.
  Evidence: https://developer.android.com/about/versions/16/release-notes
  Blocked on: Pixel device or emulator running the affected/current QPR build.
  Recommendation: Close it, because the code path is audited, the post-fire watchdog covers a silent delivery, and nobody has reported it against this app. Reopen if a report comes in.
  Complexity: S
  Re-checked 2026-11-14: still no Pixel hardware here, and an emulator can't
  reproduce an OEM delivery drop. Holds.

- [ ] P3 — Stacked widget (Android 16+)
  Why: Android 16's public AppWidgetProviderInfo surface exposes widget
  category, preview, and feature hints, but no documented app-side "stackable"
  flag. This needs launcher/API confirmation on an Android 16 device before ACX
  can add code instead of unsupported metadata.
  Recommendation: Close it, because there's still no stackable flag, One UI already lets users stack any widget, and Pixel Launcher has no stacks. Revisit if Google documents a flag.
  Complexity: M
  Re-checked 2026-11-14: Android 16's AppWidgetProviderInfo still documents no
  stackable flag. Holds until Google documents one.

## Roadmap cleanup — 2026-08-10 — ROADMAP.md

**Blocked on:** The source roadmap marked this work as parked, optional, or dependent on external input.

Blocked items moved from the actionable roadmap:

- `[~]` Design / research stage

| Item | Blocker / scoping question |
|------|---------------------------|
| iOS-26 AlarmKit UX pattern adoption (full-screen snooze/stop visuals, App-Intent secondary action) | Study-only — App Intents are iOS-only; port the platform-neutral visual + interaction patterns to ACX firing screen. ([Apple AlarmKit](https://developer.apple.com/documentation/AlarmKit)) |
| Tasker / MacroDroid plugin (true plugin, not just webhook) | Adds API surface to maintain; webhook covers most users. ([Tasker plugin intro](https://tasker.joaoapps.com/plugins-intro.html)) |
| Cloud LLM sleep-coach | Out of bounds — privacy stance forbids. Local LLM (L-S9) only. |
| Open-Meteo MTG high-resolution solar data | Wait for general availability of the MTG endpoint beyond DWD's Feb 2026 EU/AF launch. ([Open-Meteo seasonal forecast update](https://openmeteo.substack.com/p/seasonal-weather-forecasts)) |
| Custom typeface support per alarm / per app | UX/typography churn risk; revisit when M3 Expressive stabilizes (post v1.13 X17). ([BlackyHawky Clock 2.28](https://github.com/BlackyHawky/Clock/releases)) |
| KMP / Compose-Multiplatform extraction of `NextAlarmCalculator` + `ChallengeGenerator` | Strategic for a future desktop/web Stats companion; L effort, low immediate impact. Defer until at least one cross-platform consumer is concrete. ([Compose Multiplatform 1.11](https://kotlinlang.org/docs/multiplatform/whats-new-compose-190.html)) |

Recommendations (2026-12-18):
- AlarmKit pattern study: close it, because the firing screen now puts Snooze and Stop in a card at the top (#81), which was the part worth porting. App Intents have no Android counterpart.
- Tasker / MacroDroid plugin: don't build it yet, because the webhook already covers "alarm rang / dismissed" automations and a plugin is a second API to keep stable. If yes: start with one Tasker event plugin for rang and dismissed, no actions.
- Cloud LLM sleep coach: close it, because the no-tracking rule rules out sending sleep data to a cloud model and L-S9 covers the local version.
- Open-Meteo MTG: leave it parked and re-check in April 2027, because the endpoint is still EU/Africa only and the current solar source works everywhere.
- Custom typefaces: don't add per-alarm fonts. If anything, offer two or three bundled OFL faces for the Night Clock digits only, because that's the one screen where a font is the point.
- KMP extraction: close it until a desktop or web companion is actually planned, because there's no second consumer and the extraction costs an L for nothing users see.

---

- Wire the sonar carrier detector into the stillness decision (2026-08-22) — blocked on device data.
  `SonarCarrier` is written, tested and measured: a Goertzel filter on bin 875 of a 2058-sample window, which rejects a loud room by a factor of roughly 40. Switching `SonarSleepService` over needs two numbers that cannot be produced on this machine. First, a carrier amplitude that clears a real room's noise floor while staying inaudible: at the 1% the emitter uses today the carrier is the same size as the room's own energy in that bin, and 5% reads through cleanly, but which of those is inaudible on real hardware is a listening test. Second, a stillness threshold calibrated for carrier magnitude rather than the broadband RMS variance constant it uses now (`DEEP_SLEEP_THRESHOLD = 0.004f`), which needs a night of recorded overnight audio with known movement.
  Unblocks when someone can record a night on a real device.
  Recommendation: record one night on your own phone with the carrier at 5%, the level that reads cleanly here, and drop to 2% if you can hear it in a quiet room, because both numbers come out of that single night. It needs your phone and your night (sound tests stay off the shared test phones). If no: leave the broadband detector in place, which works, just with more false "restless" marks.

- Give the YouTube engine the phone's certificate list (2026-12-23) — blocked on a fresh working session.
  The engine's bundled Python carries its own September 2025 root list, likely from before certifi dropped the emSign root over stolen keys (https://github.com/advisories/GHSA-6q48-6c7w-9gw2), and updating the engine doesn't replace it. The app only asks the engine for a stream address, which limits the harm. The first step is reading that bundled list, and certificate files were locked for the whole session that reached this item.
  Touches: `app/src/play/java/com/sysadmindoc/alarmclock/service/PlayYouTubeDownloadInitializer.kt` (after each `init`, rewrite the list from Android's system store through a temporary file).
  Acceptance: a unit test writes and parses the list. On an emulator the file has no emSign entry after start and one preview still resolves.
  Recommendation: do it next session, because it's a medium job with nothing else in the way. Start by looking for an emSign root in the bundled list and close the item if there isn't one. The risk of waiting is small, since only a stream address passes through that connection. If you'd rather not do it, updating the library once it ships a newer Python does the same job later.
