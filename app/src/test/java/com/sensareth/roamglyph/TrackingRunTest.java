package com.sensareth.roamglyph;

import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public final class TrackingRunTest {
    private final ArrayDeque<Runnable> tasks = new ArrayDeque<>();
    private final List<String> events = new ArrayList<>();

    private void drain() {
        while (!tasks.isEmpty()) tasks.removeFirst().run();
    }

    @Test public void stopBeforeInitializationClosesOldRunBeforeNewStart() {
        TrackingRun first = new TrackingRun(tasks::addLast);
        first.start(() -> "first", id -> events.add("ready:" + id));
        assertTrue(first.submit(id -> events.add("fix:" + id)));
        first.stop(id -> events.add("end:" + id), () -> events.add("stopped"));
        assertFalse(first.submit(id -> fail("post-stop fix accepted")));

        TrackingRun next = new TrackingRun(tasks::addLast);
        next.start(() -> "next", id -> events.add("ready:" + id));
        assertTrue(next.submit(id -> events.add("fix:" + id)));
        drain();

        assertEquals(Arrays.asList("ready:first", "fix:first", "end:first",
                "stopped", "ready:next", "fix:next"), events);
    }

    @Test public void destroyedRunDrainsOnlyPreviouslySubmittedWorkWithoutInventingEnd() {
        TrackingRun old = new TrackingRun(tasks::addLast);
        old.start(() -> "existing", id -> events.add("ready:" + id));
        assertTrue(old.submit(id -> events.add("old:" + id)));
        old.abandon();
        assertFalse(old.submit(id -> fail("destroyed run accepted a fix")));

        TrackingRun replacement = new TrackingRun(tasks::addLast);
        replacement.start(() -> "existing", id -> events.add("resume:" + id));
        assertTrue(replacement.submit(id -> events.add("new:" + id)));
        drain();

        assertEquals(Arrays.asList("ready:existing", "old:existing",
                "resume:existing", "new:existing"), events);
    }

    @Test public void failedOrAbsentInitializationNeverWritesOrClosesUnknownSession() {
        TrackingRun failed = new TrackingRun(tasks::addLast);
        failed.start(() -> null, id -> events.add("ready:" + id));
        assertTrue(failed.submit(id -> fail("no initialized session")));
        failed.stop(id -> fail("no initialized session to close"),
                () -> events.add("stopped"));
        TrackingRun unstarted = new TrackingRun(tasks::addLast);
        unstarted.stop(id -> fail("no initialized session to close"),
                () -> events.add("unstarted-stopped"));
        drain();
        assertEquals(Arrays.asList("ready:null", "stopped", "unstarted-stopped"), events);
    }

    @Test public void duplicateStopCannotCloseOrCompleteTwice() {
        TrackingRun run = new TrackingRun(tasks::addLast);
        run.start(() -> "s", id -> events.add("ready:" + id));
        run.stop(id -> events.add("end:" + id), () -> events.add("stopped"));
        run.stop(id -> fail("duplicate close"), () -> fail("duplicate completion"));
        drain();
        assertEquals(Arrays.asList("ready:s", "end:s", "stopped"), events);
    }
}
