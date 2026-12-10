package org.fxt.freexmltoolkit.plugins.pkmeldewesen;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.GregorianCalendar;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.ConnectionService;
import org.fxt.freexmltoolkit.service.pdf.PdfA3Renderer;
import org.fxt.freexmltoolkit.service.pdf.PdfAttachments;
import org.fxt.freexmltoolkit.service.pdf.PdfSigner;
import org.fxt.freexmltoolkit.service.pdf.TsaClient;
import org.fxt.freexmltoolkit.service.progress.Progress;
import org.fxt.freexmltoolkit.util.Sha256;
import org.fxt.freexmltoolkit.util.VersionUtil;

/**
 * The QMV rule report as an audit-proof PDF: always PDF/A-3u (archival format, every font embedded, no scripts);
 * optionally with the check data (SHA-256 of the checked report, creation time to the second, rules, options), the
 * checked report XML embedded as an associated file, and a PAdES signature (with a time-stamp from a TSA).
 * <p>
 * The file is written next to the target first and moved into place only when everything worked, so a failure (a
 * wrong password, an unreachable TSA) never leaves a half-made PDF.
 */
public final class PkReportPdf {

    /**
     * The checked report.
     *
     * @param text     the report text the rules run on
     * @param bytes    the bytes of the report as stored (fingerprint, embedded file): the file on disk, or the text as
     *                 UTF-8 when the editor holds unsaved changes
     * @param fileName its file name
     * @param note     a remark on the checked state (e.g. "unsaved changes"), or {@code null}
     */
    public record Source(String text, byte[] bytes, String fileName, String note) {

        /** The report as the editor holds it, without a saved file to compare with. */
        public static Source ofText(String text, String fileName, String note) {
            return new Source(text, text.getBytes(StandardCharsets.UTF_8), fileName, note);
        }
    }

    /**
     * What the PDF contains besides the report.
     *
     * @param fingerprint the check data with the SHA-256 of the checked report
     * @param embedXml    the checked report as an associated file
     * @param signing     the signature, or {@code null} for an unsigned PDF
     */
    public record Choice(boolean fingerprint, boolean embedXml, Signing signing) {
        /** No check data, nothing embedded, not signed: the plain PDF/A-3 report. */
        public static Choice plain() {
            return new Choice(false, false, null);
        }
    }

    /**
     * How the PDF is signed.
     *
     * @param key      the signing key
     * @param reason   the reason shown in a PDF reader, or {@code null}
     * @param location the place, or {@code null}
     * @param tsaUrl   the time-stamp authority, or {@code null} for a signature without time-stamp
     */
    public record Signing(PdfSigner.SigningKey key, String reason, String location, URI tsaUrl) {
    }

    private PkReportPdf() {
    }

    /** @return the file name for the PDF of {@code reportFileName}: {@code <name>-pruefbericht.pdf} */
    public static String fileName(String reportFileName) {
        String base = reportFileName == null || reportFileName.isBlank() ? "report" : reportFileName;
        return base.replaceFirst("(?i)\\.xml$", "") + "-pruefbericht.pdf";
    }

    /**
     * Writes the PDF.
     *
     * @param connections for the time-stamp request (only used when signing with a TSA)
     * @throws IOException when the PDF cannot be made, signed or time-stamped (the target is then untouched)
     */
    public static void write(Source source, PkRuleCheck.Options options, Choice choice, Path target,
                             ConnectionService connections, Progress progress) throws Exception {
        OffsetDateTime created = OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        PkRuleCheck.Stamp stamp = new PkRuleCheck.Stamp(created,
                choice.fingerprint() ? Sha256.hex(source.bytes()) : null, source.bytes().length, source.note(),
                VersionUtil.getVersion(), options.describe());
        String html = PkRuleCheck.htmlReport(source.text(), source.fileName(), options, stamp, progress);

        progress.message(I18n.t("PkReportPdf.rendering"));
        progress.checkCancelled();
        ByteArrayOutputStream rendered = new ByteArrayOutputStream();
        PdfA3Renderer.render(html, "FreeXmlToolkit " + VersionUtil.getVersion() + " (PK-Meldewesen)", rendered);
        byte[] pdf = rendered.toByteArray();

        if (choice.embedXml()) {
            progress.message(I18n.t("PkReportPdf.embedding"));
            pdf = withSource(pdf, source, created);
        }
        if (choice.signing() != null) {
            Signing signing = choice.signing();
            progress.message(signing.tsaUrl() == null ? I18n.t("PkReportPdf.signing")
                    : I18n.t("PkReportPdf.signing-tsa", signing.tsaUrl().getHost()));
            progress.setCancellable(false);
            ByteArrayOutputStream signed = new ByteArrayOutputStream();
            GregorianCalendar time = GregorianCalendar.from(created.toZonedDateTime());
            PdfSigner.sign(pdf, signed, signing.key(),
                    new PdfSigner.SignatureInfo(signing.reason(), signing.location(), time),
                    signing.tsaUrl() == null ? null : new TsaClient(signing.tsaUrl(), connections));
            pdf = signed.toByteArray();
        }
        writeAtomically(pdf, target);
    }

    private static byte[] withSource(byte[] pdf, Source source, OffsetDateTime created) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PdfAttachments.attachSource(document, source.fileName(), "application/xml", source.bytes(),
                    I18n.t("PkReportPdf.attachment-description"), GregorianCalendar.from(created.toZonedDateTime()));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }

    /** Writes into a temporary file next to {@code target} and moves it into place (replacing an older PDF). */
    static void writeAtomically(byte[] pdf, Path target) throws IOException {
        Path folder = target.toAbsolutePath().getParent();
        Path temp = Files.createTempFile(folder, ".pruefbericht-", ".pdf.tmp");
        try {
            try (OutputStream out = Files.newOutputStream(temp)) {
                out.write(pdf);
            }
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
