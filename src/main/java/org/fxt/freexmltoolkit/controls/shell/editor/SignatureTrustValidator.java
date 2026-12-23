package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.File;
import java.security.KeyStore;
import java.security.cert.CertPath;
import java.security.cert.CertPathValidator;
import java.security.cert.CertPathValidatorException;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.PKIXCertPathValidatorResult;
import java.security.cert.PKIXParameters;
import java.security.cert.PKIXRevocationChecker;
import java.security.cert.TrustAnchor;
import java.security.cert.X509Certificate;
import java.util.EnumSet;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.xml.parsers.DocumentBuilderFactory;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.SignatureService;
import org.w3c.dom.Document;

/**
 * Real PKIX trust validation of an XML signature's certificate chain — the security work behind
 * "expert signature validation" (chain, trust anchor, revocation, timestamp), which the basic
 * core-validity check does not perform. The signature itself is checked first; the certificate whose key
 * verified it, with its issuers from the same KeyInfo, is validated against a caller-supplied trust store; a self-signed certificate is trusted only when
 * it is itself present in the trust store. Revocation (OCSP/CRL) is opt-in and soft-fails; timestamp
 * presence is detected (full RFC&nbsp;3161/XAdES token validation is out of scope).
 */
public final class SignatureTrustValidator {

    private SignatureTrustValidator() {
    }

    /** Outcome of a trust validation. */
    public record TrustResult(boolean trusted, boolean selfSigned, String anchor,
                              String revocation, String timestamp, String message) {

        static TrustResult error(String message) {
            return new TrustResult(false, false, "—", I18n.t("SignatureTrustValidator.not-checked"), I18n.t("SignatureTrustValidator.none"), message);
        }

        /** @return a multi-line human-readable report. */
        public String report() {
            return I18n.t("SignatureTrustValidator.report", trusted ? I18n.t("SignatureTrustValidator.trusted") : I18n.t("SignatureTrustValidator.not-trusted"),
                    selfSigned ? I18n.t("SignatureTrustValidator.chain-self-signed") : I18n.t("SignatureTrustValidator.chain-validated"),
                    anchor, revocation, timestamp, message);
        }
    }

    /**
     * Validates a signed XML file's certificate chain against {@code trustStore}.
     *
     * @param checkRevocation enable best-effort OCSP/CRL revocation checking (soft-fail)
     */
    public static TrustResult validate(File signedFile, KeyStore trustStore, boolean checkRevocation) {
        if (signedFile == null || !signedFile.isFile()) {
            return TrustResult.error(I18n.t("SignatureTrustValidator.file-not-found", signedFile));
        }
        try {
            // The certificate counts only if its key made this signature: anyone can embed a trusted one.
            SignatureService.ValidationOutcome signature = new SignatureService().validateSignatureDetailed(signedFile);
            if (!signature.isValid()) {
                return TrustResult.error(I18n.t("SignatureTrustValidator.signature-not-valid", signature.message()));
            }
            TrustResult base = validateChain(signature.signerChain(), trustStore, checkRevocation);
            String timestamp = detectTimestamp(parse(signedFile));
            return new TrustResult(base.trusted(), base.selfSigned(), base.anchor(),
                    base.revocation(), timestamp, base.message() + " " + signature.message());
        } catch (Exception e) {
            return TrustResult.error(e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    /** Core PKIX validation of an explicit certificate chain (end-entity first) against a trust store. */
    public static TrustResult validateChain(List<X509Certificate> chain, KeyStore trustStore,
            boolean checkRevocation) {
        if (chain == null || chain.isEmpty()) {
            return TrustResult.error(I18n.t("SignatureTrustValidator.no-certificate-chain-found-in"));
        }
        try {
            X509Certificate leaf = chain.get(0);
            boolean selfSigned = chain.size() == 1
                    && leaf.getSubjectX500Principal().equals(leaf.getIssuerX500Principal());
            Set<TrustAnchor> anchors = anchors(trustStore);
            if (anchors.isEmpty()) {
                return new TrustResult(false, selfSigned, I18n.t("SignatureTrustValidator.no-anchors"),
                        I18n.t("SignatureTrustValidator.not-checked"), I18n.t("SignatureTrustValidator.none"), I18n.t("SignatureTrustValidator.empty-store"));
            }

            // A self-signed certificate is its own trust anchor: it is trusted iff it is in the store.
            if (selfSigned) {
                leaf.checkValidity(); // PKIX is not run here, so an expired certificate must be refused explicitly
                boolean inStore = anchors.stream()
                        .anyMatch(a -> leaf.equals(a.getTrustedCert()));
                return new TrustResult(inStore, true,
                        inStore ? leaf.getSubjectX500Principal().getName() : I18n.t("SignatureTrustValidator.self-signed-untrusted"),
                        I18n.t("SignatureTrustValidator.not-applicable"), I18n.t("SignatureTrustValidator.none"),
                        inStore ? I18n.t("SignatureTrustValidator.self-signed-in-store")
                                : I18n.t("SignatureTrustValidator.self-signed-not-in-store"));
            }

            CertPath path = CertificateFactory.getInstance("X.509").generateCertPath(chain);
            String revocation = I18n.t("SignatureTrustValidator.not-checked");
            PKIXCertPathValidatorResult result;
            if (checkRevocation) {
                try {
                    result = validatePath(path, anchors, EnumSet.of(PKIXRevocationChecker.Option.PREFER_CRLS));
                    revocation = I18n.t("SignatureTrustValidator.checked");
                } catch (CertPathValidatorException e) {
                    // revoked (or untrusted) fails again; only an unreachable CRL/OCSP service passes, and is reported
                    result = validatePath(path, anchors, EnumSet.of(PKIXRevocationChecker.Option.SOFT_FAIL,
                            PKIXRevocationChecker.Option.PREFER_CRLS));
                    revocation = I18n.t("SignatureTrustValidator.revocation-unknown");
                }
            } else {
                result = validatePath(path, anchors, null);
            }
            X509Certificate anchorCert = result.getTrustAnchor().getTrustedCert();
            String anchorName = anchorCert != null ? anchorCert.getSubjectX500Principal().getName() : I18n.t("SignatureTrustValidator.anchor");
            return new TrustResult(true, false, anchorName, revocation, I18n.t("SignatureTrustValidator.none"),
                    I18n.t("SignatureTrustValidator.chain-trusted"));
        } catch (java.security.cert.CertificateExpiredException | java.security.cert.CertificateNotYetValidException e) {
            return new TrustResult(false, true, I18n.t("SignatureTrustValidator.untrusted"),
                    I18n.t("SignatureTrustValidator.not-applicable"), I18n.t("SignatureTrustValidator.none"),
                    I18n.t("SignatureTrustValidator.untrusted-chain", e.getMessage()));
        } catch (CertPathValidatorException e) {
            boolean selfSigned = chain.size() == 1;
            return new TrustResult(false, selfSigned, I18n.t("SignatureTrustValidator.untrusted"),
                    checkRevocation ? I18n.t("SignatureTrustValidator.checked") : I18n.t("SignatureTrustValidator.not-checked"), I18n.t("SignatureTrustValidator.none"),
                    I18n.t("SignatureTrustValidator.untrusted-chain", e.getMessage()));
        } catch (Exception e) {
            return TrustResult.error(e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    private static Set<TrustAnchor> anchors(KeyStore trustStore) throws Exception {
        Set<TrustAnchor> anchors = new HashSet<>();
        if (trustStore == null) {
            return anchors;
        }
        Enumeration<String> aliases = trustStore.aliases();
        while (aliases.hasMoreElements()) {
            Certificate cert = trustStore.getCertificate(aliases.nextElement());
            if (cert instanceof X509Certificate x509) {
                anchors.add(new TrustAnchor(x509, null));
            }
        }
        return anchors;
    }

    /** @param revocation options of the revocation check, or {@code null} for none */
    private static PKIXCertPathValidatorResult validatePath(CertPath path, Set<TrustAnchor> anchors,
            Set<PKIXRevocationChecker.Option> revocation) throws Exception {
        PKIXParameters params = new PKIXParameters(anchors);
        CertPathValidator validator = CertPathValidator.getInstance("PKIX");
        params.setRevocationEnabled(revocation != null);
        if (revocation != null) {
            PKIXRevocationChecker checker = (PKIXRevocationChecker) validator.getRevocationChecker();
            checker.setOptions(revocation);
            params.addCertPathChecker(checker);
        }
        return (PKIXCertPathValidatorResult) validator.validate(path, params);
    }

    /** Detects an XAdES signature timestamp token (presence only — full validation is out of scope). */
    private static String detectTimestamp(Document doc) {
        if (doc.getElementsByTagNameNS("*", "SignatureTimeStamp").getLength() > 0
                || doc.getElementsByTagNameNS("*", "EncapsulatedTimeStamp").getLength() > 0) {
            return I18n.t("SignatureTrustValidator.timestamp-present");
        }
        return I18n.t("SignatureTrustValidator.none");
    }

    private static Document parse(File file) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setExpandEntityReferences(false);
        return factory.newDocumentBuilder().parse(file);
    }
}
