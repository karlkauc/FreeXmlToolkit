package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Security;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.bouncycastle.asn1.x500.X500NameBuilder;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.fxt.freexmltoolkit.service.SignatureService.ValidationOutcome;
import org.fxt.freexmltoolkit.service.SignatureService.ValidationStatus;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Tests for {@link SignatureService#validateSignatureDetailed(File)}: each outcome
 * status must carry a plain-language message the Signature panel can show, and
 * {@link SignatureService#isSignatureValid(File)} must keep its historical
 * boolean/exception contract on top of it.
 */
class SignatureServiceOutcomeTest {

    private static final String ALIAS = "outcome-test";
    private static final String KEYSTORE_PASSWORD = "ks-password";
    private static final String ALIAS_PASSWORD = "alias-password";

    @TempDir
    Path tempDir;

    private SignatureService signatureService;

    @BeforeAll
    static void beforeAll() {
        Security.addProvider(new BouncyCastleProvider());
    }

    @BeforeEach
    void setUp() {
        signatureService = new SignatureService();
    }

    @Test
    void validSignatureYieldsValidOutcome() throws Exception {
        File signed = signTestDocument();
        ValidationOutcome outcome = signatureService.validateSignatureDetailed(signed);
        assertEquals(ValidationStatus.VALID, outcome.status());
        assertTrue(outcome.isValid());
    }

    @Test
    void unsignedDocumentYieldsNoSignatureOutcome() throws Exception {
        File unsigned = tempDir.resolve("unsigned.xml").toFile();
        Files.writeString(unsigned.toPath(), "<root><child>x</child></root>");

        ValidationOutcome outcome = signatureService.validateSignatureDetailed(unsigned);
        assertEquals(ValidationStatus.NO_SIGNATURE, outcome.status());
        assertTrue(outcome.message().contains("no <Signature>"), outcome.message());
    }

    @Test
    void tamperedDocumentYieldsInvalidOutcomeNamingTheModifiedContent() throws Exception {
        File signed = signTestDocument();
        String tampered = Files.readString(signed.toPath()).replace("original", "tampered");
        File tamperedFile = tempDir.resolve("tampered.xml").toFile();
        Files.writeString(tamperedFile.toPath(), tampered);

        ValidationOutcome outcome = signatureService.validateSignatureDetailed(tamperedFile);
        assertEquals(ValidationStatus.INVALID, outcome.status());
        assertTrue(outcome.message().contains("modified after signing"),
                "the message must explain the content was altered: " + outcome.message());
    }

    @Test
    void keyValueOnlySignatureIsValidatedWithTheKeyValue() throws Exception {
        File keyValueOnly = without(signTestDocument(), "X509Data");

        ValidationOutcome outcome = signatureService.validateSignatureDetailed(keyValueOnly);
        assertEquals(ValidationStatus.VALID, outcome.status(), outcome.message());
    }

    @Test
    void tamperedKeyValueOnlySignatureIsInvalid() throws Exception {
        File keyValueOnly = without(signTestDocument(), "X509Data");
        Files.writeString(keyValueOnly.toPath(),
                Files.readString(keyValueOnly.toPath()).replace("original", "tampered"));

        ValidationOutcome outcome = signatureService.validateSignatureDetailed(keyValueOnly);
        assertEquals(ValidationStatus.INVALID, outcome.status(), outcome.message());
    }

    @Test
    void keyInfoWithoutCertificateAndKeyValueYieldsUnsupportedKeyInfoOutcome() throws Exception {
        File stripped = without(without(signTestDocument(), "X509Data"), "KeyValue");

        ValidationOutcome outcome = signatureService.validateSignatureDetailed(stripped);
        assertEquals(ValidationStatus.UNSUPPORTED_KEY_INFO, outcome.status());
        assertTrue(outcome.message().contains("neither an X.509 certificate nor a KeyValue"),
                "the message must explain the missing key: " + outcome.message());
    }

    @Test
    void isSignatureValidStillThrowsSpeakingExceptionForUnusableKeyInfo() throws Exception {
        File stripped = without(without(signTestDocument(), "X509Data"), "KeyValue");

        SignatureService.SignatureServiceException exception = assertThrows(
                SignatureService.SignatureServiceException.class,
                () -> signatureService.isSignatureValid(stripped));
        assertTrue(exception.getMessage().contains("X.509"),
                "the exception must carry the speaking reason: " + exception.getMessage());
    }

    @Test
    void anEmbeddedCertificateWinsOverTheKeyValue() throws Exception {
        // Signed with RSA key A (its KeyValue stays), but the certificate is replaced by an EC
        // certificate of key B, which does not fit the RSA method: the KeyValue must still not be
        // used - otherwise a trusted certificate could vouch for a signature made with another key.
        File signed = signTestDocument();
        X500NameBuilder other = new X500NameBuilder(BCStyle.INSTANCE).addRDN(BCStyle.CN, "Someone Else");
        File otherKeystore = signatureService.createNewKeystoreFile(other, "other", KEYSTORE_PASSWORD, ALIAS_PASSWORD,
                SignatureService.KeyType.EC_P256);
        File otherSigned = signatureService.signDocument(signed.toPath().resolveSibling("doc.xml").toFile(),
                otherKeystore, KEYSTORE_PASSWORD, "other", ALIAS_PASSWORD,
                tempDir.resolve("other-signed.xml").toString());
        String foreignCertificate = certificateOf(otherSigned);
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        Document doc = dbf.newDocumentBuilder().parse(signed);
        Node certificate = doc.getElementsByTagNameNS("http://www.w3.org/2000/09/xmldsig#", "X509Certificate").item(0);
        assertNotEquals(certificate.getTextContent(), foreignCertificate, "fixture needs two different certificates");
        certificate.setTextContent(foreignCertificate);
        File swapped = tempDir.resolve("swapped.xml").toFile();
        try (var fos = Files.newOutputStream(swapped.toPath())) {
            TransformerFactory.newInstance().newTransformer().transform(new DOMSource(doc), new StreamResult(fos));
        }
        assertEquals(1, doc.getElementsByTagNameNS("http://www.w3.org/2000/09/xmldsig#", "KeyValue").getLength(),
                "the KeyValue of the real signing key stays");

        ValidationOutcome outcome = signatureService.validateSignatureDetailed(swapped);
        assertEquals(ValidationStatus.UNSUPPORTED_KEY_INFO, outcome.status(), outcome.message());
        assertTrue(outcome.message().contains("EC key"), outcome.message());
    }

    /** @return the text content of the first ds:X509Certificate of a signed file */
    private static String certificateOf(File signed) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        Document doc = dbf.newDocumentBuilder().parse(signed);
        return doc.getElementsByTagNameNS("http://www.w3.org/2000/09/xmldsig#", "X509Certificate")
                .item(0).getTextContent();
    }

    /** Signs a small document with a fresh test keystore (enveloped). */
    private File signTestDocument() throws Exception {
        X500NameBuilder nameBuilder = new X500NameBuilder(BCStyle.INSTANCE).addRDN(BCStyle.CN, "Outcome Test");
        File keystore = signatureService.createNewKeystoreFile(nameBuilder, ALIAS, KEYSTORE_PASSWORD, ALIAS_PASSWORD);
        File xml = tempDir.resolve("doc.xml").toFile();
        Files.writeString(xml.toPath(), "<root><child>original</child></root>");
        File output = tempDir.resolve("signed.xml").toFile();
        return signatureService.signDocument(xml, keystore,
                KEYSTORE_PASSWORD, ALIAS, ALIAS_PASSWORD, output.getAbsolutePath());
    }

    /**
     * Removes every ds:{@code localName} element (X509Data, KeyValue) from a signed file's KeyInfo.
     * The enveloped signature stays cryptographically intact (KeyInfo is not covered by the
     * reference digest) - the KeyInfo shapes other signing tools produce.
     */
    private File without(File signed, String localName) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        Document doc = dbf.newDocumentBuilder().parse(signed);
        NodeList nodes = doc.getElementsByTagNameNS("http://www.w3.org/2000/09/xmldsig#", localName);
        assertTrue(nodes.getLength() > 0, "fixture must contain a " + localName + " element");
        for (int i = nodes.getLength() - 1; i >= 0; i--) {
            Node node = nodes.item(i);
            node.getParentNode().removeChild(node);
        }
        File stripped = tempDir.resolve("without-" + localName + "-" + signed.getName()).toFile();
        try (var fos = Files.newOutputStream(stripped.toPath())) {
            TransformerFactory.newInstance().newTransformer()
                    .transform(new DOMSource(doc), new StreamResult(fos));
        }
        return stripped;
    }
}
