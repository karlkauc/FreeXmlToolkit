package org.fxt.freexmltoolkit.service.pdf;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.GregorianCalendar;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cms.CMSProcessableByteArray;
import org.bouncycastle.cms.CMSSignedData;
import org.bouncycastle.cms.SignerInformation;
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder;
import org.bouncycastle.tsp.TimeStampToken;
import org.fxt.freexmltoolkit.service.ConnectionServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link PdfAttachments}, {@link PdfSigner} and {@link TsaClient}: the source XML as a PDF/A-3 associated file, a PAdES
 * signature that covers the whole document and breaks on any change, a time-stamp from a local TSA.
 */
class PdfSignerTest {

    private static final byte[] XML = "<Meldung PK-Nummer=\"1\">Prüfdaten</Meldung>".getBytes(StandardCharsets.UTF_8);
    private static final char[] PASSWORD = "geheim".toCharArray();

    @TempDir
    Path dir;

    private static byte[] report() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfA3Renderer.render("<html><head><title>Bericht</title></head><body><p>Bericht</p></body></html>",
                "FreeXmlToolkit test", out);
        return out.toByteArray();
    }

    private static byte[] withAttachment(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            PdfAttachments.attachSource(doc, "meldung.xml", "application/xml", XML, "Geprüfte Meldung",
                    PdfAttachments.now());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        }
    }

    private PdfSigner.SigningKey key() throws Exception {
        Path store = TestPki.keystore(dir, "pruefer", PASSWORD);
        return PdfSigner.SigningKey.fromKeystore(store, PASSWORD, null, null);
    }

    private static byte[] sign(byte[] pdf, PdfSigner.SigningKey key, TsaClient tsa) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfSigner.sign(pdf, out, key, new PdfSigner.SignatureInfo("Prüfbericht", "Wien", new GregorianCalendar()), tsa);
        return out.toByteArray();
    }

    /** @return the signer of the only signature, verified against the signed byte ranges of {@code pdf} */
    private static SignerInformation verify(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            List<PDSignature> signatures = doc.getSignatureDictionaries();
            assertEquals(1, signatures.size());
            PDSignature signature = signatures.get(0);
            int[] range = signature.getByteRange();
            assertEquals(0, range[0]);
            assertEquals(pdf.length, range[2] + range[3], "the signature covers the document up to its end");
            byte[] signed = signature.getSignedContent(pdf);
            // the /Contents field is zero-padded: read its first DER object, as PDF readers do
            org.bouncycastle.asn1.ASN1Primitive der;
            try (var in = new org.bouncycastle.asn1.ASN1InputStream(signature.getContents(pdf))) {
                der = in.readObject();
            }
            CMSSignedData cms = new CMSSignedData(new CMSProcessableByteArray(signed),
                    org.bouncycastle.asn1.cms.ContentInfo.getInstance(der));
            SignerInformation signer = cms.getSignerInfos().getSigners().iterator().next();
            X509CertificateHolder certificate = (X509CertificateHolder) cms.getCertificates()
                    .getMatches(signer.getSID()).iterator().next();
            assertTrue(signer.verify(new JcaSimpleSignerInfoVerifierBuilder().build(certificate)), "signature valid");
            return signer;
        }
    }

    @Test
    void theSourceIsEmbeddedAsAnAssociatedFileAndThePdfStaysPdfA3() throws Exception {
        byte[] pdf = withAttachment(report());
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertEquals(List.of("meldung.xml"), PdfAttachments.names(doc));
            assertArrayEquals(XML, PdfAttachments.content(doc, "meldung.xml"));
            var af = doc.getDocumentCatalog().getCOSObject().getCOSArray(org.apache.pdfbox.cos.COSName.getPDFName("AF"));
            assertNotNull(af, "/AF on the catalog");
            assertEquals(1, af.size());
        }
        PdfAValidation.Outcome outcome = PdfAValidation.validate(pdf);
        assertTrue(outcome.compliant(), "veraPDF: " + outcome.failures());
    }

    @Test
    void aPadesSignatureCoversTheDocumentAndBreaksOnAnyChange() throws Exception {
        byte[] signedPdf = sign(withAttachment(report()), key(), null);
        SignerInformation signer = verify(signedPdf);
        assertNotNull(signer.getSignedAttributes().get(PKCSObjectIdentifiers.id_aa_signingCertificateV2),
                "ESS signing-certificate-v2 (PAdES)");
        assertNull(signer.getSignedAttributes().get(PKCSObjectIdentifiers.pkcs_9_at_signingTime),
                "no signing-time attribute (PAdES: /M)");
        try (PDDocument doc = Loader.loadPDF(signedPdf)) {
            PDSignature signature = doc.getSignatureDictionaries().get(0);
            assertEquals("ETSI.CAdES.detached", signature.getSubFilter());
            assertEquals("Prüfer Test", signature.getName());
            assertEquals("Prüfbericht", signature.getReason());
        }
        assertTrue(PdfAValidation.validate(signedPdf).compliant(), "still PDF/A-3 after the incremental update");

        // one changed byte of the signed content: the signature no longer verifies
        byte[] tampered = Arrays.copyOf(signedPdf, signedPdf.length);
        String text = new String(tampered, StandardCharsets.ISO_8859_1);
        int at = text.indexOf("Bericht");
        assertTrue(at > 0);
        tampered[at] = 'X';
        assertTrue(verifyQuietly(signedPdf), "the untouched document verifies");
        assertFalse(verifyQuietly(tampered), "a changed byte breaks the signature");
    }

    private static boolean verifyQuietly(byte[] pdf) {
        try {
            verify(pdf);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    @Test
    void withATsaTheSignatureValueIsTimeStamped() throws Exception {
        try (TestPki.FakeTsa tsa = new TestPki.FakeTsa()) {
            TsaClient client = new TsaClient(tsa.url(), ConnectionServiceImpl.getInstance());
            byte[] signedPdf = sign(report(), key(), client);
            SignerInformation signer = verify(signedPdf);
            var attribute = signer.getUnsignedAttributes().get(PKCSObjectIdentifiers.id_aa_signatureTimeStampToken);
            assertNotNull(attribute, "signature-time-stamp");
            TimeStampToken token = new TimeStampToken(new CMSSignedData(
                    attribute.getAttrValues().getObjectAt(0).toASN1Primitive().getEncoded()));
            assertArrayEquals(org.fxt.freexmltoolkit.util.Sha256.digest(signer.getSignature()),
                    token.getTimeStampInfo().getMessageImprintDigest(), "the token covers the signature value");
            assertEquals(1, tsa.requests.get());
            assertTrue(PdfAValidation.validate(signedPdf).compliant());
        }
    }

    @Test
    void aTsaThatFailsStopsTheSigningWithAClearMessage() throws Exception {
        try (TestPki.FakeTsa tsa = new TestPki.FakeTsa()) {
            tsa.status = 503;
            TsaClient client = new TsaClient(tsa.url(), ConnectionServiceImpl.getInstance());
            byte[] pdf = report();
            PdfSigner.SigningKey key = key();
            TsaClient.TsaException e = assertThrows(TsaClient.TsaException.class, () -> sign(pdf, key, client));
            assertTrue(e.getMessage().contains("503") && e.getMessage().contains("127.0.0.1"), e.getMessage());
        }
    }

    @Test
    void aWrongPasswordOrAnEmptyKeystoreIsAClearError() throws Exception {
        Path store = TestPki.keystore(dir, "pruefer", PASSWORD);
        assertEquals(List.of("pruefer"), PdfSigner.SigningKey.aliases(store, PASSWORD));
        assertThrows(java.io.IOException.class,
                () -> PdfSigner.SigningKey.fromKeystore(store, "falsch".toCharArray(), null, null));
        GeneralSecurityException missing = assertThrows(GeneralSecurityException.class,
                () -> PdfSigner.SigningKey.fromKeystore(store, PASSWORD, "andere", null));
        assertTrue(missing.getMessage().contains("andere"), missing.getMessage());
        assertFalse(PdfSigner.SigningKey.fromKeystore(store, PASSWORD, "pruefer", null).chain().isEmpty());
    }
}
