package org.fxt.freexmltoolkit.controls.v2.xmleditor.view;

import static org.junit.jupiter.api.Assertions.assertTrue;

import javafx.scene.Scene;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.v2.xmleditor.editor.XmlEditorContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * "+" on a whole column of a large table opens every complex cell in one layout pass: opening a cell invalidated the
 * table, and asking for the column again laid the whole table out per cell (telemetry: 10-80 s per key press on a
 * 410,000-line document).
 */
@ExtendWith(ApplicationExtension.class)
class XmlCanvasViewExpandColumnTest {

    private static final int RECORDS = 6_000;

    private Stage stage;
    private XmlCanvasView view;

    @Start
    void start(Stage stage) {
        this.stage = stage;
    }

    @Test
    void openingAWholeColumnOfComplexCellsIsQuick() {
        StringBuilder xml = new StringBuilder("<Root>");
        for (int i = 1; i <= RECORDS; i++) {
            xml.append("<Rec><Id>").append(i).append("</Id><Detail><A>a").append(i).append("</A><B>b</B></Detail></Rec>");
        }
        String doc = xml.append("</Root>").toString();
        WaitForAsyncUtils.waitForAsyncFx(60_000, () -> {
            RepeatingElementsTable.clearAllCaches();
            XmlEditorContext context = new XmlEditorContext();
            context.loadDocumentFromString(doc);
            view = new XmlCanvasView(context);
            stage.setScene(new Scene(view, 1200, 700));
            stage.show();
            return null;
        });
        WaitForAsyncUtils.waitForFxEvents();

        long ms = WaitForAsyncUtils.waitForAsyncFx(120_000, () -> {
            FlatRow owner = view.visibleRowList().stream()
                    .filter(r -> "Rec".equals(r.getLabel()) && r.hasRepeatingTable()).findFirst().orElseThrow();
            RepeatingElementsTable table = owner.getRepeatingTable();
            int detail = -1;
            for (int c = 0; table.getColumn(c) != null; c++) {
                if ("Detail".equals(table.getColumn(c).getName())) {
                    detail = c;
                }
            }
            view.tables.selectTableColumn(table, detail, false);
            long start = System.nanoTime();
            view.expandSelectionOneLevel();
            long took = (System.nanoTime() - start) / 1_000_000;
            assertTrue(table.getRows().stream().allMatch(r -> r.isColumnExpanded("Detail")),
                    "every Detail cell of the column is open");
            return took;
        });
        assertTrue(ms < 3_000, "opening the column took " + ms + " ms");
    }
}
