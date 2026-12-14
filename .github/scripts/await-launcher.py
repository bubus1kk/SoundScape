"""Prepare the dedicated CI emulator before starting any instrumentation."""
import re
import subprocess
import time
from xml.etree import ElementTree


def shell(*args):
    return subprocess.check_output(["adb", "shell", *args], timeout=10, text=True)


def focus():
    return next((line.strip() for line in shell("dumpsys", "window").splitlines()
                 if "mCurrentFocus=" in line), "")


def wait_for_system_dialog(window):
    # Only the two observed system ANRs. Never interact with an app failure.
    path = "/data/local/tmp/ci-focus.xml"
    shell("uiautomator", "dump", path)
    tree = ElementTree.fromstring(shell("cat", path))
    button = tree.find(".//node[@resource-id='android:id/aerr_wait'][@package='android']")
    if button is None or focus() != window:
        return
    left, top, right, bottom = map(int, re.findall(r"\d+", button.attrib["bounds"]))
    shell("input", "tap", str((left + right) // 2), str((top + bottom) // 2))


def ready():
    deadline = time.monotonic() + 60
    awake = handled = False
    while time.monotonic() < deadline:
        if not awake:
            if shell("getprop", "sys.boot_completed").strip() != "1" or not all(
                shell("service", "check", name).strip().endswith(": found")
                for name in ("activity", "package", "window")
            ):
                time.sleep(1)
                continue
            shell("input", "keyevent", "KEYCODE_WAKEUP")
            shell("wm", "dismiss-keyguard")
            awake = True
        window = focus()
        if not handled and re.search(r"Application Not Responding: com\.android\.(launcher3|systemui)\}", window):
            print("System ANR before instrumentation:", window, flush=True)
            wait_for_system_dialog(window)
            handled = True
        elif re.search(r" com\.(android\.launcher3|google\.android\.apps\.nexuslauncher)/", window):
            if "mWakefulness=Awake" in shell("dumpsys", "power"):
                print("Launcher focused:", window)
                return
        time.sleep(1)
    raise SystemExit("Launcher did not acquire focus before instrumentation")


if __name__ == "__main__":
    ready()
