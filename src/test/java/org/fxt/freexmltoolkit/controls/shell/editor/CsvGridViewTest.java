package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.service.csv.CsvIndex;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * The CSV grid: header row as column header (also below title rows), cells marked by the findings at their text
 * place, the row number marked for findings without a column, and edits written back into the text as one
 * replacement with correct quoting.
 */
@ExtendWith(ApplicationExtension.class)
class CsvGridViewTest {

    private static final long TIMEOUT = 10_000;

    private CsvGridView grid;
    /** The "editor text": edits of the grid are applied here and shown again. */
    private String text;
    private int edits;

    @Start
    void start(Stage stage) {
        grid = new CsvGridView();
        grid.setTextEditor(edit -> {
            edits++;
            text = text.substring(0, edit.start()) + edit.text() + text.substring(edit.end());
            grid.setIndex(CsvIndex.of(text));
        });
        Scene scene = new Scene(grid, 900, 400);
        scene.getStylesheets().addAll(getClass().getResource("/css/design-tokens.css").toExternalForm(),
                getClass().getResource("/css/unified-shell.css").toExternalForm());
        stage.setScene(scene);
        stage.show();
    }

    private <T> T fx(Callable<T> action) {
        T result = WaitForAsyncUtils.waitForAsyncFx(TIMEOUT, action);
        WaitForAsyncUtils.waitForFxEvents();
        return result;
    }

    private void show(String csv) {
        text = csv;
        fx(() -> {
            grid.setIndex(CsvIndex.of(csv));
            grid.layout();
            return null;
        });
    }

    private List<String> headings() {
        return fx(() -> grid.table().getColumns().stream().skip(1)
                .map(c -> ((Label) c.getGraphic()).getText()).toList());
    }

    /** @return the shown cells carrying a style class, as "line:text" */
    private List<String> cellsWith(String styleClass) {
        return fx(() -> grid.table().lookupAll("." + styleClass).stream()
                .filter(n -> n instanceof TableCell<?, ?> c && !c.isEmpty() && c.getTableRow() != null
                        && c.getTableRow().getItem() != null)
                .map(n -> ((CsvIndex.Row) ((TableCell<?, ?>) n).getTableRow().getItem()).line() + ":"
                        + ((TableCell<?, ?>) n).getText())
                .sorted().toList());
    }

    private static ValidationProblem problem(String severity, int line, int column) {
        return new ValidationProblem("FinDatEx", severity, line, "wrong", "FORMAT/1", null, List.of(), column);
    }

    @Test
    void theHeaderRowNamesTheColumns() {
        show("Name;Amount;Currency\nAlpha;1.5;EUR\nBeta;2;USD\n");

        assertEquals(List.of("Name", "Amount", "Currency"), headings());
        assertEquals(2, fx(() -> grid.table().getItems().size()), "the header row is no data row");
    }

    @Test
    void titleRowsAboveTheHeaderArePassedOver() {
        show("FinDatEx EMT export\n\n00001_EMT_Version;00002_Producer_Name;00005_Date\nV4.2;ACME;2026-01-31\n");

        assertEquals(List.of("00001_EMT_Version", "00002_Producer_Name", "00005_Date"), headings());
        assertEquals(List.of(1, 4), fx(() -> grid.table().getItems().stream().map(CsvIndex.Row::line).toList()),
                "the title row stays as a row, the row numbers are the lines");
    }

    @Test
    void aFindingMarksTheCellAtItsPlace() {
        show("Name;Amount;Currency\nAlpha;1.5;EUR\nBeta;x;USD\n");
        // line 3, column 6 = the start of "x"
        fx(() -> {
            grid.setProblems(List.of(problem("error", 3, 6), problem("warning", 2, 11)));
            return null;
        });

        assertEquals(List.of("3:x"), cellsWith("fxt-csv-mark-error"));
        assertEquals(List.of("2:EUR"), cellsWith("fxt-csv-mark-warning"));
    }

    @Test
    void aFindingWithoutColumnMarksTheRowNumber() {
        show("Name;Amount\nAlpha;1\nBeta;2\n");
        fx(() -> {
            grid.setProblems(List.of(problem("error", 3, 0)));
            return null;
        });

        assertEquals(List.of("3:3"), cellsWith("fxt-csv-mark-error"));
    }

    @Test
    void placesFollowQuotedValuesOverSeveralLines() {
        show("a;b;c\n\"x\ny\";2;3\n");

        CsvGridView.Place place = fx(() -> grid.placeOf(3, 4));
        assertEquals(new CsvGridView.Place(1, 1), place, "line 3 col 4 is the second field of the multi-line row");
        assertNull(fx(() -> grid.placeOf(9, 1)), "no row on that line");
    }

    @Test
    void anEditIsWrittenQuotedAsOneReplacement() {
        show("a;b;c\n1;2;3\n");
        fx(() -> {
            CsvIndex.Row row = grid.index().rows().get(1);
            grid.write(Map.of(row, Map.of(1, "x;y")));
            return null;
        });

        assertEquals("a;b;c\n1;\"x;y\";3\n", text);
        assertEquals(1, edits);
    }

    @Test
    void anEditPastTheRowsEndAddsTheMissingFields() {
        show("a;b;c\n1\n");
        fx(() -> {
            grid.write(Map.of(grid.index().rows().get(1), Map.of(2, "z")));
            return null;
        });

        assertEquals("a;b;c\n1;;z\n", text);
    }

    @Test
    void unchangedFieldsKeepTheirQuotes() {
        show("a;b\n\"1\";2\n");
        fx(() -> {
            grid.write(Map.of(grid.index().rows().get(1), Map.of(1, "3")));
            return null;
        });

        assertEquals("a;b\n\"1\";3\n", text);
    }

    @Test
    void typingIntoACellEditsIt(FxRobot robot) {
        show("a;b\n1;2\n3;4\n");
        fx(() -> {
            grid.table().getSelectionModel().clearAndSelect(1, grid.table().getColumns().get(2));
            grid.table().getFocusModel().focus(1, grid.table().getColumns().get(2));
            grid.table().requestFocus();
            return null;
        });
        robot.write("9");
        robot.type(KeyCode.ENTER);
        WaitForAsyncUtils.waitForFxEvents();

        assertEquals("a;b\n1;2\n3;9\n", text);
    }

    @Test
    void pastingWritesTabSeparatedValuesInOneEdit() {
        show("a;b;c\n1;2;3\n4;5;6\n");
        fx(() -> {
            grid.table().getFocusModel().focus(0, grid.table().getColumns().get(2));
            grid.paste("x\ty\nz\tw\n");
            return null;
        });

        assertEquals("a;b;c\n1;x;y\n4;z;w\n", text);
        assertEquals(1, edits, "both rows in one replacement, one undo step");
    }

    @Test
    void theHeaderStaysInPlaceWhileTheRowsScroll() {
        StringBuilder csv = new StringBuilder("a;b\n");
        for (int i = 0; i < 500; i++) {
            csv.append(i).append(";v").append(i).append('\n');
        }
        show(csv.toString());
        Node header = fx(() -> grid.table().lookup(".column-header-background"));
        assertNotNull(header);
        double before = fx(() -> header.localToScene(0, 0).getY());
        fx(() -> {
            grid.table().scrollTo(450);
            return null;
        });
        double after = fx(() -> header.localToScene(0, 0).getY());

        assertEquals(before, after, 0.5, "the column header does not scroll with the rows");
        assertTrue(fx(() -> header.isVisible()));
    }

    @Test
    void theRowChoiceForTheHeaderCanBeChanged() {
        show("x;y\n1;2\n");
        fx(() -> {
            grid.setHeaderChoice(-1);
            return null;
        });

        assertEquals(List.of("A", "B"), headings(), "without a header the columns are named by letter");
        assertEquals(2, fx(() -> grid.table().getItems().size()));
    }

    @Test
    void theTooltipListsTheFindingsWorstFirst() {
        String tip = CsvGridView.tooltipText(List.of(problem("warning", 1, 1), problem("error", 1, 1)));

        assertTrue(tip.startsWith("Error FORMAT/1: wrong"), tip);
        assertTrue(tip.contains("\nWarning FORMAT/1: wrong"), tip);
    }
}
