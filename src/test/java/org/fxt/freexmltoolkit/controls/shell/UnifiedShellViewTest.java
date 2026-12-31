package org.fxt.freexmltoolkit.controls.shell;

import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.util.Set;

import javax.imageio.ImageIO;

import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TitledPane;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Region;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Renders the {@link UnifiedShellView} skeleton headlessly (Monocle) and verifies
 * its structure wires up against the design tokens. When run with
 * {@code -Dfxt.shell.snapshot=true} it also writes light/dark PNGs to the system
 * temp dir (used for review checkpoints); the normal suite skips image output.
 */
@ExtendWith(ApplicationExtension.class)
class UnifiedShellViewTest {

    private UnifiedShellView shell;
    private Scene scene;

    @Start
    void start(Stage stage) {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        shell = new UnifiedShellView();
        scene = new Scene(shell, 1280, 800);
        scene.getStylesheets().addAll(
                getClass().getResource("/css/design-tokens.css").toExternalForm(),
                getClass().getResource("/css/unified-shell.css").toExternalForm());
        stage.setScene(scene);
        stage.show();
    }

    @Test
    void lastRunBadgeTakesWorkflowClassAndSemanticResultIcon() {
        WaitForAsyncUtils.waitForFxEvents();
        var ok = new org.fxt.freexmltoolkit.service.ExecutionStats(1,
                org.fxt.freexmltoolkit.service.ExecutionStats.OperationType.XSLT, "factsheet.xsl",
                java.time.LocalDateTime.now(), 84, 80, 0, 0, 0, 0, 100, 200, java.util.Map.of(), true, null);
        var failed = new org.fxt.freexmltoolkit.service.ExecutionStats(2,
                org.fxt.freexmltoolkit.service.ExecutionStats.OperationType.VALIDATION, "a.xml",
                java.time.LocalDateTime.now(), 12, 10, 0, 0, 0, 0, 100, 0, java.util.Map.of(), false, "boom");

        Label badge = WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            shell.showLastRunBadge(ok);
            return (Label) shell.lookup(".fxt-status-badge");
        });
        assertNotNull(badge, "the last-run label carries the badge class");
        assertTrue(badge.getStyleClass().contains("fxt-wf-transform"), "XSLT run → transform workflow chip");
        assertEquals(ok.shortLabel(), badge.getText());
        var icon = (org.fxt.freexmltoolkit.controls.icons.IconifyIcon) badge.getGraphic();
        assertEquals("bi-check-circle", icon.getIconLiteral());
        assertTrue(icon.iconColorProperty().isBound(), "result icon colour is bound (CSS-proof)");

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> { shell.showLastRunBadge(failed); return null; });
        assertTrue(badge.getStyleClass().contains("fxt-wf-validation"), "VALIDATION run → validation chip");
        assertFalse(badge.getStyleClass().contains("fxt-wf-transform"), "exactly one workflow class");
        assertEquals("bi-x-circle",
                ((org.fxt.freexmltoolkit.controls.icons.IconifyIcon) badge.getGraphic()).getIconLiteral());
    }

    @Test
    void activityBarRendersOneButtonPerActivity() {
        WaitForAsyncUtils.waitForFxEvents();
        // lookupAll must run on the FX thread (scene graph may still be mutating)
        Set<javafx.scene.Node> buttons = WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> shell.lookupAll(".fxt-activity-button"));
        // extension activities (FundsXML, PK-Meldewesen, …) are only rendered while visible
        int expected = (int) java.util.Arrays.stream(Activity.values()).filter(Activity::isVisible).count();
        assertEquals(expected, buttons.size(),
                "Activity Bar must render one button per (visible) activity");
    }

    @Test
    void inspectorRendersTheRequiredSections() throws Exception {
        // The inspector is detached from the work split while no document is open (full-width
        // dashboard), so open a sample document first to attach and render it.
        java.nio.file.Path xml = java.nio.file.Files.createTempFile("inspector", ".xml");
        java.nio.file.Files.writeString(xml, "<root><a/></root>");
        xml.toFile().deleteOnExit();
        WaitForAsyncUtils.waitForAsyncFx(3000, () -> {
            shell.openFile(xml);
            shell.setInspectorVisible(true);
        });
        WaitForAsyncUtils.waitForFxEvents();
        Set<String> titles = WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> shell.lookupAll(".fxt-inspector-section").stream()
                        .map(n -> ((TitledPane) n).getText())
                        .collect(java.util.stream.Collectors.toSet()));
        // The editable inspector's flat top-level sections. XML nodes use PROBLEMS / VALUE /
        // ATTRIBUTES / CHILDREN & SIBLINGS / NAMESPACE / XML DECLARATION / PROCESSING INSTRUCTION
        // (the problems section titles itself "PROBLEMS (n)" once filled); XSD nodes additionally use
        // DEFINITION, DEFAULT & FIXED, DERIVATION, USED IN, WILDCARD and SCHEMA; CONSTRAINTS is for identity constraints / assertions.
        // (The nested "Raw appinfo" pane under DOCUMENTATION & REFS is a sub-section, not one of
        // these, so it carries fxt-inspector-subsection and is intentionally excluded.)
        assertEquals(Set.of("NODE & XPATH", "TYPE & FACETS", "NAMESPACE", "PROBLEMS", "VALUE", "ATTRIBUTES",
                "CHILDREN & SIBLINGS",
                "CONTENT", "PROCESSING INSTRUCTION", "XML DECLARATION", "CARDINALITY & USE",
                "WILDCARD", "SCHEMA", "CONSTRAINTS", "DOCUMENTATION & REFS", "DISPLAY", "JSON SCHEMA",
                "DEFINITION", "DEFAULT & FIXED", "DERIVATION", "USED IN", "XSLT", "EXAMPLE VALUES", "DEBUG"), titles,
                "Inspector must show the flat top-level sections");
    }

    @Test
    void choosingAnActivityOnTheDashboardRevealsTheSidePanel() {
        // No document open = full-width dashboard: the side panel starts hidden — its
        // wrapper is detached from the work split, so it is not in the scene graph at all.
        WaitForAsyncUtils.waitForFxEvents();
        assertNull(shell.lookup(".fxt-side-panel"),
                "the dashboard must start full-width (side panel detached)");

        // … but pressing an Activity Bar button must reveal it, even without a document
        // and even when the pressed activity (Explorer) is already the active default,
        // which fires no model change event.
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            ((javafx.scene.control.ToggleButton) shell.lookup("#activity-explorer")).fire();
            return null;
        });
        WaitForAsyncUtils.waitForFxEvents();
        javafx.scene.Node sidePanel = shell.lookup(".fxt-side-panel");
        assertNotNull(sidePanel, "choosing an activity must attach the side panel");
        assertTrue(sidePanel.getParent().isVisible(),
                "choosing an activity on the dashboard must show its side panel");
    }

    @Test
    void selectingAnActivitySwapsTheSidePanel() {
        // VALIDATION still uses the generic placeholder panel (Explorer/Schema have real panels).
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> shell.getSelectionModel().select(Activity.VALIDATION));
        WaitForAsyncUtils.waitForFxEvents();
        Label title = (Label) shell.lookup(".fxt-side-panel-title");
        assertNotNull(title, "side panel title must exist");
        assertEquals("VALIDATION", title.getText(), "side panel must follow the active activity");
    }

    @Test
    void everySidePanelUsesTheSharedHeaderSoTitlesLineUp() {
        for (Activity activity : Activity.values()) {
            if (activity == Activity.SETTINGS || activity == Activity.EXPLORER) {
                continue; // Settings opens a main-area tab; Explorer is the startup default (re-select collapses)
            }
            WaitForAsyncUtils.waitForAsyncFx(5000, () -> shell.getSelectionModel().select(activity));
            WaitForAsyncUtils.waitForFxEvents();
            javafx.scene.Node title = shell.lookup(".fxt-side-panel-title");
            assertNotNull(title, activity + " must have a panel title");
            assertTrue(title.getParent().getStyleClass()
                            .contains(org.fxt.freexmltoolkit.controls.shell.editor.SidePanelHeader.STYLE_CLASS),
                    activity + " title must sit in the shared SidePanelHeader row");
            assertTrue(title.getStyleClass().contains("fxt-panel-title"),
                    activity + " title must take the workflow colour");
        }
    }

    @Test
    void queryConsoleHiddenByDefaultAndTogglesOnAndOff() {
        WaitForAsyncUtils.waitForFxEvents();
        // Hidden by default: no QueryConsole in the scene graph and toggle state is off.
        assertFalse(shell.isQueryConsoleShown(), "Query Console must be hidden on startup");
        assertNull(shell.lookup(".fxt-query-console"),
                "Query Console node must not be in the scene graph before it is toggled on");

        // Toggle on -> shown and findable.
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> shell.toggleQueryConsole());
        WaitForAsyncUtils.waitForFxEvents();
        assertTrue(shell.isQueryConsoleShown(), "Query Console must be shown after toggling on");
        assertNotNull(shell.lookup(".fxt-query-console"),
                "Query Console node must be part of the scene graph after toggling on");

        // Toggle off -> hidden again.
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> shell.toggleQueryConsole());
        WaitForAsyncUtils.waitForFxEvents();
        assertFalse(shell.isQueryConsoleShown(), "Query Console must be hidden after toggling off");
        assertNull(shell.lookup(".fxt-query-console"),
                "Query Console node must be removed from the scene graph after toggling off");
    }

    @Test
    void ctrlShiftDTogglesTheFavoritesPanel() {
        WaitForAsyncUtils.waitForFxEvents();
        assertNull(shell.lookup(".fxt-side-panel"), "dashboard starts without a side panel");

        fireShortcut(javafx.scene.input.KeyCode.D, true);
        assertEquals(Activity.FAVORITES, shell.getSelectionModel().getActive(), "Ctrl+Shift+D selects Favorites");
        assertTrue(shell.isLeftPanelOpen(), "Ctrl+Shift+D reveals the side panel");
        assertNotNull(shell.lookup(".fxt-side-panel"));

        fireShortcut(javafx.scene.input.KeyCode.D, true);
        assertFalse(shell.isLeftPanelOpen(), "a second Ctrl+Shift+D collapses the side panel");

        fireShortcut(javafx.scene.input.KeyCode.D, true);
        assertTrue(shell.isLeftPanelOpen(), "a third Ctrl+Shift+D opens it again");
        assertEquals(Activity.FAVORITES, shell.getSelectionModel().getActive());
    }

    @Test
    void ctrlDAddsTheActiveDocumentToFavorites(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tmp) throws Exception {
        java.nio.file.Path xml = tmp.resolve("shortcut-favorite.xml");
        java.nio.file.Files.writeString(xml, "<root/>");
        var favorites = org.fxt.freexmltoolkit.service.FavoritesService.getInstance();
        try {
            assertFalse(shell.addActiveDocumentToFavorites(), "no document open → nothing to add");

            WaitForAsyncUtils.waitForAsyncFx(2000, () -> shell.getEditorHost().openFile(xml));
            WaitForAsyncUtils.waitFor(5, java.util.concurrent.TimeUnit.SECONDS,
                    () -> shell.getEditorHost().getActiveDocument().map(d -> xml.equals(d.getPath())).orElse(false));

            fireShortcut(javafx.scene.input.KeyCode.D, false);
            assertTrue(favorites.isFavorite(xml.toString()), "Ctrl+D must add the active document to favorites");
        } finally {
            favorites.removeFavoriteByPath(xml.toString());
        }
    }

    @Test
    void bookmarkShortcutsWorkOnTheActiveDocument(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tmp) throws Exception {
        java.nio.file.Path xml = tmp.resolve("shortcut-bookmarks.xml");
        java.nio.file.Files.writeString(xml, "<root>\n  <a/>\n  <b/>\n</root>\n");
        var service = org.fxt.freexmltoolkit.service.bookmarks.BookmarkService.getInstance();
        String key = org.fxt.freexmltoolkit.service.bookmarks.BookmarkService.keyOf(xml);
        try {
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> shell.getEditorHost().openFile(xml));
            WaitForAsyncUtils.waitFor(5, java.util.concurrent.TimeUnit.SECONDS,
                    () -> shell.getEditorHost().getActiveDocument().map(d -> xml.equals(d.getPath())).orElse(false)
                            && shell.getEditorHost().getActiveText().map(t -> t.contains("<b/>")).orElse(false));
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> shell.getEditorHost().goToLine(2));

            fireShortcut(javafx.scene.input.KeyCode.F2, false); // Ctrl+F2
            assertEquals(java.util.List.of(2), service.forKey(key).stream()
                    .map(org.fxt.freexmltoolkit.service.bookmarks.Bookmark::line).toList(), "Ctrl+F2 toggles");

            WaitForAsyncUtils.waitForAsyncFx(2000, () -> shell.getEditorHost().goToLine(3));
            fireShortcut(javafx.scene.input.KeyCode.DIGIT3, true); // Ctrl+Shift+3
            assertEquals(3, service.byNumber(3).orElseThrow().bookmark().line(), "Ctrl+Shift+3 numbers the caret line");

            WaitForAsyncUtils.waitForAsyncFx(2000, () -> shell.getEditorHost().goToLine(1));
            fireShortcut(javafx.scene.input.KeyCode.DIGIT3, false); // Ctrl+3
            WaitForAsyncUtils.waitFor(5, java.util.concurrent.TimeUnit.SECONDS,
                    () -> shell.getEditorHost().getActiveCaretLineColumn()[0] == 3);

            WaitForAsyncUtils.waitForAsyncFx(2000, () -> shell.showBookmarksPanel());
            assertEquals(Activity.BOOKMARKS, shell.getSelectionModel().getActive());
            assertNotNull(shell.lookup("#bookmarks-list"), "the Bookmarks panel lists them");
            assertEquals(3, UnifiedShellView.bookmarkDigit(javafx.scene.input.KeyCode.NUMPAD3));
            assertEquals(0, UnifiedShellView.bookmarkDigit(javafx.scene.input.KeyCode.DIGIT0), "Ctrl+0 stays the zoom reset");
        } finally {
            service.clear(key);
        }
    }

    @Test
    void ctrlLTogglesTheLeftPanelAndCtrlShiftPTheInspector() {
        WaitForAsyncUtils.waitForFxEvents();
        assertNull(shell.lookup(".fxt-side-panel"), "dashboard starts without a side panel");

        fireShortcut(javafx.scene.input.KeyCode.L, false);
        assertTrue(shell.isLeftPanelOpen(), "Ctrl+L reveals the side panel from the dashboard");
        assertNotNull(shell.lookup(".fxt-side-panel"));
        fireShortcut(javafx.scene.input.KeyCode.L, false);
        assertFalse(shell.isLeftPanelOpen(), "a second Ctrl+L hides it");
        fireShortcut(javafx.scene.input.KeyCode.L, false);
        assertTrue(shell.isLeftPanelOpen(), "a third Ctrl+L shows it again");

        boolean inspectorBefore = shell.isInspectorOpen();
        fireShortcut(javafx.scene.input.KeyCode.P, true);
        assertEquals(!inspectorBefore, shell.isInspectorOpen(), "Ctrl+Shift+P toggles the Properties inspector");
        fireShortcut(javafx.scene.input.KeyCode.P, true);
        assertEquals(inspectorBefore, shell.isInspectorOpen(), "a second Ctrl+Shift+P restores it");
    }

    /** Fires Ctrl(+Shift)+{@code code} on the shell so its shortcut handler runs. */
    @Test
    void ctrlKOpensTheQueryConsoleAndKeepsItOpen() {
        WaitForAsyncUtils.waitForFxEvents();
        assertFalse(shell.isQueryConsoleShown(), "Query Console must be hidden on startup");

        fireShortcut(javafx.scene.input.KeyCode.K, false);
        assertTrue(shell.isQueryConsoleShown(), "Ctrl+K opens the Query Console (header search pill)");
        assertNotNull(shell.lookup(".fxt-query-console"));

        fireShortcut(javafx.scene.input.KeyCode.K, false);
        assertTrue(shell.isQueryConsoleShown(), "a second Ctrl+K only re-focuses the console, it does not close it");

        fireShortcut(javafx.scene.input.KeyCode.K, true);
        assertTrue(shell.isQueryConsoleShown(), "Ctrl+Shift+K is not bound and leaves the console alone");
    }

    @Test
    void f1ShowsTheHelpMenuUnderTheHeaderButton() {
        WaitForAsyncUtils.waitForFxEvents();
        Activity before = shell.getSelectionModel().getActive();
        fireKey(javafx.scene.input.KeyCode.F1);
        javafx.scene.control.ContextMenu popup = shell.helpPopup();
        assertNotNull(popup, "F1 shows the Help menu");
        assertTrue(popup.isShowing());
        assertEquals(before, shell.getSelectionModel().getActive(), "Help is no activity any more");
        assertTrue(popup.getItems().stream().anyMatch(i -> "help-popup-docs".equals(i.getId())),
                "the popup is a copy of the menu bar's Help menu");
        fireKey(javafx.scene.input.KeyCode.F1);
        assertFalse(popup.isShowing(), "a second F1 closes it");
    }

    @Test
    void toolTabsHideTheInspectorAndADocumentTabBringsItBack() {
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            shell.setInspectorVisible(true);
            shell.getEditorHost().newDocument(org.fxt.freexmltoolkit.controls.shell.editor.EditorFileType.XML);
            return null;
        });
        WaitForAsyncUtils.waitForFxEvents();
        javafx.scene.control.Tab documentTab = shell.getEditorHost().activeTabProperty().get();
        assertTrue(shell.getWorkArea().getItems().contains(shell.getInspectorWrapper()), "a document shows the inspector");

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            shell.openSettings();
            return null;
        });
        WaitForAsyncUtils.waitForFxEvents();
        assertFalse(shell.getWorkArea().getItems().contains(shell.getInspectorWrapper()),
                "the Settings tab has nothing to inspect");
        assertTrue(shell.isInspectorOpen(), "hiding it for a tool tab keeps the user's choice");

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            shell.getEditorHost().selectTab(documentTab);
            return null;
        });
        WaitForAsyncUtils.waitForFxEvents();
        assertTrue(shell.getWorkArea().getItems().contains(shell.getInspectorWrapper()),
                "back on the document the inspector returns");
    }

    @Test
    void schemaLibraryOpensAsAPageAndItsPanelListsTheSections() {
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            shell.showActivity(Activity.SCHEMA_LIBRARY);
            return null;
        });
        WaitForAsyncUtils.waitForFxEvents();
        javafx.scene.control.Tab tab = shell.getEditorHost().activeTabProperty().get();
        assertNotNull(tab);
        assertEquals("Schema Library", tab.getText(), "the activity opens a main-area tab, like Settings");
        assertInstanceOf(org.fxt.freexmltoolkit.controls.shell.editor.SchemaLibraryView.class, tab.getContent());
        assertFalse(shell.getWorkArea().getItems().contains(shell.getInspectorWrapper()), "no inspector on the page");

        javafx.scene.control.Button cacheRow = (javafx.scene.control.Button) shell.lookup("#library-nav-cache");
        assertNotNull(cacheRow, "the side panel lists the page's sections");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            cacheRow.fire();
            return null;
        });
        WaitForAsyncUtils.waitForFxEvents();
        var tabs = (javafx.scene.control.TabPane) shell.lookup("#schema-library-tabs");
        assertEquals("Cache", tabs.getSelectionModel().getSelectedItem().getText());
        assertTrue(cacheRow.getStyleClass().contains("fxt-nav-current"), "the shown section is marked");

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            shell.showSchemaCache();
            return null;
        });
        assertSame(tab, shell.getEditorHost().activeTabProperty().get(), "a second open re-uses the page");
    }

    @Test
    void f5WithoutADocumentIsANoOp() {
        WaitForAsyncUtils.waitForFxEvents();
        Activity before = shell.getSelectionModel().getActive();
        fireKey(javafx.scene.input.KeyCode.F5);
        assertEquals(before, shell.getSelectionModel().getActive(),
                "F5 on the empty dashboard must neither validate nor switch activities");
    }

    @Test
    void f11TogglesFullScreen() {
        WaitForAsyncUtils.waitForFxEvents();
        javafx.stage.Stage stage = (javafx.stage.Stage) shell.getScene().getWindow();
        assertFalse(stage.isFullScreen(), "stage starts windowed");
        fireKey(javafx.scene.input.KeyCode.F11);
        assertTrue(stage.isFullScreen(), "F11 enters full screen");
        fireKey(javafx.scene.input.KeyCode.F11);
        assertFalse(stage.isFullScreen(), "a second F11 leaves full screen");
    }

    private void fireKey(javafx.scene.input.KeyCode code) {
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> shell.fireEvent(new javafx.scene.input.KeyEvent(
                javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false)));
        WaitForAsyncUtils.waitForFxEvents();
    }

    private void fireShortcut(javafx.scene.input.KeyCode code, boolean shift) {
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> shell.fireEvent(new javafx.scene.input.KeyEvent(
                javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", code, shift, true, false, false)));
        WaitForAsyncUtils.waitForFxEvents();
    }

    @Test
    void documentActionToolbarButtonsArePresentAndGatedWhenNoDocument() {
        WaitForAsyncUtils.waitForFxEvents();
        // Validate/Transform are direct toolbar buttons …
        for (String id : new String[]{"doc-action-validate", "doc-action-transform"}) {
            javafx.scene.Node node = shell.lookup("#" + id);
            assertNotNull(node, "document-action toolbar button must exist: " + id);
            assertTrue(((javafx.scene.control.ButtonBase) node).isDisable(),
                    "with no document open, " + id + " must be disabled");
        }
        // … Generate Docs / Type Editor live as MenuItems inside the Schema split button.
        for (String id : new String[]{"doc-action-generate-docs", "doc-action-type-editor"}) {
            javafx.scene.control.MenuItem item = findSplitMenuItem(id);
            assertNotNull(item, "document-action menu item must exist: " + id);
            assertTrue(item.isDisable(), "with no document open, " + id + " must be disabled");
        }
    }

    private javafx.scene.control.MenuItem findSplitMenuItem(String id) {
        for (javafx.scene.Node n : shell.lookupAll(".fxt-tool-split")) {
            if (n instanceof javafx.scene.control.SplitMenuButton smb) {
                for (javafx.scene.control.MenuItem item : smb.getItems()) {
                    if (id.equals(item.getId())) {
                        return item;
                    }
                }
            }
        }
        return null;
    }

    @Test
    void settingsActivityOpensTheSettingsPageInTheMainArea() {
        WaitForAsyncUtils.waitForAsyncFx(3000, () -> {
            shell.getSelectionModel().select(Activity.SETTINGS);
            return null;
        });
        WaitForAsyncUtils.waitForFxEvents();
        assertNotNull(shell.lookup(".fxt-settings-page"),
                "selecting the Settings activity must open the Settings page as a main-area tab");
        // Re-selecting must reuse the existing tab (no duplicate Settings pages).
        WaitForAsyncUtils.waitForAsyncFx(3000, () -> {
            shell.getSelectionModel().select(Activity.EXPLORER);
            shell.getSelectionModel().select(Activity.SETTINGS);
            return null;
        });
        WaitForAsyncUtils.waitForFxEvents();
        int settingsPages = WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> shell.lookupAll(".fxt-settings-page").size());
        assertEquals(1, settingsPages,
                "re-selecting Settings must reuse the open Settings tab");
    }

    @Test
    void statusBarXsdIndicatorIsTheSchemaBindingEntryPoint(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tmp)
            throws Exception {
        java.nio.file.Path xml = tmp.resolve("doc.xml");
        java.nio.file.Files.writeString(xml, "<root/>");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            shell.openFile(xml);
            return null;
        });
        javafx.scene.control.Label schema = (javafx.scene.control.Label) shell.lookup("#status-schema");
        assertNotNull(schema, "the status bar must show the XSD indicator for XML documents");
        WaitForAsyncUtils.waitFor(3, java.util.concurrent.TimeUnit.SECONDS,
                () -> "No XSD".equals(schema.getText()) && schema.isVisible());
        assertNotNull(schema.getOnMouseClicked(),
                "clicking the XSD indicator must open the schema chooser");
        assertEquals(javafx.scene.Cursor.HAND, schema.getCursor(),
                "the XSD indicator must advertise its clickability");
    }

    @Test
    void statusBarSchemaIndicatorSwitchesToJsonSchemaForJsonDocuments(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path tmp) throws Exception {
        java.nio.file.Path json = tmp.resolve("doc.json");
        java.nio.file.Files.writeString(json, "{\"a\": 1}");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            shell.openFile(json);
            return null;
        });
        javafx.scene.control.Label schema = (javafx.scene.control.Label) shell.lookup("#status-schema");
        assertNotNull(schema, "the status bar must show the schema indicator for JSON documents");
        WaitForAsyncUtils.waitFor(3, java.util.concurrent.TimeUnit.SECONDS,
                () -> "No JSON Schema".equals(schema.getText()) && schema.isVisible());
        assertEquals(javafx.scene.Cursor.HAND, schema.getCursor(),
                "the JSON Schema indicator must advertise its clickability");
    }

    @Test
    void statusBarXsdIndicatorSignalsIntelliSenseAvailability(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tmp)
            throws Exception {
        java.nio.file.Files.writeString(tmp.resolve("schema.xsd"),
                "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">\n"
                        + "  <xs:element name=\"root\" type=\"xs:string\"/>\n"
                        + "</xs:schema>\n");
        java.nio.file.Path xml = tmp.resolve("doc.xml");
        java.nio.file.Files.writeString(xml,
                "<root xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"\n"
                        + "      xsi:noNamespaceSchemaLocation=\"schema.xsd\"/>\n");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            shell.openFile(xml);
            return null;
        });
        javafx.scene.control.Label schema = (javafx.scene.control.Label) shell.lookup("#status-schema");
        assertNotNull(schema, "the status bar must show the XSD indicator for XML documents");
        // Detection + XSD parse run in the background; the indicator must settle on READY.
        // Poll the COMBINED condition: updateSchemaStatusIndicator() sets text, style class,
        // icon and tooltip sequentially on the FX thread while this condition polls from the
        // test thread — waiting on the text alone can observe the label mid-update (text set,
        // ready class not yet added) under full-suite load.
        WaitForAsyncUtils.waitFor(12, java.util.concurrent.TimeUnit.SECONDS,
                () -> "XSD: schema.xsd".equals(schema.getText())
                        && schema.getStyleClass().contains("fxt-status-schema-ready")
                        && schema.getGraphic() != null
                        // set last: until then the label still has the tooltip of the state before
                        && schema.getTooltip() != null
                        && schema.getTooltip().getText().contains("IntelliSense is available"));
        assertTrue(schema.getStyleClass().contains("fxt-status-schema-ready"),
                "the READY state must carry its status style class, was: " + schema.getStyleClass());
        assertNotNull(schema.getGraphic(), "the READY state must show its status icon");
        assertNotNull(schema.getTooltip(), "the indicator must explain IntelliSense availability");
        assertTrue(schema.getTooltip().getText().contains("IntelliSense is available"),
                "the tooltip must state that IntelliSense is available");
    }

    @Test
    void writesLightAndDarkSnapshotsWhenRequested() throws Exception {
        if (!Boolean.getBoolean("fxt.shell.snapshot")
                && !"true".equals(System.getenv("FXT_SHELL_SNAPSHOT"))) {
            return; // image output is opt-in; keep the normal suite side-effect free
        }
        File dir = new File(System.getProperty("java.io.tmpdir"));

        // Open a real XML document so the snapshot shows the editor in context.
        File sample = File.createTempFile("fxt_shell_sample", ".xml");
        java.nio.file.Files.writeString(sample.toPath(),
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                        + "<FundsXML4 xmlns=\"http://www.fundsxml.org\">\n"
                        + "    <ControlData>\n"
                        + "        <UniqueDocumentID>XAM_FUND_2024_0926</UniqueDocumentID>\n"
                        + "        <DocumentGenerated>2024-09-26T18:37:12</DocumentGenerated>\n"
                        + "    </ControlData>\n"
                        + "</FundsXML4>\n");
        WaitForAsyncUtils.waitForAsyncFx(3000, () -> shell.getEditorHost().openFile(sample.toPath()));
        WaitForAsyncUtils.waitFor(3, java.util.concurrent.TimeUnit.SECONDS,
                () -> shell.getEditorHost().getActiveText().map(t -> t.contains("FundsXML4")).orElse(false));
        // Place the caret inside <UniqueDocumentID> so the inspector is populated.
        int caret = shell.getEditorHost().getActiveText().orElse("").indexOf("XAM_FUND");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> shell.getEditorHost().moveActiveCaretTo(caret));
        WaitForAsyncUtils.sleep(400, java.util.concurrent.TimeUnit.MILLISECONDS);
        WaitForAsyncUtils.waitForFxEvents();
        snapshot(new File(dir, "fxt_shell_light.png"));

        // Open a JSON document to show the JSON editor (file-type polymorphism).
        File json = File.createTempFile("fxt_shell_sample", ".json");
        java.nio.file.Files.writeString(json.toPath(),
                "{\n  \"fund\": {\n    \"id\": \"XAM_FUND_2024\",\n    \"items\": [1, 2, 3]\n  }\n}\n");
        WaitForAsyncUtils.waitForAsyncFx(3000, () -> shell.getEditorHost().openFile(json.toPath()));
        WaitForAsyncUtils.waitFor(3, java.util.concurrent.TimeUnit.SECONDS,
                () -> shell.getEditorHost().getActiveText().map(t -> t.contains("fund")).orElse(false));
        WaitForAsyncUtils.sleep(400, java.util.concurrent.TimeUnit.MILLISECONDS); // let inspector debounce settle
        WaitForAsyncUtils.waitForFxEvents();
        snapshot(new File(dir, "fxt_shell_json.png"));

        // Open an XSD and switch to the Tree view (virtualized renderer).
        File xsd = File.createTempFile("fxt_shell_schema", ".xsd");
        java.nio.file.Files.writeString(xsd.toPath(),
                "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">\n"
                        + "  <xs:element name=\"FundsXML4\">\n"
                        + "    <xs:complexType><xs:sequence>\n"
                        + "      <xs:element name=\"ControlData\">\n"
                        + "        <xs:complexType><xs:sequence>\n"
                        + "          <xs:element name=\"UniqueDocumentID\" type=\"xs:string\"/>\n"
                        + "          <xs:element name=\"DocumentGenerated\" type=\"xs:dateTime\"/>\n"
                        + "        </xs:sequence></xs:complexType>\n"
                        + "      </xs:element>\n"
                        + "      <xs:element name=\"Funds\">\n"
                        + "        <xs:complexType><xs:sequence>\n"
                        + "          <xs:element name=\"Fund\" type=\"xs:string\" maxOccurs=\"unbounded\"/>\n"
                        + "        </xs:sequence></xs:complexType>\n"
                        + "      </xs:element>\n"
                        + "    </xs:sequence></xs:complexType>\n"
                        + "  </xs:element>\n"
                        + "</xs:schema>\n");
        WaitForAsyncUtils.waitForAsyncFx(3000, () -> shell.getEditorHost().openFile(xsd.toPath()));
        WaitForAsyncUtils.waitFor(3, java.util.concurrent.TimeUnit.SECONDS,
                () -> shell.getEditorHost().getActiveText().map(t -> t.contains("FundsXML4")).orElse(false));
        WaitForAsyncUtils.waitForAsyncFx(3000, () -> {
            shell.getEditorHost().setActiveViewMode(
                    org.fxt.freexmltoolkit.controls.shell.editor.ViewMode.TREE);
            return null;
        });
        // Select a node so the inspector is driven by the model.
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            shell.getEditorHost().getActiveSchemaRoot().ifPresent(rootNode -> {
                var target = findNode(rootNode, "UniqueDocumentID");
                if (target != null) {
                    shell.getEditorHost().selectNodeInActiveTree(target);
                }
            });
            return null;
        });
        WaitForAsyncUtils.sleep(300, java.util.concurrent.TimeUnit.MILLISECONDS);
        WaitForAsyncUtils.waitForFxEvents();
        snapshot(new File(dir, "fxt_shell_tree.png"));

        // Switch the same XSD to the Graphic view (cards + embedded grid).
        WaitForAsyncUtils.waitForAsyncFx(3000, () -> {
            shell.getEditorHost().setActiveViewMode(
                    org.fxt.freexmltoolkit.controls.shell.editor.ViewMode.GRAPHIC);
            return null;
        });
        WaitForAsyncUtils.sleep(300, java.util.concurrent.TimeUnit.MILLISECONDS);
        WaitForAsyncUtils.waitForFxEvents();
        snapshot(new File(dir, "fxt_shell_graphic.png"));

        // Schema activity: Type Library side panel + facets in the inspector.
        File facetXsd = File.createTempFile("fxt_shell_facets", ".xsd");
        java.nio.file.Files.writeString(facetXsd.toPath(),
                "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">\n"
                        + "  <xs:element name=\"Age\">\n"
                        + "    <xs:simpleType><xs:restriction base=\"xs:integer\">\n"
                        + "      <xs:minInclusive value=\"0\"/>\n"
                        + "      <xs:maxInclusive value=\"150\"/>\n"
                        + "    </xs:restriction></xs:simpleType>\n"
                        + "  </xs:element>\n"
                        + "  <xs:complexType name=\"PersonType\">\n"
                        + "    <xs:sequence><xs:element name=\"name\" type=\"xs:string\"/></xs:sequence>\n"
                        + "  </xs:complexType>\n"
                        + "</xs:schema>\n");
        WaitForAsyncUtils.waitForAsyncFx(3000, () -> shell.getEditorHost().openFile(facetXsd.toPath()));
        WaitForAsyncUtils.waitFor(3, java.util.concurrent.TimeUnit.SECONDS,
                () -> shell.getEditorHost().getActiveText().map(t -> t.contains("PersonType")).orElse(false));
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            shell.getSelectionModel().select(org.fxt.freexmltoolkit.controls.shell.Activity.SCHEMA);
            shell.getEditorHost().setActiveViewMode(
                    org.fxt.freexmltoolkit.controls.shell.editor.ViewMode.TREE);
            return null;
        });
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            var ageNode = findNode(shell.getEditorHost().getActiveSchemaRoot().orElseThrow(), "Age");
            if (ageNode != null) {
                shell.getEditorHost().selectNodeInActiveTree(ageNode);
            }
            return null;
        });
        WaitForAsyncUtils.sleep(300, java.util.concurrent.TimeUnit.MILLISECONDS);
        WaitForAsyncUtils.waitForFxEvents();
        snapshot(new File(dir, "fxt_shell_schema_activity.png"));

        // Validation activity: invalid XML against a schema -> problems list.
        File vXsd = File.createTempFile("fxt_shell_v", ".xsd");
        java.nio.file.Files.writeString(vXsd.toPath(),
                "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">\n"
                        + "  <xs:element name=\"root\"><xs:complexType><xs:sequence>\n"
                        + "    <xs:element name=\"name\" type=\"xs:string\"/>\n"
                        + "  </xs:sequence></xs:complexType></xs:element>\n"
                        + "</xs:schema>\n");
        File vXml = File.createTempFile("fxt_shell_v", ".xml");
        java.nio.file.Files.writeString(vXml.toPath(), "<root>\n  <wrong/>\n</root>\n");
        WaitForAsyncUtils.waitForAsyncFx(3000, () -> shell.getEditorHost().openFile(vXml.toPath()));
        WaitForAsyncUtils.waitFor(3, java.util.concurrent.TimeUnit.SECONDS,
                () -> shell.getEditorHost().getActiveText().map(t -> t.contains("wrong")).orElse(false));
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            var bound = shell.getEditorHost().setSchemaForActiveDocument(vXsd);
            shell.getSelectionModel().select(org.fxt.freexmltoolkit.controls.shell.Activity.VALIDATION);
            return bound;
        }).get(30, java.util.concurrent.TimeUnit.SECONDS);
        // Trigger the panel's Validate button.
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            shell.lookupAll(".button").stream()
                    .filter(n -> n instanceof javafx.scene.control.Button b && "Validate".equals(b.getText()))
                    .findFirst().ifPresent(b -> ((javafx.scene.control.Button) b).fire());
            return null;
        });
        WaitForAsyncUtils.sleep(700, java.util.concurrent.TimeUnit.MILLISECONDS);
        WaitForAsyncUtils.waitForFxEvents();
        snapshot(new File(dir, "fxt_shell_validation.png"));

        // Transform activity: show the panel (Set XSLT / Transform / XPath / Result).
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            shell.getSelectionModel().select(org.fxt.freexmltoolkit.controls.shell.Activity.TRANSFORM);
            if (shell.lookup(".fxt-xpath-field") instanceof javafx.scene.control.TextField field) {
                field.setText("/root");
            }
            return null;
        });
        WaitForAsyncUtils.waitForFxEvents();
        snapshot(new File(dir, "fxt_shell_transform.png"));

        WaitForAsyncUtils.waitForAsyncFx(3000, () -> {
            shell.getStyleClass().add("fxt-theme-dark");
            shell.applyCss();
            ((Region) scene.getRoot()).layout();
        });
        snapshot(new File(dir, "fxt_shell_dark.png"));
    }

    private static org.fxt.freexmltoolkit.controls.v2.model.XsdNode findNode(
            org.fxt.freexmltoolkit.controls.v2.model.XsdNode node, String name) {
        if (name.equals(node.getName())) {
            return node;
        }
        for (var child : node.getChildren()) {
            var found = findNode(child, name);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private void snapshot(File target) throws Exception {
        WritableImage image = WaitForAsyncUtils.waitForAsyncFx(5000, () -> {
            shell.applyCss();
            shell.layout();
            return scene.snapshot(null);
        });
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", target);
        assertTrue(target.exists() && target.length() > 0, "snapshot should be written: " + target);
    }
}
