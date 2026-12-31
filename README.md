# AlarmClockXtreme

[![Version](https://img.shields.io/badge/version-1.17.0-5CA6FF)](https://github.com/SysAdminDoc/AlarmClockXtreme/releases/latest)
[![License](https://img.shields.io/badge/license-Apache%202.0-65DDB9)](LICENSE)
[![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](https://github.com/SysAdminDoc/AlarmClockXtreme/releases/latest)
[![Stars](https://img.shields.io/github/stars/SysAdminDoc/AlarmClockXtreme?style=flat&color=FFD166)](https://github.com/SysAdminDoc/AlarmClockXtreme/stargazers)
[![Downloads](https://img.shields.io/github/downloads/SysAdminDoc/AlarmClockXtreme/total?color=8EA8C9)](https://github.com/SysAdminDoc/AlarmClockXtreme/releases)

<p align="center">
  <a href="https://ko-fi.com/X8K126YVER">
    <img height="42" src="https://storage.ko-fi.com/cdn/kofi2.png?v=3" alt="Buy me a coffee on Ko-fi" />
  </a>
</p>

<p align="center">
  <sub><em>If AlarmClockXtreme helps you wake up on time, a coffee helps me keep its alarms tested and reliable.</em></sub>
</p>

AlarmClockXtreme is an open-source Android alarm clock built for heavy sleepers and shift workers. It also suits anyone who wants more control than the stock clock provides. Exact scheduling handles the wake-up. Twenty-eight dismiss challenges help make sure you stay awake.

**No ads or account. Nothing tracks you.**

<p align="center">
  <a href="assets/screenshots/alarm-list.png"><img src="assets/screenshots/alarm-list.png" width="18%" alt="Alarm list with three weekday alarms and a math challenge" /></a>
  <a href="assets/screenshots/today.png"><img src="assets/screenshots/today.png" width="18%" alt="Today dashboard with New York weather and air quality" /></a>
  <a href="assets/screenshots/alarm-editor.png"><img src="assets/screenshots/alarm-editor.png" width="18%" alt="Alarm editor with weekday schedule and math challenge" /></a>
  <a href="assets/screenshots/timer.png"><img src="assets/screenshots/timer.png" width="18%" alt="Running timer alongside a new timer keypad" /></a>
  <a href="assets/screenshots/settings.png"><img src="assets/screenshots/settings.png" width="18%" alt="Settings overview with wake readiness and preference categories" /></a>
</p>

## Get AlarmClockXtreme

Download the signed APKs and matching checksums from the [latest release](https://github.com/SysAdminDoc/AlarmClockXtreme/releases/latest).

| Package | Best for | What it includes |
|---|---|---|
| Play APK | Most phones | YouTube alarm sounds, Health Connect, handwriting recognition, and the Wear bridge |
| F-Droid APK | Fully open-source installs | The complete alarm engine without Play-specific libraries |
| Wear APK | Paired Wear OS watches | Next-alarm tile, complication, skip, snooze, and dismiss controls |

Install the Play build over ADB:

```bash
adb install AlarmClockXtreme-v1.17.0-play-release.apk
```

Each release includes `SHA256SUMS.txt` and certificate fingerprints so you can verify the file before installing it.

## Why people choose it

### Alarms that ring when they should

AlarmClockXtreme uses Android's exact alarm path, restores schedules after reboot, and keeps a minimal Direct Boot fallback for the next alarm. A wake-readiness check shows which system settings could get in the way before bedtime.

- Smart wake can watch for light movement before the scheduled time.
- Wake confirmation rings again if you dismiss an alarm and fall back asleep.
- Rotating shifts support DDNNO, 4-on-4-off, Panama, DuPont, and Pitman cycles.
- Vacation mode and public-holiday skips pause the right alarms without deleting them.
- Any repeating alarm can sit out until a date you pick, then come back on its own.

### Twenty-eight ways to prove you're awake

Choose a quick math problem or build a chain of challenges. The list also includes typing, memory, walking, squats, push-ups, NFC, barcode, Wi-Fi, photo match, a maze, Wordle, and more. When a physical challenge isn't an option for you, an accessibility bypass can allow dismissal after a delay you choose.

### Sound and automation that fit your routine

Use a system ringtone, an HTTPS radio stream, Spotify, or a random pool of saved sounds. The app also carries its own classic alarm sounds, like a quartz clock's four quick beeps, a wind-up twin bell, a rooster and a brass band. There are eleven funny wake-up songs too, from thrash metal "Wake the Fuck Up" to a sea shanty, and the two that swear are tagged Explicit. They all play with nothing to set up or download. The Play build can search YouTube or accept a link and save the audio to the phone's alarm library. Webhooks, Tasker broadcasts, Home Assistant services, and Philips Hue scenes can run when an alarm fires or is dismissed, and Hue or IKEA DIRIGERA lights can fade up like a sunrise before it rings.

### Useful after the alarm stops

The Today tab combines local weather with air quality and sunrise timing. You also get concurrent timers, a stopwatch, world clocks, bedtime reminders, guided breathing, local sleep summaries, widgets, and Wear OS controls.

## Highlights

| Area | What you can do |
|---|---|
| Scheduling | Exact alarms, date-specific alarms, solar offsets, shift patterns, calendar-tag skips, a place where an alarm doesn't ring, profiles, groups, manual order, shareable alarm links, and a Test now ring that leaves the schedule alone |
| Wake-up | Twenty-eight challenge types, mission chains, adaptive math, progressive snooze, hold-to-dismiss, wake confirmation, and a guardian contact |
| Sound | Gradual volume, vibration patterns, built-in classic alarm sounds, ringtone pools, Spotify, HTTPS radio, YouTube audio in the Play build, and haptic-only alarms |
| Context | Weather, air quality, NWS alerts in the US, calendar events, public holidays, sunrise and sunset, plus optional RSS news |
| Bedtime | Sleep goal, wind-down checklist, breathing timer, night clock, chronotype estimate, local Sonar summaries, and Health Connect in the Play build |
| Reliability | Reboot restore, Direct Boot fallback, missed-alarm watchdog, wake-readiness checks, local diagnostics, and encrypted backup |
| Devices | Phones, tablets, foldables, Chromebooks, DeX, home-screen widgets, Quick Settings, and Wear OS, in English or Japanese |

## Privacy

The alarm engine, challenge state, schedules, statistics, and settings stay on your device. There's no analytics SDK or ad network in it, and no account to sign up for. The Play build's handwriting challenge uses Google's ML Kit, which reports its own performance and usage to Google. The F-Droid build doesn't have it.

Network access is optional and tied to features you choose. Weather uses Open-Meteo. Public-holiday skips use Nager.Date, US alerts use the National Weather Service, and the radar card loads Windy. RSS feeds, internet radio, webhooks, Home Assistant, Philips Hue, IKEA DIRIGERA, and the Play-only YouTube downloader contact the service or hub you configure. The downloader's engine is updated from GitHub only when you tap Update. The update check stays off until you turn it on, and then asks GitHub once a day whether a newer release is out. Check now asks once, when you tap it.

Sonar tracking keeps compact movement and loud-sound summaries for 30 days. It does not save raw audio. Crash logs are capped, app-private files. They are never uploaded automatically and only leave the phone when you export a support bundle.

See the full [privacy policy](PRIVACY_POLICY.html) for the exact data and network boundaries.

## Build from source

Requirements:

- Android Studio or the included Gradle wrapper
- JDK 17 or 21
- Android SDK 37.1 to compile. The app targets SDK 36 and runs on Android 8.0 (API 26) and up

```bash
git clone https://github.com/SysAdminDoc/AlarmClockXtreme.git
cd AlarmClockXtreme
./gradlew :app:assemblePlayDebug :app:assembleFdroidDebug :wear:assembleDebug
```

Debug outputs:

```text
app/build/outputs/apk/play/debug/app-play-debug.apk
app/build/outputs/apk/fdroid/debug/app-fdroid-debug.apk
wear/build/outputs/apk/debug/wear-debug.apk
```

The Play and F-Droid phone builds share the same alarm engine. The F-Droid flavor omits the YouTube downloader, Health Connect SDK path, Play Data Layer bridge, and ML Kit handwriting recognizer.

## Release signing

Copy `keystore.properties.template` to `keystore.properties`, point it at your release keystore, then provide the password and alias values. Release tasks fail closed when the signing material is missing.

```bash
./gradlew verifyReleaseMetadata verifyDependencyIntegrity :app:verifyRoomSchemaExports
python scripts/osv_gradle_audit.py
./gradlew :app:bundlePlayRelease :app:assemblePlayRelease :app:assembleFdroidRelease :wear:assembleRelease
```

Verify an APK against the certificate fingerprint published with the release:

```bash
apksigner verify --print-certs AlarmClockXtreme-v1.17.0-play-release.apk
```

For Android 17 and 16 KB page-size testing, run:

```bash
python scripts/verify_api37_release.py --device <emulator-serial> --run-test-alarm --fresh-install
```

## Permissions

AlarmClockXtreme asks only when a feature needs access.

| Permission or access | Used for |
|---|---|
| Alarms and reminders | Exact wake-up scheduling |
| Notifications and full-screen alarms | Showing the ringing screen and alarm controls |
| Battery optimization exemption | Reducing missed alarms on aggressive Android builds |
| Calendar and location | Optional Today dashboard, calendar-tag skips, commute timing, weather, location dismissal, and alarms that stay quiet at a place you choose (that last one needs location "all the time") |
| Microphone, camera, NFC, and activity recognition | Optional voice, Sonar, photo, barcode, tag, walking, and exercise challenges |
| Do Not Disturb | Optional bedtime and on-call alarm rules |
| Display over other apps | Optional. Opens the ringing screen on a closed flip phone's cover display. Nothing is ever drawn over another app |
| Local network (`ACCESS_LOCAL_NETWORK`) | Reaching Hue, DIRIGERA, Home Assistant, and webhooks at home. The app does not list it yet, so Android 17 allows it along with internet access and there is nothing to approve |
| Health Connect | Optional Play-build sleep summaries |
| SMS (`SEND_SMS`) and phone (`CALL_PHONE`) | Optional Guardian Angel escalation. Once you allow them it texts and calls your contact itself, otherwise it opens a prefilled text and the dialer |

Basic alarms, local challenges, timers, and backups work without enabling the optional network or sensor features.

## Webhooks and Tasker

Webhooks can fire on `alarm_fired`, `alarm_snoozed`, `alarm_dismissed`, `alarm_missed`, or `alarm_skipped`. HTTPS is required. Optional HMAC-SHA256 signing adds `X-ACX-Timestamp` and `X-ACX-Signature` headers.

Example payload:

```json
{
  "schemaVersion": 1,
  "event": "alarm_dismissed",
  "alarmId": 42,
  "label": "Work Alarm",
  "time": "7:00 AM",
  "timestamp": 1788591600000
}
```

Tasker, MacroDroid and similar apps on the same phone can react to alarms too. In Settings > Integrations, add the app's package name under **Send alarm events to** (`net.dinglisch.android.taskerm` for Tasker, `com.arlosoft.macrodroid` for MacroDroid). In that app, listen for one of these intent actions:

| Action | When |
| --- | --- |
| `com.sysadmindoc.alarmclock.action.ALARM_FIRED` | An alarm starts ringing |
| `com.sysadmindoc.alarmclock.action.ALARM_SNOOZED` | It's snoozed |
| `com.sysadmindoc.alarmclock.action.ALARM_DISMISSED` | It's dismissed |
| `com.sysadmindoc.alarmclock.action.ALARM_MISSED` | It rang out with no answer |
| `com.sysadmindoc.alarmclock.action.ALARM_SKIPPED` | Its next ring is skipped from a notification, the tile or the watch, or because of the place the phone is at |

Each one carries `alarmId`, `label`, `displayTime` and `occurredAt`, plus a `fireId` that ties the events of one ring together. Only the apps you name get them.

Home Assistant can run a script, scene, or other service when an alarm rings, is snoozed, or is dismissed. In Settings > Integrations, enter your server's HTTPS address and a long-lived access token, then name the service for each event, like `script.morning_wake`. The app calls your server directly, and the token stays encrypted on the phone.

A single alarm can also send a broadcast of your own when you dismiss it. In its editor, set **Run when dismissed** to **Send a broadcast** and enter the app's package, a slash and the action, like `net.dinglisch.android.taskerm/com.example.WAKE`.

## FAQ

### Will it work offline?

Yes. Scheduling, local sounds, challenges, timers, backups, and most bedtime tools work offline. Weather, alerts, RSS, radio, Hue, Home Assistant, webhooks, and YouTube audio need a connection.

### Why does Android show several reliability settings?

Phone makers can restrict background work differently. Wake readiness puts the relevant switches in one place and explains which ones matter on the current device.

### Can I move my alarms to another phone?

Yes. Export a JSON backup, or protect it with AES-256 encryption and a passphrase. Import previews the file before changing your alarms.

### Does it claim to measure sleep stages?

No. Smart wake and Sonar provide local motion or sound summaries. They are not medical sleep-stage measurements.

### Is the F-Droid build reduced?

It keeps the full scheduling, challenge, weather, bedtime, timer, backup, and automation core. Only libraries tied to Play distribution or proprietary SDKs are removed.

## Roadmap

[ROADMAP.md](ROADMAP.md) lists what's planned next, and [CHANGELOG.md](CHANGELOG.md) has everything already done. If you're missing something, [open an issue](https://github.com/SysAdminDoc/AlarmClockXtreme/issues).

## Contributing

Bug reports and focused pull requests are welcome. Please include the Android version, phone model, app flavor, and clear reproduction steps for alarm-delivery issues.

## License

[Apache License 2.0](LICENSE)

Most of the classic alarm sounds are synthesized from scratch by [scripts/tones/make_classic_tones.py](scripts/tones/make_classic_tones.py). The twin bell, rooster, car horn and brass band are recordings Slunder made for this app, and so are the wake-up songs. All of them ship under the same license.
