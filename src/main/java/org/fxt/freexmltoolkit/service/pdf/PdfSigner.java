package org.fxt.freexmltoolkit.service.pdf;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Hashtable;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.SignatureOptions;
import org.bouncycastle.asn1.ASN1EncodableVector;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.DERSet;
import org.bouncycastle.asn1.cms.Attribute;
import org.bouncycastle.asn1.cms.AttributeTable;
import org.bouncycastle.asn1.cms.CMSAttributes;
import org.bouncycastle.asn1.ess.ESSCertIDv2;
import org.bouncycastle.asn1.ess.SigningCertificateV2;
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.IssuerSerial;
import org.bouncycastle.cert.jcajce.JcaCertStore;
import org.bouncycastle.cms.CMSAttributeTableGenerator;
import org.bouncycastle.cms.CMSException;
import org.bouncycastle.cms.CMSProcessableByteArray;
import org.bouncycastle.cms.CMSSignedData;
import org.bouncycastle.cms.CMSSignedDataGenerator;
import org.bouncycastle.cms.SignerInfoGeneratorBuilder;
import org.bouncycastle.cms.SignerInformation;
import org.bouncycastle.cms.SignerInformationStore;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder;
import org.bouncycastle.tsp.TimeStampToken;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.util.Sha256;

/**
 * Signs a PDF with a certificate as PAdES (ETSI EN 319 142): baseline B-B, with a time-stamp authority B-T. The
 * signature is invisible and added as an incremental update, so a PDF/A document stays PDF/A; any later change of the
 * signed bytes shows as a broken signature in every PDF reader.
 * <p>
 * The CMS signature (SubFilter {@code ETSI.CAdES.detached}) carries the ESS signing-certificate-v2 attribute and no
 * signing-time attribute (PAdES: the claimed time is the signature dictionary's {@code /M}); with a TSA, the signature
 * value is time-stamped (unsigned attribute signature-time-stamp).
 */
public final class PdfSigner {

    /**
     * A private key with its certificate chain.
     *
     * @param key   the signing key
     * @param chain the signer's certificate first, then its issuers
     */
    public record SigningKey(PrivateKey key, List<X509Certificate> chain) {
        public SigningKey {
            if (chain == null || chain.isEmpty()) {
                throw new IllegalArgumentException(I18n.t("PdfSigner.no-certificate"));
            }
            chain = List.copyOf(chain);
        }

        public X509Certificate certificate() {
            return chain.get(0);
        }

        /**
         * Reads a key from a PKCS#12 ({@code .p12}/{@code .pfx}) or JKS keystore.
         *
         * @param alias       the entry, or {@code null} for the only (first) key entry
         * @param keyPassword the key's password, or {@code null} for the keystore's
         * @throws GeneralSecurityException for a wrong password or an entry without a private key
         */
        public static SigningKey fromKeystore(Path keystore, char[] storePassword, String alias, char[] keyPassword)
                throws IOException, GeneralSecurityException {
            KeyStore store = load(keystore, storePassword);
            String entry = alias;
            if (entry == null || entry.isBlank()) {
                entry = keyAliases(store).stream().findFirst()
                        .orElseThrow(() -> new GeneralSecurityException(I18n.t("PdfSigner.no-key")));
            }
            if (!store.isKeyEntry(entry)) {
                throw new GeneralSecurityException(I18n.t("PdfSigner.entry-no-key", entry));
            }
            PrivateKey key = (PrivateKey) store.getKey(entry, keyPassword != null ? keyPassword : storePassword);
            Certificate[] certificates = store.getCertificateChain(entry);
            if (key == null || certificates == null || certificates.length == 0) {
                throw new GeneralSecurityException(I18n.t("PdfSigner.entry-no-chain", entry));
            }
            List<X509Certificate> chain = new ArrayList<>();
            for (Certificate c : certificates) {
                chain.add((X509Certificate) c);
            }
            return new SigningKey(key, chain);
        }

        /** @return the aliases of the key entries (for a choice in the UI) */
        public static List<String> aliases(Path keystore, char[] storePassword)
                throws IOException, GeneralSecurityException {
            return keyAliases(load(keystore, storePassword));
        }

        private static List<String> keyAliases(KeyStore store) throws GeneralSecurityException {
            List<String> aliases = new ArrayList<>();
            for (String a : Collections.list(store.aliases())) {
                if (store.isKeyEntry(a)) {
                    aliases.add(a);
                }
            }
            return aliases;
        }

        private static KeyStore load(Path keystore, char[] password) throws IOException, GeneralSecurityException {
            String name = keystore.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
            KeyStore store = KeyStore.getInstance(name.endsWith(".jks") ? "JKS" : "PKCS12");
            try (InputStream in = Files.newInputStream(keystore)) {
                store.load(in, password);
            }
            return store;
        }
    }

    /**
     * What the signature says about itself.
     *
     * @param reason   e.g. "Prüfbericht freigegeben", or {@code null}
     * @param location e.g. "Wien", or {@code null}
     * @param time     the claimed signing time ({@code /M})
     */
    public record SignatureInfo(String reason, String location, Calendar time) {
    }

    private PdfSigner() {
    }

    /**
     * Signs {@code source} and writes the signed document to {@code target} (an incremental update of the source).
     *
     * @param tsa the time-stamp authority, or {@code null} for a signature without time-stamp
     */
    public static void sign(byte[] source, OutputStream target, SigningKey key, SignatureInfo info, TsaClient tsa)
            throws IOException {
        try (PDDocument document = Loader.loadPDF(source)) {
            PDSignature signature = new PDSignature();
            signature.setFilter(PDSignature.FILTER_ADOBE_PPKLITE);
            signature.setSubFilter(PDSignature.SUBFILTER_ETSI_CADES_DETACHED);
            signature.setName(commonName(key.certificate()));
            if (info.reason() != null && !info.reason().isBlank()) {
                signature.setReason(info.reason());
            }
            if (info.location() != null && !info.location().isBlank()) {
                signature.setLocation(info.location());
            }
            signature.setSignDate(info.time());
            try (SignatureOptions options = new SignatureOptions()) {
                // room for the certificate chain and, with a TSA, the time-stamp token with the TSA's chain
                options.setPreferredSignatureSize(tsa == null ? 0x4000 : 0x8000);
                document.addSignature(signature, content -> cms(content.readAllBytes(), key, tsa), options);
                document.saveIncremental(target);
            }
        }
    }

    /** The CMS signature (detached) over the signed byte ranges. */
    static byte[] cms(byte[] signedBytes, SigningKey key, TsaClient tsa) throws IOException {
        try {
            String algorithm = key.key().getAlgorithm().equals("EC") ? "SHA256withECDSA" : "SHA256withRSA";
            ContentSigner signer = new JcaContentSignerBuilder(algorithm).build(key.key());
            X509Certificate certificate = key.certificate();
            SigningCertificateV2 signingCertificate = new SigningCertificateV2(new ESSCertIDv2(
                    Sha256.digest(certificate.getEncoded()),
                    new IssuerSerial(new GeneralNames(new GeneralName(X500Name.getInstance(
                            certificate.getIssuerX500Principal().getEncoded()))), certificate.getSerialNumber())));
            CMSAttributeTableGenerator signedAttributes = parameters -> {
                Hashtable<ASN1ObjectIdentifier, Attribute> table = new Hashtable<>();
                table.put(CMSAttributes.contentType, new Attribute(CMSAttributes.contentType,
                        new DERSet((ASN1ObjectIdentifier) parameters.get(CMSAttributeTableGenerator.CONTENT_TYPE))));
                table.put(CMSAttributes.messageDigest, new Attribute(CMSAttributes.messageDigest,
                        new DERSet(new org.bouncycastle.asn1.DEROctetString(
                                (byte[]) parameters.get(CMSAttributeTableGenerator.DIGEST)))));
                table.put(PKCSObjectIdentifiers.id_aa_signingCertificateV2, new Attribute(
                        PKCSObjectIdentifiers.id_aa_signingCertificateV2, new DERSet(signingCertificate)));
                return new AttributeTable(table);
            };
            CMSSignedDataGenerator generator = new CMSSignedDataGenerator();
            generator.addSignerInfoGenerator(new SignerInfoGeneratorBuilder(
                    new JcaDigestCalculatorProviderBuilder().build())
                    .setSignedAttributeGenerator(signedAttributes)
                    .build(signer, new org.bouncycastle.cert.jcajce.JcaX509CertificateHolder(certificate)));
            generator.addCertificates(new JcaCertStore(key.chain()));
            CMSSignedData signed = generator.generate(new CMSProcessableByteArray(signedBytes), false);
            if (tsa != null) {
                signed = withTimeStamp(signed, tsa);
            }
            return signed.getEncoded();
        } catch (GeneralSecurityException | OperatorCreationException | CMSException e) {
            throw new IOException(I18n.t("PdfSigner.failed", String.valueOf(e.getMessage())), e);
        }
    }

    /** Adds the TSA's token over the signature value as the unsigned attribute signature-time-stamp. */
    private static CMSSignedData withTimeStamp(CMSSignedData signed, TsaClient tsa) throws IOException {
        List<SignerInformation> signers = new ArrayList<>();
        for (SignerInformation signer : signed.getSignerInfos().getSigners()) {
            TimeStampToken token = tsa.stamp(signer.getSignature());
            ASN1EncodableVector vector = new ASN1EncodableVector();
            vector.add(new Attribute(PKCSObjectIdentifiers.id_aa_signatureTimeStampToken,
                    new DERSet(token.toCMSSignedData().toASN1Structure())));
            signers.add(SignerInformation.replaceUnsignedAttributes(signer, new AttributeTable(vector)));
        }
        return CMSSignedData.replaceSigners(signed, new SignerInformationStore(signers));
    }

    private static String commonName(X509Certificate certificate) {
        String dn = certificate.getSubjectX500Principal().getName();
        for (String part : dn.split(",")) {
            String p = part.strip();
            if (p.regionMatches(true, 0, "CN=", 0, 3)) {
                return p.substring(3);
            }
        }
        return dn;
    }
}
