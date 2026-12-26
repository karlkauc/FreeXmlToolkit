package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** A network request on the FX thread freezes the window: tests fail on it (users get a log entry). */
class ConnectionServiceFxThreadTest {

    private static final URI ADDRESS = URI.create("http://127.0.0.1:9/none");

    @BeforeAll
    static void services() {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
    }

    /** Runs {@code request} on a thread with the FX thread's name (no toolkit needed). */
    private static Throwable onFxThread(org.junit.jupiter.api.function.Executable request) throws Exception {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread thread = new Thread(() -> {
            try {
                request.execute();
            } catch (Throwable t) {
                failure.set(t);
            }
        }, "JavaFX Application Thread");
        thread.start();
        thread.join(10_000);
        return failure.get();
    }

    @Test
    void aRequestOnTheFxThreadFailsInTests() throws Exception {
        ConnectionService service = ConnectionServiceImpl.getInstance();
        for (org.junit.jupiter.api.function.Executable request : java.util.List.<org.junit.jupiter.api.function.Executable>of(
                () -> service.openConnection(ADDRESS), () -> service.fetchBinary(ADDRESS),
                () -> service.executeHttpRequest(ADDRESS))) {
            Throwable failure = onFxThread(request);
            assertNotNull(failure);
            assertTrue(failure instanceof AssertionError && failure.getMessage().contains("JavaFX Application Thread"),
                    String.valueOf(failure));
        }
    }

    @Test
    void aWorkerMayUseTheNetwork() {
        // nothing listens there: the request itself fails, not the thread check
        assertThrows(Exception.class, () -> ConnectionServiceImpl.getInstance().fetchBinary(ADDRESS));
    }
}
