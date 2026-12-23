package org.fxt.freexmltoolkit.app;

import java.nio.file.Path;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.controls.shell.editor.ViewMode;

/**
 * The training run for the startup cache that the packages ship ({@code fxt.aot}, JDK 25 AOT cache,
 * JEP 483/514/515). The build starts the finished app image once with
 * {@code -XX:AOTCacheOutput=…/fxt.aot -Dfxt.aot.training=true}; the JVM records every class loaded and
 * linked until it exits and writes the cache, which later starts map instead of loading the classes
 * again (Linux measurement: window after 1.7 s instead of 3.6 s).
 *
 * <p>The run does what a first session does: the shell comes up, then the bundled example
 * ({@link org.fxt.freexmltoolkit.controls.shell.editor.ExampleFiles}) is opened and shown in each view
 * mode, validated, edited, a dialog is shown, then an XSD in its diagram and overview, an XSLT, and the
 * application exits. What is not used here is loaded from the JARs at its first use, on the FX thread: on a
 * slow disk the first validation, the first keystrokes and the first dialog stalled for 2-4 s each. Steps are spaced so
 * that the asynchronous loading of each one finishes; a failing step is logged and skipped. While it
 * runs there is no telemetry, no single-instance hand-over, no update check and no plugin startup task
 * (they would go to the network on the build machine); the build passes its own {@code user.home}.
 */
public final class AotTraining {

    private static final Logger logger = LogManager.getLogger(AotTraining.class);

    /** System property that turns the training run on. */
    public static final String PROPERTY = "fxt.aot.training";

    /** The run ends by itself after this time even if a step hangs (the JVM still writes the cache). */
    static final long DEADLINE_MS = 90_000;

    /** What the training does with the shell. */
    public interface Host {
        /** Opens a file in the editor. */
        void open(Path file);

        /** Switches the active document to a view mode. */
        void viewMode(ViewMode mode);

        /** Validates the active document as the toolbar button does. */
        void validate();

        /** Types into the active document (validation while typing follows by itself); nothing is saved. */
        void edit();

        /** Shows a confirmation like the one for unsaved changes, without waiting for an answer. */
        void showDialog();

        /** Closes the confirmation again. */
        void closeDialog();

        /** Ends the application normally (the JVM writes the cache on exit). */
        void exit();
    }

    /**
     * One step of the run.
     *
     * @param delayMs time to wait before the step (after the previous one)
     * @param name    for the log
     * @param action  what it does
     */
    record Step(long delayMs, String name, Consumer<Host> action) {
    }

    private AotTraining() {
    }

    /** @return whether this process is the build's training run */
    public static boolean isActive() {
        return Boolean.getBoolean(PROPERTY);
    }

    /**
     * Called first in {@code main} of a training run: no telemetry and no hand-over to a running
     * instance (the build machine may run the application too).
     */
    public static void prepareProcess() {
        System.setProperty("fxt.telemetry.disabled", "true");
        System.setProperty("fxt.multiInstance", "true");
    }

    /**
     * The steps of the run for the example in {@code exampleDir} ({@code order.xml}, {@code order.xsd},
     * {@code order-summary.xslt}).
     */
    static List<Step> steps(Path exampleDir) {
        Path xml = exampleDir.resolve("order.xml");
        Path xsd = exampleDir.resolve("order.xsd");
        Path xslt = exampleDir.resolve("order-summary.xslt");
        return List.of(
                // the shell's own startup tasks first (EditorWarmUp runs after 1 s)
                new Step(3_000, "open XML", h -> h.open(xml)),
                new Step(2_500, "XML tree", h -> h.viewMode(ViewMode.TREE)),
                new Step(1_500, "XML grid", h -> h.viewMode(ViewMode.GRAPHIC)),
                new Step(1_500, "XML text", h -> h.viewMode(ViewMode.TEXT)),
                new Step(1_000, "validate", Host::validate),
                new Step(2_000, "edit", Host::edit),
                new Step(2_500, "show dialog", Host::showDialog),
                new Step(1_500, "close dialog", Host::closeDialog),
                new Step(1_000, "open XSD", h -> h.open(xsd)),
                new Step(2_500, "XSD diagram", h -> h.viewMode(ViewMode.GRAPHIC)),
                new Step(1_500, "XSD overview", h -> h.viewMode(ViewMode.OVERVIEW)),
                new Step(1_500, "XSD text", h -> h.viewMode(ViewMode.TEXT)),
                new Step(1_000, "open XSLT", h -> h.open(xslt)),
                new Step(2_500, "exit", Host::exit));
    }

    /**
     * Runs {@code steps} one after the other.
     *
     * @param scheduler runs the action after the delay in milliseconds (on the FX thread in the
     *                  application, at once in tests)
     */
    static void run(List<Step> steps, Host host, BiConsumer<Long, Runnable> scheduler) {
        runFrom(0, steps, host, scheduler);
    }

    private static void runFrom(int index, List<Step> steps, Host host, BiConsumer<Long, Runnable> scheduler) {
        if (index >= steps.size()) {
            return;
        }
        Step step = steps.get(index);
        scheduler.accept(step.delayMs(), () -> {
            try {
                logger.info("AOT training: {}", step.name());
                step.action().accept(host);
            } catch (RuntimeException | LinkageError e) {
                logger.warn("AOT training step '{}' failed", step.name(), e);
            }
            runFrom(index + 1, steps, host, scheduler);
        });
    }

    /**
     * Starts the run in the application, once the main window is shown (call on the FX thread).
     *
     * @param host the shell
     */
    public static void start(Host host) {
        Thread deadline = new Thread(() -> {
            try {
                Thread.sleep(DEADLINE_MS);
            } catch (InterruptedException e) {
                return;
            }
            logger.warn("AOT training did not finish within {} ms, exiting", DEADLINE_MS);
            System.exit(0);
        }, "AotTraining-Deadline");
        deadline.setDaemon(true);
        deadline.start();
        Path exampleDir;
        try {
            exampleDir = org.fxt.freexmltoolkit.controls.shell.editor.ExampleFiles
                    .install(org.fxt.freexmltoolkit.controls.shell.editor.ExampleFiles.defaultTarget())
                    .getParent();
        } catch (java.io.IOException e) {
            logger.warn("AOT training without the example", e);
            run(List.of(new Step(5_000, "exit", Host::exit)), host, AotTraining::later);
            return;
        }
        run(steps(exampleDir), host, AotTraining::later);
    }

    private static void later(long delayMs, Runnable action) {
        javafx.animation.PauseTransition pause = new javafx.animation.PauseTransition(
                javafx.util.Duration.millis(delayMs));
        pause.setOnFinished(e -> action.run());
        pause.play();
    }
}
