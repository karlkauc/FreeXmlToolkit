package org.fxt.freexmltoolkit.plugins.pkmeldewesen;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.fxt.freexmltoolkit.service.ConnectionServiceImpl;
import org.fxt.freexmltoolkit.service.pdf.PdfAValidation;
import org.fxt.freexmltoolkit.service.pdf.PdfAttachments;
import org.fxt.freexmltoolkit.service.pdf.PdfSigner;
import org.fxt.freexmltoolkit.service.pdf.TestPki;
import org.fxt.freexmltoolkit.service.progress.Progress;
import org.fxt.freexmltoolkit.util.Sha256;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link PkReportPdf}: the QMV rule report as PDF/A-3 (veraPDF), with the check data, the embedded report and a
 * signature only when chosen; nothing is written when a step fails.
 */
class PkReportPdfTest {

    private static final String NAME = "rules-pfq.xml";
    private static byte[] bytes;
    private static String xml;

    @TempDir
    Path dir;

    @BeforeAll
    static void read() throws Exception {
        try (var in = PkReportPdfTest.class.getResourceAsStream("/pkmeldewesen/rules-pfq.xml")) {
            bytes = in.readAllBytes();
        }
        xml = new String(bytes, StandardCharsets.UTF_8);
    }

    private Path write(PkReportPdf.Choice choice) throws Exception {
        Path target = dir.resolve(PkReportPdf.fileName(NAME));
        PkReportPdf.write(new PkReportPdf.Source(xml, bytes, NAME, null), PkRuleCheck.Options.defaults(), choice,
                target, ConnectionServiceImpl.getInstance(), Progress.NONE);
        return target;
    }

    private static String text(PDDocument doc) throws Exception {
        return new PDFTextStripper().getText(doc);
    }

    @Test
    void thePlainReportIsPdfA3WithoutCheckDataAttachmentOrSignature() throws Exception {
        Path pdf = write(PkReportPdf.Choice.plain());
        assertEquals("rules-pfq-pruefbericht.pdf", pdf.getFileName().toString());
        byte[] content = Files.readAllBytes(pdf);
        PdfAValidation.Outcome outcome = PdfAValidation.validate(content);
        assertEquals("3u", outcome.flavour());
        assertTrue(outcome.compliant(), "veraPDF: " + outcome.failures());
        try (PDDocument doc = Loader.loadPDF(content)) {
            String text = text(doc);
            assertTrue(text.contains("QMV-Prüfbericht"), "the report");
            assertTrue(text.contains("Befunde") && text.contains("Regelkatalog"), "every chapter");
            assertTrue(text.contains("Seite 1 von"), "page numbers");
            assertFalse(text.contains("Prüfdaten"), "no check data");
            assertFalse(text.contains(Sha256.hex(bytes)));
            assertFalse(text.contains("Alle aufklappen") || text.contains("Drucken"), "no screen controls");
            assertTrue(PdfAttachments.names(doc).isEmpty(), "nothing embedded");
            assertTrue(doc.getSignatureDictionaries().isEmpty(), "not signed");
            assertTrue(doc.getDocumentInformation().getTitle().startsWith("QMV-Prüfbericht PK"));
        }
        assertEquals(List.of(pdf), Files.list(dir).toList(), "no temporary file left");
    }

    @Test
    void checkDataAndTheEmbeddedReportWhenChosen() throws Exception {
        Path pdf = write(new PkReportPdf.Choice(true, true, null));
        byte[] content = Files.readAllBytes(pdf);
        assertTrue(PdfAValidation.validate(content).compliant());
        try (PDDocument doc = Loader.loadPDF(content)) {
            String text = text(doc);
            assertTrue(text.contains("Prüfdaten"), text.substring(0, 600));
            assertTrue(text.contains(Sha256.hex(bytes)), "the fingerprint of the checked file");
            assertTrue(text.contains("Toleranz Beträge"), "the check options");
            assertTrue(doc.getDocumentInformation().getKeywords().contains("SHA-256 " + NAME + ": " + Sha256.hex(bytes)));
            assertEquals(List.of(NAME), PdfAttachments.names(doc));
            assertArrayEquals(bytes, PdfAttachments.content(doc, NAME), "the report as checked");
        }
    }

    @Test
    void signedWithATimeStampFromTheTsa() throws Exception {
        char[] password = "pk".toCharArray();
        Path store = TestPki.keystore(dir, "pruefer", password);
        PdfSigner.SigningKey key = PdfSigner.SigningKey.fromKeystore(store, password, null, null);
        try (TestPki.FakeTsa tsa = new TestPki.FakeTsa()) {
            Path pdf = write(new PkReportPdf.Choice(true, false,
                    new PkReportPdf.Signing(key, "Freigabe", "Wien", tsa.url())));
            byte[] content = Files.readAllBytes(pdf);
            assertTrue(PdfAValidation.validate(content).compliant());
            try (PDDocument doc = Loader.loadPDF(content)) {
                assertEquals(1, doc.getSignatureDictionaries().size());
                assertEquals("Freigabe", doc.getSignatureDictionaries().get(0).getReason());
            }
            assertEquals(1, tsa.requests.get());
        }
    }

    @Test
    void aFailingTimeStampLeavesAnExistingPdfUntouched() throws Exception {
        Path target = dir.resolve(PkReportPdf.fileName(NAME));
        Files.writeString(target, "earlier");
        char[] password = "pk".toCharArray();
        PdfSigner.SigningKey key = PdfSigner.SigningKey.fromKeystore(TestPki.keystore(dir, "p", password), password,
                null, null);
        try (TestPki.FakeTsa tsa = new TestPki.FakeTsa()) {
            tsa.status = 500;
            assertThrows(java.io.IOException.class, () -> write(new PkReportPdf.Choice(false, false,
                    new PkReportPdf.Signing(key, null, null, tsa.url()))));
        }
        assertEquals("earlier", Files.readString(target));
        assertEquals(2, Files.list(dir).count(), "the PDF and the keystore, no temporary file");
    }

    @Test
    void aLongFileNameDoesNotRunOverTheFieldsNextToIt() throws Exception {
        // a file name without spaces used to run over "Erstellt" in the document head
        String longName = "PK_Quartalsmeldung_2026_Q1_Pensionskasse_Beispiel_final_v3_korrigiert_Freigabe.xml";
        Path target = dir.resolve("long.pdf");
        PkReportPdf.write(new PkReportPdf.Source(xml, bytes, longName, null), PkRuleCheck.Options.defaults(),
                new PkReportPdf.Choice(true, false, null), target, ConnectionServiceImpl.getInstance(), Progress.NONE);
        try (PDDocument doc = Loader.loadPDF(target.toFile())) {
            List<java.awt.geom.Rectangle2D> glyphs = new java.util.ArrayList<>();
            PDFTextStripper stripper = new PDFTextStripper() {
                @Override
                protected void processTextPosition(org.apache.pdfbox.text.TextPosition text) {
                    if (!text.getUnicode().isBlank()) {
                        glyphs.add(new java.awt.geom.Rectangle2D.Double(text.getXDirAdj(),
                                text.getYDirAdj() - text.getHeightDir(), text.getWidthDirAdj(), text.getHeightDir()));
                    }
                }
            };
            stripper.setStartPage(1);
            stripper.setEndPage(1);
            stripper.getText(doc);
            assertTrue(glyphs.size() > 500, "page 1 read");
            for (int i = 0; i < glyphs.size(); i++) {
                for (int j = i + 1; j < glyphs.size(); j++) {
                    java.awt.geom.Rectangle2D overlap = glyphs.get(i).createIntersection(glyphs.get(j));
                    double area = overlap.getWidth() * overlap.getHeight();
                    double smaller = Math.min(glyphs.get(i).getWidth() * glyphs.get(i).getHeight(),
                            glyphs.get(j).getWidth() * glyphs.get(j).getHeight());
                    assertTrue(overlap.isEmpty() || area < 0.3 * smaller,
                            "glyphs overlap on page 1 at " + glyphs.get(i) + " / " + glyphs.get(j));
                }
            }
        }
    }

    @Test
    void theScreenReportIsUnchanged() throws Exception {
        String screen = PkRuleCheck.htmlReport(xml, NAME, PkRuleCheck.Options.defaults());
        assertTrue(screen.contains("<script>") && screen.contains("id=\"print\""), "script and controls stay");
        String pdf = PkRuleCheck.htmlReport(xml, NAME, PkRuleCheck.Options.defaults(),
                new PkRuleCheck.Stamp(java.time.OffsetDateTime.now(), null, 0, null, "x", ""), Progress.NONE);
        assertFalse(pdf.contains("<script"), "no script in the PDF");
        assertFalse(pdf.contains("<details"), "every section open");
    }
}
