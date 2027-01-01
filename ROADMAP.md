# AlarmClockXtreme Roadmap

Actionable work only. Historical and completed roadmap material is archived in CHANGELOG.md; blocked work is kept in Roadmap_Blocked.md.

## Emulator checks left from the 2026-12-31 pass

The code for these is on `main` and passed on an Android 16 emulator. Only the runs on the other two Android versions are left. Use a headless `-no-audio` emulator, never a phone, for anything that rings.

- [ ] P2: Finish the Android 17 checks for targetSdk 37
  Why: Done on an API 37 emulator on 2027-01-01: a clean install, updating the published v1.17.0 (both alarms kept, re-armed before the app was opened, one rang over the lock screen), the local-network question (refused, allowed later, not asked for a public address) and sleep sounds with background-audio hardening on and the screen off.
  Needs: a YouTube search and download in the Play build (Android 17 refuses writable native libraries), sleep sounds and Sonar with `am memory-limiter` on (that image answered `Invalid limit` to `120MB`, so look up its format first), `scripts/emulator_smoke.py`, and a pairing with a hub on the local network after access is allowed.
  Complexity: S

- [ ] P2: Android 12 run
  Why: The exact-alarm access work on API 31 and 32 is covered by unit tests only.
  Needs: `scripts/emulator_smoke.py` on an API 32 emulator, which includes the phase with exact alarms switched off, and turning that access off and on again in system settings with an alarm set.
  Complexity: S
