package org.fxt.freexmltoolkit.controls.shell;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.controls.shell.editor.ViewMode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * A closed document leaves the memory with its text, model and views, whatever was shown. In the whole shell, since
 * hovers, panels and caches outside the editor kept closed tabs as well.
 */
@ExtendWith(ApplicationExtension.class)
class ClosedTabMemoryTest {

    private static final String XSD = "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">"
            + "<xs:element name=\"root\" type=\"T\"/><xs:complexType name=\"T\"><xs:sequence>"
            + "<xs:element name=\"a\" type=\"xs:string\"/></xs:sequence></xs:complexType></xs:schema>";

    private EditorHost host;
    /** A window of its own: TestFX remembers every event of its stage, and with them their targets. */
    private Stage window;

    @Start
    void start(Stage testFxStage) {
        UnifiedShellView shell = new UnifiedShellView();
        host = shell.getEditorHost();
        window = new Stage();
        window.setScene(new Scene(shell, 1200, 800));
        window.show();
    }

    @AfterEach
    void closeWindow() throws Exception {
        fx(() -> { window.close(); return null; });
    }

    @ParameterizedTest
    @CsvSource({"xml", "xsd", "xsl", "sch", "json", "yaml", "csv", "xq", "html"})
    void aClosedTabIsReleased(String extension, @TempDir Path tmp) throws Exception {
        WeakReference<Tab> closed = openShowAndClose(Files.writeString(tmp.resolve("doc." + extension), content(extension)));
        // another document takes over the panels, as after closing one of several tabs
        Path other = Files.writeString(tmp.resolve("other.txt"), "x");
        fx(() -> { host.openFile(other); return null; });

        for (int i = 0; i < 80 && closed.get() != null; i++) {
            System.gc();
            WaitForAsyncUtils.waitForFxEvents();
            Thread.sleep(50);
        }
        assertNull(closed.get(), "the closed ." + extension + " tab is still referred to");
    }

    private WeakReference<Tab> openShowAndClose(Path file) throws Exception {
        String text = Files.readString(file);
        fx(() -> { host.openFile(file); return null; });
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> fx(() -> host.getActiveText().map(text::equals).orElse(false)));
        for (ViewMode mode : List.of(ViewMode.TREE, ViewMode.GRAPHIC, ViewMode.TEXT)) {
            fx(() -> { host.setActiveViewMode(mode); return null; });
            Thread.sleep(400); // the views are built in the background
        }
        WeakReference<Tab> tab = fx(() -> new WeakReference<>(selectedTab()));
        assertNotNull(tab.get());
        assertTrue(fx(host::closeActiveTab));
        return tab;
    }

    private Tab selectedTab() {
        List<Tab> selected = new ArrayList<>();
        host.lookupAll(".fxt-editor-tabpane").forEach(n -> selected.add(((TabPane) n).getSelectionModel().getSelectedItem()));
        return selected.get(0);
    }

    private static String content(String extension) {
        return switch (extension) {
            case "xsd" -> XSD;
            case "xsl" -> "<xsl:stylesheet version=\"3.0\" xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\">"
                    + "<xsl:template match=\"/\"><a/></xsl:template></xsl:stylesheet>";
            case "sch" -> "<sch:schema xmlns:sch=\"http://purl.oclc.org/dsdl/schematron\"><sch:pattern>"
                    + "<sch:rule context=\"a\"><sch:assert test=\"b\">b</sch:assert></sch:rule></sch:pattern></sch:schema>";
            case "json" -> "{\"a\": [1, 2, {\"b\": \"c\"}]}";
            case "yaml" -> "a:\n  - 1\n  - b: c\n";
            case "csv" -> "id;name\n1;a\n2;b\n";
            case "xq" -> "for $a in /root/a return $a";
            default -> "<root><a>x</a><a>y</a></root>";
        };
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        return WaitForAsyncUtils.waitForAsyncFx(5000, action);
    }
}
