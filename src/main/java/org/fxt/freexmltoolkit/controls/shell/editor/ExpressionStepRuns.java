package org.fxt.freexmltoolkit.controls.shell.editor;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.util.Duration;

import org.apache.logging.log4j.LogManager;
import org.fxt.freexmltoolkit.service.xmledit.EditPlan;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockParser;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.DecimalFormats;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValueRunner;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.StepValues;

/**
 * Computes the values of the steps in an open expression builder: a pause after the last change, off the FX thread, the
 * newest request only. The values are document content: they go to the dialog and nowhere else.
 */
final class ExpressionStepRuns {

    /** Pause after the last change before a run. */
    static final Duration DELAY = Duration.millis(400);
    /** A run that computes one long expression cannot be stopped; the dialog then stops waiting for it. */
    private static final Duration GIVE_UP = Duration.millis(ExampleValueRunner.LIMIT.toMillis() + 2_000d);

    /** How a request ended. */
    enum State {
        RUNNING,
        /** With the values of the run. */
        DONE,
        /** There is no input, or none for this place: only the syntax was checked. */
        NO_INPUT, NO_PLACE, TOO_LARGE, UNREADABLE, LIMIT
    }

    /** @param formats decimal formats that are not in the stylesheet yet */
    record Wanted(List<String> expressions, List<DecimalFormats.Format> formats) {
    }

    /** Told on the FX thread. */
    interface Target {
        /** @param values {@code null} while running and when a run gave none */
        void show(State state, String input, Wanted wanted, StepValues values);
    }

    private record ReadInput(Object source, String text) {
    }

    private final XsltBlockTree tree;
    private final XsltBlock block;
    private final boolean hasPlace;
    private final Supplier<Optional<XsltBlockValues.Input>> input;
    private final Path stylesheet;
    private final Target target;
    private final PauseTransition pause = new PauseTransition(DELAY);
    private final PauseTransition giveUp = new PauseTransition(GIVE_UP);
    private final AtomicInteger latest = new AtomicInteger();
    private volatile ReadInput lastRead;
    private Wanted wanted;

    /** @param hasPlace whether expressions can be run where the block stands */
    ExpressionStepRuns(XsltBlockTree tree, XsltBlock block, boolean hasPlace,
                       Supplier<Optional<XsltBlockValues.Input>> input, Path stylesheet, Target target) {
        this.tree = tree;
        this.block = block;
        this.hasPlace = hasPlace;
        this.input = input;
        this.stylesheet = stylesheet;
        this.target = target;
        pause.setOnFinished(e -> run());
        giveUp.setOnFinished(e -> {
            latest.incrementAndGet();
            target.show(State.LIMIT, "", wanted, null);
        });
    }

    void want(Wanted now) {
        wanted = now;
        latest.incrementAndGet(); // what still runs is out of date
        giveUp.stop();
        pause.playFromStart();
    }

    void stop() {
        latest.incrementAndGet();
        pause.stop();
        giveUp.stop();
        lastRead = null;
    }

    private void run() {
        Wanted now = wanted;
        XsltBlockValues.Input source = hasPlace ? input.get().orElse(null) : null;
        String name = source == null ? "" : source.name();
        if (XsltBlockValues.RUNNING.get() >= XsltBlockValues.MAX_RUNNING) {
            target.show(State.LIMIT, name, now, null);
            return;
        }
        int run = latest.incrementAndGet();
        target.show(State.RUNNING, name, now, null);
        giveUp.playFromStart();
        XsltBlockValues.RUNNING.incrementAndGet();
        XsltBlockValues.WORKER.submit(() -> {
            State state = !hasPlace ? State.NO_PLACE : source == null ? State.NO_INPUT : State.DONE;
            StepValues values = null;
            try {
                String text = source == null ? null : read(source);
                if (text != null && text.length() > XsltBlockValues.MAX_INPUT_CHARS) {
                    throw new XsltBlockValues.TooLargeException();
                }
                values = text == null ? ExampleValueRunner.checkSteps(now.expressions())
                        : runSteps(now, source, text, run);
            } catch (XsltBlockValues.TooLargeException e) {
                state = State.TOO_LARGE;
                values = ExampleValueRunner.checkSteps(now.expressions());
            } catch (Exception e) {
                LogManager.getLogger(ExpressionStepRuns.class).warn("No values for the steps: the input cannot be read", e);
                state = State.UNREADABLE;
            } finally {
                XsltBlockValues.RUNNING.decrementAndGet();
                State end = state;
                StepValues result = values;
                Platform.runLater(() -> {
                    if (run == latest.get()) {
                        giveUp.stop();
                        target.show(result == null && end == State.DONE ? State.LIMIT : end, name, now, result);
                    }
                });
            }
        });
    }

    private String read(XsltBlockValues.Input source) throws Exception {
        if (source.length() > XsltBlockValues.MAX_INPUT_CHARS) {
            throw new XsltBlockValues.TooLargeException();
        }
        ReadInput last = lastRead;
        if (last == null || last.source() != source.source()) {
            last = new ReadInput(source.source(), source.text().call());
            lastRead = last;
        }
        return last.text();
    }

    private StepValues runSteps(Wanted now, XsltBlockValues.Input source, String text, int run) {
        XsltBlockTree used = tree;
        XsltBlock place = block;
        if (!now.formats().isEmpty()) { // the picture only works with its format
            XsltBlockEdits.Edit edit = DecimalFormats.of(tree)
                    .declare(new XsltBlockEdits.Edit(new EditPlan(List.of()), block.range().start()), now.formats());
            used = XsltBlockParser.parse(edit.plan().applyTo(tree.text()));
            place = used.blockAt(edit.selectOffset()).orElseThrow();
        }
        return ExampleValueRunner.runSteps(new ExampleValueRunner.Request(used, uri(stylesheet), text, uri(source.path()),
                source.parameters(), TransformRunner.detectXsltOutputFormat(used.text())), place, now.expressions(),
                () -> run != latest.get());
    }

    /** Asks the file system: only off the FX thread. */
    private static String uri(Path path) {
        return path == null ? null : path.toUri().toString();
    }
}
