"""Fail-closed smoke and instrumentation evidence; standard library only."""
import argparse
import re
import subprocess
import time
import unittest
from pathlib import Path
from xml.etree import ElementTree

PACKAGE = "com.sensareth.roamglyph"
REQUIRED = {
    ("com.sensareth.roamglyph.data.BackupTransactionTest", name)
    for name in (
        "checkedFailureRollsBackAllBatches",
        "uncheckedFailureRollsBackAllBatches",
        "successfulImportCommitsAndRemainsIdempotent",
    )
}


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def check_launch(activity, launch, activities, pid, crash):
    require(re.search(r"(?m)^Status:\s+ok\s*$", launch), launch)
    require(pid.strip() and all(x.isdigit() for x in pid.split()),
            "App process is absent")
    component = PACKAGE + "/." + activity
    pattern = (r"(?m)^.*(?:topResumedActivity|mResumedActivity)[:=].*"
               + re.escape(component) + r"(?=\s|\})")
    require(re.search(pattern, activities), "Activity not resumed: " + component)
    # On this dedicated emulator, any crash-buffer record is unexpected.
    records = [line for line in crash.splitlines()
               if line.strip() and not line.startswith("---------")]
    require(not records, "Crash buffer not empty:\n" + crash)


def adb(*args):
    return subprocess.run(["adb", *args], text=True, check=True,
                          stdout=subprocess.PIPE, stderr=subprocess.STDOUT).stdout


def launch_all():
    for activity, delay in (("MainActivity", 8), ("HistoryActivity", 4)):
        adb("logcat", "-b", "crash", "-c")
        launched = adb("shell", "am", "start", "-W", "-n", PACKAGE + "/." + activity)
        time.sleep(delay)
        check_launch(activity, launched,
                     adb("shell", "dumpsys", "activity", "activities"),
                     adb("shell", "pidof", PACKAGE),
                     adb("logcat", "-b", "crash", "-d", "-v", "brief"))
        print(activity + ": resumed, process alive, crash buffer empty")


def check_results(paths):
    passed = set()
    count = 0
    for path in paths:
        for case in ElementTree.parse(path).iter("testcase"):
            key = (case.get("classname"), case.get("name"))
            require(case.find("failure") is None and case.find("error") is None,
                    "Instrumentation failed: " + str(key))
            if case.find("skipped") is None:
                passed.add(key)
                count += 1
    require(REQUIRED <= passed, "Missing successful tests: " + str(REQUIRED - passed))
    print("Instrumentation: %d executed successfully" % count)
    for cls, name in sorted(passed):
        print("PASS " + cls + "." + name)


class NegativeControls(unittest.TestCase):
    def test_real_activity(self):
        check_launch("MainActivity", "Status: ok",
                     "topResumedActivity=ActivityRecord{42 u0 "
                     + PACKAGE + "/.MainActivity t7}", "123", "")

    def test_reject_false_passes(self):
        good = ["Status: ok", "mResumedActivity: ActivityRecord{42 u0 "
                + PACKAGE + "/.MainActivity t7}", "123", ""]
        for index, bad in (
            (0, "Status: timeout"),
            (1, "Task history " + PACKAGE + "/.MainActivity"),
            (2, ""),
            (3, "E/AndroidRuntime: FATAL EXCEPTION: main\nProcess: " + PACKAGE),
            (3, "F/libc: Fatal signal 11"),
        ):
            values = good.copy()
            values[index] = bad
            with self.assertRaises(RuntimeError):
                check_launch("MainActivity", *values)

    def test_missing_test_report_fails(self):
        with self.assertRaises(RuntimeError):
            check_results([])


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    group = parser.add_mutually_exclusive_group(required=True)
    for flag in ("self-test", "results", "launch"):
        group.add_argument("--" + flag, action="store_true")
    args = parser.parse_args()
    if args.self_test:
        unittest.main(argv=[__file__])
    elif args.results:
        check_results(sorted(Path("app/build/outputs/androidTest-results/connected")
                             .rglob("TEST-*.xml")))
    else:
        launch_all()
