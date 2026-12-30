package org.fxt.freexmltoolkit.service.ai.agent;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/** Runs work that depends on what a model wrote (its expressions, its stylesheet) for a limited time. */
final class TimeLimit {

    /** For work without a limit of its own. */
    static final Duration DEFAULT = Duration.ofSeconds(30);

    private TimeLimit() {
    }

    /** The work gave no result; the message says why, without anything the work computed. */
    static final class NotFinishedException extends Exception {
        private static final long serialVersionUID = 1L;

        NotFinishedException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** Saxon cannot be interrupted inside one expression: such a thread is left behind (virtual, so a daemon). */
    static <T> T run(Duration limit, Supplier<T> work) throws NotFinishedException {
        CompletableFuture<T> future = new CompletableFuture<>();
        Thread worker = Thread.ofVirtual().name("fxt-ai-check").start(() -> {
            try {
                future.complete(work.get());
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        try {
            return future.get(limit.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            worker.interrupt();
            throw new NotFinishedException("the check did not finish within " + limit.toSeconds() + " s", e);
        } catch (InterruptedException e) {
            worker.interrupt();
            Thread.currentThread().interrupt();
            throw new NotFinishedException("the check was cancelled", e);
        } catch (ExecutionException e) {
            throw new NotFinishedException("the check failed: " + e.getCause().getClass().getSimpleName(), e);
        }
    }
}
