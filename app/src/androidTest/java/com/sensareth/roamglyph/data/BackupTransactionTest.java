package com.sensareth.roamglyph.data;

import androidx.room.Room;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import org.json.JSONObject;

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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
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

}
