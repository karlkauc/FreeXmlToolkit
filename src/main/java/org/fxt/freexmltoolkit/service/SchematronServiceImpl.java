package org.fxt.freexmltoolkit.service;

import java.io.File;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.xml.transform.Source;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.helger.schematron.ISchematronResource;
import com.helger.schematron.schxslt.xslt2.SchematronResourceSchXslt_XSLT2;
import com.helger.schematron.schxslt.xslt2.SchematronSchXslt_XSLT2Cache;
import com.helger.schematron.svrl.AbstractSVRLMessage;
import com.helger.schematron.svrl.SVRLHelper;
import com.helger.schematron.svrl.SVRLMarshaller;
import com.helger.schematron.svrl.jaxb.SchematronOutputType;

/**
 * Implementation of SchematronService backed by ph-schematron's SchXslt compiler
 * (XSLT 2.0 based, executed by Saxon). SchXslt resolves {@code sch:include},
 * {@code sch:extends} and abstract patterns itself and supports
 * {@code queryBinding="xslt2"/"xslt3"} rules.
 */
public class SchematronServiceImpl implements SchematronService {

    private static final Logger logger = LogManager.getLogger(SchematronServiceImpl.class);

    /**
     * Compiled Schematron resources shared across all service instances, keyed by
     * absolute path and invalidated when the file's last-modified timestamp changes.
     */
    private static final Map<String, CachedResource> COMPILED_CACHE = new ConcurrentHashMap<>();

    private record CachedResource(long lastModified, String binding, ISchematronResource resource) {
    }

    /**
     * Constructs a new SchematronServiceImpl. Compiled Schematron stylesheets are
     * cached statically, so instances are cheap to create.
     */
    public SchematronServiceImpl() {
        // Constructor
    }

    /** Resolves every external entity and external DTD to nothing. */
    static final org.xml.sax.EntityResolver NO_EXTERNAL_ENTITIES =
            (publicId, systemId) -> new org.xml.sax.InputSource(new StringReader(""));

    /** Hardens the Saxon factory ph-schematron compiles and runs the Schematron with. */
    static void secure(javax.xml.transform.TransformerFactory factory) {
        if (factory instanceof net.sf.saxon.TransformerFactoryImpl saxon) {
            SaxonResourceAccess.restrict(saxon.getConfiguration());
        } else {
            try {
                factory.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true);
            } catch (javax.xml.transform.TransformerConfigurationException e) {
                logger.warn("Could not secure the TransformerFactory {}: {}", factory.getClass(), e.getMessage());
            }
        }
    }

    /**
     * The document to check, parsed by the application's secure SAX parser (no external entities or
     * DTDs; ph-schematron would otherwise parse it with the platform defaults).
     */
    private static Source secureSource(org.xml.sax.InputSource input) {
        try {
            org.xml.sax.XMLReader reader = org.fxt.freexmltoolkit.util.SecureXmlFactory.createSecureSAXParser().getXMLReader();
            reader.setEntityResolver(NO_EXTERNAL_ENTITIES);
            return new javax.xml.transform.sax.SAXSource(reader, input);
        } catch (javax.xml.parsers.ParserConfigurationException | org.xml.sax.SAXException e) {
            throw new IllegalStateException("No secure XML parser: " + e.getMessage(), e);
        }
    }

    private static Source secureSource(String xml) {
        return secureSource(new org.xml.sax.InputSource(new StringReader(xml)));
    }

    private static Source secureSource(File file) {
        org.xml.sax.InputSource input = new org.xml.sax.InputSource(file.toURI().toString());
        return secureSource(input);
    }

    private static ISchematronResource resource(File schematronFile) {
        return resource(schematronFile, org.fxt.freexmltoolkit.service.standards.SchematronBinding.DEFAULT);
    }

    /**
     * The compiled Schematron; {@code binding} is the query binding of a schema without its own
     * {@code @queryBinding} (a schema's own binding always wins).
     */
    private static ISchematronResource resource(File schematronFile,
                                                org.fxt.freexmltoolkit.service.standards.SchematronBinding binding) {
        String key = schematronFile.getAbsolutePath();
        long lastModified = schematronFile.lastModified();
        String queryBinding = (binding == null
                ? org.fxt.freexmltoolkit.service.standards.SchematronBinding.DEFAULT : binding).queryBinding();
        CachedResource cached = COMPILED_CACHE.compute(key, (k, old) -> {
            if (old != null && old.lastModified() == lastModified && old.binding().equals(queryBinding)) {
                return old;
            }
            if (old != null) {
                // ph-schematron's internal provider cache is keyed by path only and
                // would keep serving the stale compiled XSLT for the changed file
                SchematronSchXslt_XSLT2Cache.shared().clear();
            }
            SchematronResourceSchXslt_XSLT2 r = SchematronResourceSchXslt_XSLT2.builderFromFile(schematronFile)
                    .useCache(true)
                    // Schematrons without @queryBinding must compile like the previous
                    // Saxon/XSLT2 skeleton pipeline did, not fail with SchXslt's E0002.
                    .parameter("schxslt.compile.default-query-binding", queryBinding)
                    // Custom parameters would otherwise disable caching of the compiled XSLT
                    .forceCacheResult(true)
                    // SchXslt emits svrl:metadata, which the strict SVRL schema check of
                    // ph-schematron 10 rejects; the report itself is read fine without it.
                    .validateSVRL(false)
                    // Untrusted Schematron and documents: no external entities (an entity could read a
                    // local file into a message), and Saxon gets the application's parser settings and
                    // blocks remote doc()/document()/unparsed-text() (see docs/administer/threat-model.md)
                    .entityResolver(NO_EXTERNAL_ENTITIES)
                    // doc()/document() (code lists): relative to the Schematron, URLs only when mapped to a local
                    // file; a miss is an error that says where, never a silently empty document
                    .uriResolver(SchematronResources.resolver(schematronFile))
                    .transformerFactoryCustomizer(SchematronServiceImpl::secure)
                    .build();
            return new CachedResource(lastModified, queryBinding, r);
        });
        return cached.resource();
    }

    @Override
    public List<SchematronValidationError> validateXml(String xmlContent, File schematronFile) throws SchematronLoadException {
        if (xmlContent == null || xmlContent.trim().isEmpty()) {
            return List.of(new SchematronValidationError(
                    "XML content is null or empty", null, null, 0, 0, "error"));
        }
        requireExistingSchematron(schematronFile);
        try {
            return performValidationWithSvrl(secureSource(xmlContent), schematronFile).errors();
        } catch (SchematronLoadException e) {
            throw e;
        } catch (Exception e) {
            logger.error("Error during Schematron validation", e);
            return List.of(new SchematronValidationError(
                    "Validation error: " + e.getMessage(), null, null, 0, 0, "error"));
        }
    }

    @Override
    public List<SchematronValidationError> validateXmlFile(File xmlFile, File schematronFile) throws SchematronLoadException {
        if (xmlFile == null || !xmlFile.exists()) {
            return List.of(new SchematronValidationError(
                    "XML file is null or does not exist", null, null, 0, 0, "error"));
        }
        requireExistingSchematron(schematronFile);
        try {
            return performValidationWithSvrl(secureSource(xmlFile), schematronFile).errors();
        } catch (SchematronLoadException e) {
            throw e;
        } catch (Exception e) {
            logger.error("Error during Schematron validation", e);
            return List.of(new SchematronValidationError(
                    "Validation error: " + e.getMessage(), "validation-error", null, 0, 0, "error"));
        }
    }

    @Override
    public SchematronReport validateXmlWithSvrl(String xmlContent, File schematronFile)
            throws SchematronLoadException {
        return validateXmlWithSvrl(xmlContent, schematronFile,
                org.fxt.freexmltoolkit.service.standards.SchematronBinding.DEFAULT);
    }

    @Override
    public SchematronReport validateXmlWithSvrl(String xmlContent, File schematronFile,
                                                org.fxt.freexmltoolkit.service.standards.SchematronBinding binding)
            throws SchematronLoadException {
        if (xmlContent == null || xmlContent.trim().isEmpty()) {
            return new SchematronReport(List.of(new SchematronValidationError(
                    "XML content is null or empty", null, null, 0, 0, "error")), null);
        }
        requireExistingSchematron(schematronFile);
        try {
            return performValidationWithSvrl(secureSource(xmlContent), schematronFile, binding);
        } catch (SchematronLoadException e) {
            throw e;
        } catch (Exception e) {
            logger.error("Error during Schematron validation", e);
            return new SchematronReport(List.of(new SchematronValidationError(
                    "Validation error: " + e.getMessage(), null, null, 0, 0, "error")), null);
        }
    }

    /** Namespace of ISO Schematron, the only dialect the SchXslt compiler understands. */
    static final String ISO_SCHEMATRON_NS = "http://purl.oclc.org/dsdl/schematron";
    /** Namespace of the older Schematron 1.5. */
    static final String SCHEMATRON_15_NS = "http://www.ascc.net/xml/schematron";

    /**
     * Rejects a file whose root is not {@code sch:schema} in the ISO namespace before it reaches the
     * compiler: SchXslt does not recognise such a root, copies only its text, and the compilation
     * fails with an unhelpful {@code HIERARCHY_REQUEST_ERR} (telemetry 3.7.0, a Schematron 1.5 file).
     * A file that cannot be read as XML is left to the compiler, which reports its own error.
     */
    static void requireIsoSchematron(File schematronFile) throws NotIsoSchematronException {
        javax.xml.namespace.QName root = rootElement(schematronFile);
        if (root == null) {
            return;
        }
        if (ISO_SCHEMATRON_NS.equals(root.getNamespaceURI()) && "schema".equals(root.getLocalPart())) {
            return;
        }
        String name = schematronFile.getName();
        if (SCHEMATRON_15_NS.equals(root.getNamespaceURI())) {
            throw new NotIsoSchematronException(org.fxt.freexmltoolkit.i18n.I18n.t(
                    "SchematronServiceImpl.schematron-15", name, SCHEMATRON_15_NS, ISO_SCHEMATRON_NS));
        }
        String namespace = root.getNamespaceURI() == null || root.getNamespaceURI().isEmpty()
                ? org.fxt.freexmltoolkit.i18n.I18n.t("SchematronServiceImpl.no-namespace")
                : root.getNamespaceURI();
        throw new NotIsoSchematronException(org.fxt.freexmltoolkit.i18n.I18n.t(
                "SchematronServiceImpl.not-iso", name, root.getLocalPart(), namespace, ISO_SCHEMATRON_NS));
    }

    /** @return the root element's name, or null when the file cannot be read as XML */
    private static javax.xml.namespace.QName rootElement(File file) {
        javax.xml.stream.XMLStreamReader reader = null;
        try (java.io.InputStream in = new java.io.BufferedInputStream(java.nio.file.Files.newInputStream(file.toPath()))) {
            reader = org.fxt.freexmltoolkit.util.SecureXmlFactory.createSecureXMLInputFactory()
                    .createXMLStreamReader(in);
            while (reader.hasNext()) {
                if (reader.next() == javax.xml.stream.XMLStreamConstants.START_ELEMENT) {
                    return reader.getName();
                }
            }
            return null;
        } catch (java.io.IOException | javax.xml.stream.XMLStreamException e) {
            return null;
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (javax.xml.stream.XMLStreamException ignored) {
                    // nothing to release
                }
            }
        }
    }

    private static void requireExistingSchematron(File schematronFile) throws SchematronLoadException {
        if (schematronFile == null || !schematronFile.exists()) {
            throw new SchematronLoadException("Schematron file is null or does not exist: "
                    + (schematronFile != null ? schematronFile.getAbsolutePath() : "null"));
        }
    }

    private SchematronReport performValidationWithSvrl(Source xmlSource, File schematronFile) throws SchematronLoadException {
        return performValidationWithSvrl(xmlSource, schematronFile,
                org.fxt.freexmltoolkit.service.standards.SchematronBinding.DEFAULT);
    }

    private SchematronReport performValidationWithSvrl(Source xmlSource, File schematronFile,
            org.fxt.freexmltoolkit.service.standards.SchematronBinding binding) throws SchematronLoadException {
        requireIsoSchematron(schematronFile);
        SchematronOutputType svrl;
        SchematronResources.reset();
        try {
            svrl = resource(schematronFile, binding).applySchematronValidationToSVRL(xmlSource);
        } catch (Exception e) {
            SchematronResourceException resource = SchematronResources.exception(e, schematronFile);
            if (resource != null) {
                throw resource;
            }
            throw new SchematronLoadException("Failed to run Schematron validation with "
                    + schematronFile.getAbsolutePath() + ". Reason: " + e.getMessage(), e);
        }
        if (svrl == null) {
            // ph-schematron returns null when the Schematron itself could not be compiled
            throw new SchematronLoadException("Failed to compile Schematron file: "
                    + schematronFile.getAbsolutePath()
                    + ". The file may not be valid XML or contains invalid rules.");
        }

        List<SchematronValidationError> validationEvents = new ArrayList<>();
        for (AbstractSVRLMessage message : SVRLHelper.getAllFailedAssertions(svrl)) {
            validationEvents.add(toError(message, "error"));
        }
        for (AbstractSVRLMessage message : SVRLHelper.getAllSuccessfulReports(svrl)) {
            validationEvents.add(toError(message, "warning"));
        }

        String svrlString = null;
        try {
            // unvalidated for the same reason as validateSVRL(false) above
            svrlString = new SVRLMarshaller().setUseSchema(false).getAsString(svrl);
        } catch (Exception e) {
            logger.warn("Could not marshal SVRL report for {}: {}", schematronFile, e.getMessage());
        }
        return new SchematronReport(validationEvents, svrlString);
    }

    private static SchematronValidationError toError(AbstractSVRLMessage message, String defaultSeverity) {
        String text = message.getText();
        String role = message.getRole();
        return new SchematronValidationError(
                text != null ? text.trim() : "",
                message.getTest(),
                message.getLocation(),
                0, 0,
                role != null && !role.isEmpty() ? role : defaultSeverity);
    }

    @Override
    public SchematronValidationResult validateXmlWithSchematron(File xmlFile, File schematronFile) throws SchematronLoadException {
        SchematronValidationResult result = new SchematronValidationResult();
        List<SchematronValidationError> errors = validateXmlFile(xmlFile, schematronFile);
        for (SchematronValidationError error : errors) {
            if ("error".equalsIgnoreCase(error.severity()) || "fatal".equalsIgnoreCase(error.severity())) {
                result.addError(error.message());
            } else if ("warning".equalsIgnoreCase(error.severity())) {
                result.addWarning(error.message());
            }
        }
        return result;
    }

    @Override
    public boolean isValidSchematronFile(File file) {
        if (file == null || !file.exists()) {
            return false;
        }
        try {
            return resource(file).isValidSchematron();
        } catch (Exception e) {
            logger.warn("isValidSchematronFile check failed for {}", file.getAbsolutePath(), e);
            return false;
        }
    }
}
