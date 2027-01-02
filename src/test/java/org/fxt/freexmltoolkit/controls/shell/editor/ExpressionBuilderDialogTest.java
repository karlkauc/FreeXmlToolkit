package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;

import org.fxmisc.richtext.CodeArea;
import org.fxt.freexmltoolkit.a11y.AccessibilityAudit;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.xslt.blocks.BlockRow;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.StepValues;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/** A value is built from steps, with what every step gives shown, and applied as one undo step. */
@ExtendWith(ApplicationExtension.class)
class ExpressionBuilderDialogTest {

    private static final long TIMEOUT = 15_000;
    private static final String XSLT = """
            <xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" version="3.0">
              <xsl:output method="html"/>
              <xsl:template match="/">
                <h1>Report</h1>
                <xsl:for-each select="r/Position">
                  <td><xsl:value-of select="Name"/></td>
                  <td><xsl:value-of select="Share"/></td>
                </xsl:for-each>
              </xsl:template>
            </xsl:stylesheet>
            """;
    /** With a condition in the row {@link #SHARE}. */
    private static final String CONDITION = XSLT.replace("<td><xsl:value-of select=\"Share\"/></td>",
            "<xsl:if test=\"Share &gt; 5\"><b/></xsl:if>");
    private static final String XML = "<r><Position><Name>Bond</Name><Share>1234.5</Share></Position>"
            + "<Position><Name>Fund</Name><Share>2.25</Share></Position></r>";
    /** The rows of {@link #XSLT}. */
    private static final int H1 = 0;
    private static final int LOOP = 1;
    private static final int SHARE = 3;

    private EditorHost host;
    private EditorTab tab;

    @Start
    void start(Stage stage) {
        host = new EditorHost();
        stage.setScene(new Scene(host, 1000, 600));
        stage.show();
    }

    @AfterEach
    void reset() {
        fx(() -> {
            if (builder() != null) {
                builder().close();
            }
            return null;
        });
        ServiceRegistry.get(PropertiesService.class).set(XsltGraphicPreferences.SUBVIEW, "grid");
    }

    @Test
    void aFieldGetsAFormatWithACommaAndAPercentSignWithoutTypingXPath() {
        openBuilder(XSLT, XML, SHARE);
        awaitStatus("Valid for all 2 positions");
        assertEquals("1234.5", label("#xslt-expr-value-0"));

        press("#xslt-expr-add-format-number");
        choose("#xslt-expr-number-style", 0);
        awaitText("#xslt-expr-value-1", "1.234,50");
        assertTrue(label("#xslt-expr-notice").contains("“de”"), label("#xslt-expr-notice"));

        press("#xslt-expr-add-join");
        type("#xslt-expr-after", " %");
        awaitText("#xslt-expr-value-2", "1.234,50 %");
        assertEquals("2,25 %", last(1));
        awaitStatus("Valid for all 2 positions");

        press("#xslt-expr-apply");
        await(() -> builder() == null);
        String expected = XSLT.replace("<xsl:output method=\"html\"/>\n", "<xsl:output method=\"html\"/>\n"
                + "  <xsl:decimal-format name=\"de\" decimal-separator=\",\" grouping-separator=\".\"/>\n")
                .replace("select=\"Share\"", "select=\"format-number(Share, '#.##0,00', 'de') || ' %'\"");
        assertEquals(expected, text());
        fx(() -> {
            tab.view.getCodeArea().undo();
            return null;
        });
        assertEquals(XSLT, text(), "the format and the value are one undo step");
    }

    @Test
    void theStepsOfAnExpressionAreReadAndCanBeRemoved() {
        openBuilder(XSLT.replace("\"Share\"", "\"upper-case(normalize-space(Share))\""), XML, SHARE);
        assertEquals("upper-case(normalize-space(Share))", expression());
        fx(() -> this.<ToggleButton>find("#xslt-expr-step-1"), ToggleButton::fire);
        press("#xslt-expr-remove");
        assertEquals("upper-case(Share)", expression());
        // with the keyboard: to the last step and away with it
        key("#xslt-expr-step-0", KeyCode.RIGHT);
        key("#xslt-expr-step-1", KeyCode.DELETE);
        assertEquals("Share", expression());
        key("#xslt-expr-step-0", KeyCode.DELETE);
        assertEquals("Share", expression(), "the first step stays");
    }

    @Test
    void enterOnAStepLeadsToItsFieldsAndAppliesNothing() {
        openBuilder(XSLT.replace("\"Share\"", "\"Share || ' %'\""), XML, SHARE);
        key("#xslt-expr-step-1", KeyCode.ENTER);
        assertNotNull(fx(this::builder));
        assertTrue(fx(() -> find("#xslt-expr-after").isFocused()));
    }

    @Test
    void emptyValuesThatBreakAStepAreReplacedWithOneClick() {
        openBuilder(XSLT.replace("\"Share\"", "\"format-number(Share, '0.0')\""),
                XML.replace("<Share>2.25</Share>", ""), SHARE);
        await(() -> this.<Hyperlink>find("#xslt-expr-offer").isVisible());
        assertTrue(label("#xslt-expr-status").contains("NaN"), label("#xslt-expr-status"));
        fx(() -> this.<Hyperlink>find("#xslt-expr-offer"), Hyperlink::fire);
        awaitStatus("Valid for all 2 positions");
        assertEquals("0.0", last(1));
        assertEquals("format-number(if (Share != '') then Share else 0, '0.0')", expression());
    }

    @Test
    void anExpressionWithAMistakeIsAppliedOnlyAfterAWarning() {
        openBuilder(XSLT, XML, SHARE);
        fx(() -> this.<ToggleButton>find("#xslt-expr-mode-xpath"), ToggleButton::fire);
        fx(() -> {
            this.<CodeArea>find("#xslt-expr-text-area").replaceText("sum(Share");
            return null;
        });
        press("#xslt-expr-apply");
        assertNotNull(fx(this::builder));
        assertEquals("Apply Anyway", fx(() -> this.<Button>find("#xslt-expr-apply").getText()));
        press("#xslt-expr-apply");
        await(() -> builder() == null);
        assertEquals(XSLT.replace("\"Share\"", "\"sum(Share\""), text());
    }

    @Test
    void textTypedAsXPathComesBackAsSteps() {
        openBuilder(XSLT, XML, SHARE);
        assertFalse(fx(() -> this.<CodeArea>find("#xslt-expr-text-area").isEditable()));
        fx(() -> this.<ToggleButton>find("#xslt-expr-mode-xpath"), ToggleButton::fire);
        fx(() -> {
            this.<CodeArea>find("#xslt-expr-text-area").replaceText("round(Share)");
            return null;
        });
        awaitStatus("Valid for all 2 positions");
        assertEquals("2", last(1));
        fx(() -> this.<ToggleButton>find("#xslt-expr-mode-steps"), ToggleButton::fire);
        assertNotNull(fx(() -> find("#xslt-expr-step-1")));
        assertEquals("round(Share)", expression());
    }

    @Test
    void aFieldIsChosenInTheInput() {
        openBuilder(XSLT, XML, SHARE);
        await(() -> tab.xsltBlockView.inputTree().input() != null);
        press("#xslt-expr-choose-place");
        fx(() -> {
            TreeView<?> tree = (TreeView<?>) find("#xslt-expr-picker").lookup(".tree-view");
            tree.getRoot().setExpanded(true);
            for (int i = 0; i < tree.getExpandedItemCount(); i++) {
                tree.getTreeItem(i).setExpanded(true);
                if (tree.getTreeItem(i).getValue() instanceof XsltInputTree.Place item && item.node() != null
                        && item.node().name().equals("Name")) {
                    tree.getSelectionModel().select(i);
                }
            }
            tree.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            return null;
        });
        assertEquals("Name", expression());
        awaitText("#xslt-expr-value-0", "Bond");
    }

    @Test
    void everyFunctionCanBeFound() {
        openBuilder(XSLT, XML, SHARE);
        press("#xslt-expr-add-function");
        type("#xslt-expr-function-search", "substring-bef");
        fx(() -> {
            find("#xslt-expr-function-search").fireEvent(
                    new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            return null;
        });
        type("#xslt-expr-argument-2", ".");
        assertEquals("substring-before(Share, '.')", expression());
        awaitText("#xslt-expr-value-1", "1234");
    }

    @Test
    void severalValuesAreSummarized() {
        openBuilder(XSLT.replace("\"Share\"", "\"../Position/Share\""), XML, SHARE);
        awaitStatus("Valid for all 2 positions");
        fx(() -> {
            MenuButton menu = find("#xslt-expr-add-summarize");
            assertEquals(1, menu.getParent().getChildrenUnmodifiable().indexOf(menu), "offered first");
            menu.getItems().stream().filter(i -> i.getId().equals("xslt-expr-add-sum")).findFirst()
                    .ifPresent(MenuItem::fire);
            return null;
        });
        assertEquals("sum(../Position/Share)", expression());
        awaitText("#xslt-expr-value-1", "1236.75");
    }

    @Test
    void withoutAnInputTheSyntaxIsChecked() {
        openBuilder(XSLT, null, SHARE);
        awaitStatus("Without an input there are no values to show.");
        assertEquals("Choose Input…", fx(() -> this.<Hyperlink>find("#xslt-expr-offer").getText()));
    }

    @Test
    void aStylesheetThatChangedMeanwhileIsNotOverwritten() {
        openBuilder(XSLT, XML, SHARE);
        fx(() -> {
            tab.view.getCodeArea().insertText(0, "<!-- new -->");
            return null;
        });
        press("#xslt-expr-apply");
        assertNotNull(fx(this::builder));
        assertTrue(label("#xslt-expr-status").contains("changed meanwhile"));
        WaitForAsyncUtils.sleep(1_500, TimeUnit.MILLISECONDS); // values that were on their way
        assertTrue(label("#xslt-expr-status").contains("changed meanwhile"), "the reason stays");
    }

    @Test
    void theFieldOpensTheBuilderWithWhatWasTyped() {
        open(XSLT, XML);
        select(SHARE);
        fx(() -> {
            tab.xsltBlockView.editing().edit();
            return null;
        });
        CodeArea area = fx(() -> tab.xsltBlockView.editing().editor().area());
        fx(() -> {
            area.replaceText("Share * 2");
            area.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false,
                    !mac(), false, mac()));
            return null;
        });
        await(() -> builder() != null);
        assertEquals("Share * 2", expression());
        assertEquals(XSLT, text(), "nothing is written before it is applied");
    }

    private static boolean mac() {
        return System.getProperty("os.name").startsWith("Mac");
    }

    @Test
    void everyExpressionCanBeBuilt() {
        open(CONDITION, XML);
        select(H1);
        assertTrue(fx(() -> tab.xsltBlockView.editing().buildable().isEmpty()));
        for (int row : new int[] {LOOP, 2, SHARE}) {
            select(row);
            assertTrue(fx(() -> tab.xsltBlockView.editing().buildable().isPresent()), "row " + row);
        }
        assertNull(fx(this::builder));
    }

    @Test
    void aConditionIsBuiltFromRows() {
        openBuilder(CONDITION, XML, SHARE);
        awaitStatus("Applies in 1 of 2 positions");
        assertEquals("1234.5 → yes", label("#xslt-cond-result-0"));
        fx(() -> this.<TableView<StepValues.Row>>find("#xslt-expr-table"), t -> t.getSelectionModel().select(1));
        assertEquals("2.25 → no", label("#xslt-cond-result-0"));

        press("#xslt-cond-add");
        type("#xslt-cond-left-1", "Name");
        choose("#xslt-cond-operator-1", 1);
        type("#xslt-cond-value-1", "Bond");
        assertEquals("Share > 5 and not(Name = 'Bond')", expression());
        awaitStatus("Applies in 0 of 2 positions");
        choose("#xslt-cond-word", 1);
        assertEquals("Share > 5 or not(Name = 'Bond')", expression());
        awaitStatus("Applies in 2 of 2 positions");

        press("#xslt-expr-apply");
        await(() -> builder() == null);
        assertEquals(CONDITION.replace("Share &gt; 5", "Share &gt; 5 or not(Name = 'Bond')"), text());
    }

    @Test
    void aGroupStandsInBracketsAndRowsCanBeRemoved() {
        openBuilder(CONDITION, XML, SHARE);
        assertTrue(fx(() -> find("#xslt-cond-remove-0").isDisabled()), "a condition needs a row");
        press("#xslt-cond-add-group");
        type("#xslt-cond-left-1-0", "Name");
        type("#xslt-cond-left-1-1", "@id");
        assertEquals("Share > 5 and (Name != '' or @id != '')", expression());
        awaitText("#xslt-cond-result-1-0", "Bond → yes");
        assertFalse(fx(() -> find("#xslt-cond-add-group-1").isVisible()), "groups have one level");
        press("#xslt-cond-remove-1-1");
        press("#xslt-cond-remove-0");
        awaitStatus("Applies in 2 of 2 positions");
    }

    @Test
    void whatIsTypedKeepsItsFieldAndAMistakeNamesItsRow() {
        openBuilder(CONDITION, XML, SHARE);
        Node before = fx(() -> find("#xslt-cond-left-0"));
        type("#xslt-cond-left-0", "Share +");
        await(() -> this.<Label>find("#xslt-expr-status").getText().contains("Condition 1"));
        assertEquals(before, fx(() -> find("#xslt-cond-left-0")));
    }

    @Test
    void aFieldWithFewValuesOffersThem() {
        openBuilder(CONDITION.replace("Share &gt; 5", "Name = 'x'"), XML, SHARE);
        MenuButton values = fx(() -> find("#xslt-cond-value-0-values"));
        await(values::isVisible);
        assertEquals(java.util.List.of("Bond", "Fund"), fx(() -> values.getItems().stream().map(MenuItem::getText).toList()));
        fx(() -> {
            values.getItems().getFirst().fire();
            return null;
        });
        assertEquals("Name = 'Bond'", expression());
    }

    @Test
    void aSelectionIsFilteredAndLimited() {
        openBuilder(XSLT, XML, LOOP);
        awaitStatus("Finds 2");
        assertNull(fx(() -> find("#xslt-expr-add-format-number")), "a loop works on nodes");
        press("#xslt-expr-add-where");
        type("#xslt-cond-left-0", "Name");
        choose("#xslt-cond-operator-0", 0);
        type("#xslt-cond-value-0", "Fund");
        assertEquals("r/Position[Name = 'Fund']", expression());
        awaitStatus("Finds 1");
        press("#xslt-expr-add-first");
        assertEquals("(r/Position[Name = 'Fund'])[1]", expression());
        awaitStatus("Finds 1");

        fx(() -> this.<ToggleButton>find("#xslt-expr-step-1"), ToggleButton::fire);
        type("#xslt-cond-value-0", "Cash");
        awaitStatus("Finds nothing");
        press("#xslt-expr-apply");
        await(() -> builder() == null);
        assertEquals(XSLT.replace("\"r/Position\"", "\"(r/Position[Name = 'Cash'])[1]\""), text());
    }

    // ----- without the mouse, and for a screen reader ----------------------------

    @Test
    void aValueIsBuiltWithTheKeyboardAlone(FxRobot robot) {
        openBuilder(XSLT, XML, SHARE);
        await(() -> find("#xslt-expr-step-0").isFocused());
        focus("#xslt-expr-add-join");
        robot.push(KeyCode.ENTER); // presses the button and not the one that applies
        await(() -> find("#xslt-expr-after").isFocused());
        robot.push(KeyCode.X);
        assertEquals("Share || 'x'", expression());
        focus("#xslt-expr-mode-xpath");
        robot.push(KeyCode.ENTER);
        await(() -> area().isFocused());
        robot.push(KeyCode.TAB);
        await(() -> !area().isFocused());
        assertEquals("Share || 'x'", expression(), "Tab leaves the text");
        fx(() -> {
            area().requestFocus();
            return null;
        });
        robot.push(KeyCode.CONTROL, KeyCode.ENTER);
        await(() -> builder() == null);
        assertEquals(XSLT.replace("\"Share\"", "\"Share || 'x'\""), text());
    }

    @Test
    void escapeLeavesWhatWasOpenedAndNotTheDialog(FxRobot robot) {
        openBuilder(XSLT, XML, SHARE);
        focus("#xslt-expr-add-function");
        robot.push(KeyCode.ENTER);
        await(() -> find("#xslt-expr-function-search").isFocused());
        robot.push(KeyCode.S);
        robot.push(KeyCode.ESCAPE);
        assertEquals("", fx(() -> this.<TextField>find("#xslt-expr-function-search").getText()));
        robot.push(KeyCode.DOWN);
        await(() -> find("#xslt-expr-function-list").isFocused());
        robot.push(KeyCode.ESCAPE);
        await(() -> find("#xslt-expr-add-function").isFocused());
        assertFalse(fx(() -> find("#xslt-expr-functions").isVisible()));

        focus("#xslt-expr-choose-place");
        robot.push(KeyCode.ENTER);
        await(() -> find("#xslt-expr-picker").isVisible());
        robot.push(KeyCode.ESCAPE);
        await(() -> find("#xslt-expr-path").isFocused());

        focus("#xslt-expr-source");
        robot.push(KeyCode.ENTER);
        await(() -> this.<ComboBox<?>>find("#xslt-expr-source").isShowing());
        robot.push(KeyCode.ESCAPE);
        await(() -> !this.<ComboBox<?>>find("#xslt-expr-source").isShowing());
        assertNotNull(fx(this::builder));
        robot.push(KeyCode.ESCAPE);
        await(() -> builder() == null);
        assertEquals(XSLT, text());
    }

    @Test
    void theKeyboardStaysWhenAStepIsRemovedOrTheFieldsChange(FxRobot robot) {
        openBuilder(XSLT.replace("\"Share\"", "\"upper-case(Share)\""), XML, SHARE);
        focus("#xslt-expr-remove");
        robot.push(KeyCode.ENTER);
        await(() -> find("#xslt-expr-step-0").isFocused());
        assertEquals("Share", expression());
        focus("#xslt-expr-source");
        choose("#xslt-expr-source", 1);
        await(() -> find("#xslt-expr-source").isFocused());
    }

    @Test
    void anEnterKeyHeldDownDoesNotPassTheWarning() {
        openBuilder(XSLT.replace("\"Share\"", "\"sum(Share\""), XML, SHARE);
        KeyEvent press = new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, true, false, false);
        fx(() -> {
            for (int i = 0; i < 3; i++) {
                find("#xslt-expr-step-0").fireEvent(press);
            }
            return null;
        });
        assertEquals("Apply Anyway", fx(() -> this.<Button>find("#xslt-expr-apply").getText()));
    }

    @Test
    void aScreenReaderHearsEveryPartAndWhatItGives() {
        openBuilder(XSLT.replace("\"Share\"", "\"Share || ' %'\""), XML, SHARE);
        awaitStatus("Valid for all 2 positions");
        assertEquals("Field, Share, 1234.5", fx(() -> find("#xslt-expr-step-0").getAccessibleText()));
        assertEquals("Valid for all 2 positions", fx(() -> find("#xslt-expr-apply").getAccessibleHelp()));
        assertEquals(List.of(), unnamed());
        fx(() -> this.<ToggleButton>find("#xslt-expr-mode-xpath"), ToggleButton::fire);
        assertEquals(List.of(), unnamed());
    }

    @Test
    void theRowsOfAConditionAreToldApart() {
        openBuilder(CONDITION, XML, SHARE);
        press("#xslt-cond-add-group");
        awaitText("#xslt-cond-result-0", "1234.5 → yes");
        await(() -> find("#xslt-cond-left-1-0").isFocused());
        assertEquals("Condition 1: Field", fx(() -> find("#xslt-cond-left-0").getAccessibleText()));
        assertEquals("1234.5 → yes", fx(() -> find("#xslt-cond-left-0").getAccessibleHelp()));
        assertEquals("Condition 2.1: Field", fx(() -> find("#xslt-cond-left-1-0").getAccessibleText()));
        assertEquals(List.of(), unnamed());
    }

    private List<AccessibilityAudit.Finding> unnamed() {
        return fx(() -> AccessibilityAudit.audit(builder().getDialogPane(), "expression builder"));
    }

    private CodeArea area() {
        return builder().area();
    }

    private void focus(String selector) {
        fx(() -> {
            find(selector).requestFocus();
            return null;
        });
    }

    // ----- helpers --------------------------------------------------------------

    private void openBuilder(String xslt, String xml, int row) {
        open(xslt, xml);
        select(row);
        fx(() -> {
            tab.xsltBlockView.editing().build();
            return null;
        });
        await(() -> builder() != null && builder().isShowing());
    }

    private void open(String xslt, String xml) {
        ServiceRegistry.get(PropertiesService.class).set(XsltGraphicPreferences.SUBVIEW, "blocks");
        fx(() -> {
            if (xml != null) {
                host.openGeneratedDocument(xml, EditorFileType.XML, "input.xml");
            }
            host.openGeneratedDocument(xslt, EditorFileType.XSLT, "sheet.xslt");
            tab = (EditorTab) host.selectedTab();
            host.setActiveViewMode(ViewMode.GRAPHIC);
            return null;
        });
        await(() -> tab.showsXsltBlocks() && !list().getItems().isEmpty());
        fx(() -> {
            tab.xsltBlockView.tree().root().children().stream().filter(b -> b.name().endsWith("template")).findFirst()
                    .ifPresent(t -> tab.xsltBlockView.reveal(t.children().getFirst()));
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    private ListView<BlockRow> list() {
        return (ListView<BlockRow>) host.lookup("#xslt-blocks-list");
    }

    private void select(int row) {
        fx(() -> {
            list().getSelectionModel().clearAndSelect(row);
            return null;
        });
    }

    private ExpressionBuilderDialog builder() {
        return tab == null || tab.xsltBlockView == null ? null : tab.xsltBlockView.editing().builder();
    }

    @SuppressWarnings("unchecked")
    private <T extends Node> T find(String selector) {
        return (T) builder().getDialogPane().lookup(selector);
    }

    private void press(String selector) {
        fx(() -> {
            Button button = find(selector);
            assertFalse(button.isDisabled(), selector);
            button.fire();
            return null;
        });
    }

    private void choose(String selector, int index) {
        fx(() -> {
            this.<ComboBox<?>>find(selector).getSelectionModel().select(index);
            return null;
        });
    }

    private void type(String selector, String text) {
        fx(() -> {
            this.<TextField>find(selector).setText(text);
            return null;
        });
    }

    private void key(String selector, KeyCode code) {
        fx(() -> {
            find(selector).fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
            return null;
        });
    }

    private String expression() {
        return fx(() -> this.<CodeArea>find("#xslt-expr-text-area").getText());
    }

    private String label(String selector) {
        return fx(() -> this.<Label>find(selector).getText());
    }

    /** @return the result in a pass */
    private String last(int pass) {
        return fx(() -> {
            TableView<StepValues.Row> table = find("#xslt-expr-table");
            return table.getItems().get(pass).values().getLast().text();
        });
    }

    private void awaitStatus(String text) {
        awaitText("#xslt-expr-status", text);
    }

    private void awaitText(String selector, String text) {
        try {
            WaitForAsyncUtils.waitFor(TIMEOUT, TimeUnit.MILLISECONDS, () -> text.equals(label(selector)));
        } catch (java.util.concurrent.TimeoutException e) {
            throw new AssertionError(selector + " is “" + label(selector) + "”, not “" + text + "”; status “"
                    + label("#xslt-expr-status") + "”, expression " + expression(), e);
        }
    }

    private String text() {
        return fx(() -> tab.view.getCodeArea().getText());
    }

    private static void await(Callable<Boolean> condition) {
        try {
            WaitForAsyncUtils.waitFor(TIMEOUT, TimeUnit.MILLISECONDS, () -> fx(condition));
        } catch (java.util.concurrent.TimeoutException e) {
            throw new AssertionError("Timed out", e);
        }
    }

    private static <T extends Node> void fx(Callable<T> node, java.util.function.Consumer<T> action) {
        fx(() -> {
            action.accept(node.call());
            return null;
        });
    }

    private static <T> T fx(Callable<T> call) {
        T result = WaitForAsyncUtils.waitForAsyncFx(TIMEOUT, call);
        WaitForAsyncUtils.waitForFxEvents();
        return result;
    }
}
