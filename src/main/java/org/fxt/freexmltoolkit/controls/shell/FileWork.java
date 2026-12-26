package org.fxt.freexmltoolkit.controls.shell;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

import javafx.application.Platform;
import javafx.scene.Node;

import org.fxt.freexmltoolkit.FxtGui;
import org.fxt.freexmltoolkit.service.telemetry.Telemetry;

/**
 * File access of panels, views and dialogs: the work runs on a worker thread, its result or failure comes back on the
 * FX thread. A folder on a network drive that answers slowly (or not at all) otherwise freezes the whole window.
 * {@code FxFileAccessGuardTest} reports file access in the UI classes that does not go through here.
 */
public final class FileWork {

    /** Writes a file; runs on a worker thread. */
    @FunctionalInterface
    public interface Writer {
        void writeTo(Path target) throws Exception;
    }

    /** The last write per target: a second save of the same file waits for the first, so they land in order. */
    private static final Map<Path, CompletableFuture<Void>> WRITES = new ConcurrentHashMap<>();

    private FileWork() {
    }

    /**
     * Runs {@code work} on a worker thread. Call on the FX thread.
     *
     * @param busy   disabled while the work runs, may be {@code null}
     * @param work   the file access; must not touch the scene graph
     * @param done   gets the result, on the FX thread
     * @param failed gets the failure, on the FX thread
     * @return completes on the FX thread after {@code done} ({@code true}) or {@code failed} ({@code false}) ran
     */
    public static <T> CompletableFuture<Boolean> run(Node busy, Callable<T> work, Consumer<? super T> done,
                                                     Consumer<? super Exception> failed) {
        return start(CompletableFuture.completedFuture(null), busy, work, done, failed);
    }

    /**
     * Writes {@code target} on a worker thread, after any earlier write of the same file. Call on the FX thread.
     *
     * @see #run(Node, Callable, Consumer, Consumer)
     */
    public static CompletableFuture<Boolean> write(Node busy, Path target, Writer writer, Runnable done,
                                                   Consumer<? super Exception> failed) {
        Path key = target.toAbsolutePath().normalize();
        CompletableFuture<Void> written = new CompletableFuture<>();
        CompletableFuture<Void> previous = WRITES.put(key, written);
        CompletableFuture<Boolean> result = start(previous == null ? CompletableFuture.completedFuture(null) : previous,
                busy, () -> {
                    try {
                        writer.writeTo(target);
                        return null;
                    } finally {
                        written.complete(null);
                        WRITES.remove(key, written);
                    }
                }, ignored -> done.run(), failed);
        result.whenComplete((ok, error) -> written.complete(null)); // the worker never started
        return result;
    }

    private static <T> CompletableFuture<Boolean> start(CompletableFuture<Void> after, Node busy, Callable<T> work,
                                                        Consumer<? super T> done, Consumer<? super Exception> failed) {
        // a control whose disabled state is bound decides for itself
        Node locked = busy == null || busy.disableProperty().isBound() ? null : busy;
        boolean focused = locked != null && locked.isFocused();
        boolean wasDisabled = locked != null && locked.isDisable();
        if (locked != null) {
            locked.setDisable(true);
        }
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        Runnable task = () -> {
            T value = null;
            Throwable failure = null;
            try {
                value = work.call();
            } catch (Throwable t) { // also an Error: the control must not stay locked
                failure = t;
            }
            T got = value;
            Throwable error = failure;
            Platform.runLater(() -> {
                if (locked != null) {
                    locked.setDisable(wasDisabled);
                    if (focused && locked.getScene() != null && locked.getScene().getFocusOwner() == null) {
                        locked.requestFocus();
                    }
                }
                try {
                    if (error == null) {
                        done.accept(got);
                    } else if (error instanceof Exception e) {
                        failed.accept(e);
                    } else {
                        Telemetry.reportUnexpected(error, "ui.file_work");
                        failed.accept(new java.io.IOException(error));
                    }
                } finally {
                    result.complete(error == null);
                }
            });
        };
        after.whenComplete((ignored, e) -> {
            try {
                FxtGui.executorService.submit(task);
            } catch (RejectedExecutionException shuttingDown) {
                task.run(); // the application closes: a save still has to land
            }
        });
        return result;
    }
}
