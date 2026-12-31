package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.TreeItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits.Place;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputDrop.Choice;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputNode;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputStructure;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/** The input beside the blocks: what the tree shows, and what a node becomes that is dropped or inserted with the keyboard. */
@ExtendWith(ApplicationExtension.class)
class XsltInputTreeViewTest {

    private static final long TIMEOUT = 15_000;
    private static final String XSLT = """
            <xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" version="3.0">
              <xsl:template match="/">
                <table/>
                <p><xsl:value-of select="//Name[1]"/></p>
              </xsl:template>
              <xsl:function name="f:x" xmlns:f="u:f">
                <b/>
              </xsl:function>
            </xsl:stylesheet>
            """;
    private static final String XML = "<Data><Funds><Fund><Id>F1</Id><Ps><P><Name>Bond</Name><Cur>EUR</Cur></P>"
            + "<P><Name>Share</Name><Cur>USD</Cur></P></Ps></Fund></Funds></Data>";

    private EditorHost host;
    private EditorTab tab;

    @Start
    void start(Stage stage) {
        host = new EditorHost();
        stage.setScene(new Scene(host, 1100, 700));
        stage.show();
    }

    @AfterEach
    void reset() {
        fx(() -> {
            if (tab != null && tab.xsltBlockView.editing().inputMenu() != null) {
                tab.xsltBlockView.editing().inputMenu().hide();
            }
            return null;
        });
        PropertiesService settings = ServiceRegistry.get(PropertiesService.class);
        settings.set(XsltGraphicPreferences.SUBVIEW, "grid");
        settings.set(XsltGraphicPreferences.EXAMPLE_VALUES, "true");
    }

    @Test
    void theTreeShowsChainsCountsAndWhatIsUsed() {
        open();
        assertEquals(List.of("… / Funds / Fund", "Id", "Ps / P", "Name", "Cur"), fx(() -> labels(tree().tree().getRoot(), new ArrayList<>())));
        assertEquals("2×", XsltInputTree.detail(node("P")));
        assertEquals("F1", XsltInputTree.detail(node("Id")));
        assertEquals("Bond", node("Name").firstValue());
    }

    @Test
    void theSearchKeepsWhatLeadsToAMatch() {
        open();
        fx(() -> {
            ((TextField) tree().lookup("#xslt-input-search")).setText("cur");
            return null;
        });
        assertEquals(List.of("… / Funds / Fund", "Ps / P", "Cur"), fx(() -> labels(tree().tree().getRoot(), new ArrayList<>())));
    }

    @Test
    void theTreeIsThereWithoutExampleValues() {
        ServiceRegistry.get(PropertiesService.class).set(XsltGraphicPreferences.EXAMPLE_VALUES, "false");
        open();
        assertNotNull(node("P"));
    }

    @Test
    void aDroppedNodeAsksAndTheTickedColumnsAreCreated() {
        open();
        drop("P", "<table");
        InputDropMenu menu = fx(() -> tab.xsltBlockView.editing().inputMenu());
        assertTrue(fx(menu::isShowing));
        assertEquals("Insert P into table as", fx(() -> ((Label) menu.content().lookup("#xslt-drop-title")).getText()));
        assertEquals(List.of("xslt-drop-loop", "xslt-drop-template", "xslt-drop-group", "xslt-drop-count"),
                fx(() -> ((javafx.scene.layout.VBox) menu.content().lookup("#xslt-drop-choices")).getChildren().stream()
                        .map(javafx.scene.Node::getId).toList()));
        fx(() -> {
            menu.choose(Choice.LOOP);
            return null;
        });
        await(() -> text().contains("<xsl:for-each select=\"/Data/Funds/Fund/Ps/P\">"));
        assertTrue(text().contains("<xsl:value-of select=\"Name\"/>") && text().contains("<xsl:value-of select=\"Cur\"/>"), text());
        String after = text();
        fx(() -> {
            tab.view.getCodeArea().undo();
            return null;
        });
        assertEquals(XSLT, text(), "one step");
        assertFalse(after.equals(text()));
    }

    @Test
    void aSingleValueDroppedOnAnElementDoesNotAsk() {
        open();
        drop("Id", "<table");
        await(() -> text().contains("<xsl:value-of select=\"/Data/Funds/Fund/Id\"/>"));
        assertNull(fx(() -> tab.xsltBlockView.editing().inputMenu()));
    }

    @Test
    void inAFunctionNothingIsInserted() {
        open();
        fx(() -> {
            var view = tab.xsltBlockView;
            var b = view.tree().blockAt(XSLT.indexOf("<b/>")).orElseThrow();
            var drop = new org.fxt.freexmltoolkit.service.xslt.blocks.input.InputDrop(view.tree(),
                    new org.fxt.freexmltoolkit.service.xslt.blocks.input.InputPaths(view.tree(), tree().input()), node("P"), b, Place.INTO);
            assertTrue(XsltBlockEditing.reason(drop).orElse("").contains("function"));
            return null;
        });
    }

    @Test
    void enterOffersTheSameChoicesBehindTheSelection() {
        open();
        fx(() -> {
            tab.xsltBlockView.list().getSelectionModel().clearAndSelect(0);
            select(tree().tree().getRoot(), "Ps / P");
            tree().tree().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            return null;
        });
        assertTrue(fx(() -> tab.xsltBlockView.editing().inputMenu().isShowing()));
    }

    @Test
    void withoutADocumentTheTreeSaysWhatToDo() {
        fx(() -> {
            XsltInputTree empty = new XsltInputTree();
            Label hint = (Label) empty.lookup("#xslt-input-hint");
            assertTrue(hint.isVisible() && hint.getText().contains("XML document"));
            empty.show(null, Set.of(), "big.xml", "too large");
            assertEquals("too large", hint.getText());
            InputStructure input = InputStructure.of(XML);
            empty.show(input, Set.of(), "a.xml", null);
            assertFalse(hint.isVisible());
            return null;
        });
    }

    // ----- helpers ------------------------------------------------------------------

    private void open() {
        ServiceRegistry.get(PropertiesService.class).set(XsltGraphicPreferences.SUBVIEW, "blocks");
        fx(() -> {
            host.openGeneratedDocument(XML, EditorFileType.XML, "input.xml");
            host.openGeneratedDocument(XSLT, EditorFileType.XSLT, "sheet.xslt");
            tab = (EditorTab) host.selectedTab();
            host.setActiveViewMode(ViewMode.GRAPHIC);
            return null;
        });
        await(() -> tab.showsXsltBlocks() && tree().input() != null);
        fx(() -> {
            tab.xsltBlockView.reveal(tab.xsltBlockView.tree().blockAt(XSLT.indexOf("<table")).orElseThrow());
            return null;
        });
    }

    private void drop(String name, String target) {
        fx(() -> {
            var view = tab.xsltBlockView;
            int row = view.state().rowOf(view.tree().blockAt(XSLT.indexOf(target)).orElseThrow()).orElseThrow();
            view.dragging().start(node(name), tree().input());
            assertTrue(view.dragging().over(row, 0.5), "allowed");
            assertTrue(view.dragging().drop());
            return null;
        });
    }

    private XsltInputTree tree() {
        return tab.xsltBlockView.inputTree();
    }

    private InputNode node(String name) {
        return find(tree().input().document(), name);
    }

    private static InputNode find(InputNode from, String name) {
        for (InputNode child : from.children()) {
            InputNode found = child.name().equals(name) ? child : find(child, name);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private List<String> labels(TreeItem<XsltInputTree.Place> from, List<String> found) {
        for (TreeItem<XsltInputTree.Place> item : from.getChildren()) {
            found.add(item.getValue().label());
            labels(item, found);
        }
        return found;
    }

    private void select(TreeItem<XsltInputTree.Place> from, String label) {
        for (TreeItem<XsltInputTree.Place> item : from.getChildren()) {
            if (item.getValue().label().equals(label)) {
                tree().tree().getSelectionModel().select(item);
            }
            select(item, label);
        }
    }

    private String text() {
        return fx(() -> tab.view.getCodeArea().getText());
    }

    private static void await(Callable<Boolean> condition) {
        try {
            WaitForAsyncUtils.waitFor(TIMEOUT, TimeUnit.MILLISECONDS, () -> fx(condition));
        } catch (java.util.concurrent.TimeoutException e) {
            throw new AssertionError("timed out", e);
        }
    }

    private static <T> T fx(Callable<T> action) {
        return WaitForAsyncUtils.waitForAsyncFx(TIMEOUT, action);
    }
}
