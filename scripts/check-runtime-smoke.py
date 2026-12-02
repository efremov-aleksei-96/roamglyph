"""Fail-closed smoke and instrumentation evidence; standard library only."""
import argparse
import re
import subprocess
import time
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory
from xml.etree import ElementTree

PACKAGE = "com.sensareth.roamglyph"
REQUIRED = {
    ("com.sensareth.roamglyph.data.BackupTransactionTest", name)
    for name in (
        "checkedFailureRollsBackAllBatches",
        "uncheckedFailureRollsBackAllBatches",
        "successfulImportCommitsAndRemainsIdempotent",
        "exportUsesOneSnapshotAndCounts",
        "exportFailureReleasesTransaction",
        "rejectsAmbiguousBackupDocuments",
        "gpxUsesOneSnapshotAcrossPages",
        "rejectsDuplicateFieldsInsideBackupRecords",
        "restoredOpenSessionsKeepUnknownEndAndNeverAccumulateTime",
    )
}

REQUIRED.add(("com.sensareth.roamglyph.map.OfflineMapStoreAndroidTest",
              "invalidReplacementPreservesMapAndLocalDeletionNeedsNoNetwork"))


REQUIRED.add(("com.sensareth.roamglyph.map.FogRasterAndroidTest",
              "distanceFieldPyramidPreservesSourceBoundary"))


REQUIRED |= {
    ("com.sensareth.roamglyph.data.BackupCompatibilityTest",
     "conflictingStableKeysPreserveEveryExistingRow"),
    ("com.sensareth.roamglyph.data.BackupCompatibilityTest",
     "denseExportIncludesEveryRowAcrossAllFourPagedArrays"),
}
NATIVE_ARM_CASE = ("com.sensareth.roamglyph.data.BackupCompatibilityTest",
                   "nativeArmV1V2V3RestoreAndRepeat")


REQUIRED_UNIT = {
    ("com.sensareth.roamglyph.data.BackupCellValidationTest", name)
    for name in (
        "acceptsValidResolution13Cell",
        "rejectsValidCellsAtOtherResolutions",
        "rejectsInvalidCellAddresses",
        "acceptedPointCellMustMatchCoordinates",
    )
}


REQUIRED_UNIT |= {
    ("com.sensareth.roamglyph.map.OfflineMapStoreTest", name)
    for name in (
        "acceptsBoundedPmtilesV3MvtSections",
        "rejectsHeaderOnlyArchive",
        "rejectsInvalidSectionRanges",
        "acceptsReorderedSectionsAndEmptyOptionalLeafDirectory",
        "rejectsRootBeyondFirst16KiB",
    )
}
REQUIRED_UNIT.add(("com.sensareth.roamglyph.data.GpsAcceptancePolicyTest",
                   "monotonicJumpCheckSurvivesWallClockCorrections"))


REQUIRED_UNIT |= {
    ("com.sensareth.roamglyph.updates.UpdateDownloadRecordTest",
     "staleDownloadCannotOwnReplacementOrItsStage"),
    ("com.sensareth.roamglyph.updates.UpdateDownloadRecordTest",
     "cleanupRequiresSafeExpectedFileName"),
    ("com.sensareth.roamglyph.map.FogTileQueuePriorityTest",
     "staleCompletionCannotReleaseNewEpochPendingKey"),
}


REQUIRED_UNIT |= {
    ("com.sensareth.roamglyph.map.FogWorldTileSchemeTest",
     "narrowWideViewportCountsAllTilesBeforeBudgeting"),
    ("com.sensareth.roamglyph.map.FogWorldTileSchemeTest",
     "planarGpsEdgesNeverCrossLongitudeSeam"),
    ("com.sensareth.roamglyph.map.ViewportOverlayBuilderTest",
     "legacyCoarseCellsNeverBecomeExactGeometry"),
    ("com.sensareth.roamglyph.map.ViewportOverlayBuilderTest",
     "seamCrossingPolygonAndInvalidHoleFailDark"),
}


REQUIRED_UNIT |= {
    ("com.sensareth.roamglyph.TrackingRunTest", name)
    for name in (
        "stopBeforeInitializationClosesOldRunBeforeNewStart",
        "destroyedRunDrainsOnlyPreviouslySubmittedWorkWithoutInventingEnd",
        "failedOrAbsentInitializationNeverWritesOrClosesUnknownSession",
        "duplicateStopCannotCloseOrCompleteTwice",
    )
}


REQUIRED_UNIT |= {
    ("com.sensareth.roamglyph.map.FogPerformanceDiagnosticsTest",
     "warmupAndPreviousTrialJobsCannotEnterNewMeasurement"),
    ("com.sensareth.roamglyph.map.FogPerformanceDiagnosticsTest",
     "phaseChangesExcludeOutstandingJobsEvenAfterReturningToSamePhase"),
    ("com.sensareth.roamglyph.map.FogPerformanceDiagnosticsTest",
     "emptyTilesDoNotCountAsRasterizedWork"),
}


REQUIRED_UNIT |= {
    ("com.sensareth.roamglyph.map.FogSilhouetteFieldTest",
     "refinedHaloMatchesReferenceCropAndRejectsOldPadding"),
    ("com.sensareth.roamglyph.map.FogSilhouetteFieldTest",
     "rasterSourceHaloIncludesRefinementAtActualSamplingScale"),
    ("com.sensareth.roamglyph.map.ViewportOverlayBuilderTest",
     "geographicQueryCoversProjectedRasterHaloAtHighLatitude"),
    ("com.sensareth.roamglyph.map.ViewportOverlayBuilderTest",
     "highLatitudeCellCenterMarginIncludesIntersectingCell"),
}


REQUIRED_UNIT.add(("com.sensareth.roamglyph.map.OfflineMapStoreTest",
                   "mapMutationAdmissionAndRevisionSurviveOverlappingRequests"))


REQUIRED_UNIT.add(("com.sensareth.roamglyph.map.FogSignedDistanceFieldTest",
                   "finalSmoothingCannotRevealOutsideSourceOrInflatePartialAlpha"))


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


def check_results(paths, required=REQUIRED, label="Instrumentation"):
    passed = set()
    skipped = set()
    count = 0
    for path in paths:
        for case in ElementTree.parse(path).iter("testcase"):
            key = (case.get("classname"), case.get("name"))
            failure = case.find("failure")
            if failure is None:
                failure = case.find("error")
            require(failure is None, label + " failed: " + str(key)
                    + (" [" + (failure.get("type") or "unknown type") + "]"
                       if failure is not None else ""))
            if case.find("skipped") is None:
                passed.add(key)
                count += 1
            else:
                skipped.add(key)
    require(required <= passed, "Missing successful tests: " + str(required - passed))
    print("%s: %d executed successfully" % (label, count))
    for cls, name in sorted(required):
        print("PASS " + cls + "." + name)
    if label in ("Instrumentation", "Native ARM instrumentation"):
        if NATIVE_ARM_CASE in passed:
            print("Native ARM backup case: PASS")
        elif NATIVE_ARM_CASE in skipped:
            print("Native ARM backup case: SKIPPED (not qualified)")
        else:
            print("Native ARM backup case: NOT REPORTED (not qualified)")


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

    def test_required_jvm_and_instrumentation_results(self):
        with TemporaryDirectory() as folder:
            path = Path(folder) / "TEST-fixture.xml"
            for required in (REQUIRED, REQUIRED_UNIT):
                for outcome in ("pass", "missing", "skipped", "failure", "error"):
                    suite = ElementTree.Element("testsuite")
                    for index, (cls, name) in enumerate(sorted(required)):
                        if index == 0 and outcome == "missing":
                            continue
                        case = ElementTree.SubElement(suite, "testcase",
                                                      classname=cls, name=name)
                        if index == 0 and outcome in ("skipped", "failure", "error"):
                            ElementTree.SubElement(case, outcome)
                    ElementTree.ElementTree(suite).write(path)
                    if outcome == "pass":
                        check_results([path], required, "Synthetic")
                    else:
                        with self.assertRaises(RuntimeError):
                            check_results([path], required, "Synthetic")


    def test_native_qualification_requires_actual_success(self):
        with TemporaryDirectory() as folder:
            path = Path(folder) / "TEST-native.xml"
            for outcome in ("pass", "missing", "skipped", "failure", "error"):
                suite = ElementTree.Element("testsuite")
                if outcome != "missing":
                    case = ElementTree.SubElement(suite, "testcase",
                                                  classname=NATIVE_ARM_CASE[0],
                                                  name=NATIVE_ARM_CASE[1])
                    if outcome != "pass":
                        ElementTree.SubElement(case, outcome)
                ElementTree.ElementTree(suite).write(path)
                if outcome == "pass":
                    check_results([path], {NATIVE_ARM_CASE}, "Synthetic native")
                else:
                    with self.assertRaises(RuntimeError):
                        check_results([path], {NATIVE_ARM_CASE}, "Synthetic native")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    group = parser.add_mutually_exclusive_group(required=True)
    for flag in ("self-test", "results", "native-results", "unit-results", "launch"):
        group.add_argument("--" + flag, action="store_true")
    args = parser.parse_args()
    if args.self_test:
        unittest.main(argv=[__file__])
    elif args.results:
        check_results(sorted(Path("app/build/outputs/androidTest-results/connected")
                             .rglob("TEST-*.xml")))
    elif args.native_results:
        check_results(sorted(Path("app/build/outputs/androidTest-results/connected")
                             .rglob("TEST-*.xml")), {NATIVE_ARM_CASE},
                      "Native ARM instrumentation")
    elif args.unit_results:
        check_results(sorted(Path("app/build/test-results/testDebugUnitTest")
                             .rglob("TEST-*.xml")), REQUIRED_UNIT, "JVM")
    else:
        launch_all()
