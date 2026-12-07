package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.File;
import java.util.function.BiFunction;
import java.util.function.Predicate;

import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.domain.SchemaKind;
import org.fxt.freexmltoolkit.domain.SchemaLibraryEntry;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.SchemaLibraryServiceImpl;
import org.fxt.freexmltoolkit.service.UnreachableSchemas;
import org.fxt.freexmltoolkit.service.telemetry.UsageEvents;

/**
 * A schema the open documents refer to that was not found ({@link MissingSchema}): keeps it per tab, shows the
 * {@link MissingSchemaBar} above the document and does what its buttons offer - try the download again, locate the
 * file (remembered in the Schema Library, so the next document with this reference binds by itself), add a Schema
 * Library entry, close the bar (until the reference changes). Nothing here blocks: the only window is the file
 * chooser or the library's entry dialog, both opened by the user. A package-private collaborator of {@link EditorHost}.
 */
final class EditorMissingSchema implements MissingSchemaBar.Actions {

    private static final Logger logger = LogManager.getLogger(EditorMissingSchema.class);

    private final EditorHost host;
    private final ReadOnlyObjectWrapper<MissingSchema> active = new ReadOnlyObjectWrapper<>(this, "activeMissingSchema");
    private Predicate<SchemaLibraryEntry> libraryOpener = entry -> false;
    /** Test hook: chooses the file ({@code (chooser, owner) -> file}). */
    private static volatile BiFunction<FileChooser, Window, File> fileChooser =
            org.fxt.freexmltoolkit.util.FileChooserHelper::showOpenDialog;

    EditorMissingSchema(EditorHost host) {
        this.host = host;
    }

    ReadOnlyObjectProperty<MissingSchema> activeProperty() {
        return active.getReadOnlyProperty();
    }

    void setLibraryOpener(Predicate<SchemaLibraryEntry> opener) {
        this.libraryOpener = opener != null ? opener : entry -> false;
    }

    /** FX thread: records the tab's missing schema ({@code null}: none) and shows or removes the bar. */
    void publish(EditorTab tab, MissingSchema missing) {
        tab.missingSchema = missing;
        if (missing == null) {
            tab.removeTopBar(MissingSchemaBar.ID);
        } else if (!missing.location().equals(tab.dismissedMissingSchema)) {
            tab.showTopBar(new MissingSchemaBar(missing, this));
        }
        if (tab.isSelected()) {
            active.set(missing);
        }
    }

    void tabSelected(EditorTab tab) {
        active.set(tab == null ? null : tab.missingSchema);
    }

    /** Shows the bar of the active document again (a click on the status bar after it was closed). */
    void showAgain() {
        EditorTab tab = activeTab();
        if (tab != null && tab.missingSchema != null) {
            tab.dismissedMissingSchema = null;
            tab.showTopBar(new MissingSchemaBar(tab.missingSchema, this));
        }
    }

    // ------------------------------------------------------------------ the bar's buttons

    @Override
    public void download(MissingSchema missing) {
        EditorTab tab = tabOf(missing);
        if (tab == null) {
            return;
        }
        UsageEvents.panelAction("missing-schema-download");
        UnreachableSchemas.forget(missing.location()); // the user asks again: no 10-minute pause
        host.schemaBinding.redetectSchemaFor(tab);
    }

    @Override
    public void locate(MissingSchema missing) {
        EditorTab tab = tabOf(missing);
        if (tab == null) {
            return;
        }
        UsageEvents.panelAction("missing-schema-locate");
        FileChooser chooser = new FileChooser();
        chooser.setTitle(I18n.t("MissingSchemaBar.choose-title", missing.fileName()));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(I18n.t("Shell.schemaFiles"),
                "*.xsd", "*.dtd", "*.rng", "*.rnc"));
        File folder = startFolder(tab, missing);
        if (folder != null) {
            chooser.setInitialDirectory(folder);
        }
        chooser.setInitialFileName(missing.fileName());
        File chosen = fileChooser.apply(chooser, host.getScene() == null ? null : host.getScene().getWindow());
        if (chosen == null) {
            return;
        }
        remember(missing, chosen);
        host.setSchemaForActiveDocument(chosen);
    }

    @Override
    public void library(MissingSchema missing) {
        EditorTab tab = tabOf(missing);
        if (tab == null) {
            return;
        }
        UsageEvents.panelAction("missing-schema-library");
        String location = missing.remote() ? missing.location()
                : missing.triedPath() != null ? missing.triedPath().toString() : missing.location();
        SchemaLibraryEntry prefilled = SchemaLibraryEntry.user(missing.namespace(), location, kindOf(location), null,
                missing.namespace().isEmpty() ? missing.rootElement() : null);
        if (libraryOpener.test(prefilled)) {
            host.schemaBinding.redetectSchemaFor(tab); // the new entry may bind it now
        }
    }

    @Override
    public void dismiss(MissingSchema missing) {
        EditorTab tab = tabOf(missing);
        if (tab == null) {
            return;
        }
        UsageEvents.panelAction("missing-schema-dismiss");
        tab.dismissedMissingSchema = missing.location();
        tab.removeTopBar(MissingSchemaBar.ID);
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Remembers the chosen file for this reference in the Schema Library: by the document element's namespace,
     * or by its name for a document without one. The next document with the reference then binds by itself.
     */
    private void remember(MissingSchema missing, File chosen) {
        try {
            String namespace = missing.namespace() == null ? "" : missing.namespace();
            String rootElement = namespace.isEmpty() ? missing.rootElement() : null;
            if (namespace.isEmpty() && (rootElement == null || rootElement.isBlank())) {
                return;
            }
            SchemaLibraryEntry entry = SchemaLibraryEntry.user(namespace, chosen.getAbsolutePath(),
                    kindOf(chosen.getName()), I18n.t("MissingSchemaBar.entry-description", missing.fileName()),
                    rootElement);
            SchemaLibraryServiceImpl.shared().addEntry(entry);
            Window owner = host.getScene() == null ? null : host.getScene().getWindow();
            org.fxt.freexmltoolkit.controls.v2.xmleditor.view.ToastNotification.success(owner,
                    I18n.t("MissingSchemaBar.mapped", missing.fileName(), chosen.getName()));
        } catch (RuntimeException e) {
            // already mapped, or the library refused it: binding the file still works for this document
            logger.info("Could not remember the schema mapping for {}", missing.location(), e);
        }
    }

    private static SchemaKind kindOf(String name) {
        String lower = name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
        return lower.endsWith(".dtd") ? SchemaKind.DTD : SchemaKind.XSD;
    }

    private static File startFolder(EditorTab tab, MissingSchema missing) {
        if (missing.triedPath() != null) {
            File parent = missing.triedPath().toFile().getParentFile();
            while (parent != null && !parent.isDirectory()) {
                parent = parent.getParentFile();
            }
            if (parent != null) {
                return parent;
            }
        }
        java.nio.file.Path path = tab.document.getPath();
        File folder = path == null ? null : path.toAbsolutePath().getParent().toFile();
        return folder != null && folder.isDirectory() ? folder : null;
    }

    private EditorTab activeTab() {
        return host.tabPane.getSelectionModel().getSelectedItem() instanceof EditorTab et ? et : null;
    }

    /** @return the open tab whose missing schema this is (the bar may outlive a switch of tabs) */
    private EditorTab tabOf(MissingSchema missing) {
        for (javafx.scene.control.Tab t : host.tabPane.getTabs()) {
            if (t instanceof EditorTab et && et.missingSchema == missing) {
                return et;
            }
        }
        return null;
    }

    /** Test hook: how the file is chosen; {@code null} restores the real file chooser. */
    static void setFileChooser(BiFunction<FileChooser, Window, File> chooser) {
        fileChooser = chooser != null ? chooser : org.fxt.freexmltoolkit.util.FileChooserHelper::showOpenDialog;
    }
}
