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
import com.helger.schematron.schxslt2.xslt.SchematronResourceSchXslt2;
import com.helger.schematron.schxslt2.xslt.SchematronSchXslt2Cache;
import com.helger.schematron.svrl.SVRLHelper;
import com.helger.schematron.svrl.SVRLMarshaller;
import com.helger.schematron.svrl.jaxb.SchematronOutputType;

/**
 * Implementation of SchematronService backed by ph-schematron's SchXslt2 compiler (ISO Schematron
 * 2016/2020/2025 to XSLT 3.0, executed by Saxon). SchXslt2 resolves {@code sch:include},
 * {@code sch:extends}, libraries and abstract patterns itself, and knows the 2025 edition's
 * {@code sch:group}, {@code @visit-each}, {@code @severity}, schema parameters and typed variables.
 */
public class SchematronServiceImpl implements SchematronService {

    private static final Logger logger = LogManager.getLogger(SchematronServiceImpl.class);

    /**
     * Compiled Schematron resources shared across all service instances, keyed by
     * absolute path and invalidated when the file's last-modified timestamp changes.
     */
    private static final Map<String, CachedResource> COMPILED_CACHE = new ConcurrentHashMap<>();

    /**
     * A compiled Schematron; {@code failure} keeps why it did not compile (ph-schematron compiles once and
     * afterwards only answers "no result", so the reason found at the first run is kept for the later ones).
     */
    private record CachedResource(long lastModified, ISchematronResource resource,
                                  SchematronDeclarations declarations,
                                  java.util.concurrent.atomic.AtomicReference<String> failure) {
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
        return resource(schematronFile, SchematronOptions.DEFAULT).resource();
    }

    /**
     * The compiled Schematron for one set of options. SchXslt2 runs every query binding on XSLT 3.0; the binding
     * only keys the cache (the validation runner enforces the binding's XPath version with
     * SchematronCompatibilityCheck). The phase is chosen when compiling and the parameter values are passed to
     * the compiled stylesheet, so both are part of the key as well.
     */
    private static CachedResource resource(File schematronFile, SchematronOptions options) {
        SchematronOptions effective = options == null ? SchematronOptions.DEFAULT : options;
        String key = schematronFile.getAbsolutePath() + '\u0000' + effective.binding().queryBinding()
                + '\u0000' + effective.phase() + '\u0000' + effective.params();
        long lastModified = schematronFile.lastModified();
        CachedResource cached = COMPILED_CACHE.compute(key, (k, old) -> {
            if (old != null && old.lastModified() == lastModified) {
                return old;
            }
            if (old != null) {
                // ph-schematron's internal provider cache is keyed by path only and
                // would keep serving the stale compiled XSLT for the changed file
                SchematronSchXslt2Cache.shared().clear();
            }
            // the phase reaches SchXslt2 as a compile parameter, which ph-schematron's shared compilation cache
            // need not tell apart: a resource for an explicit phase keeps its own compiled form instead
            boolean shared = !effective.hasExplicitPhase();
            SchematronResourceSchXslt2 r = builder(schematronFile, effective)
                    .useCache(shared)
                    // Custom parameters would otherwise disable caching of the compiled XSLT
                    .forceCacheResult(true)
                    .build();
            return new CachedResource(lastModified, r, SchematronDeclarations.of(schematronFile),
                    new java.util.concurrent.atomic.AtomicReference<>());
        });
        return cached;
    }

    /** Namespace of SchXslt2's compile parameters. */
    static final String SCHXSLT = "{http://dmaus.name/ns/2023/schxslt}";

    /**
     * The SchXslt2 compiler for a Schematron with the application's settings and protections - shared by
     * the validator and the debugger, so both run the same stylesheet.
     */
    static SchematronResourceSchXslt2.Builder builder(File schematronFile) {
        return builder(schematronFile, SchematronOptions.DEFAULT);
    }

    /**
     * As {@link #builder(File)} for a phase and parameter values: the phase selects the active patterns when
     * compiling; each parameter value reaches the compiled stylesheet's {@code xsl:param} of the same name (a
     * top-level {@code sch:param}, which SchXslt2 also makes of a top-level {@code sch:let}) as
     * {@code xs:untypedAtomic}, so its {@code @as} type converts it.
     */
    static SchematronResourceSchXslt2.Builder builder(File schematronFile, SchematronOptions options) {
        SchematronOptions effective = options == null ? SchematronOptions.DEFAULT : options;
        SchematronResourceSchXslt2.Builder builder = builder0(schematronFile);
        if (effective.hasExplicitPhase()) {
            // as SchXslt2's own compile parameter: ph-schematron 10.3.6's phase(...) does not reach the
            // transpiler (the schema is compiled for its default phase)
            builder.parameter(SCHXSLT + "phase", effective.phase());
        }
        effective.params().forEach((name, value) ->
                builder.parameter(name, new net.sf.saxon.value.StringValue(value, net.sf.saxon.type.BuiltInAtomicType.UNTYPED_ATOMIC)));
        return builder;
    }

    /**
     * Compiles a Schematron that a model changed, without running it; nothing is written and nothing is cached.
     * Compiling evaluates code ({@code use-when}), so it reads only the files the user's own schema pulls in; a
     * refused read is reported as such ({@link SaxonResourceAccess#isNotRead}).
     *
     * @param text     the schema's text (it may differ from the file's)
     * @param approved the user's schema before the change
     * @param location where the text belongs, for includes and {@code doc()}; {@code null} for an unsaved schema
     * @return why it does not compile, or empty when it does
     */
    public static java.util.Optional<String> compileError(String text, String approved, File location) {
        File file = location != null ? location : new File(System.getProperty("java.io.tmpdir"), "untitled.sch");
        java.util.Set<File> parts = SchematronDeclarations.parts(file, approved);
        javax.xml.transform.URIResolver resolver = SchematronResources.resolver(file);
        SchematronCompileErrors.reset();
        try {
            boolean valid = configure(SchematronResourceSchXslt2.builder(SchematronSource.of(file, text)), file)
                    .uriResolver((href, base) -> {
                        if (parts.stream().noneMatch(part -> SchematronResources.pointsTo(href, base, file, part))) {
                            throw notRead(href);
                        }
                        return resolver.resolve(href, base);
                    })
                    .transformerFactoryCustomizer(SchematronServiceImpl::isolate)
                    .useCache(false).build().isValidSchematron();
            String reason = SchematronCompileErrors.describe();
            return valid ? java.util.Optional.empty()
                    : java.util.Optional.of(reason != null ? reason : "the Schematron does not compile");
        } catch (RuntimeException e) {
            String reason = SchematronCompileErrors.textOf(e);
            return java.util.Optional.of(reason != null ? reason : e.getClass().getSimpleName());
        } finally {
            SchematronCompileErrors.reset();
        }
    }

    /**
     * One isolated run of a Schematron.
     *
     * @param findings     what it reports
     * @param firedRules   how many rules matched a node: without one, no finding means nothing
     * @param notRunReason why it did not compile or run, or {@code null}
     */
    public record IsolatedRun(List<SchematronValidationError> findings, int firedRules, String notRunReason) {
        public boolean ran() {
            return notRunReason == null;
        }
    }

    /**
     * Runs a Schematron that nobody has approved yet, for example one a model wrote: it sees the document and nothing
     * else ({@link SaxonResourceAccess#selfContained}, no Java properties), also while it is compiled. Nothing is cached.
     * The caller limits the time.
     */
    public static IsolatedRun runIsolated(String xml, String schematron) {
        File nowhere = new File(System.getProperty("java.io.tmpdir"), "untitled.sch");
        SchematronCompileErrors.reset();
        SchematronResources.reset();
        try {
            SchematronOutputType svrl = configure(SchematronResourceSchXslt2.builder(
                    SchematronSource.of(nowhere, schematron)), nowhere)
                    // without one, ph-schematron reads files with its own, past the configuration
                    .uriResolver((href, base) -> {
                        throw notRead(href);
                    })
                    .transformerFactoryCustomizer(SchematronServiceImpl::isolate)
                    .useCache(false).build().applySchematronValidationToSVRL(secureSource(xml));
            if (svrl == null) {
                String reason = SchematronCompileErrors.describe();
                return new IsolatedRun(List.of(), 0, reason != null ? reason : "the Schematron does not compile");
            }
            int fired = (int) svrl.getActivePatternOrActiveGroupAndFiredRule().stream()
                    .filter(com.helger.schematron.svrl.jaxb.FiredRule.class::isInstance).count();
            return new IsolatedRun(findings(svrl), fired, null);
        } catch (Exception e) {
            String reason = SchematronCompileErrors.textOf(e);
            return new IsolatedRun(List.of(), 0, reason != null ? reason : e.getClass().getSimpleName());
        } finally {
            SchematronCompileErrors.reset();
            SchematronResources.reset();
        }
    }

    private static javax.xml.transform.TransformerException notRead(String href) {
        return new javax.xml.transform.TransformerException(SaxonResourceAccess.NOT_READ + ": " + href);
    }

    private static void isolate(javax.xml.transform.TransformerFactory factory) {
        if (!(factory instanceof net.sf.saxon.TransformerFactoryImpl saxon)) {
            throw new IllegalStateException("cannot isolate " + factory.getClass().getName());
        }
        SaxonResourceAccess.selfContained(saxon.getConfiguration());
        // else system-property() reads Java properties
        saxon.getConfiguration().setConfigurationProperty(net.sf.saxon.lib.Feature.ALLOW_EXTERNAL_FUNCTIONS, false);
    }

    private static SchematronResourceSchXslt2.Builder builder0(File schematronFile) {
        return configure(SchematronResourceSchXslt2.builder(SchematronSource.of(schematronFile)), schematronFile);
    }

    private static SchematronResourceSchXslt2.Builder configure(SchematronResourceSchXslt2.Builder builder,
                                                                File schematronFile) {
        return builder
                // ph-schematron only logs why a Schematron does not compile: keep it for the user's message
                .errorListener(SchematronCompileErrors.LISTENER)
                // an assertion without @severity is an error (SchXslt2's own default is "fatal"); a report
                // without one stays a warning (toError) - the severity attribute is only copied when set
                .parameter(SCHXSLT + "default-severity", "error")
                // a dynamic error (a doc() that cannot be read, a type error) fails the run as before,
                // instead of an svrl:error element the report would silently carry
                .parameter(SCHXSLT + "handle-dynamic-errors", Boolean.FALSE)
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
                .transformerFactoryCustomizer(SchematronServiceImpl::secure);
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
        return validateXmlWithSvrl(xmlContent, schematronFile, SchematronOptions.of(binding));
    }

    @Override
    public SchematronReport validateXmlWithSvrl(String xmlContent, File schematronFile, SchematronOptions options)
            throws SchematronLoadException {
        if (xmlContent == null || xmlContent.trim().isEmpty()) {
            return new SchematronReport(List.of(new SchematronValidationError(
                    "XML content is null or empty", null, null, 0, 0, "error")), null);
        }
        requireExistingSchematron(schematronFile);
        try {
            return performValidationWithSvrl(secureSource(xmlContent), schematronFile, options);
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
        if (ISO_SCHEMATRON_NS.equals(root.getNamespaceURI()) && "library".equals(root.getLocalPart())) {
            throw new NotIsoSchematronException(org.fxt.freexmltoolkit.i18n.I18n.t("SchematronServiceImpl.library", name));
        }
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
        return performValidationWithSvrl(xmlSource, schematronFile, SchematronOptions.DEFAULT);
    }

    private SchematronReport performValidationWithSvrl(Source xmlSource, File schematronFile,
            SchematronOptions options) throws SchematronLoadException {
        requireIsoSchematron(schematronFile);
        SchematronOptions effective = options == null ? SchematronOptions.DEFAULT : options;
        CachedResource compiled = resource(schematronFile, effective);
        requireResolvedReferences(schematronFile, compiled.declarations());
        requireKnownPhase(schematronFile, effective.phase(), compiled.declarations());
        SchematronOutputType svrl;
        SchematronResources.reset();
        SchematronCompileErrors.reset();
        try {
            svrl = compiled.resource().applySchematronValidationToSVRL(xmlSource);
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
            SchematronResourceException resource = SchematronResources.exception(
                    SchematronCompileErrors.first(), schematronFile);
            if (resource != null) {
                throw resource;
            }
            String reason = SchematronCompileErrors.describe();
            if (reason != null) {
                compiled.failure().compareAndSet(null, reason);
            }
            reason = compiled.failure().get();
            throw new SchematronLoadException("Failed to compile Schematron file: "
                    + schematronFile.getAbsolutePath() + ". "
                    + (reason != null ? "Reason: " + reason
                            : "The file may not be valid XML or contains invalid rules."));
        }

        List<SchematronValidationError> validationEvents = findings(svrl);

        String svrlString = null;
        try {
            // unvalidated for the same reason as validateSVRL(false) above
            svrlString = new SVRLMarshaller().setUseSchema(false).getAsString(svrl);
        } catch (Exception e) {
            logger.warn("Could not marshal SVRL report for {}: {}", schematronFile, e.getMessage());
        }
        return new SchematronReport(validationEvents, svrlString);
    }

    /**
     * The findings of a report: every failed assert (in document order), then every successful report. Read
     * from the raw SVRL elements, which carry what ph-schematron's message wrappers drop ({@code @severity} of
     * ISO Schematron 2025, {@code @flag}, the properties) and are preceded by the pattern / group and rule
     * they belong to.
     */
    static List<SchematronValidationError> findings(SchematronOutputType svrl) {
        List<SchematronValidationError> asserts = new ArrayList<>();
        List<SchematronValidationError> reports = new ArrayList<>();
        String patternId = null;
        com.helger.schematron.svrl.jaxb.FiredRule rule = null;
        for (Object item : svrl.getActivePatternOrActiveGroupAndFiredRule()) {
            if (item instanceof com.helger.schematron.svrl.jaxb.Active active) {
                patternId = active.getId();
                rule = null;
            } else if (item instanceof com.helger.schematron.svrl.jaxb.FiredRule fired) {
                rule = fired;
            } else if (item instanceof com.helger.schematron.svrl.jaxb.FailedAssert failed) {
                asserts.add(toError(failed, Kind.ASSERT, "error", patternId, rule));
            } else if (item instanceof com.helger.schematron.svrl.jaxb.SuccessfulReport report) {
                reports.add(toError(report, Kind.REPORT, "warning", patternId, rule));
            }
        }
        List<SchematronValidationError> all = new ArrayList<>(asserts);
        all.addAll(reports);
        return all;
    }

    /**
     * How serious a finding is: its {@code @severity} (ISO Schematron 2025: info, warning, error, fatal), else
     * its {@code @role} (the older convention), else the default - error for a failed assert, warning for
     * a successful report.
     */
    static String severityOf(String severity, String role, String defaultSeverity) {
        if (severity != null && !severity.isBlank()) {
            String value = severity.strip().toLowerCase(java.util.Locale.ROOT);
            return switch (value) {
                case "info", "warning", "error", "fatal" -> value;
                default -> defaultSeverity;
            };
        }
        return role != null && !role.isEmpty() ? role : defaultSeverity;
    }

    private static SchematronValidationError toError(com.helger.schematron.svrl.jaxb.AssertionMessage message,
                                                     Kind kind, String defaultSeverity, String patternId,
                                                     com.helger.schematron.svrl.jaxb.FiredRule rule) {
        List<Diagnostic> diagnostics = new ArrayList<>();
        for (com.helger.schematron.svrl.jaxb.DiagnosticReference d : message.getDiagnosticReference()) {
            diagnostics.add(new Diagnostic(d.getDiagnostic(), d.getRole(), textOf(d.getText())));
        }
        List<Property> properties = new ArrayList<>();
        for (com.helger.schematron.svrl.jaxb.PropertyReference p : message.getPropertyReference()) {
            properties.add(new Property(p.getProperty(), p.getRole(), p.getScheme(), textOf(p.getText())));
        }
        String text = SVRLHelper.getAsString(message.getText());
        return new SchematronValidationError(
                text != null ? text.trim() : "",
                message.getTest(),
                message.getLocation(),
                0, 0,
                severityOf(message.getSeverity(), message.getRole(), defaultSeverity),
                kind,
                message.getId(),
                message.getRole(),
                message.getFlag().isEmpty() ? null : String.join(" ", message.getFlag()),
                patternId,
                rule == null ? null : rule.getId(),
                rule == null ? null : rule.getContext(),
                diagnostics,
                properties);
    }

    private static String textOf(com.helger.schematron.svrl.jaxb.Text text) {
        String value = text == null ? null : SVRLHelper.getAsString(text);
        return value == null ? "" : value.strip().replaceAll("\\s+", " ");
    }

    /**
     * Rejects a schema whose phases, diagnostics or properties references do not resolve (see
     * {@link SchematronDeclarations}): the compiler would silently ignore them.
     */
    static void requireResolvedReferences(File schematronFile, SchematronDeclarations declarations)
            throws SchematronLoadException {
        if (!declarations.problems().isEmpty()) {
            throw new SchematronLoadException(org.fxt.freexmltoolkit.i18n.I18n.t(
                    "SchematronServiceImpl.unresolved-references", schematronFile.getName(),
                    String.join(" ", declarations.problems())));
        }
    }

    /**
     * Rejects a phase the schema does not declare: SchXslt2 would silently run no pattern at all. The phases of
     * included files and libraries count too.
     */
    static void requireKnownPhase(File schematronFile, String phase, SchematronDeclarations declarations)
            throws SchematronLoadException {
        if (phase == null || SchematronOptions.DEFAULT_PHASE.equals(phase) || SchematronOptions.ALL_PHASES.equals(phase)
                || SchematronOptions.ANY_PHASE.equals(phase)) {
            return;
        }
        java.util.Set<String> phases = declarations.phases();
        if (!phases.contains(phase)) {
            throw new SchematronLoadException(org.fxt.freexmltoolkit.i18n.I18n.t("SchematronServiceImpl.unknown-phase",
                    schematronFile.getName(), phase,
                    phases.isEmpty() ? "-" : String.join(", ", new java.util.TreeSet<>(phases))));
        }
    }

    @Override
    public SchematronValidationResult validateXmlWithSchematron(File xmlFile, File schematronFile) throws SchematronLoadException {
        SchematronValidationResult result = new SchematronValidationResult();
        List<SchematronValidationError> errors = validateXmlFile(xmlFile, schematronFile);
        for (SchematronValidationError error : errors) {
            if ("error".equalsIgnoreCase(error.severity()) || "fatal".equalsIgnoreCase(error.severity())) {
                result.addError(error.message());
            } else if ("warning".equalsIgnoreCase(error.severity()) || "info".equalsIgnoreCase(error.severity())) {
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
