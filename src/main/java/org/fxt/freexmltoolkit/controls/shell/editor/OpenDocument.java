package org.fxt.freexmltoolkit.controls.shell.editor;

import java.nio.file.Path;
import java.util.Objects;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

/**
 * Per-tab model of the Unified editor host: the file (or untitled placeholder),
 * its derived {@link EditorFileType}, an observable display name, and an
 * observable dirty flag. The editor content itself lives in the editor widget;
 * this model carries only the metadata the host/inspector need.
 */
public class OpenDocument {

    private Path path; // null = untitled
    private final StringProperty displayName = new SimpleStringProperty();
    private final BooleanProperty dirty = new SimpleBooleanProperty(false);
    private DiskStamp diskStamp; // FX thread only
    private final ObjectProperty<TextEncoding> encoding = new SimpleObjectProperty<>(TextEncoding.DEFAULT); // FX thread only

    private OpenDocument(Path path, String displayName) {
        this.path = path;
        this.displayName.set(displayName);
    }

    /** Creates a document backed by an existing/target file path. */
    public static OpenDocument forPath(Path path) {
        Objects.requireNonNull(path, "path");
        return new OpenDocument(path, fileName(path));
    }

    /**
     * Creates a document for a file whose extension names no type, with the type its content
     * showed ({@link EditorFileType#sniffFile}).
     *
     * @param path        the file
     * @param contentType the detected type ({@link EditorFileType#OTHER} = plain text)
     */
    public static OpenDocument forPath(Path path, EditorFileType contentType) {
        OpenDocument document = forPath(path);
        document.contentType = contentType;
        return document;
    }

    /** The type the content showed, for a file whose extension names none; {@code null} = not sniffed. */
    private EditorFileType contentType;

    /** Creates an untitled document not yet associated with a file. */
    public static OpenDocument untitled(String displayName, EditorFileType type) {
        OpenDocument doc = new OpenDocument(null, displayName);
        doc.untitledType = Objects.requireNonNull(type, "type");
        return doc;
    }

    private EditorFileType untitledType = EditorFileType.OTHER;

    /** Whether the application itself made this HTML report (its preview may run the report's own script). */
    private boolean appReport;

    /** @return whether the application itself made this document as a report ({@link #markAppReport()}) */
    public boolean isAppReport() {
        return appReport;
    }

    /**
     * Marks an HTML report the application itself made (PK rule report, regulatory reports, FundsXML data quality):
     * its preview may run the report's own script, still without network access. Never for content that comes from
     * a file or a user's transformation.
     */
    public void markAppReport() {
        this.appReport = true;
    }

    /** @return the file path, or {@code null} for an untitled document. */
    public Path getPath() {
        return path;
    }

    /** @return {@code true} if this document has no associated file yet. */
    public boolean isUntitled() {
        return path == null;
    }

    /**
     * Associates the document with a (new) file path, e.g. after Save As, and
     * updates the derived display name.
     */
    public void setPath(Path path) {
        this.path = Objects.requireNonNull(path, "path");
        this.displayName.set(fileName(path));
    }

    /** @return the file type, derived from the path (or the untitled type). */
    public EditorFileType getFileType() {
        if (path == null) {
            return untitledType;
        }
        EditorFileType byName = EditorFileType.fromFileName(fileName(path));
        // an unknown extension: the type the content showed (e.g. XML in a .config file)
        return byName == EditorFileType.OTHER && contentType != null ? contentType : byName;
    }

    /** @return whether the type comes from the file's content, not its extension */
    public boolean isTypeFromContent() {
        return path != null && contentType != null && contentType != EditorFileType.OTHER
                && EditorFileType.fromFileName(fileName(path)) == EditorFileType.OTHER;
    }

    public String getDisplayName() {
        return displayName.get();
    }

    /**
     * @return whether this is a CSV document: a {@code .csv} / {@code .tsv} file, or an untitled document named so
     *         (an Excel sheet opened as CSV, a new template file)
     */
    public boolean isCsv() {
        if (getFileType() != EditorFileType.OTHER) {
            return false;
        }
        if (path != null) {
            return org.fxt.freexmltoolkit.service.csv.CsvDocumentSettings.isCsv(path);
        }
        String name = displayName.get();
        String lower = name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
        return lower.endsWith(".csv") || lower.endsWith(".tsv");
    }

    public StringProperty displayNameProperty() {
        return displayName;
    }

    public boolean isDirty() {
        return dirty.get();
    }

    public void setDirty(boolean value) {
        dirty.set(value);
    }

    public BooleanProperty dirtyProperty() {
        return dirty;
    }

    /**
     * @return the file's state as of the last load or save, or {@code null} when none has been
     *         recorded yet (untitled, still loading, or the state could not be determined)
     */
    public DiskStamp getDiskStamp() {
        return diskStamp;
    }

    /** Records the file's state on disk that the editor content corresponds to. */
    public void setDiskStamp(DiskStamp diskStamp) {
        this.diskStamp = diskStamp;
    }

    /** The charset and BOM the file was read in, and is saved in. */
    public TextEncoding getEncoding() {
        return encoding.get();
    }

    public void setEncoding(TextEncoding encoding) {
        this.encoding.set(Objects.requireNonNull(encoding, "encoding"));
    }

    public ReadOnlyObjectProperty<TextEncoding> encodingProperty() {
        return encoding;
    }

    private static String fileName(Path path) {
        Path name = path.getFileName();
        return name != null ? name.toString() : path.toString();
    }
}
