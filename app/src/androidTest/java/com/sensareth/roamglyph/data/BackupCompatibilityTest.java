package com.sensareth.roamglyph.data;

import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

import androidx.room.Room;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.uber.h3core.H3Core;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

@RunWith(AndroidJUnit4.class)
public final class BackupCompatibilityTest {
    private static Context context() {
        return InstrumentationRegistry.getInstrumentation().getTargetContext();
    }

    private static RoamglyphDatabase database() {
        return Room.inMemoryDatabaseBuilder(context(), RoamglyphDatabase.class).build();
    }

    @Test public void conflictingStableKeysPreserveEveryExistingRow() throws Exception {
        RoamglyphDatabase db = database();
        try {
            ExplorationRepository r = new ExplorationRepository(db);
            r.runBackupTransaction(() -> {
                assertEquals(1, r.importVisitedCells(Collections.singletonList(
                        new VisitedCellEntity("synthetic-cell", 1000L, "original"))));
                assertEquals(1, r.importSessions(Collections.singletonList(
                        new SessionEntity("s", 1000L, 2000L, 10, 1, 1, "original"))));
                assertEquals(1L, r.importGpsPoints(Collections.singletonList(
                        new GpsPointEntity("p", "s", 1500L, 0, 0, 5, null,
                                null, "original", false, null, "accuracy"))));
                assertEquals(1, r.importDiscoveries(Collections.singletonList(
                        new DiscoveryEntity("d", "original", "park", null,
                                0, 0, "synthetic-cell", null, "original"))));
                return null;
            });
            JSONObject before = exportJson(r);
            r.runBackupTransaction(() -> {
                assertEquals(0, r.importVisitedCells(Collections.singletonList(
                        new VisitedCellEntity("synthetic-cell", 9000L, "replacement"))));
                assertEquals(0, r.importSessions(Collections.singletonList(
                        new SessionEntity("s", 9000L, null, 99, 9, 9, "replacement"))));
                assertEquals(0L, r.importGpsPoints(Collections.singletonList(
                        new GpsPointEntity("p", "s", 9999L, 1, 1, 20, 5f,
                                20.0, "replacement", true, "other", null))));
                assertEquals(0, r.importDiscoveries(Collections.singletonList(
                        new DiscoveryEntity("d", "replacement", "museum", "other",
                                1, 1, "other", 9000L, "replacement"))));
                return null;
            });
            assertEquals(1, r.countVisitedCells());
            assertEquals(1, r.countSessions());
            assertEquals(1L, r.countGpsPoints());
            assertEquals(1, r.countDiscoveries());
            assertEquals(Long.valueOf(1000L), r.loadVisitedCells().get(0).firstSeenAtMs);
            assertEquals("original", r.loadVisitedCells().get(0).source);
            SessionEntity session = r.loadSessions().get(0);
            assertEquals(1000L, session.startedAtMs);
            assertEquals(Long.valueOf(2000L), session.endedAtMs);
            assertEquals(10.0, session.distanceM, 0.0);
            assertEquals(1L, session.acceptedPoints);
            assertEquals(1L, session.newCells);
            GpsPointEntity point = r.loadGpsPoints().get(0);
            assertEquals(1500L, point.timestampMs);
            assertEquals(0.0, point.latitude, 0.0);
            assertEquals("original", point.provider);
            assertFalse(point.acceptedForExploration);
            assertNull(point.h3);
            DiscoveryEntity discovery = r.loadDiscoveries().get(0);
            assertEquals("original", discovery.name);
            assertEquals("park", discovery.category);
            assertNull(discovery.discoveredAtMs);
            JSONObject after = exportJson(r);
            for (String array : new String[]{"visited_cells", "sessions", "gps_points", "discoveries"}) {
                assertEquals("Existing record changed in " + array,
                        before.getJSONArray(array).toString(), after.getJSONArray(array).toString());
            }
        } finally {
            db.close();
        }
    }

    @Test public void denseExportIncludesEveryRowAcrossAllFourPagedArrays() throws Exception {
        File output = File.createTempFile("dense-backup-", ".json", context().getCacheDir());
        RoamglyphDatabase db = database();
        try {
            ExplorationRepository r = new ExplorationRepository(db);
            final int cells = 30_000, rows = 1_001;
            // Synthetic storage-only IDs: no assertion of native H3 validity.
            r.runBackupTransaction(() -> {
                for (int start = 0; start < cells; start += 1000) {
                    List<VisitedCellEntity> batch = new ArrayList<>();
                    for (int i = start; i < Math.min(cells, start + 1000); i++) {
                        batch.add(new VisitedCellEntity("cell-" + i, null, "synthetic"));
                    }
                    assertEquals(batch.size(), r.importVisitedCells(batch));
                }
                List<SessionEntity> sessions = new ArrayList<>();
                List<GpsPointEntity> points = new ArrayList<>();
                List<DiscoveryEntity> discoveries = new ArrayList<>();
                for (int i = 0; i < rows; i++) {
                    sessions.add(new SessionEntity("s-" + i, 1000L + i, null, 0, 0, 0, "synthetic"));
                    points.add(new GpsPointEntity("p-" + i, "s-" + i, 2000L + i,
                            0, 0, 50, null, null, null, false, null, "accuracy"));
                    discoveries.add(new DiscoveryEntity("d-" + i, "synthetic", "park", null,
                            0, 0, "cell-" + i, null, "synthetic"));
                }
                assertEquals(rows, r.importSessions(sessions));
                assertEquals((long) rows, r.importGpsPoints(points));
                assertEquals(rows, r.importDiscoveries(discoveries));
                return null;
            });
            long start = SystemClock.elapsedRealtime();
            BackupManager.ExportResult result;
            try (FileOutputStream out = new FileOutputStream(output)) {
                result = BackupManager.exportBackup(out, r);
            }
            long elapsed = SystemClock.elapsedRealtime() - start;
            assertEquals(cells, result.cells);
            assertEquals(rows, result.sessions);
            assertEquals((long) rows, result.gpsPoints);
            assertEquals(rows, result.discoveries);
            JSONObject json = new JSONObject(new String(Files.readAllBytes(output.toPath()),
                    StandardCharsets.UTF_8));
            assertEveryId(json.getJSONArray("visited_cells"), "h3", "cell-", cells);
            assertEveryId(json.getJSONArray("sessions"), "session_id", "s-", rows);
            assertEveryId(json.getJSONArray("gps_points"), "point_id", "p-", rows);
            assertEveryId(json.getJSONArray("discoveries"), "discovery_id", "d-", rows);
            assertEquals(cells, json.getInt("cell_count"));
            assertEquals(rows, json.getInt("session_count"));
            assertEquals(rows, json.getInt("gps_point_count"));
            assertEquals(rows, json.getInt("discovery_count"));
            Log.i("RoamGlyphBackupTest", "Synthetic dense export bytes=" + output.length()
                    + " elapsedMs=" + elapsed);
        } finally {
            try {
                db.close();
            } finally {
                Files.deleteIfExists(output.toPath());
            }
        }
    }

    private static void assertEveryId(JSONArray array, String field, String prefix, int count)
            throws Exception {
        assertEquals(count, array.length());
        boolean[] seen = new boolean[count];
        for (int i = 0; i < array.length(); i++) {
            String id = array.getJSONObject(i).getString(field);
            assertTrue(id.startsWith(prefix));
            int n = Integer.parseInt(id.substring(prefix.length()));
            assertTrue(n >= 0 && n < count);
            assertFalse("Duplicate " + id, seen[n]);
            seen[n] = true;
        }
        for (boolean present : seen) assertTrue(present);
    }

    @Test public void nativeArmV1V2V3RestoreAndRepeat() throws Exception {
        // The pinned Android H3 AAR ships ARM/ARM64 only. Never turn an ABI
        // skip into evidence of native restore. On ARM, loader failure fails.
        assumeTrue("Native H3 Android requires ARM/ARM64",
                Build.SUPPORTED_ABIS.length > 0 && Build.SUPPORTED_ABIS[0].startsWith("arm"));
        H3Core h3 = H3Core.newSystemInstance();
        String cell = h3.latLngToCellAddress(0, 0, 13);
        File file = File.createTempFile("native-backup-", ".json", context().getCacheDir());
        RoamglyphDatabase db = database();
        RoamglyphDatabase restored = database();
        try {
            ExplorationRepository r = new ExplorationRepository(db);
            ExplorationRepository target = new ExplorationRepository(restored);
            JSONObject legacy = new JSONObject().put("format", "roamglyph-history")
                    .put("version", 1).put("h3_resolution", 13)
                    .put("cells", new JSONArray().put(cell));
            write(file, legacy);
            assertEquals(1, BackupManager.importBackup(file, r, h3).newCells);
            assertEquals(0, BackupManager.importBackup(file, r, h3).newCells);
            assertNull(r.loadVisitedCells().get(0).firstSeenAtMs);

            r.importSessions(Collections.singletonList(
                    new SessionEntity("s", 1000L, null, 0, 1, 1, "local")));
            r.importGpsPoints(Collections.singletonList(
                    new GpsPointEntity("p", "s", 1500L, 0, 0, 5, 1f, 2.0,
                            "gps", true, cell, null)));
            r.importDiscoveries(Collections.singletonList(new DiscoveryEntity(
                    "d", "Synthetic", "park", null, 0, 0, cell, null, "local")));
            try (FileOutputStream out = new FileOutputStream(file)) {
                BackupManager.exportBackup(out, r);
            }
            JSONObject v3 = new JSONObject(new String(Files.readAllBytes(file.toPath()),
                    StandardCharsets.UTF_8));
            JSONObject v2 = new JSONObject(v3.toString()).put("version", 2);
            v2.remove("discoveries");
            v2.remove("discovery_count");
            write(file, v2);
            BackupManager.ImportResult two = BackupManager.importBackup(file, target, h3);
            assertEquals(1, two.newCells);
            assertEquals(1, two.newSessions);
            assertEquals(1L, two.newGpsPoints);
            assertEquals(0, two.newDiscoveries);
            write(file, v3);
            assertEquals(1, BackupManager.importBackup(file, target, h3).newDiscoveries);
            BackupManager.ImportResult again = BackupManager.importBackup(file, target, h3);
            assertEquals(0, again.newCells);
            assertEquals(0, again.newSessions);
            assertEquals(0L, again.newGpsPoints);
            assertEquals(0, again.newDiscoveries);
            assertEquals(1, target.countVisitedCells());
            assertEquals(1, target.countSessions());
            assertEquals(1L, target.countGpsPoints());
            assertEquals(1, target.countDiscoveries());
            assertNull(target.loadSessions().get(0).endedAtMs);
            assertEquals("import-v2", target.loadSessions().get(0).source);
            assertEquals(cell, target.loadGpsPoints().get(0).h3);
            assertEquals(Float.valueOf(1f), target.loadGpsPoints().get(0).speedMps);
            assertEquals(Double.valueOf(2.0), target.loadGpsPoints().get(0).altitudeM);
            assertNull(target.loadDiscoveries().get(0).discoveredAtMs);

            // V3 also has to restore a fresh database, not just fill in
            // discoveries after the older format was already imported.
            RoamglyphDatabase complete = database();
            try {
                ExplorationRepository fresh = new ExplorationRepository(complete);
                BackupManager.ImportResult three = BackupManager.importBackup(file, fresh, h3);
                assertEquals(1, three.newCells);
                assertEquals(1, three.newSessions);
                assertEquals(1L, three.newGpsPoints);
                assertEquals(1, three.newDiscoveries);
                JSONObject expected = exportJson(target);
                JSONObject actual = exportJson(fresh);
                for (String array : new String[]{"visited_cells", "sessions", "gps_points", "discoveries"}) {
                    assertEquals(expected.getJSONArray(array).toString(),
                            actual.getJSONArray(array).toString());
                }
            } finally {
                complete.close();
            }
            JSONObject invalid = new JSONObject(v3.toString());
            invalid.getJSONArray("gps_points").getJSONObject(0)
                    .put("h3", h3.latLngToCellAddress(1, 1, 13));
            write(file, invalid);
            assertThrows(IOException.class, () -> BackupManager.importBackup(file, target, h3));
            assertEquals(1L, target.countGpsPoints());
            assertEquals(cell, target.loadGpsPoints().get(0).h3);
        } finally {
            try {
                db.close();
            } finally {
                try {
                    restored.close();
                } finally {
                    Files.deleteIfExists(file.toPath());
                }
            }
        }
    }

    private static JSONObject exportJson(ExplorationRepository repository) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        BackupManager.exportBackup(bytes, repository);
        return new JSONObject(bytes.toString("UTF-8"));
    }

    private static void write(File file, JSONObject object) throws IOException {
        Files.write(file.toPath(), object.toString().getBytes(StandardCharsets.UTF_8));
    }
}
