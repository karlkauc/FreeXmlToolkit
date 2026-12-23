package org.fxt.freexmltoolkit.service.xsd;

import java.io.StringReader;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.ConnectionService;
import org.fxt.freexmltoolkit.util.PathValidator;
import org.fxt.freexmltoolkit.util.SecureXmlFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXParseException;

/**
 * Unified resolver for xs:include and xs:import schema references.
 *
 * <p>This class consolidates schema resolution logic that was previously
 * scattered across XsdNodeFactory, XsdFlattenerService, and SchemaResourceResolver.</p>
 *
 * <h2>Features</h2>
 * <ul>
 *   <li>Circular reference detection for both includes and imports</li>
 *   <li>Support for local files (relative and absolute paths)</li>
 *   <li>Support for remote schemas (HTTP/HTTPS)</li>
 *   <li>In-memory caching of resolved schemas</li>
 *   <li>Configurable maximum include depth</li>
 *   <li>Progress reporting during resolution</li>
 * </ul>
 */
public class SchemaResolver {

    private static final Logger logger = LogManager.getLogger(SchemaResolver.class);

    private static final String XSD_NS = "http://www.w3.org/2001/XMLSchema";
    private static final String FXT_NS = "http://freexmltoolkit.org/schema/flattening";
    private static final String FXT_PREFIX = "fxt";

    private final DocumentBuilderFactory documentBuilderFactory;
    private final XsdParseOptions options;

    // Circular reference detection
    private final Set<Path> includeStack = new LinkedHashSet<>();
    private final Set<Path> processedIncludes = new HashSet<>();
    private final Set<String> processedImports = new HashSet<>();

    // Caching
    private final Map<Path, ParsedSchema> includeCache = new ConcurrentHashMap<>();
    private final Map<String, ParsedSchema> importCache = new ConcurrentHashMap<>();

    // Statistics
    private int resolvedIncludeCount = 0;
    private int resolvedImportCount = 0;
    private int failedIncludeCount = 0;
    private int failedImportCount = 0;

    /**
     * Creates a new SchemaResolver with the given options.
     *
     * @param options the parsing options
     */
    public SchemaResolver(XsdParseOptions options) {
        this.options = options != null ? options : XsdParseOptions.defaults();

        this.documentBuilderFactory = org.fxt.freexmltoolkit.util.SecureXmlFactory.createSecureDocumentBuilderFactory();
        this.documentBuilderFactory.setNamespaceAware(true);
        this.documentBuilderFactory.setIgnoringComments(false);
        this.documentBuilderFactory.setIgnoringElementContentWhitespace(false);

        // Allow DOCTYPE declarations (required for some W3C schemas like xmldsig-core-schema.xsd)
        // but disable external entity processing for security
        try {
            this.documentBuilderFactory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", false);
            this.documentBuilderFactory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            this.documentBuilderFactory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            this.documentBuilderFactory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            this.documentBuilderFactory.setExpandEntityReferences(false);
        } catch (Exception e) {
            logger.warn("Could not configure all XML security features: {}", e.getMessage());
        }
    }

    /**
     * Resolves all xs:include and xs:import references in a schema.
     *
     * @param parsedSchema the schema to resolve references in
     * @return the schema with all references resolved
     * @throws XsdParseException if resolution fails
     */
    public ParsedSchema resolveReferences(ParsedSchema parsedSchema) throws XsdParseException {
        Path baseDir = parsedSchema.getBaseDirectory();
        Element schemaElement = parsedSchema.getSchemaElement();
        Document document = parsedSchema.getDocument();

        // Process includes
        List<ParsedSchema.ResolvedInclude> resolvedIncludes = resolveIncludes(schemaElement, baseDir, 0);

        // In FLATTEN mode, inline the content of included schemas into the main document
        if (options.getIncludeMode() == XsdParseOptions.IncludeMode.FLATTEN) {
            // Track processed schemas to avoid duplicates
            Set<Path> processedSchemas = new HashSet<>();
            flattenIncludes(document, schemaElement, resolvedIncludes, processedSchemas);

            // POST-PROCESSING: Remove all comments if option is enabled
            if (options.isRemoveComments()) {
                removeAllComments(document);
            }
        }

        ParsedSchema.Builder builder = ParsedSchema.builder()
                .document(document)
                .schemaElement(schemaElement)
                .sourceFile(parsedSchema.getSourceFile().orElse(null))
                .targetNamespace(parsedSchema.getTargetNamespace())
                .namespaceDeclarations(parsedSchema.getNamespaceDeclarations())
                .parseTime(parsedSchema.getParseTime())
                .options(parsedSchema.getOptions())
                .leadingComments(parsedSchema.getLeadingComments())
                .resolvedIncludes(resolvedIncludes);

        // Process imports
        if (options.isResolveImports()) {
            List<ParsedSchema.ResolvedImport> resolvedImports = resolveImports(schemaElement, baseDir);
            builder.resolvedImports(resolvedImports);
        }

        return builder.build();
    }

    /**
     * Flattens includes by inlining their content into the main schema.
     * Removes xs:include elements and inserts the children of the included schema.
     * Uses deduplication to prevent the same schema from being included multiple times.
     *
     * @param document         the main document
     * @param schemaElement    the main schema element
     * @param includes         the resolved includes
     * @param processedSchemas set of already processed schema paths (for deduplication)
     */
    private void flattenIncludes(Document document, Element schemaElement,
                                 List<ParsedSchema.ResolvedInclude> includes,
                                 Set<Path> processedSchemas) {
        // Find and process all xs:include elements
        NodeList children = schemaElement.getChildNodes();
        List<Element> includeElements = new ArrayList<>();

        // Collect all include elements first (avoid modification during iteration)
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node instanceof Element element && isXsdElement(element, "include")) {
                includeElements.add(element);
            }
        }

        // Process each include element
        for (Element includeElement : includeElements) {
            String schemaLocation = includeElement.getAttribute("schemaLocation");

            // Find the matching resolved include
            ParsedSchema.ResolvedInclude resolvedInclude = findMatchingInclude(includes, schemaLocation);

            if (resolvedInclude != null && resolvedInclude.isResolved() && resolvedInclude.parsedSchema() != null) {
                Path includedSchemaPath = resolvedInclude.resolvedPath();

                // Check if this schema has already been processed (deduplication)
                if (includedSchemaPath != null && processedSchemas.contains(includedSchemaPath)) {
                    logger.debug("Skipping already processed schema: {}", includedSchemaPath.getFileName());
                    // Remove the xs:include element but don't re-insert the content
                    schemaElement.removeChild(includeElement);
                    continue;
                }

                // Mark this schema as processed
                if (includedSchemaPath != null) {
                    processedSchemas.add(includedSchemaPath);
                }

                // Get the content from the included schema
                Element includedSchemaElement = resolvedInclude.parsedSchema().getSchemaElement();

                // First, recursively flatten any nested includes in the included schema
                List<ParsedSchema.ResolvedInclude> nestedIncludes = resolvedInclude.parsedSchema().getResolvedIncludes();
                if (nestedIncludes != null && !nestedIncludes.isEmpty()) {
                    flattenIncludes(resolvedInclude.parsedSchema().getDocument(),
                                  includedSchemaElement, nestedIncludes, processedSchemas);
                }

                // Insert the children of the included schema before the include element
                NodeList includedChildren = includedSchemaElement.getChildNodes();
                List<Node> nodesToImport = new ArrayList<>();

                // Collect nodes to import (skip xs:include and xs:import in included files)
                for (int i = 0; i < includedChildren.getLength(); i++) {
                    Node child = includedChildren.item(i);
                    if (child instanceof Element childElement) {
                        // Skip include and import elements from included files
                        if (isXsdElement(childElement, "include") || isXsdElement(childElement, "import")) {
                            continue;
                        }
                        nodesToImport.add(child);
                    } else if (child instanceof org.w3c.dom.Comment) {
                        // Preserve comments
                        nodesToImport.add(child);
                    }
                }

                // Determine source file name for tracking
                String sourceFileName = resolvedInclude.resolvedPath() != null
                        ? resolvedInclude.resolvedPath().getFileName().toString()
                        : schemaLocation;

                // Track if we need to add the fxt namespace
                boolean fxtNamespaceNeeded = false;

                // Import and insert the nodes
                for (Node nodeToImport : nodesToImport) {
                    Node importedNode = document.importNode(nodeToImport, true);

                    // Add source file appinfo if enabled and node is an XSD element
                    // Only add to top-level XSD constructs (elements, types, groups, etc.)
                    if (options.isAddSourceFileAsAppinfo() && importedNode instanceof Element importedElement
                            && (isXsdElement(importedElement, "element")
                            || isXsdElement(importedElement, "complexType")
                            || isXsdElement(importedElement, "simpleType")
                            || isXsdElement(importedElement, "group")
                            || isXsdElement(importedElement, "attributeGroup")
                            || isXsdElement(importedElement, "attribute"))) {
                        addSourceFileAppinfo(document, importedElement, sourceFileName);
                        fxtNamespaceNeeded = true;
                    }

                    schemaElement.insertBefore(importedNode, includeElement);
                }

                // Ensure fxt namespace is declared if we added any appinfo
                if (fxtNamespaceNeeded) {
                    ensureFxtNamespaceDeclared(schemaElement);
                }

                // Add a comment indicating where the content came from (only if not removing comments)
                if (!options.isRemoveComments()) {
                    String sourceComment = " Included from: " + sourceFileName + " ";
                    org.w3c.dom.Comment comment = document.createComment(sourceComment);
                    schemaElement.insertBefore(comment, includeElement);
                }

                logger.debug("Flattened include: {} ({} elements)", schemaLocation, nodesToImport.size());
            }

            // Remove the xs:include element
            schemaElement.removeChild(includeElement);
        }
    }

    /**
     * Finds a resolved include matching the given schema location.
     *
     * @param includes       the list of resolved includes to search
     * @param schemaLocation the schema location to match
     * @return the matching resolved include, or null if not found
     */
    private ParsedSchema.ResolvedInclude findMatchingInclude(List<ParsedSchema.ResolvedInclude> includes, String schemaLocation) {
        if (schemaLocation == null || includes == null) {
            return null;
        }

        for (ParsedSchema.ResolvedInclude include : includes) {
            if (schemaLocation.equals(include.schemaLocation())) {
                return include;
            }
        }

        return null;
    }

    /**
     * Resolves all xs:include directives in a schema element.
     *
     * @param schemaElement the schema element
     * @param baseDir       the base directory for relative paths
     * @param depth         current include depth
     * @return list of resolved includes
     * @throws XsdParseException if resolution fails
     */
    private List<ParsedSchema.ResolvedInclude> resolveIncludes(Element schemaElement, Path baseDir, int depth)
            throws XsdParseException {
        List<ParsedSchema.ResolvedInclude> resolved = new ArrayList<>();

        if (depth >= options.getMaxIncludeDepth()) {
            throw XsdParseException.maxDepthExceeded(depth, options.getMaxIncludeDepth());
        }

        NodeList children = schemaElement.getChildNodes();
        int totalIncludes = countElements(children, "include");
        int currentInclude = 0;

        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node instanceof Element element && isXsdElement(element, "include")) {
                currentInclude++;
                options.reportProgress("Resolving include " + currentInclude + "/" + totalIncludes,
                        currentInclude - 1, totalIncludes);

                ParsedSchema.ResolvedInclude include = resolveInclude(element, baseDir, depth);
                resolved.add(include);
            }
        }

        return resolved;
    }

    /**
     * Resolves a single xs:include directive.
     */
    private ParsedSchema.ResolvedInclude resolveInclude(Element includeElement, Path baseDir, int depth)
            throws XsdParseException {
        String schemaLocation = includeElement.getAttribute("schemaLocation");

        if (schemaLocation == null || schemaLocation.isBlank()) {
            failedIncludeCount++;
            options.reportWarning("xs:include without schemaLocation attribute");
            return new ParsedSchema.ResolvedInclude(
                    schemaLocation, null, null, "No schemaLocation attribute");
        }

        // Schema Library lookup by systemId/catalog before falling back to plain path resolution.
        Path fromLibrary = libraryPathFor(null, schemaLocation, baseDir);
        if (fromLibrary != null) {
            // A file next to the including schema wins; a library file is copied there.
            schemaLocation = org.fxt.freexmltoolkit.service.LocalSchemaCopies
                    .localize(baseDir, schemaLocation, fromLibrary).toString();   // local from here on
        } else if (schemaLocation.startsWith("http://") || schemaLocation.startsWith("https://")) {
            Path copy = localCopyOfRemote(null, schemaLocation, baseDir);
            if (copy != null) {
                schemaLocation = copy.toString();
            }
        }

        // Skip remote schemas in this resolver (they're handled separately)
        if (schemaLocation.contains("://")) {
            try {
                ParsedSchema remoteParsed = resolveRemoteSchema(schemaLocation);
                resolvedIncludeCount++;
                return new ParsedSchema.ResolvedInclude(
                        schemaLocation, null, remoteParsed, null);
            } catch (XsdParseException e) {
                failedIncludeCount++;
                return new ParsedSchema.ResolvedInclude(
                        schemaLocation, null, null, e.getMessage());
            }
        }

        // Resolve path
        Path resolvedPath;
        try {
            resolvedPath = resolvePath(schemaLocation, baseDir);
        } catch (Exception e) {
            failedIncludeCount++;
            return new ParsedSchema.ResolvedInclude(
                    schemaLocation, null, null, "Path resolution failed: " + e.getMessage());
        }

        // Check if file exists
        if (!Files.exists(resolvedPath)) {
            failedIncludeCount++;
            return new ParsedSchema.ResolvedInclude(
                    schemaLocation, resolvedPath, null, "File not found");
        }

        // Get real path (resolves symlinks)
        Path realPath;
        try {
            realPath = resolvedPath.toRealPath();
        } catch (Exception e) {
            failedIncludeCount++;
            return new ParsedSchema.ResolvedInclude(
                    schemaLocation, resolvedPath, null, "Cannot resolve real path: " + e.getMessage());
        }

        // Check for duplicates
        if (processedIncludes.contains(realPath)) {
            logger.debug("Include already processed: {}", realPath);
            // Return cached result if available
            ParsedSchema cached = includeCache.get(realPath);
            return new ParsedSchema.ResolvedInclude(schemaLocation, realPath, cached, null);
        }

        // Check for circular includes
        if (includeStack.contains(realPath)) {
            failedIncludeCount++;
            options.reportWarning("Circular include detected: " + realPath);
            return new ParsedSchema.ResolvedInclude(
                    schemaLocation, realPath, null, "Circular include detected");
        }

        // Push to stack for circular detection
        includeStack.add(realPath);

        try {
            // Parse the included schema
            DocumentBuilder builder = documentBuilderFactory.newDocumentBuilder();
            Document includedDoc = builder.parse(realPath.toFile());
            Element includedRoot = includedDoc.getDocumentElement();

            if (!isXsdElement(includedRoot, "schema")) {
                failedIncludeCount++;
                return new ParsedSchema.ResolvedInclude(
                        schemaLocation, realPath, null, "Root element is not xs:schema");
            }

            // Recursively resolve includes in the included schema
            Path nextBaseDir = realPath.getParent();
            List<ParsedSchema.ResolvedInclude> nestedIncludes = resolveIncludes(includedRoot, nextBaseDir, depth + 1);

            // Build ParsedSchema for the include with nested includes
            ParsedSchema includedParsed = ParsedSchema.builder()
                    .document(includedDoc)
                    .schemaElement(includedRoot)
                    .sourceFile(realPath)
                    .targetNamespace(includedRoot.getAttribute("targetNamespace"))
                    .namespaceDeclarations(extractNamespaces(includedRoot))
                    .resolvedIncludes(nestedIncludes)
                    .options(options)
                    .build();

            // Cache and mark as processed
            processedIncludes.add(realPath);
            if (options.isCacheEnabled()) {
                includeCache.put(realPath, includedParsed);
            }

            resolvedIncludeCount++;
            logger.debug("Successfully resolved include: {}", realPath);

            return new ParsedSchema.ResolvedInclude(schemaLocation, realPath, includedParsed, null);

        } catch (SAXParseException e) {
            failedIncludeCount++;
            return new ParsedSchema.ResolvedInclude(
                    schemaLocation, realPath, null,
                    String.format("Parse error at line %d, column %d: %s",
                            e.getLineNumber(), e.getColumnNumber(), e.getMessage()));
        } catch (Exception e) {
            failedIncludeCount++;
            return new ParsedSchema.ResolvedInclude(
                    schemaLocation, realPath, null, "Parse error: " + e.getMessage());
        } finally {
            includeStack.remove(realPath);
        }
    }

    /**
     * Resolves all xs:import directives in a schema element.
     *
     * @param schemaElement the schema element containing import directives
     * @param baseDir       the base directory for resolving relative schema locations
     * @return list of resolved imports with their status and parsed schemas
     */
    private List<ParsedSchema.ResolvedImport> resolveImports(Element schemaElement, Path baseDir) {
        List<ParsedSchema.ResolvedImport> resolved = new ArrayList<>();

        NodeList children = schemaElement.getChildNodes();
        int totalImports = countElements(children, "import");
        int currentImport = 0;

        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node instanceof Element element && isXsdElement(element, "import")) {
                currentImport++;
                options.reportProgress("Resolving import " + currentImport + "/" + totalImports,
                        currentImport - 1, totalImports);

                ParsedSchema.ResolvedImport imp = resolveImport(element, baseDir);
                resolved.add(imp);
            }
        }

        return resolved;
    }

    /**
     * Resolves a single xs:import directive.
     *
     * @param importElement the xs:import element to resolve
     * @param baseDir       the base directory for resolving relative schema locations
     * @return the resolved import containing the parsed schema or error information
     */
    private ParsedSchema.ResolvedImport resolveImport(Element importElement, Path baseDir) {
        String namespace = importElement.getAttribute("namespace");
        String schemaLocation = importElement.getAttribute("schemaLocation");

        // Imports can have namespace only (schema location is optional)
        if ((namespace == null || namespace.isBlank()) && (schemaLocation == null || schemaLocation.isBlank())) {
            failedImportCount++;
            return new ParsedSchema.ResolvedImport(
                    namespace, schemaLocation, null, null, "Both namespace and schemaLocation are empty");
        }

        // If no schemaLocation, try the Schema Library by namespace before giving up.
        if (schemaLocation == null || schemaLocation.isBlank()) {
            Path libraryPath = libraryPathFor(namespace, null, baseDir);
            if (libraryPath != null) {
                schemaLocation = libraryPath.toString();
            } else {
                return new ParsedSchema.ResolvedImport(namespace, null, null, null, null);
            }
        }

        // Check for duplicates
        String importKey = namespace != null ? namespace : schemaLocation;
        if (processedImports.contains(importKey)) {
            logger.debug("Import already processed: {}", importKey);
            ParsedSchema cached = importCache.get(importKey);
            return new ParsedSchema.ResolvedImport(namespace, schemaLocation, null, cached, null);
        }

        processedImports.add(importKey);

        try {
            // Resolve schema location
            ParsedSchema importedSchema;

            boolean remoteLocation = schemaLocation.startsWith("http://") || schemaLocation.startsWith("https://");
            // A remote import is read from its local copy next to the importing schema, which
            // is written on the first download (LocalSchemaCopies).
            Path remoteCopy = remoteLocation ? localCopyOfRemote(namespace, schemaLocation, baseDir) : null;
            if (remoteLocation && remoteCopy == null) {
                // Remote import
                importedSchema = resolveRemoteSchema(schemaLocation);
            } else {
                // Local import
                Path resolvedPath = remoteCopy != null ? remoteCopy : resolvePath(schemaLocation, baseDir);

                if (!Files.exists(resolvedPath)) {
                    Path fromLibrary = libraryPathFor(namespace, schemaLocation, baseDir);
                    if (fromLibrary != null) {
                        resolvedPath = org.fxt.freexmltoolkit.service.LocalSchemaCopies
                                .localize(baseDir, schemaLocation, fromLibrary);
                    } else {
                        failedImportCount++;
                        return new ParsedSchema.ResolvedImport(
                                namespace, schemaLocation, resolvedPath, null, "File not found");
                    }
                }

                DocumentBuilder builder = documentBuilderFactory.newDocumentBuilder();
                Document importedDoc = builder.parse(resolvedPath.toFile());
                Element importedRoot = importedDoc.getDocumentElement();

                if (!isXsdElement(importedRoot, "schema")) {
                    failedImportCount++;
                    return new ParsedSchema.ResolvedImport(
                            namespace, schemaLocation, resolvedPath, null, "Root element is not xs:schema");
                }

                importedSchema = ParsedSchema.builder()
                        .document(importedDoc)
                        .schemaElement(importedRoot)
                        .sourceFile(resolvedPath)
                        .targetNamespace(importedRoot.getAttribute("targetNamespace"))
                        .namespaceDeclarations(extractNamespaces(importedRoot))
                        .options(options)
                        .build();

                // Cache
                if (options.isCacheEnabled()) {
                    importCache.put(importKey, importedSchema);
                }

                resolvedImportCount++;
                return new ParsedSchema.ResolvedImport(namespace, schemaLocation, resolvedPath, importedSchema, null);
            }

            // For remote schemas
            if (options.isCacheEnabled()) {
                importCache.put(importKey, importedSchema);
            }

            resolvedImportCount++;
            return new ParsedSchema.ResolvedImport(namespace, schemaLocation, null, importedSchema, null);

        } catch (Exception e) {
            failedImportCount++;
            return new ParsedSchema.ResolvedImport(
                    namespace, schemaLocation, null, null, "Failed to load: " + e.getMessage());
        }
    }

    /**
     * The local copy of a remote import: an existing one, or one written from the schema cache
     * (downloading when needed). Null when copies are off, the folder cannot be written or the
     * download fails — the caller then reads the URL as before.
     */
    private Path localCopyOfRemote(String namespace, String url, Path baseDir) {
        Path existing = org.fxt.freexmltoolkit.service.LocalSchemaCopies.existing(baseDir, url,
                namespace == null || namespace.isBlank() ? null : namespace).orElse(null);
        if (existing != null || !org.fxt.freexmltoolkit.service.LocalSchemaCopies.enabled() || baseDir == null
                || !PathValidator.isUrlSafeToAccess(url)
                || !org.fxt.freexmltoolkit.service.SchemaLibraryServiceImpl.shared().isRemoteDownloadAllowed()) {
            return existing;
        }
        try {
            Path cached = org.fxt.freexmltoolkit.service.SchemaResourceCache.shared().getOrDownload(url);
            Path copy = org.fxt.freexmltoolkit.service.LocalSchemaCopies.localize(baseDir, url, cached);
            return copy.equals(cached) ? null : copy;
        } catch (Exception e) {
            logger.debug("No local copy for remote import '{}': {}", url, e.getMessage());
            return null;
        }
    }

    /**
     * Resolves a remote schema from HTTP/HTTPS.
     *
     * <p><b>Security:</b> This method validates URLs to prevent SSRF attacks.
     * URLs pointing to internal networks, localhost, or metadata endpoints are rejected.
     */
    private ParsedSchema resolveRemoteSchema(String url) throws XsdParseException {
        logger.info("Resolving remote schema: {}", url);

        // SECURITY: Validate URL to prevent SSRF attacks
        if (!PathValidator.isUrlSafeToAccess(url)) {
            logger.error("SECURITY: Blocked SSRF attempt - URL targets internal/private network: {}", url);
            throw new XsdParseException("Security: Remote schema URL is not allowed (points to internal network): " + url);
        }

        try {
            ConnectionService connectionService = ServiceRegistry.get(ConnectionService.class);
            String content = connectionService.getTextContentFromURL(URI.create(url));

            if (content == null || content.isEmpty()) {
                throw XsdParseException.networkError(url, new Exception("Empty response"));
            }

            DocumentBuilder builder = documentBuilderFactory.newDocumentBuilder();
            Document doc = builder.parse(new InputSource(new StringReader(content)));
            Element root = doc.getDocumentElement();

            if (!isXsdElement(root, "schema")) {
                throw new XsdParseException("Remote resource is not a valid XSD schema: " + url);
            }

            return ParsedSchema.builder()
                    .document(doc)
                    .schemaElement(root)
                    .targetNamespace(root.getAttribute("targetNamespace"))
                    .namespaceDeclarations(extractNamespaces(root))
                    .options(options)
                    .build();

        } catch (XsdParseException e) {
            throw e;
        } catch (Exception e) {
            throw XsdParseException.networkError(url, e);
        }
    }

    /**
     * Resolves a schema location to an absolute path.
     */
    private Path resolvePath(String schemaLocation, Path baseDir) {
        // Handle file:// URIs
        if (schemaLocation.startsWith("file://")) {
            String path = schemaLocation.substring(7);
            // Handle Windows paths (file:///C:/...)
            if (path.length() > 2 && path.charAt(0) == '/' && path.charAt(2) == ':') {
                path = path.substring(1);
            }
            return Path.of(path).toAbsolutePath().normalize();
        }

        // Handle absolute paths
        Path schemaPath = Path.of(schemaLocation);
        if (schemaPath.isAbsolute()) {
            return schemaPath.normalize();
        }

        // Resolve relative to base directory
        if (baseDir != null) {
            return baseDir.resolve(schemaLocation).normalize();
        }

        return schemaPath.toAbsolutePath().normalize();
    }

    /**
     * Looks up a schema in the Schema Library, first by systemId/catalog (using
     * {@code schemaLocation} as the system identifier), then by namespace. The offline rule
     * of {@link org.fxt.freexmltoolkit.service.SchemaLibraryLookup} applies: remote entries
     * are only downloaded when {@code isRemoteDownloadAllowed()}.
     *
     * @return the resolved local file path, or {@code null} on a miss; never throws.
     */
    private static Path libraryPathFor(String namespace, String schemaLocation, Path baseDir) {
        var library = org.fxt.freexmltoolkit.service.SchemaLibraryServiceImpl.shared();
        String base = baseDir != null ? baseDir.toUri().toString() : null;
        return org.fxt.freexmltoolkit.service.SchemaLibraryLookup
                .localFileFor(library, namespace, schemaLocation, base, library.isRemoteDownloadAllowed())
                .orElse(null);
    }

    /**
     * Checks if an element is an XSD element with the given local name.
     */
    private boolean isXsdElement(Element element, String localName) {
        return XSD_NS.equals(element.getNamespaceURI()) && localName.equals(element.getLocalName());
    }

    /**
     * Extracts namespace declarations from a schema element.
     */
    private Map<String, String> extractNamespaces(Element schemaElement) {
        Map<String, String> namespaces = new LinkedHashMap<>();

        for (int i = 0; i < schemaElement.getAttributes().getLength(); i++) {
            Node attr = schemaElement.getAttributes().item(i);
            String name = attr.getNodeName();

            if (name.startsWith("xmlns:")) {
                String prefix = name.substring(6);
                namespaces.put(prefix, attr.getNodeValue());
            } else if ("xmlns".equals(name)) {
                namespaces.put("", attr.getNodeValue());
            }
        }

        return namespaces;
    }

    /**
     * Counts elements with a specific local name.
     */
    private int countElements(NodeList nodes, String localName) {
        int count = 0;
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if (node instanceof Element element && isXsdElement(element, localName)) {
                count++;
            }
        }
        return count;
    }

    /**
     * Clears the include stack (for reuse between schemas).
     */
    public void reset() {
        includeStack.clear();
        processedIncludes.clear();
        processedImports.clear();
    }

    /**
     * Clears all caches.
     */
    public void clearCache() {
        includeCache.clear();
        importCache.clear();
        reset();
    }

    // =========================================================================
    // Comment Removal Methods
    // =========================================================================

    /**
     * Removes all XML comment nodes from the document tree.
     * This is a post-processing step for the "remove comments" option.
     *
     * @param document the document to process
     */
    private void removeAllComments(Document document) {
        removeCommentsRecursively(document.getDocumentElement());

        // Also remove comments before the root element (leading comments)
        Node node = document.getFirstChild();
        while (node != null) {
            Node next = node.getNextSibling();
            if (node instanceof org.w3c.dom.Comment) {
                document.removeChild(node);
            }
            if (node == document.getDocumentElement()) {
                break; // Stop at root element
            }
            node = next;
        }

        logger.debug("Removed all comments from document");
    }

    /**
     * Recursively removes comment nodes from an element and its descendants.
     *
     * @param element the element to process
     */
    private void removeCommentsRecursively(Element element) {
        NodeList children = element.getChildNodes();
        List<Node> commentsToRemove = new ArrayList<>();

        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child instanceof org.w3c.dom.Comment) {
                commentsToRemove.add(child);
            } else if (child instanceof Element childElement) {
                removeCommentsRecursively(childElement);
            }
        }

        for (Node comment : commentsToRemove) {
            element.removeChild(comment);
        }
    }

    // =========================================================================
    // Source File Tracking Methods
    // =========================================================================

    /**
     * Adds xs:appinfo with source file information to an element.
     * Creates xs:annotation if it doesn't exist.
     *
     * @param document       the document
     * @param element        the element to add appinfo to
     * @param sourceFileName the source file name
     */
    private void addSourceFileAppinfo(Document document, Element element, String sourceFileName) {
        // Find or create xs:annotation (must be first child per XSD spec)
        Element annotation = findOrCreateAnnotation(document, element);

        // Create xs:appinfo
        Element appinfo = document.createElementNS(XSD_NS, "xs:appinfo");

        // Create fxt:sourceFile element
        Element sourceFile = document.createElementNS(FXT_NS, FXT_PREFIX + ":sourceFile");
        sourceFile.setTextContent(sourceFileName);

        appinfo.appendChild(sourceFile);
        annotation.appendChild(appinfo);

        logger.trace("Added source file appinfo '{}' to element '{}'",
                sourceFileName, element.getAttribute("name"));
    }

    /**
     * Finds existing xs:annotation or creates a new one as first child.
     *
     * @param document the document
     * @param element  the element to find or create annotation in
     * @return the annotation element
     */
    private Element findOrCreateAnnotation(Document document, Element element) {
        // Look for existing annotation as first element child
        NodeList children = element.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child instanceof Element el && isXsdElement(el, "annotation")) {
                return el;
            }
        }

        // Create new annotation as first child (per XSD spec)
        Element annotation = document.createElementNS(XSD_NS, "xs:annotation");
        element.insertBefore(annotation, element.getFirstChild());
        return annotation;
    }

    /**
     * Ensures the fxt namespace is declared on the schema element.
     *
     * @param schemaElement the schema element
     */
    private void ensureFxtNamespaceDeclared(Element schemaElement) {
        String existingNs = schemaElement.getAttributeNS("http://www.w3.org/2000/xmlns/", FXT_PREFIX);
        if (existingNs == null || existingNs.isEmpty()) {
            schemaElement.setAttributeNS("http://www.w3.org/2000/xmlns/",
                "xmlns:" + FXT_PREFIX, FXT_NS);
            logger.debug("Added fxt namespace declaration to schema element");
        }
    }

    /**
     * Gets the count of successfully resolved include statements.
     *
     * @return the number of successfully resolved includes
     */
    public int getResolvedIncludeCount() {
        return resolvedIncludeCount;
    }

    /**
     * Gets the count of successfully resolved import statements.
     *
     * @return the number of successfully resolved imports
     */
    public int getResolvedImportCount() {
        return resolvedImportCount;
    }

    /**
     * Gets the count of failed include resolution attempts.
     *
     * @return the number of failed include resolutions
     */
    public int getFailedIncludeCount() {
        return failedIncludeCount;
    }

    /**
     * Gets the count of failed import resolution attempts.
     *
     * @return the number of failed import resolutions
     */
    public int getFailedImportCount() {
        return failedImportCount;
    }

    /**
     * Gets comprehensive statistics about all schema resolution operations performed.
     *
     * @return statistics about resolution results including counts of resolved, failed, and cached schemas
     */
    public ResolutionStatistics getStatistics() {
        return new ResolutionStatistics(
                resolvedIncludeCount, failedIncludeCount,
                resolvedImportCount, failedImportCount,
                includeCache.size(), importCache.size()
        );
    }

    /**
     * Statistics about schema resolution.
     * @param resolvedIncludes Number of resolved includes
     * @param failedIncludes Number of failed includes
     * @param resolvedImports Number of resolved imports
     * @param failedImports Number of failed imports
     * @param cachedIncludes Number of cached includes used
     * @param cachedImports Number of cached imports used
     */
    public record ResolutionStatistics(
            int resolvedIncludes,
            int failedIncludes,
            int resolvedImports,
            int failedImports,
            int cachedIncludes,
            int cachedImports
    ) {
        /**
         * Gets the total count of successfully resolved schemas (includes and imports combined).
         *
         * @return the sum of resolved includes and resolved imports
         */
        public int totalResolved() {
            return resolvedIncludes + resolvedImports;
        }

        /**
         * Gets the total count of failed schema resolutions (includes and imports combined).
         *
         * @return the sum of failed includes and failed imports
         */
        public int totalFailed() {
            return failedIncludes + failedImports;
        }
    }

    // =========================================================================
    // LSResourceResolver Implementation for SchemaFactory compatibility
    // =========================================================================

    /**
     * Creates an LSResourceResolver that can be used with SchemaFactory for validation.
     * This provides the same resolution logic as the SchemaResolver but in the
     * LSResourceResolver interface required by javax.xml.validation.SchemaFactory.
     *
     * @param baseDir the base directory for resolving relative paths
     * @return an LSResourceResolver implementation
     */
    public org.w3c.dom.ls.LSResourceResolver createLSResourceResolver(Path baseDir) {
        return new ValidationResourceResolver(baseDir);
    }

    /**
     * LSResourceResolver implementation for use with SchemaFactory.
     * Provides the same resolution logic as SchemaResolver but in the interface
     * required by javax.xml.validation.
     */
    public class ValidationResourceResolver implements org.w3c.dom.ls.LSResourceResolver {

        private final Path baseDir;
        // Records which document (normalized base URI) first requested each resolved URI.
        // Walking these parent links reconstructs the resolution path, so a real cycle
        // (a schema transitively importing itself) is detectable even though
        // LSResourceResolver has no "resolution finished" callback. Resolutions flagged
        // as circular are never recorded, so the map stays acyclic.
        private final ThreadLocal<java.util.Map<String, String>> parentUris =
                ThreadLocal.withInitial(java.util.HashMap::new);
        private final org.fxt.freexmltoolkit.service.SchemaResourceCache cache;

        /**
         * Creates a new ValidationResourceResolver with the specified base directory.
         *
         * @param baseDir the base directory for resolving relative schema paths
         */
        public ValidationResourceResolver(Path baseDir) {
            this.baseDir = baseDir;
            this.cache = org.fxt.freexmltoolkit.service.SchemaResourceCache.shared();
        }

        @Override
        public org.w3c.dom.ls.LSInput resolveResource(String type, String namespaceURI, String publicId,
                                                       String systemId, String baseURI) {
            logger.debug("LSResourceResolver - type: {}, namespace: {}, systemId: {}, baseURI: {}",
                    type, namespaceURI, systemId, baseURI);

            if (systemId == null || systemId.isBlank()) {
                logger.debug("SystemId is null or blank, returning null");
                return null;
            }

            org.w3c.dom.ls.LSInput emptyDtd = SecureXmlFactory.emptyDtd(type, publicId, systemId, baseURI);
            if (emptyDtd != null) {
                return emptyDtd;
            }

            // Check for circular imports: a cycle exists only if the requested schema is
            // already an ancestor on the resolution path. Repeated requests for the same
            // schema from different documents (diamond imports) or repeated compilations
            // are legitimate and resolved normally.
            String normalizedSystemId = normalizeSystemId(systemId, baseURI);
            String normalizedBase = normalizeBaseUri(baseURI);
            if (isOnResolutionPath(normalizedSystemId, normalizedBase)) {
                logger.warn("Circular import detected for: {}", normalizedSystemId);
                return null;
            }
            parentUris.get().putIfAbsent(normalizedSystemId, normalizedBase);

            boolean remoteSystemId = systemId.startsWith("http://") || systemId.startsWith("https://");
            Path copyDir = org.fxt.freexmltoolkit.service.LocalSchemaCopies.folderOf(baseURI);

            // A file next to the referencing schema wins: the referenced file itself, or the
            // local copy of a downloaded schema (LocalSchemaCopies).
            try {
                if (!remoteSystemId) {
                    Path local = resolveLocalPath(systemId, baseURI);
                    if (!org.fxt.freexmltoolkit.util.LocalUris.isLocalPath(systemId)
                            || systemId.regionMatches(true, 0, "file:", 0, 5)
                            && !org.fxt.freexmltoolkit.util.LocalUris.isLocal(systemId)
                            || systemId.regionMatches(true, 0, "file:", 0, 5)
                            && !org.fxt.freexmltoolkit.util.ReadScope.allows(uriToPath(systemId))) {
                        return unavailable(systemId, publicId, normalizedBase);
                    }
                    if (local != null && java.nio.file.Files.isRegularFile(local)) {
                        return resolveLocalForValidation(systemId, publicId, baseURI);
                    }
                }
                Path copy = org.fxt.freexmltoolkit.service.LocalSchemaCopies
                        .existing(copyDir, systemId, namespaceURI).orElse(null);
                if (copy != null) {
                    return serveCopy(copy, remoteSystemId ? systemId : remoteUrlFor(systemId, baseURI),
                            publicId, normalizedBase);
                }
            } catch (Exception e) {
                logger.debug("Local lookup failed for '{}': {}", systemId, e.getMessage());
            }

            // Schema Library next (user mappings → catalogs → bundled); a miss falls through.
            org.w3c.dom.ls.LSInput fromLibrary = resolveFromLibrary(namespaceURI, publicId, systemId, baseURI, normalizedBase);
            if (fromLibrary != null) {
                return fromLibrary;
            }

            try {
                // Handle remote URLs (HTTP/HTTPS)
                if (remoteSystemId) {
                    org.w3c.dom.ls.LSInput fetched =
                            resolveRemoteForValidation(systemId, publicId, copyDir, systemId, normalizedBase);
                    return fetched != null ? fetched : unavailable(systemId, publicId, normalizedBase);
                }

                // A relative reference inside a local copy of a remote schema follows the
                // original URL when it is not on disk yet.
                String remote = remoteUrlFor(systemId, baseURI);
                if (remote != null) {
                    org.w3c.dom.ls.LSInput fetched = resolveRemoteForValidation(remote, publicId, copyDir, systemId,
                            normalizedBase);
                    if (fetched != null) {
                        return fetched;
                    }
                }

                // Handle local file paths
                return resolveLocalForValidation(systemId, publicId, baseURI);

            } catch (Exception e) {
                logger.warn("Error resolving resource '{}': {}", systemId, e.getMessage());
                org.fxt.freexmltoolkit.service.telemetry.Telemetry.reportUnlessUserInput(e, "schema.resolve");
                return remoteSystemId || org.fxt.freexmltoolkit.util.ReadScope.isActive()
                        ? unavailable(systemId, publicId, normalizedBase) : null;
            }
        }

        /**
         * A remote schema that is not served: an input whose stream fails on the first read. Returning
         * {@code null} instead lets Xerces open the URL itself, without a timeout and past the SSRF check
         * (telemetry 3.7.0: 21 s per validation on Windows for an unreachable import). Xerces treats the
         * failed read like a failed fetch: the same {@code schema_reference.4} warning, validation goes on.
         */
        private org.w3c.dom.ls.LSInput unavailable(String systemId, String publicId, String normalizedBase) {
            String url = org.fxt.freexmltoolkit.service.SchemaUrls.normalize(systemId);
            java.io.InputStream failing = new java.io.InputStream() {
                @Override
                public int read() throws java.io.IOException {
                    throw new java.io.IOException("Remote schema not available: " + url);
                }
            };
            return new LSInputImpl(publicId, url, normalizedBase, failing);
        }

        /**
         * Attempts to serve the requested resource from the Schema Library (user mappings,
         * then registered catalogs, then bundled standards) before falling back to the
         * resolver's own remote/local resolution logic. The lookup order is systemId,
         * publicId (catalog {@code public} entries) and finally the namespace.
         *
         * @param normalizedBase the already-normalized base URI of the current request, i.e.
         *                       the same value {@link #resolveResource} just recorded as the
         *                       parent of {@code systemId} in {@code parentUris}. When the
         *                       library serves a different file than the requested systemId,
         *                       that file's own URI is registered as an alias for the same
         *                       parent so circular-import detection can still walk the chain
         *                       when nested requests arrive with the served file as their
         *                       base URI.
         * @return the library-served input, or {@code null} on a miss (any exception is
         *         treated as a miss so the existing fallback logic always runs)
         */
        private org.w3c.dom.ls.LSInput resolveFromLibrary(String namespaceURI, String publicId,
                                                          String systemId, String baseURI,
                                                          String normalizedBase) {
            try {
                org.fxt.freexmltoolkit.service.SchemaLibraryService library =
                        org.fxt.freexmltoolkit.service.SchemaLibraryServiceImpl.shared();
                Path target = org.fxt.freexmltoolkit.service.SchemaLibraryLookup
                        .localFileFor(library, namespaceURI, systemId, publicId, baseURI,
                                library.isRemoteDownloadAllowed())
                        .orElse(null);
                if (target == null || !java.nio.file.Files.isRegularFile(target)) {
                    return null;
                }
                // Keep a copy next to the referencing schema under the declared name.
                target = org.fxt.freexmltoolkit.service.LocalSchemaCopies.localize(
                        org.fxt.freexmltoolkit.service.LocalSchemaCopies.folderOf(baseURI), systemId, target);
                logger.debug("Schema Library resolved '{}' (ns {}) -> {}", systemId, namespaceURI, target);
                // Alias the served file's own URI to the same parent as the requested systemId,
                // so a nested request whose baseURI is the served file (not the original,
                // possibly-unresolvable systemId) still finds its place on the resolution path.
                parentUris.get().putIfAbsent(normalizeBaseUri(target.toUri().toString()), normalizedBase);
                return new LSInputImpl(publicId, target.toUri().toString(), target.toUri().toString(),
                        java.nio.file.Files.newInputStream(target));
            } catch (Exception e) {
                logger.debug("Schema Library lookup failed for '{}': {}", systemId, e.getMessage());
                return null;
            }
        }

        /**
         * Clears the resolution-path tracking for circular import detection.
         * Should be called before starting a new validation.
         */
        public void resetCircularDetection() {
            parentUris.get().clear();
        }

        /**
         * Checks whether {@code normalizedSystemId} is already an ancestor of the document
         * currently being resolved, i.e. whether serving it would re-enter a schema that is
         * still being processed further up the import chain (a true circular import).
         */
        private boolean isOnResolutionPath(String normalizedSystemId, String normalizedBase) {
            java.util.Map<String, String> parents = parentUris.get();
            Set<String> walked = new java.util.HashSet<>();
            for (String ancestor = normalizedBase; ancestor != null && walked.add(ancestor);
                 ancestor = parents.get(ancestor)) {
                if (ancestor.equals(normalizedSystemId)) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Gets the underlying schema resource cache.
         *
         * @return the schema resource cache
         */
        public org.fxt.freexmltoolkit.service.SchemaResourceCache getCache() {
            return cache;
        }

        /** Local copies of downloaded schemas → the URL they were downloaded from. */
        private final java.util.Map<String, String> copySources = new java.util.concurrent.ConcurrentHashMap<>();

        /** Serves a local copy; nested references that are not on disk follow {@code sourceUrl}. */
        private org.w3c.dom.ls.LSInput serveCopy(Path copy, String sourceUrl, String publicId, String normalizedBase)
                throws java.io.IOException {
            String uri = copy.toUri().toString();
            if (sourceUrl != null) {
                copySources.put(normalizeBaseUri(uri), sourceUrl);
            }
            parentUris.get().putIfAbsent(normalizeBaseUri(uri), normalizedBase);
            logger.debug("Resolved schema from its local copy: {}", copy);
            return new LSInputImpl(publicId, uri, uri, java.nio.file.Files.newInputStream(copy));
        }

        /** @return the URL a relative reference inside a local copy points to, or null */
        private String remoteUrlFor(String systemId, String baseURI) {
            String source = baseURI != null ? copySources.get(normalizeBaseUri(baseURI)) : null;
            if (source == null) {
                return null;
            }
            try {
                return java.net.URI.create(source).resolve(systemId).toString();
            } catch (IllegalArgumentException e) {
                return null;
            }
        }

        /**
         * Downloads (or takes from the cache) a remote schema and serves its local copy at
         * {@code copyLocation} relative to {@code copyDir} when one can be written.
         */
        private org.w3c.dom.ls.LSInput resolveRemoteForValidation(String systemId, String publicId,
                                                                  Path copyDir, String copyLocation,
                                                                  String normalizedBase) {
            // "http://host/my schemas/a.xsd" is no URI: fetch it the way Xerces would escape it
            systemId = org.fxt.freexmltoolkit.service.SchemaUrls.normalize(systemId);
            // SECURITY: Validate URL to prevent SSRF attacks
            if (!PathValidator.isUrlSafeToAccess(systemId)) {
                logger.error("SECURITY: Blocked SSRF attempt in validation - URL targets internal/private network: {}", systemId);
                return null;
            }

            try {
                logger.debug("Resolving remote schema: {}", systemId);
                Path cachedPath = cache.getOrDownload(systemId);
                Path copy = org.fxt.freexmltoolkit.service.LocalSchemaCopies.localize(copyDir, copyLocation, cachedPath);
                if (!copy.equals(cachedPath)) {
                    return serveCopy(copy, systemId, publicId, normalizedBase);
                }
                return new LSInputImpl(
                        publicId,
                        systemId,
                        cachedPath.toUri().toString(),
                        java.nio.file.Files.newInputStream(cachedPath)
                );
            } catch (java.io.IOException e) {
                logger.error("Failed to download remote schema '{}': {}", systemId, e.getMessage());
                return null;
            }
        }

        private org.w3c.dom.ls.LSInput resolveLocalForValidation(String systemId, String publicId, String baseURI) {
            try {
                Path resolvedPath = resolveLocalPath(systemId, baseURI);

                if (org.fxt.freexmltoolkit.util.ReadScope.isActive()
                        && !org.fxt.freexmltoolkit.util.ReadScope.allows(resolvedPath)) {
                    logger.warn("Schema '{}' is outside the allowed folders", systemId);
                    return unavailable(systemId, publicId, normalizeBaseUri(baseURI)); // null would let Xerces open it
                }
                if (resolvedPath != null && java.nio.file.Files.exists(resolvedPath)) {
                    logger.debug("Resolved local schema: {} -> {}", systemId, resolvedPath);
                    return new LSInputImpl(
                            publicId,
                            systemId,
                            resolvedPath.toUri().toString(),
                            java.nio.file.Files.newInputStream(resolvedPath)
                    );
                } else {
                    logger.warn("Could not resolve local schema '{}' (tried: {})", systemId, resolvedPath);
                    return null;
                }
            } catch (java.nio.file.AccessDeniedException e) {
                logger.error("Access denied to schema file '{}'. On macOS, files in Downloads may be quarantined. " +
                            "Try: xattr -rd com.apple.quarantine <folder> or move files to another location.",
                            systemId);
                return null;
            } catch (Exception e) {
                String message = e.getMessage();
                if (message != null && message.contains("Operation not permitted")) {
                    logger.error("Permission denied for schema '{}'. On macOS, this may be due to quarantine attributes. " +
                                "Try: xattr -rd com.apple.quarantine <folder>", systemId);
                } else {
                    logger.warn("Error resolving local schema '{}': {}", systemId, message);
                }
                return null;
            }
        }

        private Path resolveLocalPath(String systemId, String baseURI) {
            try {
                if (!org.fxt.freexmltoolkit.util.LocalUris.isLocalPath(systemId)) {
                    return null; // a network share the document names: not even looked at
                }
                // If systemId is already an absolute path
                if (systemId.startsWith("/") || (systemId.length() > 1 && systemId.charAt(1) == ':')) {
                    Path absolutePath = Path.of(systemId);
                    if (java.nio.file.Files.exists(absolutePath)) {
                        return absolutePath;
                    }
                }

                // If we have a baseURI, resolve relative to it
                if (baseURI != null && !baseURI.isBlank()) {
                    Path basePath = uriToPath(baseURI);
                    if (basePath != null) {
                        Path baseDirectory = basePath.getParent();
                        if (baseDirectory != null) {
                            Path resolvedPath = baseDirectory.resolve(systemId).normalize();
                            if (java.nio.file.Files.exists(resolvedPath)) {
                                return resolvedPath;
                            }
                        }
                    }
                }

                // Try with the constructor baseDir
                if (baseDir != null) {
                    Path resolvedPath = baseDir.resolve(systemId).normalize();
                    if (java.nio.file.Files.exists(resolvedPath)) {
                        return resolvedPath;
                    }
                }

                // Try as a plain path
                Path plainPath = Path.of(systemId);
                if (java.nio.file.Files.exists(plainPath)) {
                    return plainPath;
                }

                return null;
            } catch (Exception e) {
                logger.debug("Error resolving path '{}' with base '{}': {}",
                        systemId, baseURI, e.getMessage());
                org.fxt.freexmltoolkit.service.telemetry.Telemetry.reportUnlessUserInput(e, "schema.resolve_path");
                return null;
            }
        }

        private Path uriToPath(String uriString) {
            if (uriString == null || uriString.isBlank()) {
                return null;
            }

            try {
                // Handle file:// URIs properly using Java's URI class
                if (uriString.startsWith("file:")) {
                    java.net.URI uri = new java.net.URI(uriString);
                    return Path.of(uri);
                }

                // Handle plain paths
                return Path.of(uriString);
            } catch (java.net.URISyntaxException | IllegalArgumentException e) {
                logger.debug("Could not convert URI to path: {}", uriString);

                // Fallback: try manual conversion for edge cases
                try {
                    String path = uriString;
                    if (path.startsWith("file:///")) {
                        path = path.substring(8);
                    } else if (path.startsWith("file://")) {
                        path = path.substring(7);
                    } else if (path.startsWith("file:/")) {
                        path = path.substring(6);
                    }
                    return Path.of(path);
                } catch (Exception fallbackException) {
                    org.fxt.freexmltoolkit.service.telemetry.Telemetry.reportUnlessUserInput(fallbackException, "schema.uri_to_path");
                    return null;
                }
            }
        }

        /**
         * Normalizes a base URI to the same canonical form as {@link #normalizeSystemId},
         * so parent-chain entries and requested system IDs are comparable.
         */
        private String normalizeBaseUri(String baseURI) {
            if (baseURI == null || baseURI.isBlank()) {
                return null;
            }
            if (baseURI.startsWith("http://") || baseURI.startsWith("https://")) {
                return baseURI;
            }
            Path basePath = uriToPath(baseURI);
            return basePath != null ? basePath.normalize().toString() : baseURI;
        }

        private String normalizeSystemId(String systemId, String baseURI) {
            if (systemId.startsWith("http://") || systemId.startsWith("https://")) {
                return systemId;
            }

            if (baseURI != null && !baseURI.isBlank()) {
                if (baseURI.startsWith("http://") || baseURI.startsWith("https://")) {
                    try {
                        return java.net.URI.create(baseURI).resolve(systemId).toString();
                    } catch (Exception e) {
                        return systemId;
                    }
                }
                try {
                    Path basePath = uriToPath(baseURI);
                    if (basePath != null) {
                        Path baseDirectory = basePath.getParent();
                        if (baseDirectory != null) {
                            return baseDirectory.resolve(systemId).normalize().toString();
                        }
                    }
                } catch (Exception e) {
                    // Fall through to return systemId as-is
                }
            }

            return systemId;
        }
    }

    /**
     * Simple LSInput implementation for SchemaFactory resource resolution.
     */
    private static class LSInputImpl implements org.w3c.dom.ls.LSInput {
        private final String publicId;
        private final String systemId;
        private final String baseURI;
        private final java.io.InputStream byteStream;
        private java.io.Reader characterStream;
        private String stringData;
        private String encoding;
        private boolean certifiedText;

        LSInputImpl(String publicId, String systemId, String baseURI, java.io.InputStream byteStream) {
            this.publicId = publicId;
            this.systemId = systemId;
            this.baseURI = baseURI;
            this.byteStream = byteStream;
        }

        @Override
        public java.io.Reader getCharacterStream() {
            return characterStream;
        }
        @Override
        public void setCharacterStream(java.io.Reader characterStream) {
            this.characterStream = characterStream;
        }
        @Override
        public java.io.InputStream getByteStream() {
            return byteStream;
        }
        @Override
        public void setByteStream(java.io.InputStream byteStream) {
            /* immutable */
        }
        @Override
        public String getStringData() {
            return stringData;
        }
        @Override
        public void setStringData(String stringData) {
            this.stringData = stringData;
        }
        @Override
        public String getSystemId() {
            return systemId;
        }
        @Override
        public void setSystemId(String systemId) {
            /* immutable */
        }
        @Override
        public String getPublicId() {
            return publicId;
        }
        @Override
        public void setPublicId(String publicId) {
            /* immutable */
        }
        @Override
        public String getBaseURI() {
            return baseURI;
        }
        @Override
        public void setBaseURI(String baseURI) {
            /* immutable */
        }
        @Override
        public String getEncoding() {
            return encoding;
        }
        @Override
        public void setEncoding(String encoding) {
            this.encoding = encoding;
        }
        @Override
        public boolean getCertifiedText() {
            return certifiedText;
        }
        @Override
        public void setCertifiedText(boolean certifiedText) {
            this.certifiedText = certifiedText;
        }
    }
}
