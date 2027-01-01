"""Run the instrumented suite on one emulator, plus what instrumentation can't do to itself:
take a permission away, restart the phone, and kill the app with a timer running.

    python scripts/emulator_smoke.py --serial emulator-5554 --app app-debug.apk --test app-debug-androidTest.apk

Emulators only. The alarms ring, so start the emulator with -no-audio.
"""
from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys
import time

PACKAGE = "com.sysadmindoc.alarmclock"
RUNNER = "androidx.test.runner.AndroidJUnitRunner"
RECOVERY = f"{PACKAGE}.domain.AlarmRecoveryDeviceTest"
ALARM_FIRE = f"{PACKAGE}.ALARM_FIRE"
TIMER_FINISHED = 6501


class Device:
    def __init__(self, serial: str, package: str):
        if not re.fullmatch(r"emulator-\d+", serial):
            raise SystemExit(f"{serial} isn't an emulator. This rings alarms, so it never runs on a phone.")
        sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
        self.adb = os.path.join(sdk, "platform-tools", "adb") if sdk else "adb"
        self.serial = serial
        self.package = package

    def run(self, *args: str, timeout: int = 120) -> str:
        done = subprocess.run([self.adb, "-s", self.serial, *args], capture_output=True, timeout=timeout)
        return (done.stdout + done.stderr).decode("utf-8", "replace")

    def shell(self, command: str, timeout: int = 120) -> str:
        return self.run("shell", command, timeout=timeout)

    @property
    def api(self) -> int:
        return int(self.shell("getprop ro.build.version.sdk"))

    def instrument(self, *extras: str, timeout: int = 1200) -> str:
        """Raw result of one run. `-e key value` pairs go in [extras]."""
        return self.shell(
            f"am instrument -w -r {' '.join(extras)} {self.package}.test/{RUNNER}", timeout=timeout
        )

    def phase(self, name: str, method: str) -> str:
        out = self.instrument("-e", "phase", name, "-e", "class", f"{RECOVERY}#{method}")
        problem = failures(out)
        if not problem and "OK (1 test)" not in out:
            problem = [out.strip()[-400:]]
        if not problem and "INSTRUMENTATION_STATUS_CODE: -4" in out:
            problem = [f"{method} was skipped"]
        return "; ".join(problem)

    def wait_for_boot(self) -> None:
        self.run("wait-for-device", timeout=240)
        for _ in range(240):
            if self.shell("getprop sys.boot_completed").strip() == "1":
                time.sleep(10)
                self.shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
                return
            time.sleep(1)
        raise TimeoutError("the emulator never finished booting")

    def armed(self, action: str) -> bool:
        """Whether AlarmManager still holds an alarm of the app's with this action."""
        ours = False
        for line in self.shell("dumpsys alarm").splitlines():
            # The package ends the alarm's first line, and the action is on the next one.
            if "Alarm{" in line:
                ours = line.rstrip().endswith(f" {self.package}}}")
            elif ours and "tag=" in line and line.rstrip().endswith(f":{action}"):
                return True
        return False

    def wait(self, what, seconds: int) -> bool:
        for _ in range(seconds):
            if what():
                return True
            time.sleep(1)
        return False

    def notification(self, notification_id: int) -> bool:
        return bool(re.search(
            rf"pkg={re.escape(self.package)} .*?id={notification_id}\b", self.shell("dumpsys notification --noredact")
        ))


def failures(output: str) -> list[str]:
    """Test names and first lines of every failure in `am instrument -r` output."""
    found = []
    pieces = re.split(r"INSTRUMENTATION_STATUS_CODE: (-?\d+)", output)
    for body, code in zip(pieces[0::2], pieces[1::2]):
        if code in ("-1", "-2"):
            name = re.search(r"INSTRUMENTATION_STATUS: test=(.*)", body)
            stack = re.search(r"INSTRUMENTATION_STATUS: stack=(.*)", body)
            found.append(f"{name[1].strip() if name else '?'}: {stack[1].strip()[:300] if stack else 'failed'}")
    if "Process crashed" in output:
        found.append("the app's process crashed")
    return found


def suite(device: Device) -> str:
    out = device.instrument()
    problem = failures(out)
    total = re.search(r"OK \((\d+) tests?\)", out)
    if not problem and not total:
        problem = [out.strip()[-600:]]
    skipped = len(re.findall(r"INSTRUMENTATION_STATUS_CODE: -[34]", out))
    if total:
        print(f"      {total[1]} tests, {skipped} skipped")
    return "; ".join(problem)


def no_notifications(device: Device) -> str | None:
    if device.api < 33:
        return None
    device.shell(f"pm revoke {device.package} android.permission.POST_NOTIFICATIONS")
    try:
        return device.phase("no-notifications", "ringsWithoutNotificationPermission")
    finally:
        device.shell(f"pm grant {device.package} android.permission.POST_NOTIFICATIONS")


def no_exact_alarms(device: Device) -> str | None:
    if device.api not in (31, 32):
        return None
    device.shell(f"appops set {device.package} SCHEDULE_EXACT_ALARM deny")
    try:
        problem = device.phase("no-exact-alarms", "claimsNoRingWithoutExactAlarmAccess")
        if problem:
            return problem
    finally:
        # Android tells the app when access comes back, and the app arms what it couldn't.
        device.shell(f"appops set {device.package} SCHEDULE_EXACT_ALARM allow")
    if not device.wait(lambda: device.armed(ALARM_FIRE), 60):
        return "nothing was armed again after exact alarm access came back"
    return device.phase("verify", "theAlarmLeftBehindIsStillArmed")


def restart(device: Device) -> str:
    problem = device.phase("prepare", "leaveAnAlarmBehind")
    if problem:
        return problem
    device.run("reboot")
    time.sleep(8)
    device.wait_for_boot()
    if not device.wait(lambda: device.armed(ALARM_FIRE), 120):
        return "AlarmManager holds no alarm of the app's two minutes after the restart"
    return device.phase("verify", "theAlarmLeftBehindIsStillArmed")


def killed_with_a_timer(device: Device) -> str:
    device.shell(
        f"am start -W -p {device.package} -a android.intent.action.SET_TIMER --ei android.intent.extra.alarm.LENGTH 45 "
        "--es android.intent.extra.alarm.MESSAGE Smoke --ez android.intent.extra.alarm.SKIP_UI true"
    )
    started = time.time()
    time.sleep(3)
    device.shell("input keyevent KEYCODE_HOME")
    time.sleep(2)
    device.shell(f"am kill {device.package}")
    if not device.wait(lambda: not device.shell(f"pidof {device.package}").strip(), 15):
        return "the app wouldn't die, so this proved nothing"
    if not device.wait(lambda: device.notification(TIMER_FINISHED), 75):
        return "the timer never finished after the app was killed"
    late = time.time() - started - 45
    device.shell(f"am force-stop {device.package}")
    return f"the timer finished {late:.0f} s late" if late > 15 else ""


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--package", default=f"{PACKAGE}.debug")
    parser.add_argument("--app", help="debug APK to install first")
    parser.add_argument("--test", help="androidTest APK to install first")
    parser.add_argument("--only", action="append", help="run just these steps")
    args = parser.parse_args()

    device = Device(args.serial, args.package)
    for apk in filter(None, (args.app, args.test)):
        out = device.run("install", "-r", "-g", "-t", apk, timeout=600)
        if "Success" not in out:
            print(out)
            return 1
    print(f"{args.serial}: API {device.api}")

    steps = {
        "suite": suite,
        "no-notifications": no_notifications,
        "no-exact-alarms": no_exact_alarms,
        "killed-with-a-timer": killed_with_a_timer,
        "restart": restart,
    }
    failed = 0
    for name, step in steps.items():
        if args.only and name not in args.only:
            continue
        try:
            problem = step(device)
        except (subprocess.TimeoutExpired, TimeoutError) as error:
            problem = f"timed out: {error}"
        result = "n/a on this Android version" if problem is None else problem or "ok"
        failed += bool(problem)
        print(f"  {name}: {result}", flush=True)
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
