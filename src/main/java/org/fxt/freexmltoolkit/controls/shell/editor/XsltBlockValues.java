package org.fxt.freexmltoolkit.controls.shell.editor;

import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import javax.xml.stream.XMLStreamException;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.util.Duration;

import org.apache.logging.log4j.LogManager;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.telemetry.ErrorReportingThreadPoolExecutor;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputNode;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputPaths;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputStructure;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValueRunner;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValues;
import org.reactfx.Subscription;

/**
 * Keeps the example values of a block view up to date: a pause after the last change of stylesheet, input or parameters it
 * runs a copy of the stylesheet with the input of the Transform panel, off the FX thread and only while the view is seen.
 * A newer run replaces one that is still going on. The values are document content: they go to the view and nowhere else.
 */
final class XsltBlockValues {

    /** Pause after the last change before a run. */
    static final Duration DELAY = Duration.millis(600);
    /** A run that computes one long expression cannot be stopped; the view then stops waiting for it. */
    private static final Duration GIVE_UP = Duration.millis(ExampleValueRunner.LIMIT.toMillis() + 2_000d);
    /** As many runs that could not be stopped may go on at the same time. */
    private static final int MAX_RUNNING = 3;
    /** Larger inputs would be read again with every change. */
    static final int MAX_INPUT_CHARS = 20_000_000;

    private static final AtomicInteger RUNNING = new AtomicInteger();
    private static final ExecutorService WORKER = ErrorReportingThreadPoolExecutor.cached(r -> {
        Thread t = new Thread(r, "xslt-example-values");
        t.setDaemon(true);
        return t;
    }, "worker.xsltexamplevalues");

    /** An input that is not read because of its size. */
    static final class TooLargeException extends java.io.IOException {
        TooLargeException() {
            super("The input is too large for example values");
        }
    }

    /**
     * The input of a run.
     *
     * @param name       as the user knows it
     * @param source     the document or the file, to notice another choice
     * @param path       where it lies, or {@code null}
     * @param text       read on the worker
     * @param length     characters, or 0 when it is not known before it is read
     * @param parameters the stylesheet parameters
     * @param changes    tells about changes of the text while the values are shown; may be {@code null}
     */
    record Input(String name, Object source, Path path, Callable<String> text, long length, Map<String, Object> parameters,
                 java.util.function.Function<Runnable, Subscription> changes) {
    }

    /** @param structure {@code null} when the text is not well-formed */
    private record ReadInput(String text, InputStructure structure) {
    }

    private final XsltBlockView view;
    private final Supplier<Optional<Input>> input;
    private final BooleanSupplier seen;
    private final Supplier<Path> stylesheet;
    private final PauseTransition pause = new PauseTransition(DELAY);
    private final PauseTransition giveUp = new PauseTransition(GIVE_UP);
    /** Changed on the FX thread only; a run stops when it is no longer the latest. */
    private final AtomicInteger latest = new AtomicInteger();
    private boolean due = true;
    private Subscription inputChanges = Subscription.EMPTY;
    /** The input read last, so that a change of the stylesheet does not read it again. */
    private volatile ReadInput lastRead;
    /** The input of the last run. */
    private Input used;

    /**
     * @param input         the input a transformation started now would have; asked on the FX thread
     * @param seen          whether the user sees the view
     * @param stylesheet    where the stylesheet lies, or {@code null}
     */
    XsltBlockValues(XsltBlockView view, Supplier<Optional<Input>> input, BooleanSupplier seen,
                    Supplier<Path> stylesheet) {
        this.view = view;
        this.input = input;
        this.seen = seen;
        this.stylesheet = stylesheet;
        pause.setOnFinished(e -> run());
        giveUp.setOnFinished(e -> {
            latest.incrementAndGet();
            view.showValueState(XsltBlockView.ValueState.LIMIT, "");
        });
    }

    /** Something changed the values depend on. */
    void changed() {
        due = true;
        latest.incrementAndGet(); // what still runs is out of date
        giveUp.stop();
        if (!XsltGraphicPreferences.exampleValuesShown()) {
            view.showValues(null);
            view.showValueState(XsltBlockView.ValueState.OFF, "");
        }
        if (seen.getAsBoolean()) {
            pause.playFromStart();
        }
    }

    /** The Transform panel may have another input or other parameters now. */
    void settingsChanged() {
        if (!seen.getAsBoolean()) {
            due = true;
            return;
        }
        Input now = input.get().orElse(null);
        if (used == null ? now != null : now == null || used.source() != now.source()
                || !Objects.equals(used.parameters(), now.parameters())) {
            changed();
        }
    }

    /** The view is seen again: makes up for the changes meanwhile. */
    void shown() {
        if (due) {
            changed();
        }
    }

    /** The view is no longer seen: nothing runs and nothing holds on to the input. */
    void hidden() {
        if (inputChanges != Subscription.EMPTY) {
            stopFollowing();
            due = true; // the input may change unnoticed
        }
        latest.incrementAndGet();
        lastRead = null;
        pause.stop();
        giveUp.stop();
    }

    private void stopFollowing() {
        inputChanges.unsubscribe();
        inputChanges = Subscription.EMPTY;
    }

    private void run() {
        XsltBlockTree tree = view.tree();
        if (tree == null || !seen.getAsBoolean()) {
            return; // the last values stay until the text is well-formed again
        }
        stopFollowing();
        Input source = input.get().orElse(null);
        due = false;
        used = source;
        if (source == null) {
            view.showInput(null, Set.of(), null, null);
            showNothing(XsltBlockView.ValueState.NO_INPUT, "");
            return;
        }
        if (source.changes() != null) {
            inputChanges = source.changes().apply(this::changed);
        }
        if (source.length() > MAX_INPUT_CHARS) {
            showTooLarge(source);
            return;
        }
        if (RUNNING.get() >= MAX_RUNNING) {
            showNothing(XsltBlockView.ValueState.LIMIT, "");
            return;
        }
        int run = latest.incrementAndGet();
        Path xslt = stylesheet.get();
        boolean withValues = XsltGraphicPreferences.exampleValuesShown();
        if (withValues) {
            view.showValueState(XsltBlockView.ValueState.RUNNING, "");
            giveUp.playFromStart();
        }
        RUNNING.incrementAndGet();
        WORKER.submit(() -> {
            ExampleValues values = null;
            boolean large = false;
            try {
                String text = source.text().call();
                large = text.length() > MAX_INPUT_CHARS;
                if (!large) {
                    readStructure(run, tree, text, source.name());
                }
                values = large || !withValues ? null : ExampleValueRunner.run(new ExampleValueRunner.Request(tree, uri(xslt), text,
                        uri(source.path()),
                        source.parameters(), TransformRunner.detectXsltOutputFormat(tree.text())), () -> run != latest.get());
            } catch (TooLargeException e) {
                large = true;
            } catch (Exception e) {
                LogManager.getLogger(XsltBlockValues.class).warn("No example values: the input cannot be read", e);
            } finally {
                RUNNING.decrementAndGet();
                ExampleValues result = values;
                boolean tooLarge = large;
                Platform.runLater(() -> {
                    if (run == latest.get()) {
                        giveUp.stop();
                        if (tooLarge) {
                            showTooLarge(source);
                        } else if (withValues) {
                            show(result, source);
                        }
                    }
                });
            }
        });
    }

    /** Reads the structure of the input once for every text of it, and what the stylesheet uses of it. */
    private void readStructure(int run, XsltBlockTree tree, String text, String name) {
        ReadInput last = lastRead;
        if (last == null || !text.equals(last.text())) {
            InputStructure structure = null;
            try {
                structure = InputStructure.of(text);
            } catch (XMLStreamException e) {
                LogManager.getLogger(XsltBlockValues.class).debug("The example input is not well-formed", e);
            }
            last = new ReadInput(text, structure);
            lastRead = last;
        }
        InputStructure read = last.structure();
        Set<InputNode> places = read == null ? Set.of() : new InputPaths(tree, read).used();
        Platform.runLater(() -> {
            if (run == latest.get()) {
                view.showInput(read, places, name, read == null ? I18n.t("XsltInputTree.malformed", name) : null);
            }
        });
    }

    private void showNothing(XsltBlockView.ValueState state, String name) {
        if (XsltGraphicPreferences.exampleValuesShown()) {
            view.showValues(null);
            view.showValueState(state, name);
        }
    }

    private void showTooLarge(Input source) {
        view.showInput(null, Set.of(), source.name(), I18n.t("XsltInputTree.too-large", source.name()));
        showNothing(XsltBlockView.ValueState.TOO_LARGE, source.name());
    }

    /** Asks the file system: only off the FX thread. */
    private static String uri(Path path) {
        return path == null ? null : path.toUri().toString();
    }

    private void show(ExampleValues values, Input source) {
        if (values == null) {
            view.showValueState(XsltBlockView.ValueState.UNREADABLE, source.name());
            return;
        }
        if (values.status() == ExampleValues.Status.FAILED && view.values() != null && values.nothingReached()) {
            view.showFailure(values, false); // the last values stay, muted, while the stylesheet has an error
            return;
        }
        view.showValues(values);
        switch (values.status()) {
            case DONE -> view.showValueState(XsltBlockView.ValueState.DONE, source.name());
            case LIMIT -> view.showValueState(XsltBlockView.ValueState.LIMIT, source.name());
            case FAILED -> view.showFailure(values, true);
        }
    }

    /** @return the text for a state, for the header */
    static String describe(XsltBlockView.ValueState state, String name) {
        return switch (state) {
            case OFF, RUNNING, NO_INPUT -> "";
            case DONE -> I18n.t("XsltBlockView.values.from", name);
            case LIMIT -> I18n.t("XsltBlockView.values.limit");
            case TOO_LARGE -> I18n.t("XsltBlockView.values.too-large", name);
            case UNREADABLE -> I18n.t("XsltBlockView.values.unreadable", name);
            case FAILED -> I18n.t("XsltBlockView.values.failed");
        };
    }
}
