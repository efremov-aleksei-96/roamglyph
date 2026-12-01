package com.sensareth.roamglyph.data;

import androidx.room.Room;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import org.json.JSONObject;
import com.sensareth.roamglyph.history.GpxExporter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.Collections;
import java.util.ArrayList;
import java.util.List;
import java.io.File;
import java.io.StringReader;
import android.util.JsonReader;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.fail;

@RunWith(AndroidJUnit4.class)
public final class BackupTransactionTest {
    private RoamglyphDatabase database;
    private ExplorationRepository repository;

    @Before public void setup() {
        database = Room.inMemoryDatabaseBuilder(
                InstrumentationRegistry.getInstrumentation().getTargetContext(),
                RoamglyphDatabase.class
        ).build();
        repository = new ExplorationRepository(database);
        insert("existing");
    }

    @After public void close() {
        if (database != null) database.close();
    }

    private void insert(String id) {
        repository.importSessions(Collections.singletonList(new SessionEntity(
                id, 1_000L, 2_000L, 0.0, 0L, 0L, "synthetic-test"
        )));
        repository.importCells(Collections.singleton("synthetic-" + id),
                null, "synthetic-test");
    }

    private void assertOriginalOnly() {
        assertEquals(1, repository.countSessions());
        assertEquals(1, repository.countVisitedCells());
        assertEquals("existing", repository.loadSessions().get(0).sessionId);
        assertTrue(repository.loadVisitedCellIds().contains("synthetic-existing"));
    }

    @Test public void checkedFailureRollsBackAllBatches() throws IOException {
        try {
            repository.runBackupTransaction(() -> {
                insert("first");
                insert("second");
                throw new IOException("injected late import failure");
            });
            fail("Expected import failure");
        } catch (IOException expected) {
            assertEquals("injected late import failure", expected.getMessage());
        }
        assertOriginalOnly();
    }

    @Test public void uncheckedFailureRollsBackAllBatches() throws IOException {
        try {
            repository.runBackupTransaction(() -> {
                insert("first");
                throw new IllegalStateException("injected database failure");
            });
            fail("Expected database failure");
        } catch (IllegalStateException expected) {
            assertEquals("injected database failure", expected.getMessage());
        }
        assertOriginalOnly();
    }

    @Test public void successfulImportCommitsAndRemainsIdempotent() throws IOException {
        for (int attempt = 0; attempt < 2; attempt++) {
            int sessions = repository.runBackupTransaction(() -> {
                insert("first");
                insert("second");
                return repository.countSessions();
            });
            assertEquals(3, sessions);
        }
        assertEquals(3, repository.countSessions());
        assertEquals(3, repository.countVisitedCells());
        assertTrue(repository.loadVisitedCellIds().contains("synthetic-existing"));
    }

    @Test public void exportUsesOneSnapshotAndCounts() throws Exception {
        ExecutorService writer = Executors.newSingleThreadExecutor();
        CountDownLatch exportWriting = new CountDownLatch(1);
        CountDownLatch writerStarted = new CountDownLatch(1);
        AtomicBoolean observedTransaction = new AtomicBoolean(false);
        Future<?> concurrent = writer.submit(() -> {
            try {
                if (!exportWriting.await(10, TimeUnit.SECONDS)) {
                    throw new AssertionError("Export did not write");
                }
                writerStarted.countDown();
                insert("concurrent");
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new AssertionError(error);
            }
        });

        ByteArrayOutputStream bytes = new ByteArrayOutputStream() {
            @Override public synchronized void write(byte[] data, int offset, int length) {
                if (observedTransaction.compareAndSet(false, true)) {
                    assertTrue("Export must hold one Room transaction", database.inTransaction());
                    exportWriting.countDown();
                    try {
                        assertTrue("Concurrent writer did not start",
                                writerStarted.await(10, TimeUnit.SECONDS));
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(error);
                    }
                }
                super.write(data, offset, length);
            }
        };
        try {
            BackupManager.ExportResult result = BackupManager.exportBackup(bytes, repository);
            concurrent.get(10, TimeUnit.SECONDS);
            assertTrue(observedTransaction.get());
            assertFalse(database.inTransaction());
            JSONObject json = new JSONObject(bytes.toString("UTF-8"));
            assertEquals(1, result.cells);
            assertEquals(1, result.sessions);
            assertEquals(0L, result.gpsPoints);
            assertEquals(0, result.discoveries);
            assertEquals(result.cells, json.getInt("cell_count"));
            assertEquals(result.sessions, json.getInt("session_count"));
            assertEquals(result.cells, json.getJSONArray("visited_cells").length());
            assertEquals(result.sessions, json.getJSONArray("sessions").length());
            assertEquals("existing", json.getJSONArray("sessions")
                    .getJSONObject(0).getString("session_id"));
            assertEquals("synthetic-existing", json.getJSONArray("visited_cells")
                    .getJSONObject(0).getString("h3"));
            assertEquals(2, repository.countSessions());
            assertEquals(2, repository.countVisitedCells());
        } finally {
            exportWriting.countDown();
            writer.shutdownNow();
            assertTrue(writer.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test public void exportFailureReleasesTransaction() throws IOException {
        try {
            BackupManager.exportBackup(new OutputStream() {
                @Override public void write(int value) throws IOException {
                    assertTrue(database.inTransaction());
                    throw new IOException("injected export failure");
                }
            }, repository);
            fail("Expected output failure");
        } catch (IOException expected) {
            assertEquals("injected export failure", expected.getMessage());
        }
        assertFalse(database.inTransaction());
        assertOriginalOnly();
        insert("after-failure");
        assertEquals(2, repository.countSessions());
        assertEquals(2, repository.countVisitedCells());
    }


    @Test public void rejectsAmbiguousBackupDocuments() throws Exception {
        String valid = "{\"format\":\"roamglyph-backup\",\"version\":3,"
                + "\"h3_resolution\":13,\"visited_cells\":[],\"sessions\":[],"
                + "\"gps_points\":[],\"discoveries\":[]}";
        File file = File.createTempFile("backup-header-test-", ".json",
                InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir());
        try {
            Files.write(file.toPath(), valid.getBytes(StandardCharsets.UTF_8));
            assertEquals(3, BackupManager.readHeader(file).version);
            for (String malformed : new String[]{
                    valid.replace("\"version\":3", "\"version\":2,\"version\":3"),
                    valid.replace("\"sessions\":[]", "\"sessions\":[],\"sessions\":[]"),
                    valid + "{}"
            }) {
                Files.write(file.toPath(), malformed.getBytes(StandardCharsets.UTF_8));
                assertThrows(IOException.class, () -> BackupManager.readHeader(file));
            }
            assertOriginalOnly();
        } finally {
            Files.deleteIfExists(file.toPath());
        }
    }

    private GpsPointEntity syntheticPoint(String id, long time, boolean accepted) {
        return new GpsPointEntity(id, "existing", time, 0, 0, 5f,
                null, null, "synthetic", accepted, accepted ? "synthetic-cell" : null,
                accepted ? null : "accuracy");
    }

    @Test public void gpxUsesOneSnapshotAcrossPages() throws Exception {
        List<GpsPointEntity> points = new ArrayList<>();
        for (int i = 0; i < 1001; i++) {
            points.add(syntheticPoint("p" + i, 1000L + i, true));
        }
        points.add(syntheticPoint("rejected", 1500L, false));
        points.add(syntheticPoint("future", 3001L, true));
        repository.importGpsPoints(points);

        ExecutorService writer = Executors.newSingleThreadExecutor();
        CountDownLatch exportWriting = new CountDownLatch(1);
        CountDownLatch writerStarted = new CountDownLatch(1);
        AtomicBoolean observedTransaction = new AtomicBoolean(false);
        Future<?> concurrent = writer.submit(() -> {
            try {
                if (!exportWriting.await(10, TimeUnit.SECONDS)) {
                    throw new AssertionError("GPX did not write");
                }
                writerStarted.countDown();
                repository.importGpsPoints(Collections.singletonList(
                        syntheticPoint("concurrent", 999L, true)));
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new AssertionError(error);
            }
        });
        ByteArrayOutputStream bytes = new ByteArrayOutputStream() {
            @Override public synchronized void write(byte[] data, int offset, int length) {
                if (observedTransaction.compareAndSet(false, true)) {
                    assertTrue("GPX must hold one Room transaction", database.inTransaction());
                    exportWriting.countDown();
                    try {
                        assertTrue(writerStarted.await(10, TimeUnit.SECONDS));
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(error);
                    }
                }
                super.write(data, offset, length);
            }
        };
        try {
            GpxExporter.ExportResult result = GpxExporter.exportSession(
                    bytes, repository, repository.loadSessions().get(0), 3000L, "Synthetic");
            concurrent.get(10, TimeUnit.SECONDS);
            assertTrue(observedTransaction.get());
            assertFalse(database.inTransaction());
            assertEquals(1001L, result.points);
            assertEquals(1, result.segments);
            String gpx = bytes.toString("UTF-8");
            assertEquals(1001, gpx.split("<trkpt ", -1).length - 1);
            assertTrue(gpx.endsWith("</gpx>\n"));
            assertEquals(1002L, repository.countAcceptedGpsPointsForSession("existing", 3000L));
        } finally {
            exportWriting.countDown();
            writer.shutdownNow();
            assertTrue(writer.awaitTermination(10, TimeUnit.SECONDS));
        }
    }


    @Test public void rejectsDuplicateFieldsInsideBackupRecords() throws Exception {
        try (JsonReader reader = new JsonReader(new StringReader(
                "{\"h3\":\"first\",\"h3\":\"second\"}"))) {
            assertThrows(IOException.class, () -> BackupManager.readVisitedCell(reader, null));
        }
        try (JsonReader reader = new JsonReader(new StringReader(
                "{\"session_id\":\"first\",\"session_id\":\"second\",\"started_at_ms\":1}"))) {
            assertThrows(IOException.class, () -> BackupManager.readSession(reader, false));
        }
        try (JsonReader reader = new JsonReader(new StringReader(
                "{\"point_id\":\"p\",\"session_id\":\"s\",\"timestamp_ms\":1,"
                + "\"latitude\":0,\"latitude\":1,\"longitude\":0}"))) {
            assertThrows(IOException.class, () -> BackupManager.readGpsPoint(reader));
        }
        try (JsonReader reader = new JsonReader(new StringReader(
                "{\"discovery_id\":\"d\",\"name\":\"first\",\"name\":\"second\","
                + "\"category\":\"c\",\"latitude\":0,\"longitude\":0,\"h3\":\"cell\"}"))) {
            assertThrows(IOException.class, () -> BackupManager.readDiscovery(reader));
        }
        // Unknown unique fields remain forward-compatible.
        try (JsonReader reader = new JsonReader(new StringReader(
                "{\"h3\":\"cell\",\"future_field\":true}"))) {
            assertEquals("cell", BackupManager.readVisitedCell(reader, null).h3);
        }
    }


    @Test public void restoredOpenSessionsKeepUnknownEndAndNeverAccumulateTime() throws Exception {
        SessionEntity imported;
        try (JsonReader reader = new JsonReader(new StringReader(
                "{\"session_id\":\"restored\",\"started_at_ms\":1000,"
                + "\"ended_at_ms\":null,\"distance_m\":123.5,\"accepted_points\":2,"
                + "\"new_cells\":7,\"source\":\"local\"}"))) {
            imported = BackupManager.readSession(reader, true);
        }
        SessionEntity interrupted = new SessionEntity(
                "interrupted", 1000L, null, 0, 0, 0, "local");
        SessionEntity active = new SessionEntity(
                "live", 1000L, null, 0, 0, 0, "local");
        repository.importSessions(java.util.Arrays.asList(imported, interrupted, active));

        assertNull(imported.endedAtMs);
        assertNull(imported.knownDurationMs(11_000L, "restored"));
        assertFalse(imported.isActive("restored"));
        assertNull(interrupted.knownDurationMs(11_000L, "live"));
        assertTrue(active.isActive("live"));
        assertEquals(Long.valueOf(10_000L), active.knownDurationMs(11_000L, "live"));
        assertEquals(1000L, repository.loadHistoryStats(10, 11_000L, null).trackedDurationMs);
        assertEquals(1000L, repository.loadHistoryStats(10, 99_000L, "restored").trackedDurationMs);
        assertEquals(11_000L, repository.loadHistoryStats(10, 11_000L, "live").trackedDurationMs);

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        BackupManager.exportBackup(bytes, repository);
        org.json.JSONArray sessions = new JSONObject(bytes.toString("UTF-8"))
                .getJSONArray("sessions");
        JSONObject restored = null;
        for (int j = 0; j < sessions.length(); j++) {
            JSONObject item = sessions.getJSONObject(j);
            if ("restored".equals(item.getString("session_id"))) restored = item;
        }
        assertTrue(restored != null);
        assertTrue(restored.has("ended_at_ms") && restored.isNull("ended_at_ms"));
        assertEquals(1000L, restored.getLong("started_at_ms"));
        assertEquals(123.5, restored.getDouble("distance_m"), 0.0);
        assertEquals(2L, restored.getLong("accepted_points"));
        assertEquals(7L, restored.getLong("new_cells"));

        assertEquals("live", repository.ensureSession("live", 12_000L));
        assertFalse("restored".equals(repository.ensureSession("restored", 12_000L)));
        assertEquals(5, repository.countSessions());
        assertEquals(1000L, repository.loadHistoryStats(10, 99_000L, null).trackedDurationMs);
    }

}
