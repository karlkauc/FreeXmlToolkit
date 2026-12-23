package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.Date;
import java.util.List;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.Test;

/**
 * Real PKIX trust validation of a signing certificate chain against a trust store — the net-new
 * security work behind "expert signature validation": a self-signed cert is trusted only when it is
 * present in the trust store.
 */
class SignatureTrustValidatorTest {

    static {
        if (java.security.Security.getProvider("BC") == null) {
            java.security.Security.addProvider(new BouncyCastleProvider());
        }
    }

    private static X509Certificate selfSigned() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kp = kpg.generateKeyPair();
        X500Name dn = new X500Name("CN=Test Signer, O=FXT, C=AT");
        long now = System.currentTimeMillis();
        var builder = new JcaX509v3CertificateBuilder(dn, BigInteger.valueOf(now),
                new Date(now - 86400000L), new Date(now + 86400000L), dn, kp.getPublic());
        var signer = new JcaContentSignerBuilder("SHA256withRSA").setProvider("BC").build(kp.getPrivate());
        return new JcaX509CertificateConverter().setProvider("BC").getCertificate(builder.build(signer));
    }

    private static KeyStore trustStoreWith(X509Certificate... certs) throws Exception {
        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null, null);
        for (int i = 0; i < certs.length; i++) {
            ks.setCertificateEntry("anchor" + i, certs[i]);
        }
        return ks;
    }

    @Test
    void selfSignedTrustedOnlyWhenInTrustStore() throws Exception {
        X509Certificate cert = selfSigned();

        var trusted = SignatureTrustValidator.validateChain(List.of(cert), trustStoreWith(cert), false);
        assertTrue(trusted.trusted(), trusted.message());
        assertTrue(trusted.selfSigned());

        var untrusted = SignatureTrustValidator.validateChain(List.of(cert), trustStoreWith(), false);
        assertFalse(untrusted.trusted(), "an empty trust store must not trust the self-signed cert");
        assertTrue(untrusted.selfSigned());
    }

    @Test
    void emptyChainIsAnError() throws Exception {
        var result = SignatureTrustValidator.validateChain(List.of(), trustStoreWith(), false);
        assertFalse(result.trusted());
        assertTrue(result.message().toLowerCase().contains("chain") || result.message().toLowerCase().contains("certificate"));
    }

    private static final char[] STORE = "storepass".toCharArray();
    private static final String DS = "http://www.w3.org/2000/09/xmldsig#";

    @org.junit.jupiter.api.io.TempDir
    java.nio.file.Path dir;

    private java.io.File sign(String name, String xml) throws Exception {
        var service = new org.fxt.freexmltoolkit.service.SignatureService();
        var subject = new org.bouncycastle.asn1.x500.X500NameBuilder(org.bouncycastle.asn1.x500.style.BCStyle.INSTANCE)
                .addRDN(org.bouncycastle.asn1.x500.style.BCStyle.CN, name);
        // the service writes to certs/<alias> below the working directory
        java.nio.file.Path folder = java.nio.file.Path.of("certs", name);
        java.io.File keystore = service.createNewKeystoreFile(subject, name, new String(STORE), new String(STORE));
        try {
            if (java.nio.file.FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
                for (String file : new String[] {name + "_KeyStore.jks", name + "_privateKey.pem", "summary.txt"}) {
                    assertTrue(java.nio.file.attribute.PosixFilePermissions.toString(java.nio.file.Files
                            .getPosixFilePermissions(folder.resolve(file))).equals("rw-------"), file);
                }
            }
            assertFalse(java.nio.file.Files.readString(folder.resolve("summary.txt")).contains(new String(STORE)),
                    "no password beside the key");
            java.nio.file.Path doc = java.nio.file.Files.writeString(dir.resolve(name + ".xml"), xml);
            return service.signDocument(doc.toFile(), keystore, new String(STORE), name, new String(STORE),
                    dir.resolve(name + "-signed.xml").toString());
        } finally {
            org.apache.commons.io.FileUtils.deleteDirectory(folder.toFile());
        }
    }

    private static org.w3c.dom.Document parse(java.io.File file) throws Exception {
        var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(file);
    }

    private java.io.File write(org.w3c.dom.Document doc, String name) throws Exception {
        java.nio.file.Path file = dir.resolve(name);
        try (var out = java.nio.file.Files.newOutputStream(file)) {
            javax.xml.transform.TransformerFactory.newInstance().newTransformer().transform(
                    new javax.xml.transform.dom.DOMSource(doc), new javax.xml.transform.stream.StreamResult(out));
        }
        return file.toFile();
    }

    private static X509Certificate certificateOf(java.io.File signed) throws Exception {
        String text = parse(signed).getElementsByTagNameNS(DS, "X509Certificate").item(0).getTextContent();
        return (X509Certificate) java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(
                new java.io.ByteArrayInputStream(java.util.Base64.getMimeDecoder().decode(text)));
    }

    /** The certificate of a trusted signer is public: putting it into a document must not make the document trusted. */
    @Test
    void onlyTheCertificateThatMadeTheSignatureCounts() throws Exception {
        java.io.File genuine = sign("fxt-test-trusted", "<r/>");
        X509Certificate trusted = certificateOf(genuine);
        KeyStore store = trustStoreWith(trusted);
        assertTrue(SignatureTrustValidator.validate(genuine, store, false).trusted());

        String base64 = java.util.Base64.getEncoder().encodeToString(trusted.getEncoded());
        java.io.File planted = sign("fxt-test-attacker", "<r><x xmlns:d=\"" + DS + "\"><d:X509Certificate>" + base64
                + "</d:X509Certificate></x></r>");
        assertTrue(new org.fxt.freexmltoolkit.service.SignatureService().isSignatureValid(planted));
        assertFalse(SignatureTrustValidator.validate(planted, store, false).trusted(), "a certificate in the content");

        org.w3c.dom.Document keyValueOnly = parse(planted);
        var signature = (org.w3c.dom.Element) keyValueOnly.getElementsByTagNameNS(DS, "Signature").item(0);
        var data = signature.getElementsByTagNameNS(DS, "X509Data").item(0);
        data.getParentNode().removeChild(data);
        java.io.File bare = write(keyValueOnly, "bare.xml");
        assertFalse(SignatureTrustValidator.validate(bare, store, false).trusted(), "a bare KeyValue");

        org.w3c.dom.Document second = parse(sign("fxt-test-attacker2", "<r/>"));
        var certificate = second.getElementsByTagNameNS(DS, "X509Certificate").item(0);
        var extra = second.createElementNS(DS, "X509Certificate");
        extra.setTextContent(base64);
        certificate.getParentNode().appendChild(extra);
        assertFalse(SignatureTrustValidator.validate(write(second, "second.xml"), store, false).trusted(),
                "a further certificate in the KeyInfo");
    }

    @Test
    void aTamperedDocumentIsNotTrusted() throws Exception {
        java.io.File genuine = sign("fxt-test-signer", "<r/>");
        KeyStore store = trustStoreWith(certificateOf(genuine));
        org.w3c.dom.Document doc = parse(genuine);
        doc.getDocumentElement().setAttribute("amount", "1000000");
        assertFalse(SignatureTrustValidator.validate(write(doc, "tampered.xml"), store, false).trusted());
    }

    @Test
    void anExpiredSelfSignedCertificateIsNotTrusted() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kp = kpg.generateKeyPair();
        X500Name dn = new X500Name("CN=Old Signer");
        long now = System.currentTimeMillis();
        var builder = new JcaX509v3CertificateBuilder(dn, BigInteger.ONE, new Date(now - 2 * 86400000L),
                new Date(now - 86400000L), dn, kp.getPublic());
        X509Certificate expired = new JcaX509CertificateConverter().setProvider("BC").getCertificate(
                builder.build(new JcaContentSignerBuilder("SHA256withRSA").setProvider("BC").build(kp.getPrivate())));
        assertFalse(SignatureTrustValidator.validateChain(List.of(expired), trustStoreWith(expired), false).trusted());
    }
}
