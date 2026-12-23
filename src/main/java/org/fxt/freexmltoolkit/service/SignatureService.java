/*
 * FreeXMLToolkit - Universal Toolkit for XML
 * Copyright (c) Karl Kauc 2024.
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 *
 */

package org.fxt.freexmltoolkit.service;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.InvalidAlgorithmParameterException;
import java.security.Key;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.NoSuchProviderException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Security;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import javax.xml.crypto.AlgorithmMethod;
import javax.xml.crypto.KeySelector;
import javax.xml.crypto.KeySelectorException;
import javax.xml.crypto.KeySelectorResult;
import javax.xml.crypto.MarshalException;
import javax.xml.crypto.XMLCryptoContext;
import javax.xml.crypto.dsig.CanonicalizationMethod;
import javax.xml.crypto.dsig.DigestMethod;
import javax.xml.crypto.dsig.Reference;
import javax.xml.crypto.dsig.SignatureMethod;
import javax.xml.crypto.dsig.SignedInfo;
import javax.xml.crypto.dsig.Transform;
import javax.xml.crypto.dsig.XMLObject;
import javax.xml.crypto.dsig.XMLSignature;
import javax.xml.crypto.dsig.XMLSignatureException;
import javax.xml.crypto.dsig.XMLSignatureFactory;
import javax.xml.crypto.dsig.dom.DOMSignContext;
import javax.xml.crypto.dsig.dom.DOMValidateContext;
import javax.xml.crypto.dsig.keyinfo.KeyInfo;
import javax.xml.crypto.dsig.keyinfo.KeyInfoFactory;
import javax.xml.crypto.dsig.keyinfo.KeyValue;
import javax.xml.crypto.dsig.keyinfo.X509Data;
import javax.xml.crypto.dsig.spec.C14NMethodParameterSpec;
import javax.xml.crypto.dsig.spec.TransformParameterSpec;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.X500NameBuilder;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.openssl.jcajce.JcaPEMWriter;
import org.bouncycastle.openssl.jcajce.JcePEMEncryptorBuilder;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.fxt.freexmltoolkit.util.SecureXmlFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * Service class for handling XML document signatures.
 * This class provides methods to sign, validate, and create keystores for XML signatures.
 */
public class SignatureService {

    private static final Logger logger = LogManager.getLogger(SignatureService.class);

    // --- CRYPTOGRAPHIC CONSTANTS ---

    /** The key size for RSA key generation (2048 bits). */
    public static final int KEY_SIZE = 2048;

    /** The algorithm used for key generation (RSA). */
    public static final String KEY_ALGORITHM = "RSA";

    /** The keystore type (JKS - Java KeyStore). */
    public static final String KEYSTORE_TYPE = "JKS";

    /** The security provider identifier (BC - BouncyCastle). */
    public static final String SECURITY_PROVIDER = "BC";

    // Certificate and XML signature algorithms

    /** The signature algorithm for BouncyCastle (SHA256withRSA). */
    public static final String SIGNATURE_ALGORITHM_BC = "SHA256withRSA";

    /** The XML signature method (RSA-SHA256, JSR 105 compliant). */
    public static final String SIGNATURE_METHOD_XML = SignatureMethod.RSA_SHA256;

    /** The XML digest method (SHA-256, JSR 105 compliant). */
    public static final String DIGEST_METHOD_XML = DigestMethod.SHA256;

    // Encryption algorithm for PEM-encoded private keys

    /** The encryption algorithm for private key PEM files (AES-256-CFB). */
    public static final String PEM_ENCRYPT_ALGORITHM = "AES-256-CFB";

    /** Key types for new certificates: RSA with a size, or EC on a named curve. */
    public enum KeyType {
        RSA_2048("RSA", 2048, null, "RSA 2048"), RSA_3072("RSA", 3072, null, "RSA 3072"),
        RSA_4096("RSA", 4096, null, "RSA 4096"),
        EC_P256("EC", 0, "secp256r1", "EC P-256"), EC_P384("EC", 0, "secp384r1", "EC P-384"),
        EC_P521("EC", 0, "secp521r1", "EC P-521");

        private final String algorithm;
        private final int size;
        private final String curve;
        private final String label;

        KeyType(String algorithm, int size, String curve, String label) {
            this.algorithm = algorithm;
            this.size = size;
            this.curve = curve;
            this.label = label;
        }

        public boolean isEc() {
            return curve != null;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** Signature methods (XML-DSig URIs) by short name; SHA-1 ones are not offered. */
    public static final java.util.Map<String, String> SIGNATURE_METHODS = java.util.Map.ofEntries(
            java.util.Map.entry("rsa-sha256", SignatureMethod.RSA_SHA256),
            java.util.Map.entry("rsa-sha384", SignatureMethod.RSA_SHA384),
            java.util.Map.entry("rsa-sha512", SignatureMethod.RSA_SHA512),
            java.util.Map.entry("rsa-pss-sha256", SignatureMethod.SHA256_RSA_MGF1),
            java.util.Map.entry("rsa-pss-sha384", SignatureMethod.SHA384_RSA_MGF1),
            java.util.Map.entry("rsa-pss-sha512", SignatureMethod.SHA512_RSA_MGF1),
            java.util.Map.entry("ecdsa-sha256", SignatureMethod.ECDSA_SHA256),
            java.util.Map.entry("ecdsa-sha384", SignatureMethod.ECDSA_SHA384),
            java.util.Map.entry("ecdsa-sha512", SignatureMethod.ECDSA_SHA512));

    /** Digest methods by short name. */
    public static final java.util.Map<String, String> DIGEST_METHODS = java.util.Map.of(
            "sha256", DigestMethod.SHA256, "sha384", DigestMethod.SHA384, "sha512", DigestMethod.SHA512);

    /** Canonicalization methods by short name. */
    public static final java.util.Map<String, String> C14N_METHODS = java.util.Map.of(
            "exclusive", CanonicalizationMethod.EXCLUSIVE,
            "exclusive-comments", CanonicalizationMethod.EXCLUSIVE_WITH_COMMENTS,
            "inclusive", CanonicalizationMethod.INCLUSIVE,
            "inclusive-comments", CanonicalizationMethod.INCLUSIVE_WITH_COMMENTS,
            "inclusive-11", "http://www.w3.org/2006/12/xml-c14n11");

    /**
     * Algorithms of a signature; {@code null} parts take the defaults (signature method by key
     * type: RSA-SHA256 or ECDSA-SHA256; SHA-256; exclusive canonicalization).
     */
    public record SigningOptions(String signatureMethod, String digestMethod, String c14nMethod) {
        public static final SigningOptions DEFAULT = new SigningOptions(null, null, null);
    }

    /** @return the default signature method for a private key */
    public static String defaultSignatureMethod(PrivateKey key) {
        return "EC".equalsIgnoreCase(key.getAlgorithm()) ? SignatureMethod.ECDSA_SHA256 : SIGNATURE_METHOD_XML;
    }

    private final DocumentBuilderFactory dbf;

    /**
     * Creates a new SignatureService instance.
     * Registers the BouncyCastle security provider if not already present and initializes
     * a secure DocumentBuilderFactory configured to prevent XXE attacks.
     */
    public SignatureService() {
        // Add BouncyCastle provider if not already registered
        if (Security.getProvider(SECURITY_PROVIDER) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
        // Use SecureXmlFactory to prevent XXE attacks
        dbf = SecureXmlFactory.createSecureDocumentBuilderFactory(true);
    }

    /**
     * Signs an XML document using a private key from a keystore.
     *
     * @param documentToSign   the XML document to sign
     * @param keystore         the keystore file containing the private key
     * @param keystorePassword the password for the keystore
     * @param alias            the alias of the key in the keystore
     * @param aliasPassword    the password for the alias
     * @param outputFileName   the name of the output file to save the signed document
     * @return the signed XML document as a File
     * @throws SignatureServiceException if signing fails due to configuration or crypto errors.
     */
    public File signDocument(File documentToSign, File keystore, String keystorePassword, String alias, String aliasPassword, String outputFileName) {
        return signDocument(documentToSign, keystore, keystorePassword, alias, aliasPassword,
                outputFileName, SignatureType.ENVELOPED);
    }

    /** The XML-DSig signature structure. */
    public enum SignatureType {
        /** The signature is inserted INTO the signed document (reference URI {@code ""}). */
        ENVELOPED,
        /** The signed content is wrapped INSIDE the signature's {@code ds:Object}. */
        ENVELOPING,
        /** A standalone signature document referencing the signed file by relative URI. */
        DETACHED
    }

    /**
     * Signs an XML document using a private key from a keystore, with the given
     * signature structure.
     *
     * @param documentToSign   the XML document to sign
     * @param keystore         the keystore file containing the private key
     * @param keystorePassword the password for the keystore
     * @param alias            the alias of the key in the keystore
     * @param aliasPassword    the password for the alias
     * @param outputFileName   the name of the output file to save the signed document
     * @param type             the signature structure (enveloped/enveloping/detached)
     * @return the signed XML document as a File
     * @throws SignatureServiceException if signing fails due to configuration or crypto errors.
     */
    public File signDocument(File documentToSign, File keystore, String keystorePassword, String alias,
                             String aliasPassword, String outputFileName, SignatureType type) {
        return signDocument(documentToSign, keystore, keystorePassword, alias, aliasPassword, outputFileName, type,
                SigningOptions.DEFAULT);
    }

    /** As {@link #signDocument(File, File, String, String, String, String, SignatureType)} with chosen algorithms. */
    public File signDocument(File documentToSign, File keystore, String keystorePassword, String alias,
                             String aliasPassword, String outputFileName, SignatureType type, SigningOptions options) {
        SigningOptions chosen = options != null ? options : SigningOptions.DEFAULT;
        try {
            DocumentBuilder db = dbf.newDocumentBuilder();

            KeyStore ks = org.fxt.freexmltoolkit.service.crypto.KeyMaterial.loadKeystore(keystore.toPath(),
                    keystorePassword.toCharArray());

            PrivateKey privateKey = (PrivateKey) ks.getKey(alias, aliasPassword.toCharArray());
            X509Certificate cert = (X509Certificate) ks.getCertificate(alias);
            if (privateKey == null || cert == null) {
                throw new KeyStoreException("Key or certificate for alias '" + alias + "' not found in keystore.");
            }

            XMLSignatureFactory fac = XMLSignatureFactory.getInstance("DOM");
            String signatureMethod = chosen.signatureMethod() != null ? chosen.signatureMethod()
                    : defaultSignatureMethod(privateKey);
            String digestMethod = chosen.digestMethod() != null ? chosen.digestMethod() : DIGEST_METHOD_XML;
            String c14n = chosen.c14nMethod() != null ? chosen.c14nMethod() : CanonicalizationMethod.EXCLUSIVE;
            KeyInfoFactory kif = fac.getKeyInfoFactory();
            KeyValue kv = kif.newKeyValue(cert.getPublicKey());
            X509Data x509Data = kif.newX509Data(Collections.singletonList(cert));
            KeyInfo ki = kif.newKeyInfo(List.of(kv, x509Data));

            Document outputDoc;
            switch (type) {
                case ENVELOPING -> {
                    // The signed content moves into a ds:Object INSIDE the signature,
                    // which becomes the root of a new document.
                    Document source = db.parse(documentToSign);
                    Document sigDoc = db.newDocument();
                    Node content = sigDoc.importNode(source.getDocumentElement(), true);
                    // Namespace fixup: a no-namespace root carries no xmlns attribute, but it
                    // will sit under the signature's default xmldsig namespace. Santuario's
                    // c14n renders namespace declarations from ATTRIBUTES, while the
                    // serializer renders them from node namespaces - without an explicit
                    // xmlns="" the sign-time digest and the re-parsed file would disagree.
                    if (content instanceof org.w3c.dom.Element contentElement
                            && contentElement.getNamespaceURI() == null) {
                        contentElement.setAttributeNS("http://www.w3.org/2000/xmlns/", "xmlns", "");
                    }
                    XMLObject object = fac.newXMLObject(
                            List.of(new javax.xml.crypto.dom.DOMStructure(content)),
                            "signed-content", null, null);
                    // No transform: the node-set is digested with the default (inclusive)
                    // canonicalization - the form of the reference JSR-105 enveloping
                    // example, which round-trips serialization reliably.
                    Reference ref = fac.newReference("#signed-content",
                            fac.newDigestMethod(digestMethod, null));
                    XMLSignature signature = fac.newXMLSignature(signedInfo(fac, ref, signatureMethod, c14n), ki,
                            List.of(object), null, null);
                    signature.sign(new DOMSignContext(privateKey, sigDoc));
                    outputDoc = sigDoc;
                }
                case DETACHED -> {
                    // A standalone signature document; the reference is the signed file's
                    // (URI-encoded) name, resolved against the file's directory.
                    String relativeUri = documentToSign.getParentFile().toURI()
                            .relativize(documentToSign.toURI()).toString();
                    Reference ref = fac.newReference(relativeUri,
                            fac.newDigestMethod(digestMethod, null), null, null, null);
                    Document sigDoc = db.newDocument();
                    DOMSignContext dsc = new DOMSignContext(privateKey, sigDoc);
                    dsc.setBaseURI(documentToSign.getParentFile().toURI().toString());
                    XMLSignature signature = fac.newXMLSignature(signedInfo(fac, ref, signatureMethod, c14n), ki);
                    signature.sign(dsc);
                    outputDoc = sigDoc;
                }
                default -> {
                    Document doc = db.parse(documentToSign);
                    Reference ref = fac.newReference("", fac.newDigestMethod(digestMethod, null),
                            Collections.singletonList(fac.newTransform(Transform.ENVELOPED,
                                    (TransformParameterSpec) null)), null, null);
                    XMLSignature signature = fac.newXMLSignature(signedInfo(fac, ref, signatureMethod, c14n), ki);
                    signature.sign(new DOMSignContext(privateKey, doc.getDocumentElement()));
                    outputDoc = doc;
                }
            }

            File outputFile = new File(outputFileName);
            try (FileOutputStream fos = new FileOutputStream(outputFile)) {
                TransformerFactory tf = org.fxt.freexmltoolkit.util.SecureXmlFactory.createSecureTransformerFactory();
                Transformer trans = tf.newTransformer();
                trans.transform(new DOMSource(outputDoc), new StreamResult(fos));
            }

            logger.info("Document successfully signed ({}) and saved to '{}'", type, outputFile.getAbsolutePath());
            return outputFile;

        } catch (ParserConfigurationException | SAXException | IOException | java.security.GeneralSecurityException
                 | MarshalException | XMLSignatureException | TransformerException e) {
            logger.error("Failed to sign the document.", e);
            throw new SignatureServiceException("Failed to sign the document: " + e.getMessage(), e);
        }
    }

    private SignedInfo signedInfo(XMLSignatureFactory fac, Reference ref, String signatureMethod, String c14n)
            throws NoSuchAlgorithmException, InvalidAlgorithmParameterException {
        return fac.newSignedInfo(
                fac.newCanonicalizationMethod(c14n, (C14NMethodParameterSpec) null),
                fac.newSignatureMethod(signatureMethod, null),
                Collections.singletonList(ref));
    }

    /**
     * What a valid signature does not vouch for: content outside its references (a signed element can be moved into
     * a forged document) and further signatures, which are not checked. Empty when the whole document is signed.
     */
    private static String limitsOf(XMLSignature signature, Document doc, int signatures) {
        StringBuilder limits = new StringBuilder();
        Element root = doc.getDocumentElement();
        boolean signatureIsTheDocument = XMLSignature.XMLNS.equals(root.getNamespaceURI())
                && "Signature".equals(root.getLocalName());
        java.util.List<String> parts = new java.util.ArrayList<>();
        boolean whole = false;
        for (Object entry : signature.getSignedInfo().getReferences()) {
            Reference reference = (Reference) entry;
            String uri = reference.getURI() == null ? "" : reference.getURI();
            boolean rootReferenced = uri.isEmpty() || uri.equals("#xpointer(/)")
                    || uri.startsWith("#") && isIdOf(root, uri.substring(1));
            boolean unfiltered = reference.getTransforms().stream().map(Transform::getAlgorithm)
                    .allMatch(a -> a.equals(Transform.ENVELOPED) || a.contains("c14n"));
            whole |= rootReferenced && unfiltered;
            parts.add(uri.isEmpty() ? "a filtered part of the document" : uri);
        }
        if (!whole && !signatureIsTheDocument) {
            limits.append(" It does not cover the whole document, only: ").append(String.join(", ", parts)).append('.');
        }
        if (signatures > 1) {
            limits.append(" The document has ").append(signatures).append(" signatures; only the first was checked.");
        }
        return limits.toString();
    }

    private static boolean isIdOf(Element element, String id) {
        return java.util.stream.Stream.of("Id", "ID", "id").anyMatch(name -> id.equals(element.getAttribute(name)));
    }

    /** How a signature validation ended — the UI maps each status to a speaking message. */
    public enum ValidationStatus {
        /** The signature cryptographically matches the document. */
        VALID,
        /** The signature or a reference digest does not match (content was altered). */
        INVALID,
        /** The document contains no {@code ds:Signature} element at all. */
        NO_SIGNATURE,
        /** The signature's KeyInfo carries no usable validation key (see message for why). */
        UNSUPPORTED_KEY_INFO,
        /** The signature uses a forbidden weak algorithm (SHA-1). */
        WEAK_ALGORITHM,
        /** Validation could not be performed (parse error, I/O, security policy …). */
        ERROR
    }

    /**
     * The result of {@link #validateSignatureDetailed(File)}: a status plus a
     * plain-language message describing what happened (suitable for the UI) and
     * the underlying cause for technical details, if any. {@code signerChain} is only set for a valid signature:
     * the certificate whose key verified it, followed by its issuers from the same KeyInfo; empty when the
     * signature was verified with a bare KeyValue. A trust decision must use this chain, never certificates
     * looked up in the document (anyone can put a trusted one there).
     */
    public record ValidationOutcome(ValidationStatus status, String message, Throwable cause,
                                    java.util.List<X509Certificate> signerChain) {

        /** An outcome without a signer certificate. */
        public ValidationOutcome(ValidationStatus status, String message, Throwable cause) {
            this(status, message, cause, java.util.List.of());
        }

        /** True only for {@link ValidationStatus#VALID}. */
        public boolean isValid() {
            return status == ValidationStatus.VALID;
        }
    }

    /**
     * Validates the signature of a signed XML document.
     *
     * @param signedFile the signed XML document
     * @return true if the signature is valid, false otherwise
     * @throws SignatureServiceException if validation fails due to configuration or crypto errors.
     */
    public boolean isSignatureValid(File signedFile) {
        ValidationOutcome outcome = validateSignatureDetailed(signedFile);
        return switch (outcome.status()) {
            case VALID -> true;
            case INVALID, NO_SIGNATURE -> false;
            case WEAK_ALGORITHM, UNSUPPORTED_KEY_INFO, ERROR ->
                    throw new SignatureServiceException(outcome.message(), outcome.cause());
        };
    }

    /**
     * Validates the signature of a signed XML document and reports the outcome as
     * a {@link ValidationOutcome} instead of a bare boolean/exception, so callers
     * (the Signature panel) can tell the user precisely what happened — no
     * signature at all, tampered content, an unusable KeyInfo, a forbidden weak
     * algorithm — and what to do about it.
     *
     * @param signedFile the signed XML document
     * @return the detailed outcome (never null)
     */
    public ValidationOutcome validateSignatureDetailed(File signedFile) {
        try {
            DocumentBuilder db = dbf.newDocumentBuilder();
            Document doc = db.parse(signedFile);

            NodeList signatureNodeList = doc.getElementsByTagNameNS(XMLSignature.XMLNS, "Signature");
            if (signatureNodeList.getLength() == 0) {
                logger.warn("Cannot find Signature element in the document '{}'", signedFile.getName());
                return new ValidationOutcome(ValidationStatus.NO_SIGNATURE,
                        "The document contains no <Signature> element.", null);
            }
            Node signatureNode = signatureNodeList.item(0);

            // Strict check for weak algorithms.
            // If a weak algorithm is detected, validation is immediately aborted.
            String weakAlgorithm = weakAlgorithmUsed(signatureNode);
            if (weakAlgorithm != null) {
                return new ValidationOutcome(ValidationStatus.WEAK_ALGORITHM,
                        "Weak algorithm detected (" + weakAlgorithm + "). Validation aborted for security reasons.",
                        new SecurityException("Usage of " + weakAlgorithm + " is forbidden."));
            }

            X509KeySelector keySelector = new X509KeySelector();
            DOMValidateContext valContext = new DOMValidateContext(keySelector, signatureNode);

            // Same-document references ("#foo") point at an element by its Id attribute
            // (ds:Object of ENVELOPING signatures, XAdES SignedProperties, a signed record
            // ...). After parsing from a file without a DTD/schema, DOM does not know these
            // are ID attributes, so the default dereferencer would fail - register them.
            registerIdAttributes(doc.getDocumentElement(), valContext);

            XMLSignatureFactory fac = XMLSignatureFactory.getInstance("DOM");
            // DETACHED signatures reference the signed file by a relative URI. The JDK's
            // secure validation forbids file: base URIs, so we dereference the sibling
            // file OURSELVES - restricted to plain relative names inside the signature
            // file's own directory (no scheme, no path traversal) - and keep secure
            // validation enabled. Everything else (same-document #refs) stays with the
            // default dereferencer.
            File signatureDir = signedFile.getParentFile();
            valContext.setURIDereferencer((uriReference, context) -> {
                String uri = uriReference.getURI();
                if (signatureDir != null && uri != null && !uri.isEmpty()
                        && !uri.startsWith("#") && !uri.contains(":") && !uri.contains("/")) {
                    try {
                        String name = java.net.URLDecoder.decode(uri, java.nio.charset.StandardCharsets.UTF_8);
                        File target = new File(signatureDir, name);
                        if (target.isFile() && signatureDir.getCanonicalFile()
                                .equals(target.getCanonicalFile().getParentFile())) {
                            return new javax.xml.crypto.OctetStreamData(
                                    new FileInputStream(target), uri, null);
                        }
                    } catch (IOException e) {
                        throw new javax.xml.crypto.URIReferenceException(
                                "Cannot read detached reference '" + uri + "': " + e.getMessage(), e);
                    }
                }
                return fac.getURIDereferencer().dereference(uriReference, context);
            });

            XMLSignature signature = fac.unmarshalXMLSignature(valContext);

            boolean coreValidity = signature.validate(valContext);
            if (coreValidity) {
                logger.info("Signature in '{}' is valid.", signedFile.getName());
                return new ValidationOutcome(ValidationStatus.VALID, "The signature is valid."
                        + limitsOf(signature, doc, signatureNodeList.getLength()), null, keySelector.signerChain());
            }
            logger.warn("Signature in '{}' is INVALID.", signedFile.getName());
            // Diagnose WHAT failed: the signature value, or which reference digest.
            StringBuilder diagnosis = new StringBuilder();
            try {
                boolean signatureValueValid = signature.getSignatureValue().validate(valContext);
                logger.warn("  signature value valid: {}", signatureValueValid);
                if (!signatureValueValid) {
                    diagnosis.append(" The signature value itself does not verify "
                            + "(the signed metadata was altered or a different key was used).");
                }
                for (Object referenceObject : signature.getSignedInfo().getReferences()) {
                    Reference reference = (Reference) referenceObject;
                    boolean digestValid = reference.validate(valContext);
                    logger.warn("  reference '{}' digest valid: {}", reference.getURI(), digestValid);
                    if (!digestValid) {
                        diagnosis.append(" The signed content ('")
                                .append(reference.getURI() == null || reference.getURI().isEmpty()
                                        ? "whole document" : reference.getURI())
                                .append("') was modified after signing.");
                    }
                }
            } catch (XMLSignatureException diagnosticFailure) {
                logger.warn("  (could not diagnose: {})", diagnosticFailure.getMessage());
            }
            return new ValidationOutcome(ValidationStatus.INVALID,
                    "The signature does not match the document." + diagnosis, null);

        } catch (MarshalException | XMLSignatureException | ParserConfigurationException | SAXException |
                 IOException e) {
            // An unusable KeyInfo surfaces as an XMLSignatureException wrapping the
            // KeySelectorException with the precise reason (see X509KeySelector).
            if (rootCauseOf(e) instanceof KeySelectorException keyProblem) {
                logger.error("Failed to validate the signature: {}", keyProblem.getMessage(), e);
                return new ValidationOutcome(ValidationStatus.UNSUPPORTED_KEY_INFO,
                        keyProblem.getMessage(), e);
            }
            // Catch exceptions triggered by security policy violations and provide a clear message.
            if (e.getCause() instanceof SecurityException) {
                logger.error("Validation failed due to security policy: {}", e.getCause().getMessage(), e);
                return new ValidationOutcome(ValidationStatus.ERROR,
                        "Validation forbidden by security policy: " + e.getCause().getMessage(), e);
            }
            if (e instanceof MarshalException && e.getMessage() != null
                    && e.getMessage().contains("KeyInfo must contain at least one")) {
                // the signed document's own content, not an application error: no telemetry
                logger.info("Signature has an empty KeyInfo: {}", e.getMessage());
                return new ValidationOutcome(ValidationStatus.UNSUPPORTED_KEY_INFO,
                        "The signature's KeyInfo is empty: it embeds neither an X.509 certificate nor a KeyValue.", e);
            }
            if (isSecureValidationRefusal(e)) {
                // The JDK's secure validation refused a weak algorithm or a too short key
                // (for example RSA below 1024 bits): a property of the signature, not an application error.
                logger.warn("Signature refused by secure validation: {}", rootCauseOf(e).getMessage());
                return new ValidationOutcome(ValidationStatus.WEAK_ALGORITHM,
                        "The signature uses an algorithm or key that is too weak: "
                                + rootCauseOf(e).getMessage(), e);
            }
            if (hasCause(e, javax.xml.crypto.URIReferenceException.class)) {
                // A dangling reference is a property of the document, not an application error.
                logger.warn("Signature reference cannot be resolved: {}", rootCauseOf(e).getMessage());
                return new ValidationOutcome(ValidationStatus.ERROR,
                        "A reference of the signature cannot be resolved: the document has no element "
                                + "with that unique Id, or the referenced file is missing ("
                                + rootCauseOf(e).getMessage() + ")", e);
            }
            logger.error("Failed to validate the signature.", e);
            return new ValidationOutcome(ValidationStatus.ERROR,
                    "Failed to validate the signature: " + e.getMessage(), e);
        }
    }

    /** Attribute names that same-document signature references commonly use as IDs. */
    private static final List<String> ID_ATTRIBUTE_NAMES = List.of("Id", "ID", "id");

    /**
     * Registers the {@code Id} / {@code ID} / {@code id} attributes (no namespace) of every
     * element under {@code root} as XML ID attributes for {@code context}. A value that occurs
     * more than once is not registered: which element it names would be ambiguous (and a
     * signature-wrapping vector), so such a reference fails to resolve instead.
     */
    static void registerIdAttributes(Element root, DOMValidateContext context) {
        if (root == null) {
            return;
        }
        java.util.Map<String, Element> byValue = new java.util.HashMap<>();
        java.util.Map<String, String> attributeOf = new java.util.HashMap<>();
        java.util.Set<String> duplicates = new java.util.HashSet<>();
        NodeList all = root.getElementsByTagName("*");
        List<Element> elements = new java.util.ArrayList<>(all.getLength() + 1);
        elements.add(root);
        for (int i = 0; i < all.getLength(); i++) {
            elements.add((Element) all.item(i));
        }
        for (Element element : elements) {
            for (String name : ID_ATTRIBUTE_NAMES) {
                if (element.hasAttributeNS(null, name)) {
                    String value = element.getAttributeNS(null, name);
                    if (byValue.putIfAbsent(value, element) != null) {
                        duplicates.add(value);
                    } else {
                        attributeOf.put(value, name);
                    }
                }
            }
        }
        byValue.forEach((value, element) -> {
            if (!duplicates.contains(value)) {
                context.setIdAttributeNS(element, null, attributeOf.get(value));
            }
        });
    }

    private static boolean hasCause(Throwable t, Class<? extends Throwable> type) {
        for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) {
            if (type.isInstance(c)) {
                return true;
            }
        }
        return false;
    }

    /** @return the deepest non-null cause of {@code t} (or {@code t} itself). */
    private static Throwable rootCauseOf(Throwable t) {
        Throwable cause = t;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause;
    }

    /**
     * Finds a weak signature or digest algorithm anywhere in the signature (SignedInfo and
     * Manifests): every SHA-1 variant (RSA, DSA, ECDSA, HMAC, RSA-PSS with SHA-1) and MD5.
     * Up to 3.12.0 only RSA-SHA1 and the SHA-1 digest were caught; DSA-SHA1 or HMAC-MD5 ended as
     * an application error (found with the XMLDSig conformance vectors).
     *
     * @return the weak algorithm URI, or {@code null} when every algorithm is acceptable
     */
    static String weakAlgorithmUsed(Node signatureNode) {
        if (!(signatureNode instanceof Element signature)) {
            return null;
        }
        for (String method : List.of("SignatureMethod", "DigestMethod")) {
            NodeList nodes = signature.getElementsByTagNameNS(XMLSignature.XMLNS, method);
            for (int i = 0; i < nodes.getLength(); i++) {
                String algorithm = ((Element) nodes.item(i)).getAttribute("Algorithm");
                if (isWeakAlgorithm(algorithm)) {
                    logger.warn("Weak {} found: {}", method, algorithm);
                    return algorithm;
                }
            }
        }
        return null;
    }

    /** @return whether {@code algorithmUri} is a SHA-1 or MD5 based signature or digest method */
    static boolean isWeakAlgorithm(String algorithmUri) {
        if (algorithmUri == null || algorithmUri.isEmpty()) {
            return false;
        }
        String name = algorithmUri.substring(Math.max(algorithmUri.lastIndexOf('#'), algorithmUri.lastIndexOf('/')) + 1)
                .toLowerCase(java.util.Locale.ROOT);
        return name.matches(".*(^|-)sha1($|-).*") || name.contains("md5");
    }

    /** @return whether the JDK's secure validation refused an algorithm or key of the signature */
    private static boolean isSecureValidationRefusal(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) {
            String message = c.getMessage();
            if (message != null && message.contains("secure validation")
                    && (message.contains("forbidden") || message.contains("not allowed"))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Creates a new keystore file with a self-signed certificate and associated PEM files.
     *
     * @param x500NameBuilder  the X500NameBuilder for the certificate's subject.
     * @param alias            the alias for the key in the keystore.
     * @param keystorePassword the password for the keystore and the encrypted private key PEM.
     * @param aliasPassword    the password for the key entry within the keystore.
     * @return the created keystore file.
     * @throws SignatureServiceException if keystore creation fails.
     */
    public File createNewKeystoreFile(X500NameBuilder x500NameBuilder, String alias, String keystorePassword, String aliasPassword) {
        return createNewKeystoreFile(x500NameBuilder, alias, keystorePassword, aliasPassword, KeyType.RSA_2048);
    }

    /** As {@link #createNewKeystoreFile(X500NameBuilder, String, String, String)} with a chosen key type. */
    public File createNewKeystoreFile(X500NameBuilder x500NameBuilder, String alias, String keystorePassword,
                                      String aliasPassword, KeyType keyType) {
        KeyType type = keyType != null ? keyType : KeyType.RSA_2048;
        try {
            Path outputDir = Paths.get("certs", alias);
            org.fxt.freexmltoolkit.util.PrivateFiles.createFolder(outputDir);

            KeyPair keyPair = generateKeyPair(type);
            X509Certificate certificate = createSelfSignedCertificate(keyPair, x500NameBuilder,
                    type.isEc() ? "SHA256withECDSA" : SIGNATURE_ALGORITHM_BC);

            writePemAndSummaryFiles(outputDir, alias, certificate, keyPair, keystorePassword, aliasPassword);

            return createAndSaveKeyStore(outputDir, alias, keyPair, certificate, aliasPassword, keystorePassword);

        } catch (Exception e) {
            logger.error("Failed to create new keystore.", e);
            throw new SignatureServiceException("Failed to create new keystore: " + e.getMessage(), e);
        }
    }

    /**
     * Generates a new RSA key pair using the BouncyCastle security provider.
     * The key pair is generated with the configured key size (2048 bits by default).
     *
     * @return a newly generated RSA key pair
     * @throws NoSuchProviderException  if the BouncyCastle provider is not available
     * @throws NoSuchAlgorithmException if the RSA algorithm is not available
     */
    private KeyPair generateKeyPair(KeyType type) throws java.security.GeneralSecurityException {
        KeyPairGenerator keyPairGenerator = KeyPairGenerator.getInstance(type.algorithm, SECURITY_PROVIDER);
        if (type.isEc()) {
            keyPairGenerator.initialize(new java.security.spec.ECGenParameterSpec(type.curve), new SecureRandom());
        } else {
            keyPairGenerator.initialize(type.size, new SecureRandom());
        }
        logger.debug("Generating {} key pair", type);
        return keyPairGenerator.generateKeyPair();
    }

    /**
     * Creates a self-signed X.509 certificate for the given key pair.
     * The certificate is valid for one year from the time of creation.
     *
     * @param keyPair            the key pair to create the certificate for
     * @param subjectNameBuilder the X500NameBuilder containing the subject's distinguished name,
     *                           or null to use a default CN (FreeXmlToolkitDefault)
     * @return the generated self-signed X.509 certificate
     * @throws Exception if certificate creation fails
     */
    private X509Certificate createSelfSignedCertificate(KeyPair keyPair, X500NameBuilder subjectNameBuilder,
                                                        String signatureAlgorithm) throws Exception {
        long now = System.currentTimeMillis();
        Date startDate = new Date(now);
        Date endDate = new Date(now + 365L * 24 * 60 * 60 * 1000); // 1 year validity
        BigInteger serialNumber = BigInteger.valueOf(now);

        X500Name subject = (subjectNameBuilder != null) ? subjectNameBuilder.build() : new X500Name("CN=FreeXmlToolkitDefault");
        // For self-signed, issuer is the same as subject
        X500Name issuer = subject;

        X509v3CertificateBuilder certBuilder = new JcaX509v3CertificateBuilder(issuer, serialNumber, startDate, endDate, subject, keyPair.getPublic());
        ContentSigner contentSigner = new JcaContentSignerBuilder(signatureAlgorithm).build(keyPair.getPrivate());

        logger.debug("Creating self-signed certificate for subject: {}", subject);
        return new JcaX509CertificateConverter().setProvider(SECURITY_PROVIDER).getCertificate(certBuilder.build(contentSigner));
    }

    /**
     * Writes PEM-encoded certificate and private key files along with a summary file.
     * Creates three files in the output directory: a summary text file, a public key (certificate)
     * PEM file, and an encrypted private key PEM file.
     *
     * @param outputDir        the directory where the files will be written
     * @param alias            the alias used in file naming and summary content
     * @param certificate      the X.509 certificate to write as public key PEM
     * @param keyPair          the key pair containing the private key to encrypt and write
     * @param keystorePassword the password used to encrypt the private key PEM file
     * @param aliasPassword    the alias password included in the summary file
     * @throws IOException if file writing operations fail
     */
    private void writePemAndSummaryFiles(Path outputDir, String alias, X509Certificate certificate, KeyPair keyPair, String keystorePassword, String aliasPassword) throws IOException {
        // Write summary file
        Path summaryFile = outputDir.resolve("summary.txt");
        String summaryText = String.format(
                "Keystore Alias: %s%n%nCertificate Details:%n%s", alias, certificate.toString()
        );
        try (java.io.OutputStream out = org.fxt.freexmltoolkit.util.PrivateFiles.newOutputStream(summaryFile)) {
            out.write(summaryText.getBytes(StandardCharsets.UTF_8));
        }

        // Write public key (certificate) to PEM
        Path certFile = outputDir.resolve(alias + "_publicKey.pem");
        try (JcaPEMWriter certWriter = new JcaPEMWriter(new FileWriter(certFile.toFile(), java.nio.charset.StandardCharsets.UTF_8))) {
            certWriter.writeObject(certificate);
        }

        // Write encrypted private key to PEM
        Path keyFile = outputDir.resolve(alias + "_privateKey.pem");
        JcePEMEncryptorBuilder encryptorBuilder = new JcePEMEncryptorBuilder(PEM_ENCRYPT_ALGORITHM).setProvider(SECURITY_PROVIDER);
        try (JcaPEMWriter keyWriter = new JcaPEMWriter(new java.io.OutputStreamWriter(
                org.fxt.freexmltoolkit.util.PrivateFiles.newOutputStream(keyFile), StandardCharsets.UTF_8))) {
            keyWriter.writeObject(keyPair.getPrivate(), encryptorBuilder.build(keystorePassword.toCharArray()));
        }
        logger.info("PEM files and summary written to '{}'", outputDir.toAbsolutePath());
    }

    /**
     * Creates and saves a Java KeyStore (JKS) file containing the key pair and certificate.
     * The keystore is saved with the specified alias and passwords.
     *
     * @param outputDir        the directory where the keystore file will be saved
     * @param alias            the alias for the key entry in the keystore
     * @param keyPair          the key pair to store (contains both public and private keys)
     * @param certificate      the X.509 certificate to store
     * @param aliasPassword    the password protecting the key entry
     * @param keystorePassword the password protecting the keystore file
     * @return the created keystore file
     * @throws KeyStoreException        if keystore operations fail
     * @throws IOException              if file operations fail
     * @throws NoSuchAlgorithmException if the keystore algorithm is not available
     * @throws CertificateException     if certificate operations fail
     */
    private File createAndSaveKeyStore(Path outputDir, String alias, KeyPair keyPair, X509Certificate certificate,
                                       String aliasPassword, String keystorePassword)
            throws KeyStoreException, IOException, NoSuchAlgorithmException, CertificateException {
        KeyStore keyStore = KeyStore.getInstance(KEYSTORE_TYPE);
        keyStore.load(null, null); // Initialize new, empty keystore

        keyStore.setKeyEntry(alias, keyPair.getPrivate(), aliasPassword.toCharArray(), new java.security.cert.Certificate[]{certificate});

        File outputFile = outputDir.resolve(alias + "_KeyStore.jks").toFile();
        try (java.io.OutputStream fos = org.fxt.freexmltoolkit.util.PrivateFiles.newOutputStream(outputFile.toPath())) {
            keyStore.store(fos, keystorePassword.toCharArray());
        }
        logger.info("Keystore successfully created at '{}'", outputFile.getAbsolutePath());
        return outputFile;
    }

    /**
     * Custom exception for service-specific signature operation errors.
     * This runtime exception wraps underlying cryptographic, I/O, or parsing exceptions
     * that occur during signature operations.
     */
    public static class SignatureServiceException extends RuntimeException {
        /**
         * Creates a new SignatureServiceException with the specified message and cause.
         *
         * @param message the detail message explaining the error
         * @param cause   the underlying cause of this exception
         */
        public SignatureServiceException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * Selects the validation key from the signature's KeyInfo: the public key of an embedded X.509
     * certificate, else a {@code KeyValue} (RSAKeyValue, XMLDSig 1.1 ECKeyValue), as other
     * signing tools often write it - a KeyValue only when no certificate is embedded. Both are taken from the signature itself - this checks integrity
     * (the document was not changed since it was signed with that key), not who signed it; the trust
     * check of the certificate is separate ({@code SignatureTrustValidator}).
     */
    private static class X509KeySelector extends KeySelector {

        private X509Certificate signer;
        private final java.util.List<X509Certificate> embedded = new java.util.ArrayList<>();

        /** @return the certificate whose key was used and its issuers, or an empty list for a KeyValue */
        java.util.List<X509Certificate> signerChain() {
            java.util.List<X509Certificate> chain = new java.util.ArrayList<>();
            X509Certificate current = signer;
            while (current != null && !chain.contains(current)) {
                chain.add(current);
                X509Certificate issued = current;
                current = issued.getSubjectX500Principal().equals(issued.getIssuerX500Principal()) ? null
                        : embedded.stream().filter(c -> isIssuer(c, issued)).findFirst().orElse(null);
            }
            return java.util.List.copyOf(chain);
        }

        private static boolean isIssuer(X509Certificate candidate, X509Certificate issued) {
            if (!candidate.getSubjectX500Principal().equals(issued.getIssuerX500Principal())) {
                return false;
            }
            try {
                issued.verify(candidate.getPublicKey());
                return true;
            } catch (java.security.GeneralSecurityException e) {
                return false;
            }
        }

        @Override
        public KeySelectorResult select(KeyInfo keyInfo, Purpose purpose, AlgorithmMethod method, XMLCryptoContext context) throws KeySelectorException {
            if (keyInfo == null) {
                throw new KeySelectorException(
                        "The signature has no KeyInfo element, so there is no key to validate against.");
            }

            boolean sawX509Data = false;
            boolean sawCertificate = false;
            boolean sawKeyValue = false;
            String rejectedKeyAlgorithm = null;
            String unreadableKeyValue = null;
            java.util.List<PublicKey> keyValueKeys = new java.util.ArrayList<>();
            java.util.Set<String> otherEntries = new java.util.LinkedHashSet<>();
            signer = null;
            embedded.clear();
            for (Object keyInfoEntry : keyInfo.getContent()) {
                if (keyInfoEntry instanceof X509Data data) {
                    data.getContent().stream().filter(X509Certificate.class::isInstance)
                            .map(X509Certificate.class::cast).forEach(embedded::add);
                }
            }
            for (Object keyInfoEntry : keyInfo.getContent()) {
                if (keyInfoEntry instanceof X509Data x509Data) {
                    sawX509Data = true;
                    for (Object x509DataEntry : x509Data.getContent()) {
                        if (x509DataEntry instanceof X509Certificate certificate) {
                            sawCertificate = true;
                            final PublicKey publicKey = certificate.getPublicKey();
                            // Make sure the algorithm is compatible
                            if (algEquals(method.getAlgorithm(), publicKey.getAlgorithm())) {
                                signer = certificate;
                                return new SimpleKeySelectorResult(publicKey);
                            }
                            rejectedKeyAlgorithm = publicKey.getAlgorithm();
                        }
                    }
                } else if (keyInfoEntry instanceof javax.xml.crypto.dsig.keyinfo.KeyValue keyValue) {
                    sawKeyValue = true;
                    try {
                        keyValueKeys.add(keyValue.getPublicKey());
                    } catch (java.security.KeyException e) {
                        // e.g. an RFC 4050 ECDSAKeyValue, which the JDK cannot read
                        unreadableKeyValue = e.getMessage();
                    }
                } else {
                    otherEntries.add(switch (keyInfoEntry) {
                        case javax.xml.crypto.dsig.keyinfo.KeyName ignored -> "KeyName";
                        case javax.xml.crypto.dsig.keyinfo.RetrievalMethod ignored -> "RetrievalMethod";
                        case javax.xml.crypto.dsig.keyinfo.PGPData ignored -> "PGPData";
                        case javax.xml.crypto.dom.DOMStructure structure -> describe(structure);
                        default -> keyInfoEntry.getClass().getSimpleName();
                    });
                }
            }
            // Only without an embedded certificate: the key of a KeyValue. With a certificate its key is
            // the only one - else a signature could carry a trusted certificate but be made with another
            // key, and the trust check (which looks at the certificate) would vouch for it.
            for (PublicKey publicKey : sawCertificate ? java.util.List.<PublicKey>of() : keyValueKeys) {
                if (algEquals(method.getAlgorithm(), publicKey.getAlgorithm())) {
                    return new SimpleKeySelectorResult(publicKey);
                }
                rejectedKeyAlgorithm = publicKey.getAlgorithm();
            }
            // Explain precisely why no key was usable, so the UI can tell the user.
            String reason;
            if (rejectedKeyAlgorithm != null) {
                reason = "The signature's key is a " + rejectedKeyAlgorithm + " key, which does not fit "
                        + "the signature method '" + method.getAlgorithm() + "'.";
            } else if (sawKeyValue && unreadableKeyValue != null) {
                reason = "The signature's KeyValue cannot be read (" + unreadableKeyValue + "); "
                        + "a key in the RFC 4050 ECDSAKeyValue format is not supported.";
            } else if (sawX509Data && !sawCertificate) {
                reason = "The signature's X509Data only references the certificate "
                        + "(issuer/serial, subject name or key identifier) instead of embedding it.";
            } else {
                reason = "The signature's KeyInfo embeds neither an X.509 certificate nor a KeyValue"
                        + (otherEntries.isEmpty() ? "." : " (it only contains: "
                        + String.join(", ", otherEntries) + ").");
            }
            throw new KeySelectorException(reason);
        }

        /** @return the element name of a KeyInfo entry the JSR 105 API does not model */
        private static String describe(javax.xml.crypto.dom.DOMStructure structure) {
            return structure.getNode() instanceof Element element && element.getLocalName() != null
                    ? element.getLocalName() : "unknown element";
        }

        /**
         * Checks if the signature algorithm fits the key algorithm: RSA keys for RSA-SHA2 and RSA-PSS,
         * EC keys for ECDSA-SHA2, EdDSA keys for Ed25519/Ed448. Legacy signatures are not supported: SHA-1
         * and MD5 methods were refused before (weakAlgorithmUsed), DSA and RFC 4050 ECDSAKeyValue keys here.
         */
        private boolean algEquals(String sigAlg, String keyAlg) {
            boolean rsa = sigAlg.startsWith("http://www.w3.org/2001/04/xmldsig-more#rsa-sha")
                    || sigAlg.startsWith("http://www.w3.org/2007/05/xmldsig-more#sha") && sigAlg.endsWith("-rsa-MGF1");
            boolean ecdsa = sigAlg.startsWith("http://www.w3.org/2001/04/xmldsig-more#ecdsa-sha");
            boolean eddsa = sigAlg.startsWith("http://www.w3.org/2021/04/xmldsig-more#eddsa-ed");
            return rsa && keyAlg.equalsIgnoreCase("RSA")
                    || rsa && keyAlg.equalsIgnoreCase("RSASSA-PSS") && sigAlg.endsWith("-rsa-MGF1")
                    || ecdsa && keyAlg.equalsIgnoreCase("EC")
                    || eddsa && (keyAlg.equalsIgnoreCase("EdDSA") || keyAlg.equalsIgnoreCase("Ed25519")
                    || keyAlg.equalsIgnoreCase("Ed448"));
        }
    }

    /**
     * A simple implementation of KeySelectorResult that wraps a single key.
     * This class is used to return the selected public key from the X509KeySelector.
     */
    private static class SimpleKeySelectorResult implements KeySelectorResult {
        private final Key key;

        /**
         * Creates a new SimpleKeySelectorResult with the specified key.
         *
         * @param key the cryptographic key to wrap
         */
        SimpleKeySelectorResult(Key key) {
            this.key = key;
        }

        /**
         * Returns the key that was selected.
         *
         * @return the selected cryptographic key
         */
        @Override
        public Key getKey() {
            return key;
        }
    }
}
