package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.io.FileInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Security;
import java.security.cert.X509Certificate;
import java.util.List;

import javax.xml.crypto.dsig.CanonicalizationMethod;
import javax.xml.crypto.dsig.DigestMethod;
import javax.xml.crypto.dsig.Reference;
import javax.xml.crypto.dsig.SignedInfo;
import javax.xml.crypto.dsig.Transform;
import javax.xml.crypto.dsig.XMLSignatureFactory;
import javax.xml.crypto.dsig.dom.DOMSignContext;
import javax.xml.crypto.dsig.keyinfo.KeyInfoFactory;
import javax.xml.crypto.dsig.spec.C14NMethodParameterSpec;
import javax.xml.crypto.dsig.spec.TransformParameterSpec;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/**
 * Signatures made by other tools often reference an element of the document by its Id
 * ({@code URI="#r1"}). Parsed from a file, DOM does not know {@code Id} is an ID attribute;
 * {@link SignatureService#validateSignatureDetailed(File)} must register it (telemetry
 * e5068e8a: ResourceResolverException from ResolverFragment).
 */
class SignatureServiceIdReferenceTest {

    private static final String ALIAS = "idref";
    private static final String KS_PASSWORD = "ks-password";
    private static final String ALIAS_PASSWORD = "alias-password";

    @TempDir
    Path tempDir;

    private final SignatureService service = new SignatureService();

    @BeforeAll
    static void beforeAll() {
        Security.addProvider(new BouncyCastleProvider());
    }

    @Test
    void referenceToAnElementIdVerifies() throws Exception {
        for (String attribute : List.of("Id", "ID", "id")) {
            File signed = signReferencing(attribute, "<other>x</other>");
            ValidationOutcome outcome = service.validateSignatureDetailed(signed);
            assertEquals(ValidationStatus.VALID, outcome.status(), attribute + ": " + outcome.message());
        }
    }

    @Test
    void duplicateIdIsNotResolvedButReportedPlainly() throws Exception {
        File signed = signReferencing("Id", "<other>x</other>");
        String withDuplicate = Files.readString(signed.toPath())
                .replace("<other>x</other>", "<other Id=\"r1\">x</other>");
        File file = tempDir.resolve("duplicate.xml").toFile();
        Files.writeString(file.toPath(), withDuplicate);

        ValidationOutcome outcome = service.validateSignatureDetailed(file);
        assertEquals(ValidationStatus.ERROR, outcome.status());
        assertTrue(outcome.message().contains("cannot be resolved"), outcome.message());
    }

    @Test
    void danglingReferenceIsReportedPlainly() throws Exception {
        File signed = signReferencing("Id", "<other>x</other>");
        String renamed = Files.readString(signed.toPath()).replace("Id=\"r1\"", "Id=\"r2\"");
        File file = tempDir.resolve("dangling.xml").toFile();
        Files.writeString(file.toPath(), renamed);

        ValidationOutcome outcome = service.validateSignatureDetailed(file);
        assertEquals(ValidationStatus.ERROR, outcome.status());
        assertTrue(outcome.message().contains("cannot be resolved"), outcome.message());
    }

    /** Signs {@code <record ATTR="r1">} with a reference {@code #r1}, signature appended to the root. */
    private File signReferencing(String attribute, String sibling) throws Exception {
        X500NameBuilder name = new X500NameBuilder(BCStyle.INSTANCE).addRDN(BCStyle.CN, "Id Ref Test");
        File keystoreFile = service.createNewKeystoreFile(name, ALIAS, KS_PASSWORD, ALIAS_PASSWORD);
        KeyStore keyStore = KeyStore.getInstance(keystoreFile.getName().endsWith(".jks") ? "JKS" : "PKCS12");
        try (var in = new FileInputStream(keystoreFile)) {
            keyStore.load(in, KS_PASSWORD.toCharArray());
        }
        PrivateKey key = (PrivateKey) keyStore.getKey(ALIAS, ALIAS_PASSWORD.toCharArray());
        X509Certificate cert = (X509Certificate) keyStore.getCertificate(ALIAS);

        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        Document doc = dbf.newDocumentBuilder().parse(new java.io.ByteArrayInputStream(
                ("<root><record " + attribute + "=\"r1\">payload</record>" + sibling + "</root>").getBytes()));
        Element record = (Element) doc.getElementsByTagName("record").item(0);
        record.setIdAttribute(attribute, true);

        XMLSignatureFactory fac = XMLSignatureFactory.getInstance("DOM");
        Reference ref = fac.newReference("#r1", fac.newDigestMethod(DigestMethod.SHA256, null),
                List.of(fac.newTransform(CanonicalizationMethod.EXCLUSIVE, (TransformParameterSpec) null)),
                null, null);
        SignedInfo si = fac.newSignedInfo(
                fac.newCanonicalizationMethod(CanonicalizationMethod.EXCLUSIVE, (C14NMethodParameterSpec) null),
                fac.newSignatureMethod("http://www.w3.org/2001/04/xmldsig-more#rsa-sha256", null),
                List.of(ref));
        KeyInfoFactory kif = fac.getKeyInfoFactory();
        var keyInfo = kif.newKeyInfo(List.of(kif.newX509Data(List.of(cert))));
        fac.newXMLSignature(si, keyInfo).sign(new DOMSignContext(key, doc.getDocumentElement()));

        File out = tempDir.resolve("signed-" + attribute + ".xml").toFile();
        try (var fos = Files.newOutputStream(out.toPath())) {
            TransformerFactory.newInstance().newTransformer().transform(new DOMSource(doc), new StreamResult(fos));
        }
        return out;
    }
}
