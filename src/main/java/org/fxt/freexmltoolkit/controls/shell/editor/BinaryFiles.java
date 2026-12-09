package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

/**
 * Tells binary files from text before the editor reads them: the editor shows text only, and an Excel
 * workbook opened as text is a page of unreadable characters (telemetry 3.9.0: a new user opened an
 * .xlsx twice and quit). Decided by the first bytes (a known binary signature), so text files of any
 * extension - also an Excel 2003 XML workbook saved as {@code .xls} - open as before.
 */
final class BinaryFiles {

    /** What a file is, as far as opening it in the editor goes. */
    enum Kind {
        /** No known binary signature: open as text. */
        TEXT,
        /** An Excel workbook (.xlsx / .xls) the Spreadsheet Converter can import as XML. */
        SPREADSHEET,
        /** A PDF document: the PDF preview shows it. */
        PDF,
        /** Any other binary file (ZIP archive, Office document, image, compressed file). */
        OTHER
    }

    /** Extensions the Spreadsheet Converter imports (see {@code SpreadsheetActionRunner.importPreview}). */
    private static final Set<String> SPREADSHEET_EXTENSIONS = Set.of("xlsx", "xls");

    private static final byte[][] BINARY_SIGNATURES = {
            {0x50, 0x4B, 0x03, 0x04},                                   // ZIP (xlsx, docx, odt, kmz, jar …)
            {0x50, 0x4B, 0x05, 0x06},                                   // empty ZIP
            {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1}, // OLE (xls, doc)
            {(byte) 0x89, 0x50, 0x4E, 0x47},                            // PNG
            {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF},                    // JPEG
            {0x47, 0x49, 0x46, 0x38},                                   // GIF
            {0x1F, (byte) 0x8B},                                        // gzip
            {0x37, 0x7A, (byte) 0xBC, (byte) 0xAF, 0x27, 0x1C},         // 7z
            {0x52, 0x61, 0x72, 0x21},                                   // RAR
    };

    private static final byte[] PDF_SIGNATURE = {0x25, 0x50, 0x44, 0x46, 0x2D}; // %PDF-

    private static final int HEAD_BYTES = 8;

    private BinaryFiles() {
    }

    /**
     * Reads the first bytes of {@code path}; call off the FX thread. A file that cannot be read counts as
     * text, so the regular read reports the failure.
     */
    static Kind detect(Path path) {
        byte[] head;
        try (InputStream in = Files.newInputStream(path)) {
            head = in.readNBytes(HEAD_BYTES);
        } catch (IOException | RuntimeException e) {
            return Kind.TEXT;
        }
        return classify(path.getFileName() == null ? null : path.getFileName().toString(), head);
    }

    /**
     * @param fileName the file's name (nullable)
     * @param head     its first bytes
     * @return what the file is
     */
    static Kind classify(String fileName, byte[] head) {
        if (head == null) {
            return Kind.TEXT;
        }
        if (startsWith(head, PDF_SIGNATURE)) {
            return Kind.PDF;
        }
        for (byte[] signature : BINARY_SIGNATURES) {
            if (startsWith(head, signature)) {
                return SPREADSHEET_EXTENSIONS.contains(extension(fileName)) ? Kind.SPREADSHEET : Kind.OTHER;
            }
        }
        return Kind.TEXT;
    }

    private static boolean startsWith(byte[] head, byte[] signature) {
        if (head.length < signature.length) {
            return false;
        }
        for (int i = 0; i < signature.length; i++) {
            if (head[i] != signature[i]) {
                return false;
            }
        }
        return true;
    }

    private static String extension(String fileName) {
        if (fileName == null) {
            return "";
        }
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
