package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.xslt.blocks.BlockRow;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/** The blocks with the stylesheets the application ships. */
@ExtendWith(ApplicationExtension.class)
class XsltBlockViewExamplesTest {

    private static final long TIMEOUT = 30_000;

    private EditorHost host;

    @Start
    void start(Stage stage) {
        host = new EditorHost();
        stage.setScene(new Scene(host, 1200, 800));
        stage.show();
    }

    @AfterEach
    void reset() {
        ServiceRegistry.get(PropertiesService.class).set(XsltGraphicPreferences.SUBVIEW, "blocks");
    }

    @Test
    void openingEditingAndUndoingLeavesEveryStylesheetAsItWas() throws Exception {
        ServiceRegistry.get(PropertiesService.class).set(XsltGraphicPreferences.SUBVIEW, "blocks");
        List<Path> files = new ArrayList<>();
        for (String folder : List.of("release/examples", "src/main/resources")) {
            try (Stream<Path> all = Files.walk(Path.of(folder))) {
                all.filter(p -> p.toString().matches(".*\\.xslt?") && !p.toString().contains("node_modules")).sorted().forEach(files::add);
            }
        }
        assertTrue(files.size() >= 50, "found only " + files.size());
        for (Path file : files) {
            EditorTab tab = open(file);
            String text = text(tab);
            assertEquals(Files.readString(file).replace("\r\n", "\n"), text.replace("\r\n", "\n"), file + " opened");
            fx(() -> {
                tab.xsltBlockView.list().getSelectionModel().clearAndSelect(0);
                tab.xsltBlockView.list().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.DELETE, false, false, false, false));
                return null;
            });
            await(() -> !text(tab).equals(text), file + " edited");
            fx(() -> {
                tab.view.getCodeArea().undo();
                return null;
            });
            assertEquals(text, text(tab), file + " undone in one step");
            fx(() -> {
                host.closeTabNow(tab);
                return null;
            });
        }
    }

    @Test
    void theFundTemplateShowsTheValuesOfTheExampleFund() throws Exception {
        ServiceRegistry.get(PropertiesService.class).set(XsltGraphicPreferences.SUBVIEW, "blocks");
        fx(() -> {
            host.openFile(Path.of("release/examples/xml/FundsXML_422_Bond_Fund.xml"));
            return null;
        });
        await(() -> host.getActiveText().map(t -> t.contains("<Position>")).orElse(false), "input");
        EditorTab tab = open(Path.of("release/examples/xslt/Check_FundsXML_File.xslt"));
        String text = text(tab);
        int loop = text.indexOf("<xsl:for-each select=\"Positions/Position\"");
        show(tab, loop);
        await(() -> value(tab, loop).equals("222×"), "loop: " + value(tab, loop));
        int id = text.indexOf("<xsl:value-of select=\"UniqueID\"", loop);
        show(tab, id);
        assertEquals("ID_24347801", value(tab, id));
        int share = text.indexOf("<span class=\"pct-badge\">", loop);
        show(tab, share);
        assertEquals("3.10%", value(tab, share));
        int heading = text.indexOf("<h3 class=\"section-heading\" style=\"font-size:0.9375rem\">Portfolio");
        show(tab, heading);
        assertEquals("Portfolio — 2021-11-30 (222 Positions)", value(tab, heading));
    }

    // ----- helpers ------------------------------------------------------------------

    private EditorTab open(Path file) {
        fx(() -> {
            host.openFile(file);
            return null;
        });
        EditorTab tab = (EditorTab) fx(() -> host.selectedTab());
        await(() -> !text(tab).isEmpty(), file + " read");
        fx(() -> {
            host.setActiveViewMode(ViewMode.GRAPHIC);
            return null;
        });
        await(() -> tab.showsXsltBlocks() && tab.xsltBlockView.tree() != null && !tab.xsltBlockView.list().getItems().isEmpty(),
                file + " shown");
        return tab;
    }

    private static void show(EditorTab tab, int offset) {
        fx(() -> {
            tab.xsltBlockView.reveal(tab.xsltBlockView.tree().blockAt(offset).orElseThrow());
            return null;
        });
    }

    /** @return what the row of the block at a place shows */
    private static String value(EditorTab tab, int offset) {
        return fx(() -> {
            XsltBlockView view = tab.xsltBlockView;
            var block = view.tree().blockAt(offset).orElseThrow();
            var row = view.state().rowOf(block);
            if (row.isEmpty()) {
                List<BlockRow> rows = view.list().getItems();
                return "no row among " + rows.size();
            }
            return view.valueForTest(row.getAsInt()).text();
        });
    }

    private static String text(EditorTab tab) {
        return fx(() -> tab.view.getCodeArea().getText());
    }

    private static void await(Callable<Boolean> condition, String what) {
        try {
            WaitForAsyncUtils.waitFor(TIMEOUT, TimeUnit.MILLISECONDS, () -> fx(condition));
        } catch (java.util.concurrent.TimeoutException e) {
            throw new AssertionError(what, e);
        }
    }

    private static <T> T fx(Callable<T> action) {
        T result = WaitForAsyncUtils.waitForAsyncFx(TIMEOUT, action);
        WaitForAsyncUtils.waitForFxEvents();
        return result;
    }
}
