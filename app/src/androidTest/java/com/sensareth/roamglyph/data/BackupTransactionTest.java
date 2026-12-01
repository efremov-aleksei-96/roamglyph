package com.sensareth.roamglyph.data;

import androidx.room.Room;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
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
            repository.runAtomicImport(() -> {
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
            repository.runAtomicImport(() -> {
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
            int sessions = repository.runAtomicImport(() -> {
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
}
