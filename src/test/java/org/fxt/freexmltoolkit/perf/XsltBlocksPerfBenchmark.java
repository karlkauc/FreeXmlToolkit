package org.fxt.freexmltoolkit.perf;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import javafx.scene.Scene;
import javafx.scene.control.ListView;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.shell.editor.EditorFileType;
import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.controls.shell.editor.ViewMode;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * How long the block view of a large real stylesheet blocks the FX thread: opening it (scan, rows, first layout) and
 * following an edit of the text. Targets of the design: below 100 ms and below 50 ms.
 */
@ExtendWith(ApplicationExtension.class)
class XsltBlocksPerfBenchmark {

    private static final Path FILE = Path.of("release/examples/xslt/Check_FundsXML_File.xslt");
    private static final int RUNS = 15;

    private EditorHost host;

    @Start
    void start(Stage stage) {
        host = new EditorHost();
        stage.setScene(new Scene(host, 1000, 700));
        stage.show();
    }

    @Test
    void openAndEdit() throws Exception {
        ServiceRegistry.get(PropertiesService.class).set("xslt.graphic.subview", "blocks");
        String text = Files.readString(FILE);
        int template = text.indexOf("<xsl:template");
        List<Double> open = new ArrayList<>();
        List<Double> edit = new ArrayList<>();
        for (int i = 0; i < RUNS; i++) {
            fx(() -> host.openGeneratedDocument(text, EditorFileType.XSLT, "check.xslt"));
            open.add(fx(() -> host.setActiveViewMode(ViewMode.GRAPHIC)));
            edit.add(fx(() -> host.replaceActiveTextRegion(template, template, "<!-- note -->")));
            fx(() -> host.undoActive());
            fx(() -> {
                ListView<?> list = (ListView<?>) host.lookup("#xslt-blocks-list");
                if (list == null || list.getItems().isEmpty()) {
                    throw new IllegalStateException("no blocks shown");
                }
            });
        }
        report("open", open);
        report("edit", edit);
    }

    private double fx(Runnable action) {
        double ms = WaitForAsyncUtils.waitForAsyncFx(30_000, () -> {
            long start = System.nanoTime();
            action.run();
            host.applyCss();
            host.layout();
            return (System.nanoTime() - start) / 1e6;
        });
        WaitForAsyncUtils.waitForFxEvents();
        return ms;
    }

    private static void report(String what, List<Double> values) {
        double first = values.getFirst();
        List<Double> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        System.out.println(String.format(Locale.ROOT, "XSLT-BLOCKS %s: first %.1f ms, median %.1f ms, max %.1f ms",
                what, first, sorted.get(sorted.size() / 2), sorted.getLast()));
    }
}
