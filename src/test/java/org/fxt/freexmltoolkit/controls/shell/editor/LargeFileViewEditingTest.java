package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javafx.scene.Scene;
import javafx.scene.control.TreeItem;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.SetAttributeCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.editor.XmlEditorContext;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.largefile.LargeFilePatcher;
import org.fxt.freexmltoolkit.service.largefile.LargeRecordFilter;
import org.fxt.freexmltoolkit.service.largefile.LargeValueProfile;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.Node;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * The Large File Viewer's Graphic tab (a window of the file in the grid, edited and written back),
 * navigation (Go to XPath, Show in Structure, Go to child), statistics, export and change detection.
 */
@ExtendWith(ApplicationExtension.class)
class LargeFileViewEditingTest {

    private EditorHost host;

    @Start
    void start(Stage stage) {
        host = new EditorHost();
        stage.setScene(new Scene(host, 1100, 700));
        stage.show();
    }

    @AfterEach
    void reset() {
        LargeFileView.pendingAnswer = null;
        LargeFileStructurePane.exportTarget = null;
        LargeFileStructurePane.extractTarget = null;
    }

    private static Path orders(Path dir, int count) throws Exception {
        Path file = dir.resolve("orders.xml");
        try (BufferedWriter out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            out.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<orders xmlns=\"urn:o\">\n");
            for (int i = 1; i <= count; i++) {
                out.write("  <order id=\"" + i + "\" st=\"open\"><amount>" + (i * 3) + "</amount></order>\n");
            }
            out.write("</orders>\n");
        }
        return file;
    }

    private LargeFileView open(Path file) throws Exception {
        LargeFileView view = WaitForAsyncUtils.waitForAsyncFx(5000, () -> host.openLargeFileViewer(file));
        waitIdle(view);
        return view;
    }

    private static void waitIdle(LargeFileView view) throws Exception {
        WaitForAsyncUtils.waitFor(60, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> view.indexForTesting() != null && !view.isBusyForTesting()));
        WaitForAsyncUtils.waitForFxEvents();
    }

    private static <T> T fx(java.util.concurrent.Callable<T> action) {
        return WaitForAsyncUtils.waitForAsyncFx(5000, action);
    }

    private static void fxRun(Runnable action) {
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> {
            action.run();
            return null;
        });
    }

    @Test
    void backAndForwardWalkRowsAndStructureElements(@TempDir Path dir) throws Exception {
        LargeFileView view = open(orders(dir, 5_500));
        LargeFileStructurePane pane = fx(view::structurePaneForTesting);
        fxRun(() -> view.showRow(5_000));
        fxRun(() -> {
            view.selectStructureForTesting();
            pane.setPathForTesting("/orders/order[4321]");
            pane.onGoToPath();
        });
        waitForSelected(view, "/orders[1]/order[4321]");
        fxRun(() -> {
            pane.setPathForTesting("/orders/order[100]");
            pane.onGoToPath();
        });
        waitForSelected(view, "/orders[1]/order[100]");
        fxRun(() -> view.showInText((Node) view.treeForTesting().getSelectionModel().getSelectedItem().getValue()));
        assertEquals(101, fx(view::currentRowForTesting), "order 100 is on line 102");

        // Alt+←: the element the text was shown from, the ones before it (the root was selected when the tab
        // opened), then the row the Text tab was left at
        fxRun(() -> view.goBack(true));
        waitForSelected(view, "/orders[1]/order[100]");
        fxRun(() -> view.goBack(true));
        waitForSelected(view, "/orders[1]/order[4321]");
        fxRun(() -> view.goBack(true));
        waitForSelected(view, "/orders[1]");
        fxRun(() -> view.goBack(true));
        assertTrue(fx(view::textSelectedForTesting));
        assertEquals(5_000, fx(view::currentRowForTesting));
        // Alt+→ forward again, element by element
        fxRun(() -> view.goBack(false));
        waitForSelected(view, "/orders[1]");
        fxRun(() -> view.goBack(false));
        waitForSelected(view, "/orders[1]/order[4321]");
    }

    private static void waitForSelected(LargeFileView view, String xpath) throws Exception {
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> fx(() -> {
            var item = view.treeForTesting().getSelectionModel().getSelectedItem();
            return view.structureSelectedForTesting() && item != null && item.getValue() instanceof Node node
                    && node.xpath().equals(xpath);
        }));
    }

    @Test
    void goToXPathShowsTheElementAndAPageOfItsSiblings(@TempDir Path dir) throws Exception {
        LargeFileView view = open(orders(dir, 5_500));
        LargeFileStructurePane pane = fx(view::structurePaneForTesting);
        fxRun(() -> {
            view.selectStructureForTesting();
            pane.setPathForTesting("/orders/order[4321]");
            pane.onGoToPath();
        });
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> fx(() -> {
            var item = view.treeForTesting().getSelectionModel().getSelectedItem();
            return item != null && item.getValue() instanceof Node node && node.xpath().equals("/orders[1]/order[4321]");
        }));
        TreeItem<Object> root = fx(() -> view.treeForTesting().getRoot());
        assertTrue(fx(() -> root.getChildren().getFirst().getValue()) instanceof LargeFileStructurePane.Previous,
                "the page 4,001–5,000 is shown with a Previous entry");
        assertEquals(1002, fx(() -> root.getChildren().size()), "previous + 1,000 + more");

        fxRun(() -> view.treeForTesting().getSelectionModel().select(root.getChildren().getFirst()));
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> fx(() -> root.getChildren().size() == 2002));
        assertEquals("/orders[1]/order[3001]", fx(() -> ((Node) root.getChildren().get(1).getValue()).xpath()));

        // Go to child: the records table of the root
        fxRun(() -> view.treeForTesting().getSelectionModel().select(root));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> fx(() -> !view.recordsForTesting().isEmpty()));
        fxRun(() -> {
            pane.setChildForTesting("5400");
            pane.onGoToChild();
        });
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> fx(() -> {
            Node selected = pane.recordsTable().getSelectionModel().getSelectedItem();
            return selected != null && selected.xpath().equals("/orders[1]/order[5400]");
        }));
        assertTrue(fx(view::recordsLabelForTesting).contains("5,001–5,500 of 5,500"), fx(view::recordsLabelForTesting));
    }

    @Test
    void showInStructureFromTheTextTab(@TempDir Path dir) throws Exception {
        LargeFileView view = open(orders(dir, 3_000));
        fxRun(() -> view.showRow(2_502)); // line 2,503 = order 2,501
        fxRun(view::showSelectionInStructure);
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> fx(() -> {
            var item = view.treeForTesting().getSelectionModel().getSelectedItem();
            return item != null && item.getValue() instanceof Node node && node.xpath().equals("/orders[1]/order[2501]");
        }));
    }

    @Test
    void editAWindowInTheGridAndApplyItToTheFile(@TempDir Path dir) throws Exception {
        Path file = orders(dir, 3_000);
        String before = Files.readString(file);
        LargeFileView view = open(file);
        LargeFileStructurePane pane = fx(view::structurePaneForTesting);
        LargeFileWindowPane window = fx(view::windowPaneForTesting);
        fxRun(view::selectStructureForTesting);
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> fx(() -> view.recordsForTesting().size() == 1000));
        // a page of children, starting at child 11
        Node eleventh = fx(() -> view.recordsForTesting().get(10));
        fxRun(() -> pane.showRecordInGraphic(eleventh));
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> fx(() -> window.contextForTesting() != null));
        assertEquals("/orders[1] · children 11–1,010", fx(window::labelForTesting));
        XmlEditorContext context = fx(window::contextForTesting);
        XmlElement root = fx(() -> context.getDocument().getRootElement());
        assertEquals("orders", root.getName());
        assertEquals(1000, fx(() -> root.getChildElements().size()));
        XmlElement first = fx(() -> root.getChildElements().getFirst());
        assertEquals("11", fx(() -> first.getAttribute("id")));

        fxRun(() -> {
            context.executeCommand(new SetAttributeCommand(first, "st", "closed"));
            window.modelChangedForTesting();
        });
        assertTrue(fx(window::isDirty));
        // switching away asks; Cancel keeps the window
        AtomicReference<String> asked = new AtomicReference<>();
        LargeFileView.pendingAnswer = question -> {
            asked.set(question);
            return LargeFileView.PendingChoice.CANCEL;
        };
        Node other = fx(() -> view.recordsForTesting().get(500));
        fxRun(() -> pane.showRecordInGraphic(other));
        assertNotNull(asked.get());
        assertTrue(fx(window::isDirty), "still the edited window");
        assertFalse(fx(view::confirmClose), "closing is refused while the user cancels");

        fxRun(window::onApply);
        waitIdle(view);
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> fx(() -> window.contextForTesting() != null
                && !window.isDirty() && window.contextForTesting() != context));
        String after = Files.readString(file);
        assertTrue(after.contains("<order id=\"11\" st=\"closed\">"), "the edit is in the file");
        int windowStart = before.indexOf("<order id=\"11\"");
        int windowEnd = before.indexOf("<order id=\"1011\"");
        assertEquals(before.substring(0, windowStart), after.substring(0, windowStart), "bytes before the window are unchanged");
        String tail = before.substring(before.lastIndexOf("</order>", windowEnd) + "</order>".length());
        assertTrue(after.endsWith(tail), "bytes after the window are unchanged");
        assertTrue(fx(view::statusForTesting).startsWith("Wrote orders.xml"), fx(view::statusForTesting));
        assertEquals("/orders[1] · children 11–1,010", fx(window::labelForTesting), "the same window again");
        assertEquals("closed", fx(() -> window.contextForTesting().getDocument().getRootElement()
                .getChildElements().getFirst().getAttribute("st")));
        assertFalse(fx(view::changedBarShownForTesting), "our own write is no external change");

        // next window and back
        fxRun(window::onNext);
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> fx(() -> window.labelForTesting().contains("1,011–2,010")));
        fxRun(window::onPrevious);
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> fx(() -> window.labelForTesting().contains("11–1,010")));

        // discard drops edits
        XmlEditorContext again = fx(window::contextForTesting);
        fxRun(() -> {
            XmlElement el = again.getDocument().getRootElement().getChildElements().get(1);
            again.executeCommand(new SetAttributeCommand(el, "st", "x"));
            window.modelChangedForTesting();
        });
        fxRun(window::onDiscard);
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> fx(() -> window.contextForTesting() != again
                && window.contextForTesting() != null && !window.isDirty()));
        assertFalse(Files.readString(file).contains("st=\"x\""));
    }

    @Test
    void filterRecordsByConditionsAndXPathShowExportAndExtractMatches(@TempDir Path dir) throws Exception {
        Path file = orders(dir, 3_000);
        LargeFileView view = open(file);
        fxRun(view::selectStructureForTesting);
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> fx(() -> view.recordsForTesting().size() == 1000));
        LargeFileStructurePane pane = fx(view::structurePaneForTesting);
        LargeRecordFilterBar bar = fx(pane::filterBarForTesting);
        fxRun(() -> {
            bar.setConditionForTesting(0, "@id", LargeRecordFilter.Op.EQUALS, "2500");
            bar.setConditionForTesting(1, "amount", LargeRecordFilter.Op.GREATER, "8990");
            bar.setAnyForTesting(true);
            pane.applyFilter();
        });
        waitIdle(view);
        assertEquals(List.of("2500", "2997", "2998", "2999", "3000"),
                fx(() -> view.recordsForTesting().stream().map(n -> n.fields().get("@id")).toList()));
        assertTrue(fx(view::recordsLabelForTesting).startsWith("5 of 3,000 children of /orders"),
                fx(view::recordsLabelForTesting));

        // a match far from the loaded page opens in the grid at its place
        LargeFileWindowPane window = fx(view::windowPaneForTesting);
        Node match = fx(() -> view.recordsForTesting().get(1));
        fxRun(() -> pane.showRecordInGraphic(match));
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> fx(() -> window.contextForTesting() != null));
        assertEquals("2997", fx(() -> window.contextForTesting().getDocument().getRootElement().getChildElements()
                .getFirst().getAttribute("id")));

        fxRun(view::selectStructureForTesting);
        fxRun(() -> {
            bar.setXPathForTesting("amount mod 1000 = 0");
            pane.applyFilter();
        });
        waitIdle(view);
        assertEquals(List.of("1000", "2000", "3000"),
                fx(() -> view.recordsForTesting().stream().map(n -> n.fields().get("@id")).toList()));

        Path csv = dir.resolve("m.csv");
        LargeFileStructurePane.exportTarget = format -> csv.toFile();
        fxRun(bar::onExportCsv);
        waitIdle(view);
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> Files.exists(csv) && Files.readAllLines(csv).size() == 4);

        Path xml = dir.resolve("m.xml");
        LargeFileStructurePane.extractTarget = xml::toFile;
        fxRun(bar::onExtract);
        waitIdle(view);
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> Files.exists(xml) && Files.size(xml) > 0);
        String extracted = Files.readString(xml);
        assertEquals(3, extracted.split("<order ", -1).length - 1, extracted);
        assertTrue(extracted.contains("<orders xmlns=\"urn:o\">") && extracted.strip().endsWith("</orders>"), extracted);

        // clearing lists the children again
        fxRun(bar::onClear);
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> fx(() -> view.recordsForTesting().size() == 1000));
    }

    @Test
    void aShorterEditIsWrittenInPlaceAndTheIndexFollowsIt(@TempDir Path dir) throws Exception {
        Path file = orders(dir, 3_000);
        LargeFileView view = open(file);
        LargeFileWindowPane window = fx(view::windowPaneForTesting);
        fxRun(view::selectStructureForTesting);
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> fx(() -> view.recordsForTesting().size() == 1000));
        Node fifth = fx(() -> view.recordsForTesting().get(4));
        fxRun(() -> fx(view::structurePaneForTesting).showRecordInGraphic(fifth));
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> fx(() -> window.contextForTesting() != null));
        XmlEditorContext context = fx(window::contextForTesting);
        fxRun(() -> {
            // shorter: every "open" becomes "x"
            for (XmlElement order : context.getDocument().getRootElement().getChildElements()) {
                context.executeCommand(new SetAttributeCommand(order, "st", "x"));
            }
            window.modelChangedForTesting();
        });
        long sizeBefore = Files.size(file);
        fxRun(window::onApply);
        waitIdle(view);
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> fx(() -> window.contextForTesting() != null
                && !window.isDirty() && window.contextForTesting() != context));
        assertTrue(fx(view::statusForTesting).contains("written in place"), fx(view::statusForTesting));
        assertEquals(sizeBefore, Files.size(file), "same size: padded");
        String after = Files.readString(file);
        assertTrue(after.contains("<order id=\"5\" st=\"x\">"), "the edit is in the file");
        assertTrue(after.contains("<order id=\"1005\" st=\"open\">"), "the next window is untouched");
        // the followed index equals a new one
        try (var built = org.fxt.freexmltoolkit.service.largefile.LargeFileIndex.build(file, null, null)) {
            var followed = fx(view::indexForTesting);
            assertEquals(built.rowCount(), followed.rowCount());
            assertEquals(built.lineCount(), followed.lineCount());
            for (long row = 0; row < built.rowCount(); row += 211) {
                assertEquals(built.row(row), followed.row(row), "row " + row);
            }
        }
    }

    @Test
    void theRootFitsAndTheWindowIsTheWholeDocument(@TempDir Path dir) throws Exception {
        Path file = orders(dir, 10);
        LargeFileView view = open(file);
        LargeFileWindowPane window = fx(view::windowPaneForTesting);
        fxRun(view::selectGraphicForTesting);
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> fx(() -> window.contextForTesting() != null));
        assertEquals("/orders[1] (whole document)", fx(window::labelForTesting));
        XmlEditorContext context = fx(window::contextForTesting);
        fxRun(() -> {
            XmlElement third = context.getDocument().getRootElement().getChildElements().get(2);
            context.executeCommand(new SetAttributeCommand(third, "id", "three"));
            window.modelChangedForTesting();
        });
        LargeFileView.pendingAnswer = question -> LargeFileView.PendingChoice.DISCARD;
        assertTrue(fx(view::confirmDiscard));
        fxRun(window::onApply);
        waitIdle(view);
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> Files.readString(file).contains("id=\"three\""));
        assertTrue(Files.readString(file).startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<orders"),
                "the prolog stays");
    }

    @Test
    void theBackupSettingKeepsThePreviousVersion(@TempDir Path dir) throws Exception {
        Path file = orders(dir, 10);
        String before = Files.readString(file);
        PropertiesService previous = ServiceRegistry.get(PropertiesService.class);
        // the real settings, with the backup switched on (nothing is written to the settings file)
        PropertiesService props = org.mockito.Mockito.mock(PropertiesService.class,
                org.mockito.AdditionalAnswers.delegatesTo(previous));
        org.mockito.Mockito.doReturn("true").when(props).get(LargeFilePatcher.BACKUP_PROPERTY);
        ServiceRegistry.register(PropertiesService.class, props);
        try {
            LargeFileView view = open(file);
            LargeFileWindowPane window = fx(view::windowPaneForTesting);
            fxRun(view::selectGraphicForTesting);
            WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> fx(() -> window.contextForTesting() != null));
            XmlEditorContext context = fx(window::contextForTesting);
            fxRun(() -> {
                XmlElement first = context.getDocument().getRootElement().getChildElements().getFirst();
                context.executeCommand(new SetAttributeCommand(first, "st", "closed"));
                window.modelChangedForTesting();
            });
            fxRun(window::onApply);
            waitIdle(view);
            WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> Files.readString(file).contains("st=\"closed\""));
            Path backup = dir.resolve("orders.xml.bak");
            assertTrue(Files.exists(backup), "the previous version is kept");
            assertEquals(before, Files.readString(backup));
            assertTrue(fx(view::statusForTesting).contains("orders.xml.bak"), fx(view::statusForTesting));
            // the whole document is shown again, read with its new length
            WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> fx(() -> window.contextForTesting() != null
                    && window.contextForTesting() != context));
            assertEquals("closed", fx(() -> window.contextForTesting().getDocument().getRootElement()
                    .getChildElements().getFirst().getAttribute("st")));
        } finally {
            ServiceRegistry.register(PropertiesService.class, previous);
        }
    }

    @Test
    void statisticsExportAndChangeDetection(@TempDir Path dir) throws Exception {
        Path file = orders(dir, 1_200);
        LargeFileView view = open(file);
        LargeFileStatisticsPane stats = fx(view::statisticsPaneForTesting);
        fxRun(stats::onScan);
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> fx(() -> stats.resultForTesting() != null));
        var result = fx(stats::resultForTesting);
        assertEquals(1 + 2 * 1_200, result.elements());
        assertEquals("/orders/order/amount", result.paths().get(2).path());
        // value profile of the selected path, its frequent values and the schema from the statistics
        fxRun(() -> stats.tableForTesting().getSelectionModel().select(1));
        assertTrue(fx(stats::factsForTesting).startsWith("1,200 values, 0 empty"), fx(stats::factsForTesting));
        assertTrue(fx(stats::factsForTesting).contains("types: integer 100 %"), fx(stats::factsForTesting));
        assertTrue(fx(() -> stats.topValuesForTesting().getItems().isEmpty()), "unique ids: no frequent values");
        fxRun(() -> stats.setValueSourceForTesting("st"));
        assertEquals(List.of(new LargeValueProfile.TopValue("open", 1_200)),
                fx(() -> List.copyOf(stats.topValuesForTesting().getItems())));
        // a frequent value filters the records that have it
        assertEquals(null, fx(stats::filterTarget), "nothing selected");
        fxRun(() -> stats.topValuesForTesting().getSelectionModel().select(0));
        assertEquals(new LargeFileStatisticsPane.FilterTarget("/orders", "@st", "open"), fx(stats::filterTarget));
        fxRun(() -> stats.tableForTesting().getSelectionModel().select(0));
        assertEquals(null, fx(stats::filterTarget), "the root's values have no records around them");
        fxRun(() -> {
            stats.tableForTesting().getSelectionModel().select(1);
            stats.setValueSourceForTesting("st");
            stats.topValuesForTesting().getSelectionModel().select(0);
        });
        fxRun(() -> stats.filterTargetForTesting());
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> fx(view::recordsLabelForTesting)
                .startsWith("1,200 of 1,200 children of /orders"));
        fxRun(stats::onGenerateXsd);
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> fx(() -> host.getActiveText()
                .map(t -> t.contains("<xs:schema") && t.contains("targetNamespace=\"urn:o\"")).orElse(false)));

        // export all 1,200 children, not only the loaded page
        LargeFileStructurePane pane = fx(view::structurePaneForTesting);
        fxRun(view::selectStructureForTesting);
        fxRun(() -> pane.filterBarForTesting().onClear());
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> fx(() -> view.recordsForTesting().size() == 1000));
        Path csv = dir.resolve("orders.csv");
        LargeFileStructurePane.exportTarget = format -> csv.toFile();
        fxRun(() -> pane.onExportCsv());
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> Files.exists(csv)
                && fx(() -> view.statusForTesting().startsWith("Exported 1,200 records")));
        assertEquals(1_201, Files.readAllLines(csv).size());

        Files.writeString(file, "<orders/>\n");
        Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 5000));
        fxRun(view::checkForChangesForTesting);
        assertTrue(fx(view::changedBarShownForTesting));
        fxRun(view::onReload);
        waitIdle(view);
        assertFalse(fx(view::changedBarShownForTesting));
        assertTrue(fx(view::infoForTesting).contains(" 1 lines"), fx(view::infoForTesting));
    }
}
