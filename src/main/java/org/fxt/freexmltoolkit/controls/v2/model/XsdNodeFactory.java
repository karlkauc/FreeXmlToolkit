package org.fxt.freexmltoolkit.controls.v2.model;

import java.io.File;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.ConnectionService;
import org.fxt.freexmltoolkit.service.NamespaceSchemaDownloader;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXParseException;

/**
 * Factory for creating XSD model instances from XSD files or strings using the XsdNode hierarchy.
 * This factory parses XSD schemas using DOM and creates the internal XsdNode-based model representation.
 *
 * <p>This factory creates the new XsdNode-based object hierarchy (XsdSchema, XsdElement, etc.)
 * which supports PropertyChangeSupport and unified parent-child relationships.</p>
 *
 * <p>Multi-file support: When parsing XSD schemas with xs:include statements, this factory
 * tracks which file each node comes from using {@link IncludeTracker} and {@link IncludeSourceInfo}.
 * This enables the serializer to write changes back to the correct source files.</p>
 *
 * @since 2.0
 */
public class XsdNodeFactory {

    private static final Logger logger = LogManager.getLogger(XsdNodeFactory.class);

    private static final String CIRCULAR_INCLUDE = "Circular include detected";
    private static final String REMOTE_NOT_DOWNLOADED = "Remote schema not downloaded yet";
    private static final String XSD_NAMESPACE = "http://www.w3.org/2001/XMLSchema";

    /**
     * Tracks schema files that are currently being processed to prevent circular includes.
     */
    private final Set<Path> includeStack = new HashSet<>();
    private final Set<Path> processedIncludes = new HashSet<>();
    private final java.util.Map<String, XsdSchema> importedSchemas = new java.util.HashMap<>(); // Cache for imported schemas
    private Path currentSchemaFile;

    /**
     * An xs:import encountered during parsing, remembered together with the base directory
     * of the file that declared it (main schema or an xs:include'd file), so relative
     * schemaLocations resolve against the declaring file rather than the root schema.
     */
    record PendingImport(XsdSchemaReference node, Path declaringBaseDir, String declaringBaseUrl) {
    }

    private final java.util.List<PendingImport> pendingImports = new java.util.ArrayList<>();

    /**
     * Shared state for transitive import resolution. Null until the root factory creates it
     * in {@link #fromDocument}; child factories spawned for imported schemas receive the
     * root's context (and a depth &gt; 0) before parsing.
     */
    private ImportResolutionContext importContext;

    /**
     * URL of the remote schema file being parsed, null for a local one. Its file on disk is a cache
     * entry named after a hash, so relative locations must resolve against this URL instead.
     */
    private String remoteBaseUrl;

    /** Remote includes found while the root is parsed, before its resolution context exists. */
    private final java.util.Set<String> deferredIncludeUrls = new java.util.LinkedHashSet<>();

    /** Replaces the shared schema cache; set by tests, which must not reach the network. */
    private org.fxt.freexmltoolkit.service.SchemaResourceCache schemaCacheOverride;
    private int importDepth;

    /**
     * Tracks the include hierarchy and assigns source info to parsed nodes.
     * Initialized when loading from a file path.
     */
    private IncludeTracker includeTracker;

    /**
     * Flag to control whether include structure is preserved for multi-file serialization.
     * When true (default), nodes are tagged with their source file information.
     */
    private boolean preserveIncludeStructure = true;

    /**
     * Flag to control whether imports whose schemaLocation cannot be resolved locally
     * may be resolved by looking up the schema under the import's namespace URL.
     * Enabled by default; the test suite disables it globally via the system property
     * {@code fxt.schema.namespaceFallback=false} to avoid network access (individual
     * tests re-enable it with an injected downloader).
     */
    private boolean remoteNamespaceFallbackEnabled =
            Boolean.parseBoolean(System.getProperty("fxt.schema.namespaceFallback", "true"));

    /**
     * Flag to control whether import resolution may download remote schemas. When false,
     * remote imports resolve from the local schema cache only and everything that would
     * need the network is reported by {@link #getDeferredRemoteLookups()} instead. Callers
     * on the UI thread disable it so a slow or unreachable server cannot block the UI.
     */
    private boolean remoteDownloadsAllowed = true;

    /**
     * Lazily created downloader for the namespace-URL fallback (avoids loading the
     * schema cache index for schemas without imports). Tests may inject a stub.
     */
    private NamespaceSchemaDownloader namespaceSchemaDownloader;

    /**
     * Creates an XSD model from a file.
     *
     * @param xsdFile the XSD file to parse
     * @return the parsed XSD schema model
     * @throws Exception if parsing fails
     */
    public XsdSchema fromFile(File xsdFile) throws Exception {
        return fromFile(xsdFile.toPath());
    }

    /**
     * Creates an XSD model from a file path.
     *
     * @param xsdFile the XSD file path to parse
     * @return the parsed XSD schema model
     * @throws Exception if parsing fails
     */
    public XsdSchema fromFile(Path xsdFile) throws Exception {
        Path absoluteFile = xsdFile.toAbsolutePath().normalize();
        String content = Files.readString(absoluteFile);
        Path previousRoot = currentSchemaFile;
        currentSchemaFile = absoluteFile;

        // Initialize include tracker for multi-file support
        if (preserveIncludeStructure) {
            includeTracker = new IncludeTracker(absoluteFile);
        }

        try {
            XsdSchema schema = fromString(content, absoluteFile.getParent());

            // Set the main schema path for multi-file tracking
            schema.setMainSchemaPath(absoluteFile);

            return schema;
        } finally {
            currentSchemaFile = previousRoot;
        }
    }

    /**
     * Sets whether include structure should be preserved for multi-file serialization.
     *
     * @param preserveIncludeStructure true to track source files, false to flatten
     */
    public void setPreserveIncludeStructure(boolean preserveIncludeStructure) {
        this.preserveIncludeStructure = preserveIncludeStructure;
    }

    /**
     * Checks if include structure preservation is enabled.
     *
     * @return true if source tracking is enabled
     */
    public boolean isPreserveIncludeStructure() {
        return preserveIncludeStructure;
    }

    /**
     * Sets whether imports with locally unresolvable schemaLocations may be resolved
     * by looking up the schema under the import's namespace URL.
     *
     * @param enabled true to allow the namespace-URL fallback (default), false to disable
     */
    public void setRemoteNamespaceFallbackEnabled(boolean enabled) {
        this.remoteNamespaceFallbackEnabled = enabled;
    }

    /**
     * Enables or disables network access during import resolution. With downloads disabled,
     * remote imports are resolved from the local schema cache only.
     *
     * @param allowed true to allow downloads (default), false for cache-only resolution
     */
    public void setRemoteDownloadsAllowed(boolean allowed) {
        this.remoteDownloadsAllowed = allowed;
    }

    /**
     * Returns the schema URLs and namespaces that the last parse could not resolve because
     * downloads were disabled and the local cache had no copy.
     *
     * @return the skipped remote lookups, empty if nothing was skipped
     */
    public java.util.Set<String> getDeferredRemoteLookups() {
        return importContext == null
                ? java.util.Set.of()
                : java.util.Set.copyOf(importContext.deferredRemoteLookups());
    }

    /**
     * Uses the given schema cache instead of the shared one.
     *
     * @param cache the cache to use
     */
    void setSchemaCache(org.fxt.freexmltoolkit.service.SchemaResourceCache cache) {
        this.schemaCacheOverride = cache;
    }

    /**
     * Injects the downloader used for the namespace-URL fallback (used by tests).
     *
     * @param downloader the downloader to use, or null to create one lazily on first use
     */
    public void setNamespaceSchemaDownloader(NamespaceSchemaDownloader downloader) {
        this.namespaceSchemaDownloader = downloader;
    }

    /**
     * Creates an XSD model from a string.
     *
     * @param xsdContent the XSD content as string
     * @return the parsed XSD schema model
     * @throws Exception if parsing fails
     */
    public XsdSchema fromString(String xsdContent) throws Exception {
        return fromString(xsdContent, null);
    }

    /** Removes a leading UTF-8 BOM (U+FEFF) so character-stream parsing does not fail on it. */
    private static String stripLeadingBom(String content) {
        return (content != null && !content.isEmpty() && content.charAt(0) == '﻿')
                ? content.substring(1) : content;
    }

    /**
     * An {@link ErrorHandler} that routes parse problems to the logger and re-throws fatal
     * errors, instead of the default JAXP handler that prints to {@code System.err}. Callers
     * already convert the thrown exception into a user-facing message, so this keeps the
     * console clean while preserving the failure.
     */
    private static final ErrorHandler QUIET_ERROR_HANDLER = new ErrorHandler() {
        @Override
        public void warning(SAXParseException e) {
            logger.debug("XSD parse warning: {}", e.getMessage());
        }

        @Override
        public void error(SAXParseException e) {
            logger.debug("XSD parse error: {}", e.getMessage());
        }

        @Override
        public void fatalError(SAXParseException e) throws SAXParseException {
            logger.debug("XSD parse fatal error: {}", e.getMessage());
            throw e;
        }
    };

    /**
     * Creates an XSD model from a string with optional base directory for resolving schema references.
     *
     * @param xsdContent   the XSD content as string
     * @param baseDirectory optional base directory used to resolve xs:include locations (can be null)
     * @return the parsed XSD schema model
     * @throws Exception if parsing fails
     */
    public XsdSchema fromString(String xsdContent, Path baseDirectory) throws Exception {
        return fromStringWithSchemaFile(xsdContent, null, baseDirectory);
    }

    /**
     * Creates an XSD model from a string with support for multi-file include tracking.
     * <p>
     * This method is useful when the XSD content comes from an edited text area but we still
     * know the original file path. It enables proper source tracking for nodes from xs:include files.
     *
     * @param xsdContent      the XSD content as string
     * @param mainSchemaFile  the path to the main schema file (for include tracking, can be null)
     * @param baseDirectory   optional base directory used to resolve xs:include locations (can be null)
     * @return the parsed XSD schema model
     * @throws Exception if parsing fails
     */
    public XsdSchema fromStringWithSchemaFile(String xsdContent, Path mainSchemaFile, Path baseDirectory) throws Exception {
        DocumentBuilderFactory factory = org.fxt.freexmltoolkit.util.SecureXmlFactory.createSecureDocumentBuilderFactory();
        factory.setNamespaceAware(true);
        DocumentBuilder builder = factory.newDocumentBuilder();
        builder.setErrorHandler(QUIET_ERROR_HANDLER);
        // A UTF-8 BOM (U+FEFF) is auto-detected only on byte streams; on a character
        // stream it is treated as content and yields "Content is not allowed in prolog".
        // Files read via Files.readString(..., UTF_8) keep the BOM, so strip it here.
        String content = stripLeadingBom(xsdContent);
        Document document = builder.parse(new InputSource(new StringReader(content)));

        return fromDocument(document, mainSchemaFile, baseDirectory);
    }

    /**
     * The document is not an XML Schema: its root is not {@code xs:schema} (another XML file bound as a
     * schema, or a schema in the wrong namespace). The user's file, not an application error.
     */
    public static final class NotASchemaException extends IllegalArgumentException
            implements org.fxt.freexmltoolkit.service.telemetry.UserInputFailure {
        private static final long serialVersionUID = 1L;

        NotASchemaException(String namespace, String localName) {
            super("Root element must be xs:schema, found <" + localName + ">"
                    + (namespace == null || namespace.isEmpty() ? "" : " in namespace " + namespace));
        }
    }

    /**
     * Creates an XSD model directly from an XML Document.
     *
     * @param document        the XSD XML document
     * @param mainSchemaFile  the path to the main schema file (for include tracking, can be null)
     * @param baseDirectory   optional base directory used to resolve xs:include locations (can be null)
     * @return the parsed XSD schema model
     * @throws Exception if parsing fails
     */
    public XsdSchema fromDocument(Document document, Path mainSchemaFile, Path baseDirectory) throws Exception {
        // Initialize include tracker if we have a main schema file and tracking is enabled
        if (mainSchemaFile != null && preserveIncludeStructure) {
            currentSchemaFile = mainSchemaFile.toAbsolutePath().normalize();
            includeTracker = new IncludeTracker(currentSchemaFile);
            logger.debug("Include tracking enabled for schema: {}", currentSchemaFile);
        }
        DocumentBuilderFactory factory = org.fxt.freexmltoolkit.util.SecureXmlFactory.createSecureDocumentBuilderFactory();
        factory.setNamespaceAware(true);

        Element schemaElement = document.getDocumentElement();
        if (!isXsdElement(schemaElement, "schema")) {
            throw new NotASchemaException(schemaElement.getNamespaceURI(), schemaElement.getNodeName());
        }

        includeStack.clear();
        processedIncludes.clear();
        pendingImports.clear();
        importedSchemas.clear();
        deferredIncludeUrls.clear();
        if (currentSchemaFile != null) {
            processedIncludes.add(currentSchemaFile);
        }

        XsdSchema schema = parseSchema(schemaElement, baseDirectory, factory);

        // Capture leading comments (comments before the schema element)
        NodeList documentChildren = document.getChildNodes();
        for (int i = 0; i < documentChildren.getLength(); i++) {
            Node node = documentChildren.item(i);
            if (node.getNodeType() == Node.COMMENT_NODE) {
                schema.addLeadingComment(node.getNodeValue());
            } else if (node == schemaElement) {
                // Stop when we reach the schema element
                break;
            }
        }

        // Process imports after the schema is fully parsed. The root factory (depth 0)
        // starts a fresh resolution context per parse; child factories spawned for
        // imported schemas keep the shared context they were injected with.
        if (importDepth == 0) {
            importContext = new ImportResolutionContext(schema, remoteNamespaceFallbackEnabled,
                    remoteDownloadsAllowed, namespaceSchemaDownloader);
            if (schemaCacheOverride != null) {
                importContext.useSchemaCache(schemaCacheOverride);
            }
            deferredIncludeUrls.forEach(importContext::deferRemoteLookup);
            if (currentSchemaFile != null) {
                // Seed the resolution stack with the root schema itself so an import chain
                // leading back to the root file is detected as a circular import.
                importContext.push(canonicalKeyForFile(currentSchemaFile));
            }
        }
        processImports(schema);

        // Set main schema path if we have include tracking
        if (currentSchemaFile != null) {
            schema.setMainSchemaPath(currentSchemaFile);
        }

        return schema;
    }

    private XsdSchema parseSchema(Element schemaElement, Path baseDirectory, DocumentBuilderFactory factory) {
        XsdSchema schema = new XsdSchema();

        // Parse schema attributes
        if (schemaElement.hasAttribute("targetNamespace")) {
            schema.setTargetNamespace(schemaElement.getAttribute("targetNamespace"));
        }

        if (schemaElement.hasAttribute("elementFormDefault")) {
            schema.setElementFormDefault(schemaElement.getAttribute("elementFormDefault"));
        }

        if (schemaElement.hasAttribute("attributeFormDefault")) {
            schema.setAttributeFormDefault(schemaElement.getAttribute("attributeFormDefault"));
        }

        if (schemaElement.hasAttribute("version")) {
            schema.setVersion(schemaElement.getAttribute("version"));
        }

        // Parse namespace declarations and additional attributes
        NamedNodeMap attributes = schemaElement.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            Node attr = attributes.item(i);
            String attrName = attr.getNodeName();
            if (attrName.startsWith("xmlns:")) {
                String prefix = attrName.substring(6);
                schema.addNamespace(prefix, attr.getNodeValue());
            } else if (attrName.equals("xmlns")) {
                schema.addNamespace("", attr.getNodeValue());
            } else if (!isStandardSchemaAttribute(attrName)) {
                // Store additional attributes like vc:minVersion, finalDefault, blockDefault, etc.
                schema.setAdditionalAttribute(attrName, attr.getNodeValue());
            }
        }

        parseSchemaChildren(schemaElement, schema, baseDirectory, factory, true);
        return schema;
    }

    /**
     * Parses child nodes of a schema (or included schema) and attaches them to the provided parent schema.
     * When include tracking is enabled, each node is tagged with its source file information.
     *
     * @param schemaElement             the schema DOM element to parse
     * @param schema                    the schema to add components to
     * @param baseDirectory             the base directory for resolving relative paths
     * @param factory                   the document builder factory
     * @param addSchemaDirectivesAsNodes if true, xs:include/xs:import/xs:redefine/xs:override directives
     *                                   are added as child nodes to the schema; if false, they are only
     *                                   processed (inlined) but not added as nodes. This should be false
     *                                   when parsing included schemas to avoid duplicating directives.
     */
    private void parseSchemaChildren(Element schemaElement, XsdSchema schema, Path baseDirectory,
                                     DocumentBuilderFactory factory, boolean addSchemaDirectivesAsNodes) {
        NodeList children = schemaElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);

            // Handle comment nodes
            if (child.getNodeType() == Node.COMMENT_NODE) {
                XsdComment comment = new XsdComment(child.getNodeValue());
                tagNodeWithSourceInfo(comment);
                schema.addChild(comment);
                continue;
            }

            if (child.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }

            Element childElement = (Element) child;

            if (isXsdElement(childElement, "element")) {
                XsdElement element = parseElement(childElement);
                tagNodeWithSourceInfo(element);
                schema.addChild(element);
            } else if (isXsdElement(childElement, "complexType")) {
                XsdComplexType complexType = parseComplexType(childElement);
                tagNodeWithSourceInfo(complexType);
                schema.addChild(complexType);
            } else if (isXsdElement(childElement, "simpleType")) {
                XsdSimpleType simpleType = parseSimpleType(childElement);
                tagNodeWithSourceInfo(simpleType);
                schema.addChild(simpleType);
            } else if (isXsdElement(childElement, "group")) {
                XsdGroup group = parseGroup(childElement);
                tagNodeWithSourceInfo(group);
                schema.addChild(group);
            } else if (isXsdElement(childElement, "attributeGroup")) {
                XsdAttributeGroup attributeGroup = parseAttributeGroup(childElement);
                tagNodeWithSourceInfo(attributeGroup);
                schema.addChild(attributeGroup);
            } else if (isXsdElement(childElement, "attribute")) {
                // Global attribute declaration (referenced via <xs:attribute ref="..."/>)
                XsdAttribute attribute = parseAttribute(childElement);
                tagNodeWithSourceInfo(attribute);
                schema.addChild(attribute);
            } else if (isXsdElement(childElement, "annotation")) {
                // A schema-level annotation is a positioned node of its own
                XsdAnnotation annotation = new XsdAnnotation();
                parseAnnotation(childElement, annotation);
                tagNodeWithSourceInfo(annotation);
                schema.addChild(annotation);
            } else if (isXsdElement(childElement, "notation")) {
                XsdNotation notation = parseNotation(childElement);
                tagNodeWithSourceInfo(notation);
                schema.addChild(notation);
            } else if (isXsdElement(childElement, "defaultOpenContent")) {
                XsdDefaultOpenContent openContent = parseDefaultOpenContent(childElement);
                tagNodeWithSourceInfo(openContent);
                schema.addChild(openContent);
            } else if (isXsdElement(childElement, "import")) {
                XsdImport xsdImport = parseImport(childElement);
                tagNodeWithSourceInfo(xsdImport);
                // Only add import directives as nodes for the main schema, not for included schemas
                if (addSchemaDirectivesAsNodes) {
                    schema.addChild(xsdImport);
                }
                // Always queue the import for resolution — including imports declared inside
                // xs:include'd files. The declaring file's base directory is remembered so
                // relative schemaLocations resolve against it, not against the root schema.
                pendingImports.add(new PendingImport(xsdImport, declaringBaseDir(baseDirectory), remoteBaseUrl));
            } else if (isXsdElement(childElement, "include")) {
                XsdInclude xsdInclude = parseInclude(childElement);
                tagNodeWithSourceInfo(xsdInclude);
                // Only add include directives as nodes for the main schema, not for included schemas
                if (addSchemaDirectivesAsNodes) {
                    schema.addChild(xsdInclude);
                }
                // Always process (inline) the include, regardless of whether it's added as a node
                inlineSchemaReference(childElement, baseDirectory, schema, factory, xsdInclude);
                // The node of a nested include leaves with this loop, so its failure stays on the schema.
                // A cycle is legal XSD: the file's content is on its way in, nothing is missing.
                if (!addSchemaDirectivesAsNodes && xsdInclude.getResolutionError() != null
                        && !CIRCULAR_INCLUDE.equals(xsdInclude.getResolutionError())) {
                    schema.addNestedIncludeFailure(xsdInclude.getSchemaLocation(), xsdInclude.getResolutionError());
                }
            } else if (isXsdElement(childElement, "redefine")) {
                XsdRedefine xsdRedefine = parseRedefine(childElement);
                tagNodeWithSourceInfo(xsdRedefine);
                // Unlike an include's other directives this one stays a node inside an included
                // file too: its definitions take effect, and the node's source keeps it out of saves.
                schema.addChild(xsdRedefine);
                pendingImports.add(new PendingImport(xsdRedefine, declaringBaseDir(baseDirectory), remoteBaseUrl));
            } else if (isXsdElement(childElement, "override")) {
                XsdOverride xsdOverride = parseOverride(childElement);
                tagNodeWithSourceInfo(xsdOverride);
                schema.addChild(xsdOverride); // as for xs:redefine above
                pendingImports.add(new PendingImport(xsdOverride, declaringBaseDir(baseDirectory), remoteBaseUrl));
            }
        }
    }

    /** @return the directory relative locations of the file being parsed resolve against */
    private Path declaringBaseDir(Path baseDirectory) {
        return baseDirectory != null ? baseDirectory
                : currentSchemaFile != null ? currentSchemaFile.getParent() : null;
    }

    /**
     * Tags a node with the current source file information from the include tracker.
     * This method recursively tags all descendants with the same source info.
     *
     * @param node the node to tag
     */
    private void tagNodeWithSourceInfo(XsdNode node) {
        if (node == null || includeTracker == null || !preserveIncludeStructure) {
            logger.trace("Skipping source info tagging: node={}, includeTracker={}, preserveIncludeStructure={}",
                node != null ? node.getName() : "null",
                includeTracker != null ? "present" : "null",
                preserveIncludeStructure);
            return;
        }

        var sourceInfo = includeTracker.getCurrentSourceInfo();
        logger.debug("Tagging node '{}' ({}) with sourceInfo: {}",
            node.getName(),
            node.getClass().getSimpleName(),
            sourceInfo);
        includeTracker.tagNodeRecursively(node);
    }

    /**
     * Resolves xs:include references by loading the referenced schema and adding its top-level components
     * to the current schema. This keeps the visual tree functional even when schemas are split across files.
     *
     * <p>When include tracking is enabled, nodes parsed from the included file are tagged with their
     * source information, enabling multi-file serialization.</p>
     *
     * @param directiveElement the xs:include DOM element
     * @param baseDirectory    the base directory for resolving relative paths
     * @param targetSchema     the schema to add components to
     * @param factory          the document builder factory
     * @param xsdInclude       the XsdInclude model node for tracking
     */
    private void inlineSchemaReference(Element directiveElement, Path baseDirectory, XsdSchema targetSchema,
                                       DocumentBuilderFactory factory, XsdInclude xsdInclude) {
        if ((baseDirectory == null && remoteBaseUrl == null) || factory == null) {
            if (xsdInclude != null) {
                xsdInclude.markResolutionFailed("the schema has no file location to resolve it against");
            }
            return;
        }

        String schemaLocation = directiveElement.getAttribute("schemaLocation");
        if (schemaLocation == null || schemaLocation.isBlank()) {
            logger.warn("Encountered xs:include without schemaLocation. Skipping.");
            if (xsdInclude != null) {
                xsdInclude.markResolutionFailed("No schemaLocation attribute");
            }
            return;
        }

        Path resolvedPath;
        String includeUrl = null;
        if (schemaLocation.contains("://") || remoteBaseUrl != null) {
            String url;
            try {
                url = remoteLocation(schemaLocation, remoteBaseUrl);
            } catch (IllegalArgumentException e) {
                logger.warn("Refusing include '{}': {}", schemaLocation, e.getMessage());
                if (xsdInclude != null) {
                    xsdInclude.markResolutionFailed(e.getMessage());
                }
                return;
            }
            Path localCopy = org.fxt.freexmltoolkit.service.LocalSchemaCopies.existing(baseDirectory, schemaLocation, null).orElse(null);
            resolvedPath = localCopy != null ? localCopy : resolveIncludeViaLibrary(url, baseDirectory);
            if (localCopy != null) {
                includeUrl = url; // nested references of the copy still follow the URL
                logger.info("Resolved include '{}' from its local copy: {}", url, localCopy);
            } else if (resolvedPath == null) {
                try {
                    resolvedPath = cachedRemoteInclude(url);
                } catch (Exception e) {
                    logger.warn("Could not load remote include '{}': {}", url, e.getMessage());
                    if (xsdInclude != null) {
                        xsdInclude.markResolutionFailed("Download failed: " + e.getMessage());
                    }
                    return;
                }
                if (resolvedPath == null) {
                    if (xsdInclude != null) {
                        xsdInclude.markResolutionFailed(REMOTE_NOT_DOWNLOADED);
                    }
                    return;
                }
                resolvedPath = org.fxt.freexmltoolkit.service.LocalSchemaCopies.localize(baseDirectory, schemaLocation, resolvedPath);
                includeUrl = url;
            } else {
                resolvedPath = org.fxt.freexmltoolkit.service.LocalSchemaCopies.localize(baseDirectory, schemaLocation, resolvedPath);
                logger.info("Resolved include '{}' via Schema Library: {}", url, resolvedPath);
            }
        } else {
            resolvedPath = baseDirectory.resolve(schemaLocation).normalize();
            // \\\\host\\share in a schema: not looked at unless the schema itself comes from that server
            if (!org.fxt.freexmltoolkit.util.LocalUris.isLocalPath(resolvedPath.toString())
                    || !Files.exists(resolvedPath)) {
                Path fromLibrary = resolveIncludeViaLibrary(schemaLocation, baseDirectory);
                if (fromLibrary != null) {
                    resolvedPath = org.fxt.freexmltoolkit.service.LocalSchemaCopies.localize(baseDirectory, schemaLocation, fromLibrary);
                }
            }
        }
        if (includeUrl == null) {
            targetSchema.addDependencyFile(resolvedPath); // a missing file too: it may appear later
        }
        if (!Files.exists(resolvedPath)) {
            logger.warn("Included schema '{}' not found relative to '{}'", schemaLocation, baseDirectory);
            if (xsdInclude != null) {
                xsdInclude.markResolutionFailed("File not found: " + resolvedPath);
            }
            return;
        }

        Path realPath;
        try {
            realPath = resolvedPath.toRealPath();
        } catch (Exception ex) {
            logger.warn("Failed to resolve real path for included schema '{}': {}", resolvedPath, ex.getMessage());
            if (xsdInclude != null) {
                xsdInclude.markResolutionFailed("Path resolution failed: " + ex.getMessage());
            }
            return;
        }

        if (processedIncludes.contains(realPath)) {
            logger.debug("Schema '{}' already processed. Skipping duplicate include.", realPath);
            // Mark the include as resolved even though we don't re-process it
            // This ensures duplicate includes in the main schema show as resolved
            if (xsdInclude != null) {
                xsdInclude.setResolvedPath(realPath);
                // Create a minimal schema reference to mark it as successfully resolved
                XsdSchema alreadyIncludedSchema = new XsdSchema();
                alreadyIncludedSchema.setMainSchemaPath(realPath);
                xsdInclude.setIncludedSchema(alreadyIncludedSchema);
            }
            return;
        }

        if (!includeStack.add(realPath)) {
            logger.warn("Circular include detected for '{}'. Skipping to prevent infinite recursion.", realPath);
            if (xsdInclude != null) {
                xsdInclude.markResolutionFailed(CIRCULAR_INCLUDE);
            }
            return;
        }

        try {
            DocumentBuilder includeBuilder = factory.newDocumentBuilder();
            includeBuilder.setErrorHandler(QUIET_ERROR_HANDLER);
            Document includedDocument = includeBuilder.parse(realPath.toFile());
            Element includedRoot = includedDocument.getDocumentElement();

            if (!isXsdElement(includedRoot, "schema")) {
                logger.warn("Included file '{}' does not contain an xs:schema root. Skipping.", realPath);
                if (xsdInclude != null) {
                    xsdInclude.markResolutionFailed("Not a valid XSD schema");
                }
                return;
            }

            // Set resolution info on the XsdInclude node
            if (xsdInclude != null) {
                xsdInclude.setResolvedPath(realPath);
            }
            targetSchema.addFileNamespaces(realPath, declaredNamespaces(includedRoot));

            // Push include context for source tracking
            if (includeTracker != null && preserveIncludeStructure && xsdInclude != null) {
                includeTracker.pushContext(xsdInclude, realPath);
            }

            String outerBaseUrl = remoteBaseUrl;
            remoteBaseUrl = includeUrl;
            try {
                Path nextBaseDir = realPath.getParent();

                // Track child count before parsing to register new nodes
                int childCountBefore = targetSchema.getChildren().size();

                // Parse included schema children with addSchemaDirectivesAsNodes=false
                // This ensures that xs:include/xs:import directives from included files
                // are processed (inlined) but NOT added as child nodes to the main schema.
                // Only the main schema's directives should appear as nodes.
                parseSchemaChildren(includedRoot, targetSchema, nextBaseDir, factory, false);

                // Register newly added nodes with the schema's include tracking
                if (preserveIncludeStructure && xsdInclude != null) {
                    java.util.List<XsdNode> allChildren = targetSchema.getChildren();
                    for (int i = childCountBefore; i < allChildren.size(); i++) {
                        XsdNode addedNode = allChildren.get(i);
                        targetSchema.registerNodeForInclude(addedNode, xsdInclude);
                    }
                }

                processedIncludes.add(realPath);

                // Mark include as successfully resolved
                if (xsdInclude != null) {
                    // Create a minimal schema representation for the included content
                    XsdSchema includedSchemaRef = new XsdSchema();
                    includedSchemaRef.setTargetNamespace(targetSchema.getTargetNamespace());
                    includedSchemaRef.setMainSchemaPath(realPath);
                    xsdInclude.setIncludedSchema(includedSchemaRef);
                }

                logger.debug("Successfully inlined schema from '{}' with {} new components",
                        realPath, targetSchema.getChildren().size() - childCountBefore);

            } finally {
                remoteBaseUrl = outerBaseUrl;
                // Pop include context
                if (includeTracker != null && preserveIncludeStructure && xsdInclude != null) {
                    includeTracker.popContext();
                }
            }
        } catch (Exception ex) {
            logger.warn("Failed to inline schema include '{}': {}", realPath, ex.getMessage());
            if (xsdInclude != null) {
                xsdInclude.markResolutionFailed("Parse error: " + ex.getMessage());
            }
        } finally {
            includeStack.remove(realPath);
        }
    }

    /** The xmlns declarations of an element, the default namespace under the empty prefix. */
    private static java.util.Map<String, String> declaredNamespaces(Element element) {
        java.util.Map<String, String> declared = new java.util.HashMap<>();
        NamedNodeMap attributes = element.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            Node attribute = attributes.item(i);
            String name = attribute.getNodeName();
            if (name.startsWith("xmlns:")) {
                declared.put(name.substring(6), attribute.getNodeValue());
            } else if (name.equals("xmlns")) {
                declared.put("", attribute.getNodeValue());
            }
        }
        return declared;
    }

    /**
     * Resolves a location found in a remote schema to the URL it names. A schema from the network
     * reaches other network files only: never a local file, whatever the location says.
     *
     * @param location the schemaLocation as written
     * @param baseUrl  URL of the declaring file, null if the location itself must be absolute
     * @return the absolute http(s) URL
     * @throws IllegalArgumentException if the location names anything else
     */
    private static String remoteLocation(String location, String baseUrl) {
        java.net.URI target;
        try {
            target = baseUrl != null ? java.net.URI.create(baseUrl).resolve(location.trim())
                    : java.net.URI.create(location.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid schema location: " + location, e);
        }
        String scheme = target.getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            throw new IllegalArgumentException("Only http(s) locations are supported here: " + location);
        }
        return target.toString();
    }

    /**
     * The local copy of a remote include, downloaded under the same rule as remote imports.
     *
     * @param url the include's URL
     * @return the cached file, or null if it is not cached and downloads are not allowed now
     * @throws java.io.IOException if the download fails
     */
    private Path cachedRemoteInclude(String url) throws java.io.IOException {
        org.fxt.freexmltoolkit.service.SchemaResourceCache cache = importContext != null
                ? importContext.schemaCache()
                : schemaCacheOverride != null ? schemaCacheOverride
                : org.fxt.freexmltoolkit.service.SchemaResourceCache.shared();
        boolean allowed = importContext != null ? importContext.isRemoteDownloadsAllowed() : remoteDownloadsAllowed;
        if (!allowed && !cache.isCached(url)) {
            if (importContext != null) {
                importContext.deferRemoteLookup(url);
            } else {
                deferredIncludeUrls.add(url);
            }
            return null;
        }
        return cache.getOrDownload(url, remoteBaseUrl);
    }

    /**
     * Library lookup for an xs:include: resolves the declared {@code schemaLocation} as a
     * catalog/user systemId (typically the remote URL an OASIS catalog rewrites to a local
     * file). Remote library entries are only downloaded when this factory's
     * {@code remoteNamespaceFallbackEnabled} flag is set. Returns null on a miss (never throws).
     *
     * @param schemaLocation the declared schemaLocation
     * @param baseDirectory  base directory of the declaring file, used as the base URI for
     *                       resolving a relative systemId
     * @return the resolved local file, or null if the library has no matching entry
     */
    private Path resolveIncludeViaLibrary(String schemaLocation, Path baseDirectory) {
        return org.fxt.freexmltoolkit.service.SchemaLibraryLookup.localFileFor(
                        org.fxt.freexmltoolkit.service.SchemaLibraryServiceImpl.shared(),
                        null, schemaLocation,
                        baseDirectory != null ? baseDirectory.toUri().toString() : null,
                        remoteNamespaceFallbackEnabled)
                .orElse(null);
    }

    /**
     * Parses an xs:element.
     */
    private XsdElement parseElement(Element elementNode) {
        String name = elementNode.getAttribute("name");
        String ref = elementNode.getAttribute("ref");

        // Element can have either 'name' or 'ref', not both
        if (ref != null && !ref.isEmpty()) {
            // Element reference - use ref as the name for now
            // The actual element will be resolved later in the visual tree builder
            name = ref;
        } else if (name == null || name.isEmpty()) {
            name = "element";
        }

        XsdElement element = new XsdElement(name);

        // Store the ref attribute if present
        if (ref != null && !ref.isEmpty()) {
            element.setRef(ref);
        }

        // Parse basic attributes
        if (elementNode.hasAttribute("type")) {
            element.setType(elementNode.getAttribute("type"));
        }

        if (elementNode.hasAttribute("minOccurs")) {
            try {
                element.setMinOccurs(Integer.parseInt(elementNode.getAttribute("minOccurs")));
            } catch (NumberFormatException ignored) {
            }
        }

        if (elementNode.hasAttribute("maxOccurs")) {
            String maxOccurs = elementNode.getAttribute("maxOccurs");
            if ("unbounded".equals(maxOccurs)) {
                element.setMaxOccurs(XsdNode.UNBOUNDED);
            } else {
                try {
                    element.setMaxOccurs(Integer.parseInt(maxOccurs));
                } catch (NumberFormatException ignored) {
                }
            }
        }

        if (elementNode.hasAttribute("nillable")) {
            element.setNillable(Boolean.parseBoolean(elementNode.getAttribute("nillable")));
        }

        if (elementNode.hasAttribute("abstract")) {
            element.setAbstract(Boolean.parseBoolean(elementNode.getAttribute("abstract")));
        }

        if (elementNode.hasAttribute("default")) {
            element.setDefaultValue(elementNode.getAttribute("default"));
        }

        if (elementNode.hasAttribute("fixed")) {
            element.setFixed(elementNode.getAttribute("fixed"));
        }

        if (elementNode.hasAttribute("substitutionGroup")) {
            element.setSubstitutionGroup(elementNode.getAttribute("substitutionGroup"));
        }

        if (elementNode.hasAttribute("form")) {
            element.setForm(elementNode.getAttribute("form"));
        }

        if (elementNode.hasAttribute("block")) {
            element.setBlock(elementNode.getAttribute("block"));
        }

        // Parse child elements
        NodeList children = elementNode.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.COMMENT_NODE) {
                XsdComment comment = new XsdComment(child.getNodeValue());
                tagNodeWithSourceInfo(comment);
                element.addChild(comment);
                continue;
            }
            if (child.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }

            Element childElement = (Element) child;

            if (isXsdElement(childElement, "annotation")) {
                parseAnnotation(childElement, element);
            } else if (isXsdElement(childElement, "complexType")) {
                XsdComplexType complexType = parseComplexType(childElement);
                element.addChild(complexType);
            } else if (isXsdElement(childElement, "simpleType")) {
                XsdSimpleType simpleType = parseSimpleType(childElement);
                element.addChild(simpleType);
                // Extract enumerations, patterns, and assertions from the simpleType
                extractConstraintsFromSimpleType(simpleType, element);
            } else if (isXsdElement(childElement, "key")) {
                XsdKey key = parseKey(childElement);
                element.addChild(key);
            } else if (isXsdElement(childElement, "keyref")) {
                XsdKeyRef keyref = parseKeyRef(childElement);
                element.addChild(keyref);
            } else if (isXsdElement(childElement, "unique")) {
                XsdUnique unique = parseUnique(childElement);
                element.addChild(unique);
            }
        }

        return element;
    }

    /**
     * Parses xs:sequence compositor.
     */
    private XsdSequence parseSequence(Element sequenceElement) {
        XsdSequence sequence = new XsdSequence();

        // Parse min/maxOccurs attributes
        parseOccurrenceAttributes(sequenceElement, sequence);

        // Parse child elements
        NodeList children = sequenceElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.COMMENT_NODE) {
                XsdComment comment = new XsdComment(child.getNodeValue());
                tagNodeWithSourceInfo(comment);
                sequence.addChild(comment);
                continue;
            }
            if (child.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }

            Element childElement = (Element) child;

            if (isXsdElement(childElement, "element")) {
                XsdElement element = parseElement(childElement);
                sequence.addChild(element);
            } else if (isXsdElement(childElement, "choice")) {
                XsdChoice choice = parseChoice(childElement);
                sequence.addChild(choice);
            } else if (isXsdElement(childElement, "sequence")) {
                XsdSequence nestedSequence = parseSequence(childElement);
                sequence.addChild(nestedSequence);
            } else if (isXsdElement(childElement, "group")) {
                XsdGroup group = parseGroupRef(childElement);
                sequence.addChild(group);
            } else if (isXsdElement(childElement, "any")) {
                XsdAny any = parseAny(childElement);
                sequence.addChild(any);
            }
        }

        return sequence;
    }

    /**
     * Parses xs:choice compositor.
     */
    private XsdChoice parseChoice(Element choiceElement) {
        XsdChoice choice = new XsdChoice();

        // Parse min/maxOccurs attributes
        parseOccurrenceAttributes(choiceElement, choice);

        // Parse child elements
        NodeList children = choiceElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.COMMENT_NODE) {
                XsdComment comment = new XsdComment(child.getNodeValue());
                tagNodeWithSourceInfo(comment);
                choice.addChild(comment);
                continue;
            }
            if (child.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }

            Element childElement = (Element) child;

            if (isXsdElement(childElement, "element")) {
                XsdElement element = parseElement(childElement);
                choice.addChild(element);
            } else if (isXsdElement(childElement, "choice")) {
                XsdChoice nestedChoice = parseChoice(childElement);
                choice.addChild(nestedChoice);
            } else if (isXsdElement(childElement, "sequence")) {
                XsdSequence sequence = parseSequence(childElement);
                choice.addChild(sequence);
            } else if (isXsdElement(childElement, "group")) {
                XsdGroup group = parseGroupRef(childElement);
                choice.addChild(group);
            } else if (isXsdElement(childElement, "any")) {
                XsdAny any = parseAny(childElement);
                choice.addChild(any);
            }
        }

        return choice;
    }

    /**
     * Parses xs:all compositor.
     */
    private XsdAll parseAll(Element allElement) {
        XsdAll all = new XsdAll();

        // Parse min/maxOccurs attributes (XSD 1.1 enhancement)
        parseOccurrenceAttributes(allElement, all);

        // Parse child elements
        NodeList children = allElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.COMMENT_NODE) {
                XsdComment comment = new XsdComment(child.getNodeValue());
                tagNodeWithSourceInfo(comment);
                all.addChild(comment);
                continue;
            }
            if (child.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }

            Element childElement = (Element) child;

            if (isXsdElement(childElement, "element")) {
                XsdElement element = parseElement(childElement);
                all.addChild(element);
            } else if (isXsdElement(childElement, "any")) {
                // XSD 1.1 allows xs:any in xs:all
                XsdAny any = parseAny(childElement);
                all.addChild(any);
            }
        }

        return all;
    }

    /**
     * Parses xs:attribute.
     */
    private XsdAttribute parseAttribute(Element attributeElement) {
        String name = attributeElement.getAttribute("name");
        String ref = attributeElement.getAttribute("ref");

        // Attribute can have either 'name' or 'ref', not both
        if (ref != null && !ref.isEmpty()) {
            // Attribute reference - use ref as the name for now
            name = ref;
        } else if (name == null || name.isEmpty()) {
            name = "attribute";
        }

        XsdAttribute attribute = new XsdAttribute(name);

        // Store the ref attribute if present
        if (ref != null && !ref.isEmpty()) {
            attribute.setRef(ref);
        }

        if (attributeElement.hasAttribute("type")) {
            attribute.setType(attributeElement.getAttribute("type"));
        }

        if (attributeElement.hasAttribute("use")) {
            attribute.setUse(attributeElement.getAttribute("use"));
        }

        if (attributeElement.hasAttribute("form")) {
            attribute.setForm(attributeElement.getAttribute("form"));
        }

        if (attributeElement.hasAttribute("default")) {
            attribute.setDefaultValue(attributeElement.getAttribute("default"));
        }

        if (attributeElement.hasAttribute("fixed")) {
            attribute.setFixed(attributeElement.getAttribute("fixed"));
        }

        // Parse annotation and the inline (anonymous) simple type
        NodeList children = attributeElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }
            if (isXsdElement((Element) child, "annotation")) {
                parseAnnotation((Element) child, attribute);
            } else if (isXsdElement((Element) child, "simpleType")) {
                attribute.addChild(parseSimpleType((Element) child));
            }
        }

        return attribute;
    }

    /**
     * Parses xs:complexType.
     */
    private XsdComplexType parseComplexType(Element complexTypeElement) {
        // Get name attribute - null/empty for anonymous types
        String name = complexTypeElement.getAttribute("name");
        if (name != null && name.isEmpty()) {
            name = null; // Anonymous complexType - no name attribute in output
        }

        XsdComplexType complexType = new XsdComplexType(name);

        if (complexTypeElement.hasAttribute("mixed")) {
            complexType.setMixed(Boolean.parseBoolean(complexTypeElement.getAttribute("mixed")));
        }

        if (complexTypeElement.hasAttribute("abstract")) {
            complexType.setAbstract(Boolean.parseBoolean(complexTypeElement.getAttribute("abstract")));
        }

        if (complexTypeElement.hasAttribute("block")) {
            complexType.setBlock(complexTypeElement.getAttribute("block"));
        }

        if (complexTypeElement.hasAttribute("final")) {
            complexType.setFinal(complexTypeElement.getAttribute("final"));
        }

        // Parse child elements
        NodeList children = complexTypeElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.COMMENT_NODE) {
                XsdComment comment = new XsdComment(child.getNodeValue());
                tagNodeWithSourceInfo(comment);
                complexType.addChild(comment);
                continue;
            }
            if (child.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }

            Element childElement = (Element) child;

            if (isXsdElement(childElement, "annotation")) {
                parseAnnotation(childElement, complexType);
            } else if (isXsdElement(childElement, "sequence")) {
                XsdSequence sequence = parseSequence(childElement);
                complexType.addChild(sequence);
            } else if (isXsdElement(childElement, "choice")) {
                XsdChoice choice = parseChoice(childElement);
                complexType.addChild(choice);
            } else if (isXsdElement(childElement, "all")) {
                XsdAll all = parseAll(childElement);
                complexType.addChild(all);
            } else if (isXsdElement(childElement, "group")) {
                complexType.addChild(parseGroupRef(childElement));
            } else if (isXsdElement(childElement, "attribute")) {
                XsdAttribute attribute = parseAttribute(childElement);
                complexType.addChild(attribute);
            } else if (isXsdElement(childElement, "simpleContent")) {
                XsdSimpleContent simpleContent = parseSimpleContent(childElement);
                complexType.addChild(simpleContent);
            } else if (isXsdElement(childElement, "complexContent")) {
                XsdComplexContent complexContent = parseComplexContent(childElement);
                complexType.addChild(complexContent);
            } else if (isXsdElement(childElement, "anyAttribute")) {
                XsdAnyAttribute anyAttr = parseAnyAttribute(childElement);
                complexType.addChild(anyAttr);
            } else if (isXsdElement(childElement, "attributeGroup")) {
                XsdAttributeGroup attributeGroup = parseAttributeGroupRef(childElement);
                complexType.addChild(attributeGroup);
            } else if (isXsdElement(childElement, "assert")) {
                complexType.addChild(parseAssert(childElement));
            }
        }

        return complexType;
    }

    /**
     * Parses xs:simpleType.
     */
    private XsdSimpleType parseSimpleType(Element simpleTypeElement) {
        // Get name attribute - null/empty for anonymous types
        String name = simpleTypeElement.getAttribute("name");
        if (name != null && name.isEmpty()) {
            name = null; // Anonymous simpleType - no name attribute in output
        }

        XsdSimpleType simpleType = new XsdSimpleType(name);

        // Parse child elements
        NodeList children = simpleTypeElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }

            Element childElement = (Element) child;

            if (isXsdElement(childElement, "annotation")) {
                parseAnnotation(childElement, simpleType);
            } else if (isXsdElement(childElement, "restriction")) {
                XsdRestriction restriction = parseRestriction(childElement);
                simpleType.addChild(restriction);
            } else if (isXsdElement(childElement, "list")) {
                XsdList list = parseList(childElement);
                simpleType.addChild(list);
            } else if (isXsdElement(childElement, "union")) {
                XsdUnion union = parseUnion(childElement);
                simpleType.addChild(union);
            }
        }

        return simpleType;
    }

    /**
     * Extracts constraint facets (enumerations, patterns, assertions) from a simpleType
     * and adds them to the parent element's constraint lists.
     *
     * @param simpleType The parsed simpleType node
     * @param element The parent element to add constraints to
     */
    private void extractConstraintsFromSimpleType(XsdSimpleType simpleType, XsdElement element) {
        // Traverse children to find restrictions
        for (XsdNode child : simpleType.getChildren()) {
            if (child instanceof XsdRestriction restriction) {
                // Extract facets from the restriction
                for (XsdFacet facet : restriction.getFacets()) {
                    String facetValue = facet.getValue();
                    if (facetValue == null || facetValue.isEmpty()) {
                        continue;
                    }

                    // Add to appropriate constraint list based on facet type
                    switch (facet.getFacetType()) {
                        case ENUMERATION:
                            element.addEnumeration(facetValue);
                            break;
                        case PATTERN:
                            element.addPattern(facetValue);
                            break;
                        case ASSERTION:
                            element.addAssertion(facetValue);
                            break;
                        default:
                            // Other facets are not stored in constraint lists
                            break;
                    }
                }
            }
        }
    }

    /**
     * Parses xs:restriction.
     */
    private XsdRestriction parseRestriction(Element restrictionElement) {
        String base = restrictionElement.getAttribute("base");
        XsdRestriction restriction = new XsdRestriction(base);

        NodeList children = restrictionElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }

            Element childElement = (Element) child;
            String localName = childElement.getLocalName();

            // Try to parse as a facet
            XsdFacetType facetType = XsdFacetType.fromXmlName(localName);
            if (facetType == XsdFacetType.ASSERTION && childElement.hasAttribute("test")) {
                restriction.addFacet(parseAssertionFacet(childElement));
            } else if (facetType != null && childElement.hasAttribute("value")) {
                String value = childElement.getAttribute("value");
                boolean fixed = childElement.hasAttribute("fixed") &&
                        Boolean.parseBoolean(childElement.getAttribute("fixed"));

                XsdFacet facet = new XsdFacet(facetType, value);
                facet.setFixed(fixed);
                restriction.addFacet(facet);
            } else if (isXsdElement(childElement, "annotation")) {
                parseAnnotation(childElement, restriction);
            } else if (isXsdElement(childElement, "assert")) {
                restriction.addChild(parseAssert(childElement));
            } else if (isXsdElement(childElement, "simpleType")) {
                // inline base type of a simpleType / simpleContent restriction
                restriction.addChild(parseSimpleType(childElement));
            } else if (isXsdElement(childElement, "sequence")) {
                // complexContent restriction: the narrowed content model + attribute uses
                restriction.addChild(parseSequence(childElement));
            } else if (isXsdElement(childElement, "choice")) {
                restriction.addChild(parseChoice(childElement));
            } else if (isXsdElement(childElement, "all")) {
                restriction.addChild(parseAll(childElement));
            } else if (isXsdElement(childElement, "group")) {
                restriction.addChild(parseGroupRef(childElement));
            } else if (isXsdElement(childElement, "attribute")) {
                restriction.addChild(parseAttribute(childElement));
            } else if (isXsdElement(childElement, "attributeGroup")) {
                restriction.addChild(parseAttributeGroupRef(childElement));
            } else if (isXsdElement(childElement, "anyAttribute")) {
                restriction.addChild(parseAnyAttribute(childElement));
            }
        }

        return restriction;
    }

    /**
     * Parses xs:list.
     */
    private XsdList parseList(Element listElement) {
        String itemType = listElement.getAttribute("itemType");
        XsdList list = new XsdList(itemType);

        // Parse inline simpleType child
        NodeList children = listElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.ELEMENT_NODE) {
                Element childElement = (Element) child;
                if (isXsdElement(childElement, "simpleType")) {
                    XsdSimpleType inlineType = parseSimpleType(childElement);
                    list.addChild(inlineType);
                    break; // Only one inline type allowed
                }
            }
        }

        return list;
    }

    /**
     * Parses xs:union.
     */
    private XsdUnion parseUnion(Element unionElement) {
        XsdUnion union = new XsdUnion();

        // Parse memberTypes attribute (space-separated list)
        String memberTypes = unionElement.getAttribute("memberTypes");
        if (memberTypes != null && !memberTypes.isEmpty()) {
            String[] types = memberTypes.trim().split("\\s+");
            for (String type : types) {
                if (!type.isEmpty()) {
                    union.addMemberType(type);
                }
            }
        }

        // Parse inline simpleType children
        NodeList children = unionElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.ELEMENT_NODE) {
                Element childElement = (Element) child;
                if (isXsdElement(childElement, "simpleType")) {
                    XsdSimpleType inlineType = parseSimpleType(childElement);
                    union.addChild(inlineType);
                }
            }
        }

        return union;
    }

    /**
     * Parses xs:simpleContent.
     */
    private XsdSimpleContent parseSimpleContent(Element simpleContentElement) {
        XsdSimpleContent simpleContent = new XsdSimpleContent();

        NodeList children = simpleContentElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.ELEMENT_NODE) {
                Element childElement = (Element) child;

                if (isXsdElement(childElement, "extension")) {
                    XsdExtension extension = parseExtension(childElement);
                    simpleContent.addChild(extension);
                } else if (isXsdElement(childElement, "restriction")) {
                    XsdRestriction restriction = parseRestriction(childElement);
                    simpleContent.addChild(restriction);
                }
            }
        }

        return simpleContent;
    }

    /**
     * Parses xs:complexContent.
     */
    private XsdComplexContent parseComplexContent(Element complexContentElement) {
        XsdComplexContent complexContent = new XsdComplexContent();

        if (complexContentElement.hasAttribute("mixed")) {
            complexContent.setMixed(Boolean.parseBoolean(complexContentElement.getAttribute("mixed")));
        }

        NodeList children = complexContentElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.ELEMENT_NODE) {
                Element childElement = (Element) child;

                if (isXsdElement(childElement, "extension")) {
                    XsdExtension extension = parseExtension(childElement);
                    complexContent.addChild(extension);
                } else if (isXsdElement(childElement, "restriction")) {
                    XsdRestriction restriction = parseRestriction(childElement);
                    complexContent.addChild(restriction);
                }
            }
        }

        return complexContent;
    }

    /**
     * Parses xs:extension.
     */
    private XsdExtension parseExtension(Element extensionElement) {
        String base = extensionElement.getAttribute("base");
        XsdExtension extension = new XsdExtension(base);

        NodeList children = extensionElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.ELEMENT_NODE) {
                Element childElement = (Element) child;

                if (isXsdElement(childElement, "annotation")) {
                    parseAnnotation(childElement, extension);
                } else if (isXsdElement(childElement, "sequence")) {
                    XsdSequence sequence = parseSequence(childElement);
                    extension.addChild(sequence);
                } else if (isXsdElement(childElement, "choice")) {
                    XsdChoice choice = parseChoice(childElement);
                    extension.addChild(choice);
                } else if (isXsdElement(childElement, "all")) {
                    XsdAll all = parseAll(childElement);
                    extension.addChild(all);
                } else if (isXsdElement(childElement, "group")) {
                    extension.addChild(parseGroupRef(childElement));
                } else if (isXsdElement(childElement, "attribute")) {
                    XsdAttribute attribute = parseAttribute(childElement);
                    extension.addChild(attribute);
                } else if (isXsdElement(childElement, "attributeGroup")) {
                    XsdAttributeGroup attributeGroup = parseAttributeGroupRef(childElement);
                    extension.addChild(attributeGroup);
                } else if (isXsdElement(childElement, "anyAttribute")) {
                    XsdAnyAttribute anyAttr = parseAnyAttribute(childElement);
                    extension.addChild(anyAttr);
                } else if (isXsdElement(childElement, "assert")) {
                    extension.addChild(parseAssert(childElement));
                }
            }
        }

        return extension;
    }

    /**
     * Parses xs:group (definition, not reference).
     */
    private XsdGroup parseGroup(Element groupElement) {
        String name = groupElement.getAttribute("name");
        if (name == null || name.isEmpty()) {
            name = "group";
        }

        XsdGroup group = new XsdGroup(name);

        NodeList children = groupElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.COMMENT_NODE) {
                XsdComment comment = new XsdComment(child.getNodeValue());
                tagNodeWithSourceInfo(comment);
                group.addChild(comment);
                continue;
            }
            if (child.getNodeType() == Node.ELEMENT_NODE) {
                Element childElement = (Element) child;

                if (isXsdElement(childElement, "annotation")) {
                    parseAnnotation(childElement, group);
                } else if (isXsdElement(childElement, "sequence")) {
                    XsdSequence sequence = parseSequence(childElement);
                    group.addChild(sequence);
                } else if (isXsdElement(childElement, "choice")) {
                    XsdChoice choice = parseChoice(childElement);
                    group.addChild(choice);
                } else if (isXsdElement(childElement, "all")) {
                    XsdAll all = parseAll(childElement);
                    group.addChild(all);
                }
            }
        }

        return group;
    }

    /**
     * Parses xs:group reference.
     */
    private XsdGroup parseGroupRef(Element groupElement) {
        String ref = groupElement.getAttribute("ref");
        if (ref == null || ref.isEmpty()) {
            ref = "group";
        }

        XsdGroup group = new XsdGroup();
        group.setRef(ref);

        // Parse occurrence attributes for group references
        parseOccurrenceAttributes(groupElement, group);

        return group;
    }

    /**
     * Parses xs:attributeGroup (definition, not reference).
     */
    private XsdAttributeGroup parseAttributeGroup(Element attributeGroupElement) {
        String name = attributeGroupElement.getAttribute("name");
        if (name == null || name.isEmpty()) {
            name = "attributeGroup";
        }

        XsdAttributeGroup attributeGroup = new XsdAttributeGroup(name);

        NodeList children = attributeGroupElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.ELEMENT_NODE) {
                Element childElement = (Element) child;

                if (isXsdElement(childElement, "annotation")) {
                    parseAnnotation(childElement, attributeGroup);
                } else if (isXsdElement(childElement, "attribute")) {
                    XsdAttribute attribute = parseAttribute(childElement);
                    attributeGroup.addChild(attribute);
                } else if (isXsdElement(childElement, "attributeGroup")) {
                    attributeGroup.addChild(parseAttributeGroupRef(childElement));
                } else if (isXsdElement(childElement, "anyAttribute")) {
                    attributeGroup.addChild(parseAnyAttribute(childElement));
                }
            }
        }

        return attributeGroup;
    }

    /**
     * Parses xs:attributeGroup reference.
     */
    private XsdAttributeGroup parseAttributeGroupRef(Element attributeGroupElement) {
        String ref = attributeGroupElement.getAttribute("ref");
        if (ref == null || ref.isEmpty()) {
            ref = "attributeGroup";
        }

        XsdAttributeGroup attributeGroup = new XsdAttributeGroup();
        attributeGroup.setRef(ref);

        return attributeGroup;
    }

    /**
     * Parses xs:key identity constraint.
     */
    private XsdKey parseKey(Element keyElement) {
        String name = keyElement.getAttribute("name");
        XsdKey key = new XsdKey(name);

        parseIdentityConstraintChildren(keyElement, key);

        return key;
    }

    /**
     * Parses an XSD 1.1 {@code xs:assertion} facet. Unlike every other facet it has a {@code test}
     * XPath instead of a {@code value}; the facet keeps that XPath as its value.
     */
    private XsdFacet parseAssertionFacet(Element assertionElement) {
        XsdFacet facet = new XsdFacet(XsdFacetType.ASSERTION, assertionElement.getAttribute("test"));
        NodeList children = assertionElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element child && isXsdElement(child, "annotation")) {
                parseAnnotation(child, facet);
            }
        }
        return facet;
    }

    /**
     * Parses an XSD 1.1 {@code xs:assert} (allowed in complexType, complexContent/simpleContent
     * extension and restriction): the {@code test} XPath, the optional
     * {@code xpathDefaultNamespace} and its annotation.
     */
    private XsdAssert parseAssert(Element assertElement) {
        XsdAssert assertion = new XsdAssert(assertElement.getAttribute("test"));
        if (assertElement.hasAttribute("xpathDefaultNamespace")) {
            assertion.setXpathDefaultNamespace(assertElement.getAttribute("xpathDefaultNamespace"));
        }
        NodeList children = assertElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element child && isXsdElement(child, "annotation")) {
                parseAnnotation(child, assertion);
            }
        }
        tagNodeWithSourceInfo(assertion);
        return assertion;
    }

    /**
     * Parses xs:keyref identity constraint.
     */
    private XsdKeyRef parseKeyRef(Element keyrefElement) {
        String name = keyrefElement.getAttribute("name");
        String refer = keyrefElement.getAttribute("refer");

        XsdKeyRef keyref = new XsdKeyRef(name);
        if (refer != null && !refer.isEmpty()) {
            keyref.setRefer(refer);
        }

        parseIdentityConstraintChildren(keyrefElement, keyref);

        return keyref;
    }

    /**
     * Parses xs:unique identity constraint.
     */
    private XsdUnique parseUnique(Element uniqueElement) {
        String name = uniqueElement.getAttribute("name");
        XsdUnique unique = new XsdUnique(name);

        parseIdentityConstraintChildren(uniqueElement, unique);

        return unique;
    }

    /**
     * Parses selector and field children of identity constraints.
     */
    private void parseIdentityConstraintChildren(Element constraintElement, XsdIdentityConstraint constraint) {
        NodeList children = constraintElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.ELEMENT_NODE) {
                Element childElement = (Element) child;

                if (isXsdElement(childElement, "selector")) {
                    String xpath = childElement.getAttribute("xpath");
                    XsdSelector selector = new XsdSelector(xpath);
                    constraint.addChild(selector);
                } else if (isXsdElement(childElement, "field")) {
                    String xpath = childElement.getAttribute("xpath");
                    XsdField field = new XsdField(xpath);
                    constraint.addChild(field);
                } else if (isXsdElement(childElement, "annotation")) {
                    parseAnnotation(childElement, constraint);
                }
            }
        }
    }

    /**
     * Parses legacy documentation format with [lang] markers.
     * Example: "[en] English text [de] German text" -> two XsdDocumentation entries
     *
     * @param text the documentation text possibly containing [lang] markers
     * @return list of parsed XsdDocumentation entries, or null if not legacy format
     */
    private java.util.List<XsdDocumentation> parseLegacyDocumentation(String text) {
        // Pattern: [lang] followed by text until next [lang] or end
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("\\[([a-z]{2,3})\\]\\s*([^\\[]+)");
        java.util.regex.Matcher matcher = pattern.matcher(text);

        java.util.List<XsdDocumentation> docs = new java.util.ArrayList<>();
        while (matcher.find()) {
            String lang = matcher.group(1);
            String docText = matcher.group(2).trim();
            if (!docText.isEmpty()) {
                docs.add(new XsdDocumentation(docText, lang));
            }
        }

        // If we found at least one [lang] marker, return the parsed docs
        // Otherwise return null to indicate this is not legacy format
        return docs.isEmpty() ? null : docs;
    }

    /**
     * Parses xs:annotation and extracts documentation and appinfo.
     * Each documentation element is preserved separately with its xml:lang attribute.
     */
    private void parseAnnotation(Element annotationElement, XsdNode target) {
        XsdAppInfo appInfo = new XsdAppInfo();

        NodeList children = annotationElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }

            Element childElement = (Element) child;

            if (isXsdElement(childElement, "documentation")) {
                String text = childElement.getTextContent();
                if (text != null && !text.trim().isEmpty()) {
                    // Use getAttributeNS for namespace-qualified attributes like xml:lang
                    String lang = childElement.getAttributeNS("http://www.w3.org/XML/1998/namespace", "lang");
                    String source = childElement.getAttribute("source");

                    // Check if this is a legacy format with [lang] markers
                    if (lang == null || lang.isEmpty()) {
                        java.util.List<XsdDocumentation> parsed = parseLegacyDocumentation(text.trim());
                        if (parsed != null && !parsed.isEmpty()) {
                            // Legacy format detected, add all parsed entries
                            for (XsdDocumentation doc : parsed) {
                                target.addDocumentation(doc);
                            }
                        } else {
                            // Not legacy format, add as-is
                            XsdDocumentation doc = new XsdDocumentation(text.trim(), null,
                                    (source != null && !source.isEmpty()) ? source : null);
                            target.addDocumentation(doc);
                        }
                    } else {
                        // Has xml:lang attribute, use it directly
                        XsdDocumentation doc = new XsdDocumentation(
                                text.trim(),
                                lang,
                                (source != null && !source.isEmpty()) ? source : null
                        );
                        target.addDocumentation(doc);
                    }
                }
            } else if (isXsdElement(childElement, "appinfo")) {
                // Get the "source" attribute
                String source = childElement.getAttribute("source");

                // Check if appinfo has child elements (complex XML content)
                boolean hasChildElements = false;
                NodeList appinfoChildren = childElement.getChildNodes();
                for (int j = 0; j < appinfoChildren.getLength(); j++) {
                    if (appinfoChildren.item(j).getNodeType() == Node.ELEMENT_NODE) {
                        hasChildElements = true;
                        break;
                    }
                }

                // XsdAppInfo resolves the tag/value split for all supported encodings
                // (source="@since" + text, the legacy source="@since 4.2.8", and the old
                // duplicated form that wrote the tag into both).
                String textContent = childElement.getTextContent();
                appInfo.addEntry(source, textContent,
                        hasChildElements ? serializeInnerXml(childElement) : null);
            }
        }

        // Do NOT set legacy documentation string - let the serializer handle it
        // The legacy string is only used as fallback when documentations list is empty

        if (appInfo.hasEntries()) {
            target.setAppinfo(appInfo);
        }
    }

    /**
     * Parses minOccurs and maxOccurs attributes on an element.
     */
    private void parseOccurrenceAttributes(Element element, XsdNode target) {
        if (element.hasAttribute("minOccurs")) {
            try {
                target.setMinOccurs(Integer.parseInt(element.getAttribute("minOccurs")));
            } catch (NumberFormatException ignored) {
            }
        }

        if (element.hasAttribute("maxOccurs")) {
            String maxOccurs = element.getAttribute("maxOccurs");
            if ("unbounded".equals(maxOccurs)) {
                target.setMaxOccurs(XsdNode.UNBOUNDED);
            } else {
                try {
                    target.setMaxOccurs(Integer.parseInt(maxOccurs));
                } catch (NumberFormatException ignored) {
                }
            }
        }
    }

    /**
     * Parses an xs:import element.
     */
    private XsdImport parseImport(Element importElement) {
        XsdImport xsdImport = new XsdImport();

        // Parse namespace attribute
        if (importElement.hasAttribute("namespace")) {
            xsdImport.setNamespace(importElement.getAttribute("namespace"));
        }

        // Parse schemaLocation attribute
        if (importElement.hasAttribute("schemaLocation")) {
            xsdImport.setSchemaLocation(importElement.getAttribute("schemaLocation"));
        }

        // Parse annotation if present
        NodeList children = importElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.ELEMENT_NODE) {
                Element childElement = (Element) child;
                if (isXsdElement(childElement, "annotation")) {
                    parseAnnotation(childElement, xsdImport);
                }
            }
        }

        return xsdImport;
    }

    /**
     * Parses an xs:include element.
     */
    private XsdInclude parseInclude(Element includeElement) {
        XsdInclude xsdInclude = new XsdInclude();

        // Parse schemaLocation attribute
        if (includeElement.hasAttribute("schemaLocation")) {
            xsdInclude.setSchemaLocation(includeElement.getAttribute("schemaLocation"));
        }

        // Parse annotation if present
        NodeList children = includeElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.ELEMENT_NODE) {
                Element childElement = (Element) child;
                if (isXsdElement(childElement, "annotation")) {
                    parseAnnotation(childElement, xsdInclude);
                }
            }
        }

        return xsdInclude;
    }

    /**
     * Parses an xs:redefine element.
     */
    private XsdRedefine parseRedefine(Element redefineElement) {
        XsdRedefine xsdRedefine = new XsdRedefine();

        // Parse schemaLocation attribute
        if (redefineElement.hasAttribute("schemaLocation")) {
            xsdRedefine.setSchemaLocation(redefineElement.getAttribute("schemaLocation"));
        }

        // Parse child elements (simpleType, complexType, group, attributeGroup)
        NodeList children = redefineElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }

            Element childElement = (Element) child;

            if (isXsdElement(childElement, "annotation")) {
                parseAnnotation(childElement, xsdRedefine);
            } else if (isXsdElement(childElement, "simpleType")) {
                XsdSimpleType simpleType = parseSimpleType(childElement);
                xsdRedefine.addChild(simpleType);
            } else if (isXsdElement(childElement, "complexType")) {
                XsdComplexType complexType = parseComplexType(childElement);
                xsdRedefine.addChild(complexType);
            } else if (isXsdElement(childElement, "group")) {
                XsdGroup group = parseGroup(childElement);
                xsdRedefine.addChild(group);
            } else if (isXsdElement(childElement, "attributeGroup")) {
                XsdAttributeGroup attributeGroup = parseAttributeGroup(childElement);
                xsdRedefine.addChild(attributeGroup);
            }
        }

        return xsdRedefine;
    }

    /**
     * Parses an xs:override element (XSD 1.1).
     */
    private XsdOverride parseOverride(Element overrideElement) {
        XsdOverride xsdOverride = new XsdOverride();

        // Parse schemaLocation attribute
        if (overrideElement.hasAttribute("schemaLocation")) {
            xsdOverride.setSchemaLocation(overrideElement.getAttribute("schemaLocation"));
        }

        // Parse child elements (simpleType, complexType, group, attributeGroup, element, attribute, notation)
        NodeList children = overrideElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }

            Element childElement = (Element) child;

            if (isXsdElement(childElement, "annotation")) {
                parseAnnotation(childElement, xsdOverride);
            } else if (isXsdElement(childElement, "simpleType")) {
                XsdSimpleType simpleType = parseSimpleType(childElement);
                xsdOverride.addChild(simpleType);
            } else if (isXsdElement(childElement, "complexType")) {
                XsdComplexType complexType = parseComplexType(childElement);
                xsdOverride.addChild(complexType);
            } else if (isXsdElement(childElement, "group")) {
                XsdGroup group = parseGroup(childElement);
                xsdOverride.addChild(group);
            } else if (isXsdElement(childElement, "attributeGroup")) {
                XsdAttributeGroup attributeGroup = parseAttributeGroup(childElement);
                xsdOverride.addChild(attributeGroup);
            } else if (isXsdElement(childElement, "element")) {
                XsdElement element = parseElement(childElement);
                xsdOverride.addChild(element);
            }
        }

        return xsdOverride;
    }

    /**
     * Parses xs:any wildcard.
     */
    private XsdAny parseAny(Element anyElement) {
        XsdAny any = new XsdAny();

        // Parse namespace attribute
        if (anyElement.hasAttribute("namespace")) {
            any.setNamespace(anyElement.getAttribute("namespace"));
        }

        // Parse processContents attribute
        if (anyElement.hasAttribute("processContents")) {
            any.setProcessContents(XsdAny.ProcessContents.fromString(anyElement.getAttribute("processContents")));
        }

        // Parse occurrence attributes
        parseOccurrenceAttributes(anyElement, any);

        return any;
    }

    /**
     * Parses a global xs:notation.
     */
    private XsdNotation parseNotation(Element notationElement) {
        XsdNotation notation = new XsdNotation(notationElement.getAttribute("name"));
        if (notationElement.hasAttribute("public")) {
            notation.setPublicId(notationElement.getAttribute("public"));
        }
        if (notationElement.hasAttribute("system")) {
            notation.setSystemId(notationElement.getAttribute("system"));
        }
        parseChildAnnotation(notationElement, notation);
        return notation;
    }

    /**
     * Parses the schema-level xs:defaultOpenContent (XSD 1.1) with its xs:any wildcard.
     */
    private XsdDefaultOpenContent parseDefaultOpenContent(Element openContentElement) {
        XsdOpenContent.Mode mode = openContentElement.hasAttribute("mode")
                ? XsdOpenContent.Mode.fromValue(openContentElement.getAttribute("mode"))
                : null;
        XsdDefaultOpenContent openContent = new XsdDefaultOpenContent(
                mode != null ? mode : XsdOpenContent.Mode.INTERLEAVE);
        openContent.setAppliesToEmpty("true".equals(openContentElement.getAttribute("appliesToEmpty")));
        NodeList children = openContentElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element child) {
                if (isXsdElement(child, "any")) {
                    openContent.addChild(parseAny(child));
                } else if (isXsdElement(child, "annotation")) {
                    parseAnnotation(child, openContent);
                }
            }
        }
        return openContent;
    }

    /** Parses the xs:annotation child of {@code element}, if any, into {@code target}. */
    private void parseChildAnnotation(Element element, XsdNode target) {
        NodeList children = element.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element child && isXsdElement(child, "annotation")) {
                parseAnnotation(child, target);
                return;
            }
        }
    }

    /**
     * Parses xs:anyAttribute wildcard.
     */
    private XsdAnyAttribute parseAnyAttribute(Element anyAttrElement) {
        XsdAnyAttribute anyAttr = new XsdAnyAttribute();

        // Parse namespace attribute
        if (anyAttrElement.hasAttribute("namespace")) {
            anyAttr.setNamespace(anyAttrElement.getAttribute("namespace"));
        }

        // Parse processContents attribute
        if (anyAttrElement.hasAttribute("processContents")) {
            anyAttr.setProcessContents(XsdAny.ProcessContents.fromString(anyAttrElement.getAttribute("processContents")));
        }

        return anyAttr;
    }

    /**
     * Serializes the inner XML content of an element (all child nodes) to a string.
     * Used for preserving complex XML content inside xs:appinfo elements.
     *
     * @param element the element whose inner content should be serialized
     * @return the serialized inner XML, or empty string if serialization fails
     */
    private String serializeInnerXml(Element element) {
        try {
            StringBuilder result = new StringBuilder();
            NodeList children = element.getChildNodes();

            TransformerFactory tf = org.fxt.freexmltoolkit.util.SecureXmlFactory.createSecureTransformerFactory();
            Transformer transformer = tf.newTransformer();
            transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
            transformer.setOutputProperty(OutputKeys.INDENT, "no");

            for (int i = 0; i < children.getLength(); i++) {
                Node child = children.item(i);
                if (child.getNodeType() == Node.ELEMENT_NODE) {
                    StringWriter writer = new StringWriter();
                    transformer.transform(new DOMSource(child), new StreamResult(writer));
                    result.append(writer.toString());
                } else if (child.getNodeType() == Node.TEXT_NODE) {
                    String text = child.getTextContent();
                    if (text != null && !text.trim().isEmpty()) {
                        result.append(text);
                    }
                }
            }

            return result.toString().trim();
        } catch (Exception e) {
            // "" would drop the appinfo content on save: an error worth knowing about
            logger.error("Failed to serialize inner XML", e);
            return "";
        }
    }

    /**
     * Checks if an element is an XSD element with given local name.
     * <p>
     * This method handles a special case found in some XSD files (like W3C's xmldsig-core-schema.xsd)
     * where child elements have {@code xmlns=""} which places them in the "no namespace" instead
     * of the XSD namespace. These elements are still valid XSD constructs if their local name
     * matches a known XSD element name.
     * </p>
     *
     * @param element the DOM element to check
     * @param localName the expected XSD element local name (e.g., "element", "complexType")
     * @return true if this is an XSD element with the given local name
     */
    private boolean isXsdElement(Element element, String localName) {
        String elementLocalName = element.getLocalName();

        // First check: element is in XSD namespace with matching local name
        if (XSD_NAMESPACE.equals(element.getNamespaceURI()) && localName.equals(elementLocalName)) {
            return true;
        }

        // Second check: element has no namespace (xmlns="") but has matching local name
        // This handles special XSD files like xmldsig-core-schema.xsd from W3C
        String namespaceURI = element.getNamespaceURI();
        return (namespaceURI == null || namespaceURI.isEmpty()) && localName.equals(elementLocalName);
    }

    /**
     * Checks if an attribute name is a standard xs:schema attribute that is handled separately.
     * Additional attributes (like vc:minVersion) should be stored in additionalAttributes.
     */
    private boolean isStandardSchemaAttribute(String attrName) {
        return switch (attrName) {
            case "targetNamespace",
                 "elementFormDefault",
                 "attributeFormDefault",
                 "version",
                 "id",
                 "xmlns" -> true;
            default -> attrName.startsWith("xmlns:");
        };
    }

    /**
     * Processes all xs:import elements in the schema and loads the referenced schemas.
     * This method loads external schemas via HTTP/HTTPS or from local files,
     * parses them, and merges their global elements and types into the main schema.
     *
     * @param schema the schema containing import elements
     */
    private void processImports(XsdSchema schema) {
        if (schema == null || pendingImports.isEmpty()) {
            return;
        }

        logger.info("Processing {} import statements (depth {})", pendingImports.size(), importDepth);

        for (PendingImport pending : java.util.List.copyOf(pendingImports)) {
            try {
                loadAndMergeImportedSchema(pending, schema);
            } catch (Exception e) {
                logger.error("Failed to process schema reference: schemaLocation='{}', error: {}",
                        pending.node().getSchemaLocation(), e.getMessage(), e);
            }
        }
    }

    /**
     * Loads an imported schema (transitively resolving its own imports and includes through
     * the shared {@link ImportResolutionContext}) and registers it on the owning schema and,
     * flattened, on the root schema.
     *
     * @param pending      the import together with the base directory of its declaring file
     * @param owningSchema the schema whose import list is being processed
     * @throws Exception if loading or parsing fails
     */
    private void loadAndMergeImportedSchema(PendingImport pending, XsdSchema owningSchema) throws Exception {
        XsdSchemaReference xsdImport = pending.node();
        String schemaLocation = xsdImport.getSchemaLocation();
        String namespace = xsdImport instanceof XsdImport anImport ? anImport.getNamespace() : null;
        ImportResolutionContext context = importContext;

        if (schemaLocation == null || schemaLocation.isEmpty()) {
            Path fromLibrary = resolveImportViaLibrary(namespace, null, pending.declaringBaseDir());
            if (fromLibrary == null) {
                logger.warn("Import has no schemaLocation, skipping: namespace='{}'", namespace);
                xsdImport.markResolutionFailed("No schemaLocation specified");
                return;
            }
            schemaLocation = fromLibrary.toString();
        }

        // Inside a remote schema a location names a network file, relative to that schema's URL.
        if (pending.declaringBaseUrl() != null && xsdImport.getSchemaLocation() != null
                && !xsdImport.getSchemaLocation().isEmpty()) {
            try {
                schemaLocation = remoteLocation(schemaLocation, pending.declaringBaseUrl());
            } catch (IllegalArgumentException e) {
                logger.warn("Refusing import '{}': {}", schemaLocation, e.getMessage());
                xsdImport.markResolutionFailed(e.getMessage());
                return;
            }
        }

        logger.info("Loading imported schema: namespace='{}', location='{}'", namespace, schemaLocation);

        try {
            String sourceUrl = null;
            boolean remote = schemaLocation.startsWith("http://") || schemaLocation.startsWith("https://");
            Path resolvedPath = null;
            String canonicalKey = null;

            if (remote) {
                canonicalKey = schemaLocation;
            } else {
                Path base = pending.declaringBaseDir();
                Path candidate = base != null
                        ? base.resolve(schemaLocation).normalize()
                        : Path.of(schemaLocation).toAbsolutePath().normalize();
                if (org.fxt.freexmltoolkit.util.LocalUris.isLocalPath(candidate.toString()) && Files.exists(candidate)) {
                    resolvedPath = candidate;
                    canonicalKey = canonicalKeyForFile(candidate);
                }
            }

            // A downloaded schema is kept next to the importing one under its original name
            // (LocalSchemaCopies); once there, it is read from that copy.
            Path localDir = pending.declaringBaseDir();
            String declaredLocation = xsdImport.getSchemaLocation();
            if (resolvedPath == null) {
                Path local = org.fxt.freexmltoolkit.service.LocalSchemaCopies.existing(localDir, declaredLocation, namespace).orElse(null);
                if (local != null) {
                    sourceUrl = remote ? schemaLocation : null; // nested references still follow the URL
                    resolvedPath = local;
                    remote = false;
                    canonicalKey = canonicalKeyForFile(local);
                    logger.info("Resolved import '{}' from its local copy: {}", declaredLocation, local);
                }
            }

            // Schema Library: user mappings / catalogs / bundled entries win over the declared
            // location when that location cannot be resolved locally.
            if (resolvedPath == null) {
                Path fromLibrary = resolveImportViaLibrary(namespace, schemaLocation, pending.declaringBaseDir());
                if (fromLibrary != null) {
                    resolvedPath = org.fxt.freexmltoolkit.service.LocalSchemaCopies.localize(localDir, declaredLocation, fromLibrary);
                    remote = false;
                    canonicalKey = canonicalKeyForFile(resolvedPath);
                    logger.info("Resolved import namespace '{}' via Schema Library: {}", namespace, fromLibrary);
                }
            }

            // Fast path: schema currently being parsed further up the chain (circular import)
            // or already parsed elsewhere in this resolution run (diamond import).
            if (canonicalKey != null && handleCycleOrDuplicate(xsdImport, owningSchema, canonicalKey,
                    resolvedPath, namespace, schemaLocation, context)) {
                return;
            }

            if (importDepth >= ImportResolutionContext.MAX_IMPORT_DEPTH) {
                logger.warn("Maximum import depth ({}) exceeded at '{}'",
                        ImportResolutionContext.MAX_IMPORT_DEPTH, schemaLocation);
                xsdImport.markResolutionFailed(
                        "Maximum import depth (" + ImportResolutionContext.MAX_IMPORT_DEPTH + ") exceeded");
                return;
            }

            // Load the schema content
            String schemaContent = null;
            boolean deferred = false;
            if (remote) {
                if (context.isRemoteDownloadsAllowed() || context.schemaCache().isCached(schemaLocation)) {
                    RemoteSchema remoteSchema = loadSchemaFromHTTP(schemaLocation);
                    if (remoteSchema != null) {
                        schemaContent = remoteSchema.content();
                        resolvedPath = org.fxt.freexmltoolkit.service.LocalSchemaCopies.localize(localDir, declaredLocation, remoteSchema.cachedPath());
                        sourceUrl = schemaLocation;
                    }
                } else {
                    context.deferRemoteLookup(schemaLocation);
                    deferred = true;
                }
            } else if (resolvedPath != null) {
                schemaContent = loadSchemaFromFile(resolvedPath);
            }

            // Fallback: if the schemaLocation cannot be resolved locally, try to find the
            // schema under the import's namespace URL (e.g. W3C-hosted schemas like xmldsig)
            if ((schemaContent == null || schemaContent.isEmpty()) && context.isRemoteNamespaceFallbackEnabled()) {
                var namespaceResolved = context.isRemoteDownloadsAllowed()
                        ? context.downloader().resolve(namespace, schemaLocation)
                        : context.downloader().resolveFromCache(namespace);
                if (namespaceResolved.isEmpty() && !context.isRemoteDownloadsAllowed()
                        && NamespaceSchemaDownloader.isRemoteNamespace(namespace)) {
                    context.deferRemoteLookup(namespace);
                    deferred = true;
                }
                if (namespaceResolved.isPresent()) {
                    schemaContent = namespaceResolved.get().content();
                    resolvedPath = org.fxt.freexmltoolkit.service.LocalSchemaCopies.localize(localDir, declaredLocation,
                            namespaceResolved.get().cachedPath());
                    sourceUrl = namespaceResolved.get().sourceUrl();
                    logger.info("Resolved import for namespace {} via namespace URL: {}",
                            namespace, namespaceResolved.get().sourceUrl());
                    // The canonical identity may only now be known — re-run the checks.
                    if (resolvedPath != null) {
                        canonicalKey = canonicalKeyForFile(resolvedPath);
                        if (handleCycleOrDuplicate(xsdImport, owningSchema, canonicalKey,
                                resolvedPath, namespace, schemaLocation, context)) {
                            return;
                        }
                    }
                }
            }

            if (schemaContent == null || schemaContent.isEmpty()) {
                if (deferred) {
                    logger.info("Remote schema not in the local cache, download deferred: {}", schemaLocation);
                    xsdImport.markResolutionFailed(REMOTE_NOT_DOWNLOADED);
                } else {
                    logger.warn("Failed to load schema content from: {}", schemaLocation);
                    xsdImport.markResolutionFailed("Failed to load schema content");
                }
                return;
            }

            if (canonicalKey == null) {
                canonicalKey = schemaLocation;
            }

            // Parse the imported schema with a child factory that shares this resolution
            // context and gets a real file context, so the imported schema's own includes
            // and imports resolve relative to its file — transitively, cycle-safe.
            XsdSchema importedSchema;
            context.push(canonicalKey);
            try {
                XsdNodeFactory importFactory = new XsdNodeFactory();
                importFactory.importContext = context;
                importFactory.importDepth = importDepth + 1;
                importFactory.remoteBaseUrl = sourceUrl;
                importedSchema = resolvedPath != null
                        ? importFactory.fromStringWithSchemaFile(schemaContent, resolvedPath, resolvedPath.getParent())
                        : importFactory.fromString(schemaContent);
            } finally {
                context.pop(canonicalKey);
            }

            context.registerResolved(canonicalKey, importedSchema);
            registerImportedSchema(owningSchema, namespace, schemaLocation, importedSchema, context);

            // Update the reference with resolution info
            linkTarget(xsdImport, importedSchema, owningSchema);
            xsdImport.setResolvedPath(resolvedPath);

            logger.info("Successfully loaded imported schema with {} children", importedSchema.getChildren().size());

            // Tag imported nodes with source info (for schema analysis features)
            mergeSchemaComponents(importedSchema, owningSchema, xsdImport, resolvedPath);
        } catch (Exception e) {
            xsdImport.markResolutionFailed(e.getMessage());
            throw e;
        }
    }

    /**
     * Library lookup for an xs:import: the declared {@code schemaLocation} is tried as a
     * catalog/user systemId first, then the import's namespace against the library's
     * namespace mappings. Remote library entries are only downloaded when this factory's
     * {@code remoteNamespaceFallbackEnabled} flag is set. Returns null on a miss (never throws).
     *
     * @param namespace        the import's target namespace, may be null
     * @param schemaLocation   the declared schemaLocation, may be null (namespace-only lookup)
     * @param declaringBaseDir base directory of the file that declared the import, used to
     *                         resolve a relative schemaLocation against the catalog's systemId
     * @return the resolved local file, or null if the library has no matching entry
     */
    private Path resolveImportViaLibrary(String namespace, String schemaLocation, Path declaringBaseDir) {
        return org.fxt.freexmltoolkit.service.SchemaLibraryLookup.localFileFor(
                        org.fxt.freexmltoolkit.service.SchemaLibraryServiceImpl.shared(),
                        namespace, schemaLocation,
                        declaringBaseDir != null ? declaringBaseDir.toUri().toString() : null,
                        remoteNamespaceFallbackEnabled)
                .orElse(null);
    }

    /**
     * Applies the shared-context cycle and duplicate checks for a canonical schema key.
     *
     * @return true when the import was fully handled (cycle error set, or an already-parsed
     *         schema instance was reused) and no further loading is needed
     */
    private boolean handleCycleOrDuplicate(XsdSchemaReference xsdImport, XsdSchema owningSchema, String canonicalKey,
                                           Path resolvedPath, String namespace, String schemaLocation,
                                           ImportResolutionContext context) {
        if (context.isOnStack(canonicalKey)) {
            String chain = context.chainWith(canonicalKey);
            logger.warn("Circular import detected: {}", chain);
            xsdImport.markResolutionFailed("Circular import detected: " + chain);
            return true;
        }
        XsdSchema existing = context.getResolved(canonicalKey);
        if (existing != null) {
            logger.debug("Reusing already parsed imported schema for '{}'", canonicalKey);
            registerImportedSchema(owningSchema, namespace, schemaLocation, existing, context);
            linkTarget(xsdImport, existing, owningSchema);
            xsdImport.setResolvedPath(resolvedPath);
            // Intentionally no mergeSchemaComponents here: the first import keeps the
            // source-info attribution of the shared schema instance.
            return true;
        }
        return false;
    }

    /**
     * Links a reference to its loaded file. The target of a redefine or override belongs to the
     * referring schema's namespace, so a file without one takes it (chameleon).
     */
    private static void linkTarget(XsdSchemaReference reference, XsdSchema target, XsdSchema owningSchema) {
        if (reference instanceof XsdImport anImport) {
            anImport.setImportedSchema(target);
            return;
        }
        if (target.getTargetNamespace() == null) {
            target.setTargetNamespace(owningSchema.getTargetNamespace());
        }
        reference.setReferencedSchema(target);
    }

    /**
     * Registers a resolved imported schema on the owning schema, this factory's local map,
     * and — flattened — on the root schema so one-level consumers of
     * {@link XsdSchema#getImportedSchemas()} see transitive imports as well.
     */
    private void registerImportedSchema(XsdSchema owningSchema, String namespace, String schemaLocation,
                                        XsdSchema importedSchema, ImportResolutionContext context) {
        String importKey = importKey(owningSchema, namespace, schemaLocation, importedSchema);
        importedSchemas.put(importKey, importedSchema);
        owningSchema.addImportedSchema(importKey, importedSchema);

        XsdSchema root = context.rootSchema();
        if (root != owningSchema) {
            root.addImportedSchema(importKey(root, namespace, schemaLocation, importedSchema), importedSchema);
        }
    }

    /**
     * Picks the key of an imported schema. The namespace goes to the first file; a namespace can be
     * spread over several files, and a further one gets a key of its own so that all of them stay
     * in {@link XsdSchema#getImportedSchemas()}. A file already registered keeps its key.
     */
    private static String importKey(XsdSchema target, String namespace, String schemaLocation,
                                    XsdSchema importedSchema) {
        for (var entry : target.getImportedSchemas().entrySet()) {
            if (entry.getValue() == importedSchema) {
                return entry.getKey();
            }
        }
        String key = namespace != null ? namespace : schemaLocation;
        return target.getImportedSchemas().containsKey(key) ? key + "#" + schemaLocation : key;
    }

    /**
     * Canonical identity of a schema file for cycle/duplicate detection across import levels.
     * Uses the real path so the same file reached via different relative locations matches.
     */
    private static String canonicalKeyForFile(Path path) {
        try {
            return path.toRealPath().toString();
        } catch (Exception e) {
            return path.toAbsolutePath().normalize().toString();
        }
    }

    /** Result of loading a remote schema: its content plus the local cache file, if any. */
    private record RemoteSchema(String content, Path cachedPath) {
    }

    /**
     * Loads schema content from an HTTP/HTTPS URL, preferring the shared schema disk cache
     * (offline support, deduplication, and the cached file doubles as file context for
     * resolving the schema's own imports), with the proxy-aware {@link ConnectionService}
     * as fallback.
     *
     * @param url the schema URL
     * @return the loaded schema, or null if nothing could be loaded
     * @throws Exception if the fallback download fails
     */
    private RemoteSchema loadSchemaFromHTTP(String url) throws Exception {
        // "http://host/my schemas/a.xsd": escaped like Xerces does, so it downloads instead of
        // failing in URI.create (telemetry 3.7.0)
        url = org.fxt.freexmltoolkit.service.SchemaUrls.normalize(url);
        logger.info("Loading schema from HTTP: {}", url);

        try {
            Path cached = importContext.schemaCache().getOrDownload(url, null);
            if (cached != null && Files.exists(cached)) {
                String content = Files.readString(cached);
                if (!content.isEmpty()) {
                    logger.info("Loaded schema via disk cache: {} -> {}", url, cached);
                    return new RemoteSchema(content, cached);
                }
            }
        } catch (Exception e) {
            logger.debug("Schema cache lookup failed for {} ({}), falling back to direct download",
                    url, e.getMessage());
        }

        if (!importContext.isRemoteDownloadsAllowed()) {
            return null;
        }
        // The cache refuses internal addresses; the direct download must not make up for that
        if (!org.fxt.freexmltoolkit.util.PathValidator.isUrlSafeToAccess(url)) {
            logger.warn("Schema not downloaded (private or loopback address): {}", url);
            return null;
        }

        try {
            // Use ConnectionService for HTTP downloads (respects proxy settings)
            ConnectionService connectionService = ServiceRegistry.get(ConnectionService.class);

            java.net.URI uri;
            try {
                uri = java.net.URI.create(url);
            } catch (IllegalArgumentException invalid) {
                // still no URI after escaping (e.g. a bad host): the schema's reference, not an app error
                logger.warn("Schema location is not a valid URL: {} ({})", url, invalid.getMessage());
                return null;
            }
            String content = connectionService.getTextContentFromURL(uri);

            if (content != null && !content.isEmpty()) {
                logger.info("Successfully loaded schema from HTTP: {} ({} bytes)", url, content.length());
                return new RemoteSchema(content, null);
            } else {
                logger.warn("Empty content received from HTTP: {}", url);
                return null;
            }
        } catch (Exception e) {
            logger.error("Failed to load schema from HTTP: {}, error: {}", url, e.getMessage());
            throw e;
        }
    }

    /**
     * Loads schema content from an already-resolved local file path.
     *
     * @param path the resolved schema file path
     * @return the schema content as string, or null if the file does not exist
     * @throws Exception if reading fails
     */
    private String loadSchemaFromFile(Path path) throws Exception {
        logger.info("Loading schema from file: {}", path);

        if (!Files.exists(path)) {
            logger.warn("Schema file not found: {}", path);
            return null;
        }

        String content = Files.readString(path);
        logger.info("Successfully loaded schema from file: {} ({} bytes)", path, content.length());
        return content;
    }

    /**
     * Tags imported schema components with source info for tracking.
     * IMPORTANT: Components are NOT added as direct children of the main schema.
     * Instead, they remain in the importedSchemas map and are accessed via:
     * - globalElementIndex in XsdVisualTreeBuilder (for visual tree and ref resolution)
     * - importedSchemas map (for schema analysis features)
     *
     * This preserves the original structure where refs like "ds:Signature" are resolved
     * through the index, not by looking at schema children.
     *
     * @param importedSchema the imported schema
     * @param mainSchema the main schema (unused, kept for signature compatibility)
     * @param xsdImport the XsdImport node that triggered this import
     * @param resolvedPath the resolved path of the imported schema file
     */
    private void mergeSchemaComponents(XsdSchema importedSchema, XsdSchema _mainSchema,
                                        XsdSchemaReference xsdImport, Path resolvedPath) {
        int taggedElements = 0;
        int taggedTypes = 0;
        int taggedGroups = 0;
        String namespace = xsdImport instanceof XsdImport anImport ? anImport.getNamespace() : null;
        String schemaLocation = xsdImport.getSchemaLocation();

        // Create source info for imported nodes
        IncludeSourceInfo sourceInfo = IncludeSourceInfo.forImportedSchema(
                resolvedPath, schemaLocation, xsdImport);

        // Tag nodes in the imported schema with source info (but don't copy to main schema!)
        // This allows Schema Analysis to know where nodes come from, while keeping
        // the visual tree builder's ref resolution working correctly.
        for (XsdNode child : importedSchema.getChildren()) {
            // Skip import/include/redefine/override nodes
            if (child instanceof XsdImport || child instanceof XsdInclude ||
                child instanceof XsdRedefine || child instanceof XsdOverride) {
                continue;
            }

            // Tag the original node and its descendants with source info
            tagNodeWithSourceInfoRecursive(child, sourceInfo);

            // Track statistics
            if (child instanceof XsdElement) {
                taggedElements++;
                logger.debug("Tagged global element from import: {}", child.getName());
            } else if (child instanceof XsdComplexType) {
                taggedTypes++;
                logger.debug("Tagged complex type from import: {}", child.getName());
            } else if (child instanceof XsdSimpleType) {
                taggedTypes++;
                logger.debug("Tagged simple type from import: {}", child.getName());
            } else if (child instanceof XsdGroup || child instanceof XsdAttributeGroup) {
                taggedGroups++;
                logger.debug("Tagged group from import: {}", child.getName());
            }
        }

        logger.info("Tagged {} elements, {} types, {} groups in imported schema (namespace='{}', location='{}')",
                taggedElements, taggedTypes, taggedGroups, namespace, schemaLocation);
    }

    /**
     * Recursively tags a node and all its descendants with source info.
     *
     * @param node the node to tag
     * @param sourceInfo the source info to apply
     */
    private void tagNodeWithSourceInfoRecursive(XsdNode node, IncludeSourceInfo sourceInfo) {
        if (node == null) {
            return;
        }
        node.setSourceInfo(sourceInfo);
        for (XsdNode child : node.getChildren()) {
            tagNodeWithSourceInfoRecursive(child, sourceInfo);
        }
    }

    /**
     * Gets all imported schemas that have been loaded.
     *
     * @return map of namespace/location to imported schema
     */
    public java.util.Map<String, XsdSchema> getImportedSchemas() {
        return new java.util.HashMap<>(importedSchemas);
    }
}
