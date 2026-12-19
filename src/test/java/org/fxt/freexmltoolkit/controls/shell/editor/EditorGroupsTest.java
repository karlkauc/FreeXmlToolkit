package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javafx.geometry.Orientation;
import javafx.scene.Scene;
import javafx.scene.control.Tab;
import javafx.scene.layout.Pane;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * TestFX verification of the split editor ({@link EditorGroups} inside the {@link EditorHost}):
 * layouts, splitting and moving tabs, the active group, and that the rest of the host sees the
 * tabs of every group.
 */
@ExtendWith(ApplicationExtension.class)
class EditorGroupsTest {

    private EditorHost host;

    @Start
    void start(Stage stage) {
        host = new EditorHost();
        stage.setScene(new Scene(host, 1000, 600));
        stage.show();
    }

    @Test
    void startsWithOneGroup() throws Exception {
        assertEquals(EditorLayout.SINGLE, fx(host::getEditorLayout));
        assertEquals(1, (int) fx(host::getEditorGroupCount));
    }

    @Test
    void eachLayoutHasItsGroupsAndJoiningKeepsEveryTab(@TempDir Path tmp) throws Exception {
        open(tmp, "a.xml", "<a/>");
        open(tmp, "b.xml", "<b/>");
        for (EditorLayout layout : EditorLayout.values()) {
            fx(() -> {
                host.setEditorLayout(layout);
                return null;
            });
            assertEquals(layout, fx(host::getEditorLayout));
            assertEquals(layout.groups(), (int) fx(host::getEditorGroupCount));
        }
        // three groups: move b into the last one, then join - nothing gets lost
        fx(() -> {
            host.setEditorLayout(EditorLayout.THREE_COLUMNS);
            host.editorGroups().moveTab(tabNamed("b.xml"), 2);
            host.setEditorLayout(EditorLayout.SINGLE);
            return null;
        });
        assertEquals(List.of("a.xml", "b.xml"), docNames());
        assertEquals(2, (int) fx(() -> host.allTabs().size()));
        assertEquals("b.xml", fx(() -> host.getActiveDocument().orElseThrow().getDisplayName()),
                "the tab active in the removed group stays active");
    }

    @Test
    void splitRightMovesTheTabIntoANewGroupAndMakesItActive(@TempDir Path tmp) throws Exception {
        open(tmp, "a.xml", "<a/>");
        open(tmp, "b.xml", "<b/>");
        assertTrue(fx(() -> host.splitActiveTab(Orientation.HORIZONTAL)));

        assertEquals(EditorLayout.TWO_COLUMNS, fx(host::getEditorLayout));
        assertEquals(1, (int) fx(host::getActiveEditorGroup));
        assertEquals("b.xml", fx(() -> host.getActiveDocument().orElseThrow().getDisplayName()));
        assertEquals(List.of("a.xml", "b.xml"), docNames(), "a move is no close: every document stays open");

        // the other group becomes active by focus
        assertTrue(fx(() -> host.focusEditorGroup(0)));
        assertEquals("a.xml", fx(() -> host.getActiveDocument().orElseThrow().getDisplayName()));
    }

    @Test
    void splitDownTurnsTheAreaIntoRows(@TempDir Path tmp) throws Exception {
        open(tmp, "a.xml", "<a/>");
        open(tmp, "b.xml", "<b/>");
        assertTrue(fx(() -> host.splitActiveTab(Orientation.VERTICAL)));
        assertEquals(EditorLayout.TWO_ROWS, fx(host::getEditorLayout));
    }

    @Test
    void aGroupEmptiedByMovingOrClosingCloses(@TempDir Path tmp) throws Exception {
        open(tmp, "a.xml", "<a/>");
        open(tmp, "b.xml", "<b/>");
        fx(() -> host.splitActiveTab(Orientation.HORIZONTAL));
        assertEquals(2, (int) fx(host::getEditorGroupCount));

        // moving b back empties the second group
        assertTrue(fx(() -> host.moveActiveTabToGroup(-1)));
        assertEquals(1, (int) fx(host::getEditorGroupCount));

        fx(() -> host.splitActiveTab(Orientation.HORIZONTAL));
        assertEquals(2, (int) fx(host::getEditorGroupCount));
        assertTrue(fx(host::closeActiveTab));
        assertEquals(1, (int) fx(host::getEditorGroupCount));
        assertEquals(List.of("a.xml"), docNames());
    }

    @Test
    void aMovedTabKeepsItsTextAndCanStillBeSaved(@TempDir Path tmp) throws Exception {
        org.fxt.freexmltoolkit.service.PropertiesServiceImpl.getInstance()
                .set(org.fxt.freexmltoolkit.service.EditedWithComment.KEY, "false");
        try {
            Path a = open(tmp, "a.xml", "<a/>");
            open(tmp, "b.xml", "<b/>");
            Tab aTab = tabNamed("a.xml");
            fx(() -> {
                host.selectTab(aTab);
                host.activeEditorView().setText("<a-edited/>");
                host.splitActiveTab(Orientation.HORIZONTAL);
                return null;
            });
            assertFalse(fx(() -> ((EditorTab) aTab).closed.get()), "moving must not abandon the tab");
            assertEquals("<a-edited/>", fx(() -> host.getActiveText().orElseThrow()));
            assertTrue(fx(host::saveActive).get(30, TimeUnit.SECONDS));
            assertEquals("<a-edited/>", Files.readString(a));
        } finally {
            org.fxt.freexmltoolkit.service.PropertiesServiceImpl.getInstance()
                    .set(org.fxt.freexmltoolkit.service.EditedWithComment.KEY, "");
        }
    }

    @Test
    void newTabsOpenInTheActiveGroup(@TempDir Path tmp) throws Exception {
        open(tmp, "a.xml", "<a/>");
        fx(() -> {
            host.setEditorLayout(EditorLayout.TWO_COLUMNS);
            host.focusEditorGroup(1);
            return null;
        });
        open(tmp, "b.xml", "<b/>");
        assertEquals(1, (int) fx(() -> host.editorGroups().groupIndexOf(tabNamed("b.xml"))));
        Tab tool = fx(() -> host.openToolTab("Tool", "bi-gear", new Pane()));
        assertEquals(1, (int) fx(() -> host.editorGroups().groupIndexOf(tool)));
    }

    @Test
    void openingAnOpenFileSelectsItInItsOwnGroup(@TempDir Path tmp) throws Exception {
        Path a = open(tmp, "a.xml", "<a/>");
        open(tmp, "b.xml", "<b/>");
        fx(() -> host.splitActiveTab(Orientation.HORIZONTAL)); // b → group 1
        fx(() -> {
            host.openFile(a);
            return null;
        });
        assertEquals(0, (int) fx(host::getActiveEditorGroup));
        assertEquals("a.xml", fx(() -> host.getActiveDocument().orElseThrow().getDisplayName()));
        assertEquals(2, (int) fx(() -> host.allTabs().size()), "no second tab for an open file");
    }

    @Test
    void theTabMenuOffersTheGroupActions(@TempDir Path tmp) throws Exception {
        open(tmp, "a.xml", "<a/>");
        Tab a = tabNamed("a.xml");
        var groups = fx(() -> (javafx.scene.control.Menu) host.tabMenuItems(a).stream()
                .filter(i -> "tab-ctx-groups".equals(i.getId())).findFirst().orElseThrow());
        var ids = fx(() -> groups.getItems().stream().map(javafx.scene.control.MenuItem::getId)
                .filter(java.util.Objects::nonNull).toList());
        assertEquals(List.of("tab-ctx-split-right", "tab-ctx-split-down", "tab-ctx-move-next-group",
                "tab-ctx-move-previous-group", "tab-ctx-join-groups"), ids);
        var previous = fx(() -> groups.getItems().stream()
                .filter(i -> "tab-ctx-move-previous-group".equals(i.getId())).findFirst().orElseThrow());
        assertTrue(previous.isDisable(), "the first group has no previous one");
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> groups.getItems().getFirst().fire());
        assertEquals(2, (int) fx(host::getEditorGroupCount), "splitting with the only tab keeps its group (empty)");
        assertEquals(1, (int) fx(() -> host.editorGroups().groupIndexOf(a)));
        assertTrue(fx(() -> host.editorGroups().tabsOf(0).isEmpty()));
    }

    @Test
    void aTabFoundByTheHeaderNodeIsTheTabOfThatHeader(@TempDir Path tmp) throws Exception {
        open(tmp, "a.xml", "<a/>");
        Tab a = tabNamed("a.xml");
        javafx.scene.Node header = fx(() -> host.editorGroups().tabPaneOf(0).lookupAll(".tab").stream()
                .filter(n -> n.getProperties().get(Tab.class) == a).findFirst().orElse(null));
        assertNotNull(header, "the tab pane skin keeps the tab in its header's properties");
        assertSame(a, EditorGroups.tabAt(header));
    }

    // ----- helpers ---------------------------------------------------------

    private Path open(Path dir, String name, String content) throws Exception {
        Path file = dir.resolve(name);
        Files.writeString(file, content);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.getActiveDocument().filter(d -> file.equals(d.getPath()))
                        .map(d -> d.getDiskStamp() != null).orElse(false)));
        return file;
    }

    private Tab tabNamed(String name) throws Exception {
        return fx(() -> host.allTabs().stream()
                .filter(t -> t.getText() != null && t.getText().contains(name)).findFirst().orElseThrow());
    }

    private List<String> docNames() throws Exception {
        return fx(() -> host.getOpenDocuments().stream().map(OpenDocument::getDisplayName).toList());
    }

    private static <T> T fx(java.util.concurrent.Callable<T> call) throws Exception {
        return WaitForAsyncUtils.waitForAsyncFx(5000, call);
    }
}
