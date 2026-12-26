package org.fxt.freexmltoolkit.controls.shell.schema;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;

import javafx.scene.Scene;
import javafx.scene.control.TreeItem;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.v2.xmleditor.editor.XmlEditorContext;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Verifies the XML-instance tree renders the shared {@link XmlNode} model's element structure.
 */
@ExtendWith(ApplicationExtension.class)
class XmlInstanceTreeViewTest {

    private XmlInstanceTreeView tree;

    @Start
    void start(Stage stage) {
        tree = new XmlInstanceTreeView();
        stage.setScene(new Scene(tree, 400, 500));
        stage.show();
    }

    private XmlEditorContext context(String xml) {
        XmlEditorContext ctx = new XmlEditorContext();
        ctx.loadDocumentFromString(xml);
        return ctx;
    }

    @Test
    void rendersElementTree() {
        XmlEditorContext ctx = context("<order id=\"1\"><item>a</item><item>b</item></order>");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            tree.setModel(ctx);
            return null;
        });
        TreeItem<XmlNode> root = WaitForAsyncUtils.waitForAsyncFx(2000, () -> tree.getRoot());
        assertNotNull(root);
        assertEquals("order", ((XmlElement) root.getValue()).getQualifiedName());
        long elementChildren = root.getChildren().stream()
                .filter(c -> c.getValue() instanceof XmlElement).count();
        assertEquals(2, elementChildren, "two <item> children expected");
    }

    @Test
    void nullModelClearsTheTree() {
        XmlEditorContext ctx = context("<order id=\"1\"><item>a</item></order>");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            tree.setModel(ctx);
            return null;
        });
        assertNotNull(WaitForAsyncUtils.waitForAsyncFx(2000, () -> tree.getRoot()));
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            tree.setModel(null);
            return null;
        });
        assertNull(WaitForAsyncUtils.waitForAsyncFx(2000, () -> tree.getRoot()));
    }

    @Test
    void attributesAreRowsOfTheirOwnThatReportTheirElement() {
        XmlEditorContext ctx = context("<order id=\"1\" status=\"open\"><item>a</item></order>");
        XmlNode[] reported = {null};
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            tree.setOnSelectionChanged(n -> reported[0] = n);
            tree.setModel(ctx);
            return null;
        });
        TreeItem<XmlNode> root = WaitForAsyncUtils.waitForAsyncFx(2000, () -> tree.getRoot());
        var first = root.getChildren().get(0).getValue();
        var second = root.getChildren().get(1).getValue();
        assertTrue(first instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlAttribute a
                && "id".equals(a.getName()) && "1".equals(a.getValue()), "attributes come first");
        assertTrue(second instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlAttribute a
                && "status".equals(a.getName()));
        assertSame(root.getValue(), tree.ownerOf(first));
        assertTrue(ctx.getDocument().getRootElement().getChildren().stream()
                .noneMatch(c -> c instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlAttribute),
                "the stand-ins are not part of the model");

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            tree.selectAttribute((XmlElement) root.getValue(), "status");
            return null;
        });
        assertSame(root.getValue(), reported[0], "an attribute row reports its element");
    }

    /** Telemetry 3.8.0: the Tree view of a 126 MB file built every item at once (5.6 s, 4.7 GB heap). */
    @Test
    void aLargeDocumentCreatesItemsOnlyWhereItIsExpanded() {
        StringBuilder xml = new StringBuilder("<root>");
        for (int i = 0; i < 3000; i++) {
            xml.append("<row n=\"").append(i).append("\"><a>").append(i).append("</a><b><c><d><e>x</e></d></c></b></row>");
        }
        xml.append("</root>");
        XmlEditorContext ctx = context(xml.toString());
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> {
            tree.setModel(ctx);
            return null;
        });
        int created = WaitForAsyncUtils.waitForAsyncFx(2000, () -> tree.createdItemCount());
        // root, 3,000 open rows with their a and b (closed) - what these two hold only for the rows on the screen
        // (24,001 in all)
        assertTrue(created >= 1 + 3000 * 3 && created < 1 + 3000 * 3 + 200, "created " + created);
        TreeItem<XmlNode> root = WaitForAsyncUtils.waitForAsyncFx(2000, () -> tree.getRoot());
        assertTrue(root.isExpanded());
        TreeItem<XmlNode> firstRow = WaitForAsyncUtils.waitForAsyncFx(2000, () -> root.getChildren().getFirst());
        assertTrue(firstRow.isExpanded(), "level 2 is open");
        TreeItem<XmlNode> b = WaitForAsyncUtils.waitForAsyncFx(2000, () -> firstRow.getChildren().stream()
                .filter(c -> c.getValue() instanceof XmlElement e && "b".equals(e.getQualifiedName()))
                .findFirst().orElseThrow());
        assertFalse(b.isExpanded(), "deeper levels open on demand");
        assertFalse(b.isLeaf(), "but show that they have children");

        // selecting a deep node creates and opens the way to it
        XmlElement last = (XmlElement) ctx.getDocument().getRootElement().getChildren().getLast();
        XmlNode c = ((XmlElement) last.getChildren().get(1)).getChildren().getFirst();
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            tree.selectNode(c);
            return null;
        });
        assertSame(c, WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> tree.getSelectionModel().getSelectedItem().getValue()));

        // an edit rebuilds the items: what the user opened stays open, the rest stays closed
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            b.setExpanded(true);
            tree.rebuildPreservingState(ctx);
            return null;
        });
        assertSame(c, WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> tree.getSelectionModel().getSelectedItem().getValue()), "selection kept");
        TreeItem<XmlNode> newRoot = WaitForAsyncUtils.waitForAsyncFx(2000, () -> tree.getRoot());
        TreeItem<XmlNode> newB = WaitForAsyncUtils.waitForAsyncFx(2000, () -> newRoot.getChildren().getFirst()
                .getChildren().stream().filter(i -> i.getValue() instanceof XmlElement e
                        && "b".equals(e.getQualifiedName())).findFirst().orElseThrow());
        assertTrue(newB.isExpanded(), "opened by the user");
        TreeItem<XmlNode> otherB = WaitForAsyncUtils.waitForAsyncFx(2000, () -> newRoot.getChildren().get(1)
                .getChildren().stream().filter(i -> i.getValue() instanceof XmlElement e
                        && "b".equals(e.getQualifiedName())).findFirst().orElseThrow());
        assertFalse(otherB.isExpanded(), "never opened");
    }

    private static XmlEditorContext largeContext() {
        StringBuilder xml = new StringBuilder("<root>");
        for (int i = 0; i < 5000; i++) {
            xml.append("<row><b><c><d>").append(i).append("</d></c></b></row>");
        }
        XmlEditorContext ctx = new XmlEditorContext();
        ctx.loadDocumentFromString(xml.append("</root>").toString());
        return ctx;
    }

    private <T> T fx(java.util.concurrent.Callable<T> action) {
        T result = WaitForAsyncUtils.waitForAsyncFx(10000, action);
        WaitForAsyncUtils.waitForFxEvents();
        return result;
    }

    /** Items created while a branch opens made the selection jump: a row on the screen has them before. */
    @Test
    void openingARowOnTheScreenKeepsTheSelectionBelowIt() {
        XmlEditorContext ctx = largeContext();
        fx(() -> { tree.setModel(ctx); return null; });
        fx(() -> { tree.layout(); return null; });
        TreeItem<XmlNode> b = fx(() -> tree.getRoot().getChildren().getFirst().getChildren().getFirst());
        TreeItem<XmlNode> below = fx(() -> tree.getRoot().getChildren().get(1));
        fx(() -> { tree.getSelectionModel().select(below); return null; });

        fx(() -> { b.setExpanded(true); return null; });
        assertSame(below, fx(() -> tree.getSelectionModel().getSelectedItem()));
        assertEquals(fx(() -> tree.getRow(below)), fx(() -> tree.getSelectionModel().getSelectedIndex()));

        TreeItem<XmlNode> c = fx(() -> b.getChildren().getFirst());
        fx(() -> { c.setExpanded(true); return null; });
        assertSame(below, fx(() -> tree.getSelectionModel().getSelectedItem()));
        assertEquals(fx(() -> tree.getRow(below)), fx(() -> tree.getSelectionModel().getSelectedIndex()));
    }

    @Test
    void creatingTheItemsOfAShownRowIsNoChangeOfTheTree() {
        XmlEditorContext ctx = largeContext();
        fx(() -> { tree.setModel(ctx); return null; });
        List<Object> changes = new ArrayList<>();
        fx(() -> {
            tree.getRoot().addEventHandler(TreeItem.<XmlNode>treeNotificationEvent(), changes::add);
            return null;
        });
        int before = fx(() -> tree.createdItemCount());
        fx(() -> { tree.scrollTo(600); return null; });
        fx(() -> { tree.layout(); return null; });
        assertTrue(fx(() -> tree.createdItemCount()) > before, "the rows shown now got their items");
        assertEquals(List.of(), changes);
    }

    @Test
    void theAsteriskKeyExpandsRowsThatWereNeverShown() {
        // large by its many empty elements; the row to expand is far below the screen
        XmlEditorContext ctx = context("<root>" + "<x/>".repeat(XmlInstanceTreeView.LARGE_TREE_NODES)
                + "<row><b><c><d>deep</d></c></b></row><last/></root>");
        fx(() -> { tree.setModel(ctx); return null; });
        TreeItem<XmlNode> last = fx(() -> tree.getRoot().getChildren().getLast());
        fx(() -> { tree.getSelectionModel().select(last); return null; });
        fx(() -> {
            tree.fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "*", "*",
                    javafx.scene.input.KeyCode.MULTIPLY, false, false, false, false));
            return null;
        });
        TreeItem<XmlNode> row = fx(() -> tree.getRoot().getChildren().get(XmlInstanceTreeView.LARGE_TREE_NODES));
        TreeItem<XmlNode> d = fx(() -> row.getChildren().getFirst().getChildren().getFirst().getChildren().getFirst());
        assertTrue(d.isExpanded());
        assertSame(last, fx(() -> tree.getSelectionModel().getSelectedItem()));
        assertEquals(fx(() -> tree.getRow(last)), fx(() -> tree.getSelectionModel().getSelectedIndex()),
                "the selection moved by the rows that appeared");
    }

    /** What was opened below a row that is closed now is still open after two edits. */
    @Test
    void rebuildingRemembersWhatIsOpenBelowAClosedRow() {
        XmlEditorContext ctx = largeContext();
        fx(() -> { tree.setModel(ctx); return null; });
        TreeItem<XmlNode> b = fx(() -> tree.getRoot().getChildren().get(100).getChildren().getFirst());
        fx(() -> {
            tree.scrollTo(tree.getRow(b));
            tree.layout();
            return null;
        });
        fx(() -> { b.setExpanded(true); return null; });
        fx(() -> { b.getChildren().getFirst().setExpanded(true); return null; });
        fx(() -> { b.setExpanded(false); return null; });
        fx(() -> { tree.rebuildPreservingState(ctx); return null; });
        fx(() -> { tree.rebuildPreservingState(ctx); return null; });
        TreeItem<XmlNode> newB = fx(() -> tree.getRoot().getChildren().get(100).getChildren().getFirst());
        assertNotSame(b, newB);
        assertFalse(newB.isExpanded());
        assertTrue(fx(() -> newB.getChildren().getFirst().isExpanded()));
    }

    @Test
    void aSmallDocumentStillOpensFullyExpanded() {
        XmlEditorContext ctx = context("<r><a><b><c>x</c></b></a></r>");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            tree.setModel(ctx);
            return null;
        });
        TreeItem<XmlNode> c = WaitForAsyncUtils.waitForAsyncFx(2000, () -> tree.getRoot().getChildren().getFirst()
                .getChildren().getFirst().getChildren().getFirst());
        assertTrue(c.isExpanded());
        assertEquals("c", ((XmlElement) c.getValue()).getQualifiedName());
    }
}
