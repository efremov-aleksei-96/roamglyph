package com.sensareth.roamglyph;

import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One tracking generation. Commands are submitted on the service main thread;
 * session identity is resolved and consumed only by the shared serial worker.
 */
final class TrackingRun {
    private final Executor serial;
    private boolean accepting = true;
    private String sessionId;

    TrackingRun(Executor serial) {
        this.serial = serial;
    }

    void start(Supplier<String> initialize, Consumer<String> ready) {
        serial.execute(() -> {
            sessionId = initialize.get();
            ready.accept(sessionId);
        });
    }

    boolean submit(Consumer<String> work) {
        if (!accepting) return false;
        serial.execute(() -> {
            if (sessionId != null) work.accept(sessionId);
        });
        return true;
    }

    void stop(Consumer<String> close, Runnable completed) {
        if (!accepting) return;
        accepting = false;
        serial.execute(() -> {
            try {
                if (sessionId != null) close.accept(sessionId);
            } finally {
                completed.run();
            }
        });
    }

    // Unexpected service destruction supplies no known end timestamp.
    void abandon() {
        accepting = false;
    }
}
