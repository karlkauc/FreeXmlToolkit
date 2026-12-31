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
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ToggleButton;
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

/** The rows of a stylesheet show what their blocks give with the open XML document. */
@ExtendWith(ApplicationExtension.class)
class XsltBlockViewValuesTest {

    private static final long TIMEOUT = 15_000;
    private static final String XSLT = """
            <xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" version="3.0">
              <xsl:param name="unit" select="'EUR'"/>
              <xsl:template match="/">
                <h1>Report</h1>
                <xsl:for-each select="r/Position">
                  <td><xsl:value-of select="Name"/></td>
                  <td><xsl:value-of select="Amount"/></td>
                  <td><xsl:value-of select="Nothing"/></td>
                  <td><xsl:value-of select="$unit"/></td>
                </xsl:for-each>
              </xsl:template>
            </xsl:stylesheet>
            """;
    private static final String XML = "<r><Position><Name>Bond</Name><Amount>1</Amount></Position>"
            + "<Position><Name>Share</Name></Position></r>";
    /** The rows of {@link #XSLT}. */
    private static final int LOOP = 1;
    private static final int NAME = 2;
    private static final int AMOUNT = 3;
    private static final int NOTHING = 4;

    private EditorHost host;
    private EditorTab xmlTab;
    private EditorTab tab;

    @Start
    void start(Stage stage) {
        host = new EditorHost();
        stage.setScene(new Scene(host, 1100, 600));
        stage.show();
    }

    @AfterEach
    void reset() {
        PropertiesService settings = ServiceRegistry.get(PropertiesService.class);
        settings.set(XsltGraphicPreferences.SUBVIEW, "grid");
        settings.set(XsltGraphicPreferences.EXAMPLE_VALUES, "true");
    }

    @Test
    void rowsShowTheValuesOfThePassLookedAt() {
        open(XSLT, XML);
        awaitValue(LOOP, "2×");
        assertEquals("Bond", value(NAME));
        assertEquals("(empty)", value(NOTHING));

        select(NAME);
        assertEquals("Position 1 of 2", this.<Label>find("#xslt-blocks-pass").getText());
        assertTrue(this.<Button>find("#xslt-blocks-pass-previous").isDisabled());
        fx(() -> this.<Button>find("#xslt-blocks-pass-next"), Button::fire);
        assertEquals("Share", value(NAME));
        assertEquals("Position 2 of 2", this.<Label>find("#xslt-blocks-pass").getText());
        assertTrue(this.<Button>find("#xslt-blocks-pass-next").isDisabled());
    }

    @Test
    void whatNeverMatchesIsMarkedAndWhatIsSometimesEmptyToo() {
        open(XSLT, XML);
        awaitValue(LOOP, "2×");
        assertEquals("no match", warning(NOTHING));
        assertEquals("1 of 2 empty", warning(AMOUNT));
        assertEquals("", warning(NAME));
    }

    @Test
    void textAndValuesOfAnElementAreShownTogether() {
        open(XSLT.replace("<td><xsl:value-of select=\"Name\"/></td>",
                "<td>No. &#8470; <b><xsl:value-of select=\"Name\"/></b><xsl:text> </xsl:text>(<xsl:value-of select=\"$unit\"/>)</td>"), XML);
        awaitValue(NAME, "No. № Bond (EUR)");
    }

    @Test
    void anEditKeepsThePassAndRunsAgain() {
        open(XSLT, XML);
        awaitValue(NAME, "Bond");
        select(NAME);
        fx(() -> this.<Button>find("#xslt-blocks-pass-next"), Button::fire);
        fx(() -> {
            var area = tab.view.getCodeArea();
            int at = area.getText().indexOf("\"Name\"") + 1;
            area.replaceText(at, at + 4, "upper-case(Name)");
            return null;
        });
        awaitValue(NAME, "SHARE");
    }

    @Test
    void theInputIsFollowed() {
        open(XSLT, XML);
        awaitValue(NAME, "Bond");
        fx(() -> {
            var area = xmlTab.view.getCodeArea();
            int at = area.getText().indexOf("Bond");
            area.replaceText(at, at + 4, "Fund");
            return null;
        });
        awaitValue(NAME, "Fund");
    }

    @Test
    void anErrorKeepsTheLastValuesAndLeadsToItsLine() {
        open(XSLT, XML);
        awaitValue(NAME, "Bond");
        fx(() -> {
            var area = tab.view.getCodeArea();
            int at = area.getText().indexOf("\"Amount\"") + 1;
            area.replaceText(at, at + 6, "Amount(");
            return null;
        });
        await(() -> this.<Hyperlink>find("#xslt-blocks-values-link").isVisible());
        assertEquals("Line 7", this.<Hyperlink>find("#xslt-blocks-values-link").getText());
        assertEquals("Bond", value(NAME));
    }

    @Test
    void withoutAnInputTheHeaderOffersToChooseOne() {
        open(XSLT, null);
        await(() -> this.<Hyperlink>find("#xslt-blocks-values-link").isVisible());
        assertNull(fx(() -> tab.xsltBlockView.values()));
        assertEquals("", value(NAME));
    }

    @Test
    void theToggleTurnsTheValuesOffAndOn() {
        open(XSLT, XML);
        awaitValue(NAME, "Bond");
        fx(() -> this.<ToggleButton>find("#xslt-blocks-values-toggle"), ToggleButton::fire);
        assertEquals("", value(NAME));
        assertFalse(XsltGraphicPreferences.exampleValuesShown());
        assertFalse(this.<Node>find("#xslt-blocks-values").isVisible());
        fx(() -> this.<ToggleButton>find("#xslt-blocks-values-toggle"), ToggleButton::fire);
        awaitValue(NAME, "Bond");
    }

    @Test
    void theInspectorGetsEveryPassOfTheSelectedBlock() {
        open(XSLT, XML);
        awaitValue(NAME, "Bond");
        select(NAME);
        XsltExampleList examples = fx(() -> host.activeXsltExamplesProperty().get());
        assertNotNull(examples);
        assertEquals(List.of("Bond", "Share"), examples.values());
        fx(() -> {
            examples.choose().accept(1);
            return null;
        });
        assertEquals("Share", value(NAME));
        assertEquals(1, fx(() -> host.activeXsltExamplesProperty().get().current()));
        select(LOOP);
        assertEquals(2, fx(() -> host.activeXsltExamplesProperty().get().values().size()));
        fx(() -> {
            host.selectTab(xmlTab);
            return null;
        });
        await(() -> host.activeXsltExamplesProperty().get() == null);
    }

    @Test
    void screenReadersHearTheValue() {
        open(XSLT, XML);
        awaitValue(NAME, "Bond");
        await(() -> list().lookupAll(".fxt-block-cell").stream()
                .anyMatch(c -> c.getAccessibleText() != null && c.getAccessibleText().contains("example value: Bond")));
    }

    // ----- helpers --------------------------------------------------------------

    private void open(String xslt, String xml) {
        ServiceRegistry.get(PropertiesService.class).set(XsltGraphicPreferences.SUBVIEW, "blocks");
        fx(() -> {
            if (xml != null) {
                host.openGeneratedDocument(xml, EditorFileType.XML, "input.xml");
                xmlTab = (EditorTab) host.selectedTab();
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

    private ListView<BlockRow> list() {
        return find("#xslt-blocks-list");
    }

    private void select(int row) {
        fx(() -> {
            list().getSelectionModel().select(row);
            return null;
        });
    }

    private XsltBlockRowValues.RowValue row(int index) {
        return fx(() -> tab.xsltBlockView.valueForTest(index));
    }

    private String value(int row) {
        return row(row).text();
    }

    private String warning(int row) {
        return row(row).warning();
    }

    private void awaitValue(int row, String text) {
        await(() -> tab.xsltBlockView.valueForTest(row).text().equals(text));
    }

    @SuppressWarnings("unchecked")
    private <T extends Node> T find(String selector) {
        return (T) tab.xsltBlockView.lookup(selector);
    }

    private static <T extends Node> void fx(Callable<T> node, java.util.function.Consumer<T> action) {
        fx(() -> {
            action.accept(node.call());
            return null;
        });
    }

    private static <T> T fx(Callable<T> action) {
        T result = WaitForAsyncUtils.waitForAsyncFx(TIMEOUT, action);
        WaitForAsyncUtils.waitForFxEvents();
        return result;
    }

    private static void await(Callable<Boolean> condition) {
        try {
            WaitForAsyncUtils.waitFor(TIMEOUT, TimeUnit.MILLISECONDS,
                    () -> WaitForAsyncUtils.waitForAsyncFx(TIMEOUT, condition));
        } catch (java.util.concurrent.TimeoutException e) {
            throw new AssertionError("not in time", e);
        }
    }
}
