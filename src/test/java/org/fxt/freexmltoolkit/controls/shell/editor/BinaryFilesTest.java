package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BinaryFilesTest {

    private static final byte[] ZIP = {0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x06, 0x00};
    private static final byte[] OLE = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1};

    @Test
    void workbooksAreSpreadsheetsOnlyWithAWorkbookSignature() {
        assertEquals(BinaryFiles.Kind.SPREADSHEET, BinaryFiles.classify("Book1.xlsx", ZIP));
        assertEquals(BinaryFiles.Kind.SPREADSHEET, BinaryFiles.classify("OLD.XLS", OLE));
        // an Excel 2003 XML workbook saved as .xls is text
        assertEquals(BinaryFiles.Kind.TEXT, BinaryFiles.classify("report.xls",
                "<?xml version=\"1.0\"?>".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void otherBinariesAndPdf() {
        assertEquals(BinaryFiles.Kind.OTHER, BinaryFiles.classify("letter.docx", ZIP));
        assertEquals(BinaryFiles.Kind.OTHER, BinaryFiles.classify("data.xml", ZIP), "the content decides, not the name");
        assertEquals(BinaryFiles.Kind.OTHER, BinaryFiles.classify(null, new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D}));
        assertEquals(BinaryFiles.Kind.OTHER, BinaryFiles.classify("x.gz", new byte[] {0x1F, (byte) 0x8B, 0x08}));
        assertEquals(BinaryFiles.Kind.PDF, BinaryFiles.classify("invoice.pdf",
                "%PDF-1.7".getBytes(StandardCharsets.US_ASCII)));
    }

    @Test
    void textStaysText() {
        assertEquals(BinaryFiles.Kind.TEXT, BinaryFiles.classify("a.xml", "<a/>".getBytes(StandardCharsets.UTF_8)));
        assertEquals(BinaryFiles.Kind.TEXT, BinaryFiles.classify("a.csv", "PK;Name".getBytes(StandardCharsets.UTF_8)));
        assertEquals(BinaryFiles.Kind.TEXT, BinaryFiles.classify("empty.xml", new byte[0]));
        assertEquals(BinaryFiles.Kind.TEXT, BinaryFiles.classify("u16.xml", new byte[] {(byte) 0xFF, (byte) 0xFE, 0x3C, 0x00}));
    }

    @Test
    void detectReadsTheFileAndTreatsUnreadableAsText(@TempDir Path dir) throws Exception {
        Path xlsx = dir.resolve("Book1.xlsx");
        Files.write(xlsx, ZIP);
        assertEquals(BinaryFiles.Kind.SPREADSHEET, BinaryFiles.detect(xlsx));
        assertEquals(BinaryFiles.Kind.TEXT, BinaryFiles.detect(dir.resolve("missing.xml")));
    }
}
