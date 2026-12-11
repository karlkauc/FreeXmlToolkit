package org.fxt.freexmltoolkit.controls.v2.editor.managers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;

import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.NavigationActions;
import org.fxt.freexmltoolkit.controls.v2.editor.XmlCodeEditorV2;
import org.fxt.freexmltoolkit.controls.v2.editor.services.MutableXmlSchemaProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Folding {@code <Funds>} of a FundsXML file (24,450 lines) froze the application: RichTextFX's view built a
 * cell for every hidden line. With the patched Flowless view ({@code src/flowless}) hidden lines get no cell,
 * and {@link FoldingManagerV2} keeps the caret out of the folded block.
 */
@ExtendWith(ApplicationExtension.class)
class FoldingLargeRegionTest {

    private XmlCodeEditorV2 editor;
    private CodeArea area;
    private FoldingManagerV2 folding;
    private String text;
    private int funds;
    private int fundsEnd;

    @Start
    void start(Stage stage) throws Exception {
        editor = new XmlCodeEditorV2(new MutableXmlSchemaProvider());
        area = editor.getCodeArea();
        folding = editor.getFoldingManager();
        stage.setScene(new Scene(new StackPane(editor), 900, 600));
        stage.show();
        text = Files.readString(Path.of("src/test/resources/FundsXML_420.xml"));
    }

    private <T> T fx(Callable<T> call) {
        T result = WaitForAsyncUtils.waitForAsyncFx(60_000, call);
        WaitForAsyncUtils.waitForFxEvents();
        return result;
    }

    private void fxRun(Runnable run) {
        fx(() -> {
            run.run();
            return null;
        });
    }

    private void loadAndFoldFunds() {
        fxRun(() -> {
            editor.setText(text);
            folding.updateFoldingRegions(text);
        });
        // setText also starts the background region computation; let it land (and refresh the gutter)
        // before folding, so it does not swap the line graphics in the middle of a test step
        WaitForAsyncUtils.sleep(800, java.util.concurrent.TimeUnit.MILLISECONDS);
        WaitForAsyncUtils.waitForFxEvents();
        var region = fx(() -> folding.getFoldableRegions().values().stream()
                .filter(r -> "Funds".equals(r.elementName())).findFirst().orElseThrow());
        funds = region.startLine();
        fundsEnd = region.endLine();
        fxRun(() -> {
            area.moveTo(funds, 0);
            area.requestFollowCaret();
        });
        fxRun(() -> folding.fold(funds));
    }

    private long cells() {
        return fx(() -> (long) area.lookupAll(".paragraph-box").size());
    }

    @Test
    void foldingFundsBuildsCellsOnlyForTheVisibleLines() {
        assertTrue(fx(folding::hasHiddenLineSupport), "the patched view was found");
        long start = System.nanoTime();
        loadAndFoldFunds();
        long ms = (System.nanoTime() - start) / 1_000_000;

        assertTrue(fx(() -> folding.isFolded(funds)));
        assertTrue(fundsEnd - funds > 20_000, "a large region: " + (fundsEnd - funds) + " lines");
        assertTrue(cells() < 200, "cells for the visible lines only, not one per hidden line: " + cells());
        assertTrue(ms < 20_000, "folding took " + ms + " ms"); // minutes before; generous for CI
        assertEquals(text, fx(area::getText), "folding never changes the text");
        assertEquals(fundsEnd - funds, fx(folding::hiddenLinesForTest).cardinality());
    }

    @Test
    void theCaretJumpsOverTheFoldedBlock() {
        loadAndFoldFunds();

        fxRun(() -> area.moveTo(funds + 1, 0)); // Down from the fold line
        assertEquals(fundsEnd + 1, (int) fx(area::getCurrentParagraph), "down lands after the block");

        fxRun(() -> area.moveTo(fundsEnd, 0)); // Up from the line after it
        assertEquals(funds, (int) fx(area::getCurrentParagraph), "up lands on the fold line");

        fxRun(() -> {
            area.moveTo(funds, 0);
            area.moveTo(funds + 1, 0, NavigationActions.SelectionPolicy.EXTEND); // Shift+Down
        });
        assertEquals(fundsEnd + 1, (int) fx(area::getCurrentParagraph));
        assertTrue(fx(() -> area.getSelection().getLength()) > 0, "the selection spans the block");
    }

    @Test
    void scrollingThroughTheDocumentKeepsFewCellsAndReachesTheEnd() {
        loadAndFoldFunds();
        fxRun(() -> area.scrollYToPixel(Double.MAX_VALUE));
        int lastLine = fx(() -> area.getParagraphs().size()) - 1;
        assertTrue(fx(area::lastVisibleParToAllParIndex) >= lastLine - 1, "the end of the document is reachable");
        fxRun(() -> area.scrollYToPixel(0));
        assertEquals(0, (int) fx(area::firstVisibleParToAllParIndex));
        assertTrue(cells() < 200, "still few cells: " + cells());
    }

    @Test
    void editsAboveTheFoldKeepTheHiddenLinesExact() {
        loadAndFoldFunds();
        fxRun(() -> area.insertText(0, 0, "<!-- a\nb -->\n")); // two new lines above
        var hidden = fx(folding::hiddenLinesForTest);
        assertEquals(funds + 3, hidden.nextSetBit(0), "the hidden block moved down with the text");
        assertEquals(fundsEnd - funds, hidden.cardinality());
        int mismatch = fx(() -> {
            for (int i = 0; i < area.getParagraphs().size(); i++) {
                if (hidden.get(i) != area.isFolded(i)) {
                    return i;
                }
            }
            return -1;
        });
        assertEquals(-1, mismatch, "every bit is a collapsed paragraph and every collapsed paragraph a bit");
    }

    @Test
    void unfoldingShowsEveryLineAgain() {
        loadAndFoldFunds();
        long start = System.nanoTime();
        fxRun(() -> folding.unfold(funds));
        long ms = (System.nanoTime() - start) / 1_000_000;

        assertFalse(fx(() -> folding.isFolded(funds)));
        assertTrue(fx(folding::hiddenLinesForTest).isEmpty());
        assertFalse(fx(() -> area.isFolded(funds + 1)));
        assertTrue(ms < 20_000, "unfolding took " + ms + " ms");
        assertEquals(text, fx(area::getText));
    }

    @Test
    void aClickBelowTheFoldedBlockMovesTheCaretThere() {
        loadAndFoldFunds();
        fxRun(() -> area.showParagraphAtTop(Math.max(0, funds - 2)));
        // the line right after the block is drawn a few lines below the fold line: hit a point there
        var target = fx(() -> {
            var bounds = area.getParagraphBoundsOnScreen(fundsEnd + 3).orElseThrow();
            var local = area.screenToLocal(bounds.getMinX() + 5, bounds.getMinY() + bounds.getHeight() / 2);
            return area.hit(local.getX(), local.getY());
        });
        int line = fx(() -> area.offsetToPosition(target.getInsertionIndex(),
                org.fxmisc.richtext.model.TwoDimensional.Bias.Forward).getMajor());
        assertEquals(fundsEnd + 3, line, "the hit lands on the clicked line below the block");

        fxRun(() -> area.moveTo(target.getInsertionIndex()));
        assertEquals(fundsEnd + 3, (int) fx(area::getCurrentParagraph), "the caret moved there");
    }

    @Test
    void arrowKeysMoveTheCaretAcrossTheFoldedBlock(org.testfx.api.FxRobot robot) {
        loadAndFoldFunds();
        fxRun(() -> {
            area.requestFocus();
            area.moveTo(funds, 0);
        });
        robot.type(javafx.scene.input.KeyCode.DOWN);
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals(fundsEnd + 1, (int) fx(area::getCurrentParagraph), "Down from the fold line passes the block");
        robot.type(javafx.scene.input.KeyCode.DOWN);
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals(fundsEnd + 2, (int) fx(area::getCurrentParagraph), "and keeps moving");
        robot.type(javafx.scene.input.KeyCode.UP, 2);
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals(funds, (int) fx(area::getCurrentParagraph), "Up comes back to the fold line");
        robot.type(javafx.scene.input.KeyCode.UP);
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals(funds - 1, (int) fx(area::getCurrentParagraph), "and above it");
    }

    @Test
    void aRealMouseClickBelowAndAboveTheFoldedBlockMovesTheCaret(org.testfx.api.FxRobot robot) {
        loadAndFoldFunds();
        fxRun(() -> area.showParagraphAtTop(Math.max(0, funds - 5)));
        for (int line : new int[]{fundsEnd + 4, funds - 2, fundsEnd + 1, funds}) {
            var point = fx(() -> {
                // a character of the line's text (the paragraph bounds include the gutter)
                int offset = area.getAbsolutePosition(line, Math.min(3, area.getParagraphLength(line)));
                var bounds = area.getCharacterBoundsOnScreen(offset, offset + 1).orElseThrow();
                return new javafx.geometry.Point2D(bounds.getCenterX(), bounds.getCenterY());
            });
            int hitLine = fx(() -> {
                var local = area.screenToLocal(point);
                var hit = area.hit(local.getX(), local.getY());
                return area.offsetToPosition(hit.getInsertionIndex(),
                        org.fxmisc.richtext.model.TwoDimensional.Bias.Forward).getMajor();
            });
            System.out.println("PROBE click line " + line + " hit line " + hitLine + " caret before "
                    + fx(area::getCurrentParagraph));
            robot.sleep(600); // more than a double-click interval: every click is a single click
            robot.clickOn(point, javafx.scene.input.MouseButton.PRIMARY);
            WaitForAsyncUtils.waitForFxEvents();
            assertEquals(line, (int) fx(area::getCurrentParagraph), "a click on line " + line + " puts the caret there");
        }
    }

    @Test
    void theFoldArrowFollowsTheFoldState() {
        loadAndFoldFunds();
        assertEquals("Unfold region", fx(() -> arrowTooltip(funds)), "folded: the arrow offers to unfold");
        fxRun(() -> folding.unfold(funds));
        assertEquals("Fold region", fx(() -> arrowTooltip(funds)), "unfolded: the arrow offers to fold");
        fxRun(() -> folding.fold(funds));
        assertEquals("Unfold region", fx(() -> arrowTooltip(funds)));
    }

    /** @return the tooltip of the fold arrow drawn in the line (by screen position; on the FX thread) */
    private String arrowTooltip(int line) {
        area.showParagraphAtTop(Math.max(0, line - 2));
        area.layout();
        var lineBounds = area.getParagraphBoundsOnScreen(line);
        if (lineBounds.isEmpty()) {
            return "line not shown";
        }
        for (javafx.scene.Node button : area.lookupAll(".fold-button")) {
            if (!button.isVisible() || button.getScene() == null) {
                continue;
            }
            var b = button.localToScreen(button.getBoundsInLocal());
            double centerY = (b.getMinY() + b.getMaxY()) / 2;
            if (centerY >= lineBounds.get().getMinY() && centerY <= lineBounds.get().getMaxY()) {
                Object tooltip = button.getProperties().get("javafx.scene.control.Tooltip");
                return tooltip instanceof javafx.scene.control.Tooltip t ? t.getText() : "arrow without tooltip";
            }
        }
        return "no arrow";
    }

    @Test
    void foldAllAndUnfoldAllAreNoTextEdits() {
        // the fold marks are paragraph styles set by replacing the folded span: every text listener compared
        // the old and the new text line by line (Fold All in a 150 MB document: 28 s)
        loadAndFoldFunds();
        int[] edits = {0};
        int[] plain = {0};
        fxRun(() -> area.getUndoManager().forgetHistory());
        fxRun(() -> {
            org.fxt.freexmltoolkit.controls.v2.editor.TextEdits.of(area).subscribe(e -> edits[0]++);
            area.multiPlainChanges().subscribe(list -> plain[0] += list.size());
            folding.unfoldAll();
            folding.foldAll();
            folding.unfoldAll();
        });
        assertEquals(0, edits[0], "no text edit reported");
        assertEquals(0, plain[0], "no plain-text change reported");
        assertEquals(text, fx(area::getText));
        assertFalse(fx(() -> area.getUndoManager().isUndoAvailable()), "folding is no undo step");
    }
}
