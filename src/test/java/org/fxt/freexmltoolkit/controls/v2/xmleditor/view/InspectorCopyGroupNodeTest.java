package org.fxt.freexmltoolkit.controls.v2.xmleditor.view;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.input.Clipboard;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.controls.shell.editor.ViewMode;
import org.fxt.freexmltoolkit.controls.shell.inspector.InspectorPanel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * The inspector's "Copy Node (XML)" with a repeating group selected as a whole in the XML grid
 * (its name cell) copies every member; a single table row copies only its element. Lives in the
 * grid's package to select grid rows directly.
 */
@ExtendWith(ApplicationExtension.class)
class InspectorCopyGroupNodeTest {

    private static final String USD = "<Amount ccy=\"USD\">7997968.25</Amount>";
    private static final String CHF = "<Amount ccy=\"CHF\">6749811.04</Amount>";
    private static final String EUR = "<Amount ccy=\"EUR\">7339942.41</Amount>";
    private static final String XML = "<Fund><TotalValue>" + USD + CHF + EUR + "</TotalValue></Fund>";

    private EditorHost host;
    private InspectorPanel inspector;

    @Start
    void start(Stage stage) {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        RepeatingElementsTable.clearAllCaches();
        host = new EditorHost();
        inspector = new InspectorPanel(host);
        stage.setScene(new Scene(new HBox(host, inspector), 1100, 700));
        stage.show();
    }

    private <T> T fx(java.util.concurrent.Callable<T> action) {
        T result = WaitForAsyncUtils.waitForAsyncFx(5000, action);
        WaitForAsyncUtils.waitForFxEvents();
        return result;
    }

    private String copyNode() {
        return fx(() -> {
            Clipboard.getSystemClipboard().clear();
            inspector.copyNodeToClipboard();
            return Clipboard.getSystemClipboard().getString();
        });
    }

    @Test
    void theGroupNameCellCopiesEveryMemberAndATableRowOnlyItsElement(@TempDir Path tmp) throws Exception {
        Path xml = tmp.resolve("fund.xml");
        Files.writeString(xml, XML);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xml));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("Amount")).orElse(false));
        fx(() -> {
            host.setActiveViewMode(ViewMode.GRAPHIC);
            return null;
        });
        XmlCanvasView canvas = fx(() -> host.lookupAll("*").stream()
                .filter(n -> n instanceof XmlCanvasView && n.isVisible()).map(n -> (XmlCanvasView) n)
                .findFirst().orElseThrow());
        fx(() -> {
            canvas.expandAll();
            return null;
        });

        FlatRow owner = fx(() -> canvas.visibleRowList().stream().filter(r -> "Amount".equals(r.getLabel()))
                .findFirst().orElseThrow());
        fx(() -> {
            canvas.selectRow(owner);
            return null;
        });
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> "Amount".equals(inspector.getNodeNameText()));
        assertEquals(USD + "\n" + CHF + "\n" + EUR, copyNode());

        fx(() -> {
            canvas.selectTableRowsForTest(owner.getRepeatingTable(), 1, 1);
            return null;
        });
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.activeXmlNodeProperty().get() != null
                && "CHF".equals(((org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement)
                        host.activeXmlNodeProperty().get()).getAttribute("ccy")));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> CHF.equals(copyNode()));
    }
}
