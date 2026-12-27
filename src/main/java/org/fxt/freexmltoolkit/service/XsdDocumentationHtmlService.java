/*
 * FreeXMLToolkit - Universal Toolkit for XML
 * Copyright (c) Karl Kauc 2025.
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
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.domain.XsdDocumentationData;
import org.fxt.freexmltoolkit.domain.XsdExtendedElement;
import org.fxt.freexmltoolkit.util.MarkdownSupport;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.w3c.dom.Node;

public class XsdDocumentationHtmlService implements org.fxt.freexmltoolkit.service.xsd.DocumentationExporter {

    @Override
    public void export(org.fxt.freexmltoolkit.controls.v2.model.XsdSchema schema, File outputTarget, Set<String> includedLanguages, org.fxt.freexmltoolkit.service.TaskProgressListener progressListener) throws Exception {
        // Implementation that uses the v2 model...
        // For now, we can bridge to the old implementation if needed, 
        // but the goal is to use the v2 model directly.
    }

    public static final String ASSETS_PATH = "assets";
    private static final Logger logger = LogManager.getLogger(XsdDocumentationHtmlService.class);

    ClassLoaderTemplateResolver resolver;
    TemplateEngine templateEngine;

    private File outputDirectory;

    XsdDocumentationData xsdDocumentationData;
    XsdDocumentationImageService xsdDocumentationImageService;

    private XsdDocumentationService xsdDocService;

    // Per-run cache of a type's documentation, keyed by the (namespace-stripped) type name.
    // Many elements share the same named type (heavily so in schemas like FundsXML), so the
    // documentation only has to be extracted from the DOM once per type instead of once per
    // element. Thread-safe because the data-dictionary precompute and the Excel export read it
    // concurrently.
    private final Map<String, Map<String, String>> typeDocumentationCache = new java.util.concurrent.ConcurrentHashMap<>();

    // The Data Dictionary Excel export runs off the HTML critical path (POI workbook building is
    // slow). The future is awaited at the end of the documentation run so the file is guaranteed to
    // be written, while the much faster HTML steps proceed in the meantime.
    private ExecutorService excelExecutor;
    private Future<?> excelExportFuture;

    public XsdDocumentationHtmlService() {
        resolver = new ClassLoaderTemplateResolver();
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        resolver.setPrefix("xsdDocumentation/");
        resolver.setSuffix(".html");

        templateEngine = new TemplateEngine();
        templateEngine.setTemplateResolver(resolver);
    }

    public void setOutputDirectory(File outputDirectory) {
        this.outputDirectory = outputDirectory;
    }

    public void setXsdDocumentationService(XsdDocumentationService xsdDocService) {
        this.xsdDocService = xsdDocService;
    }

    public void setDocumentationData(XsdDocumentationData xsdDocumentationData) {
        this.xsdDocumentationData = xsdDocumentationData;
        // This service instance outlives a single run (it is a field of XsdDocumentationService),
        // and the cached type documentation is Markdown-mode dependent: a second run with another
        // mode would otherwise be served stale HTML.
        typeDocumentationCache.clear();
    }

    // Language configuration for filtering documentation output
    private Set<String> includedLanguages = null;

    /**
     * Sets the languages to include in documentation output.
     * Pass null to include all languages.
     *
     * @param languages Set of language codes to include, or null for all
     */
    public void setIncludedLanguages(Set<String> languages) {
        this.includedLanguages = languages == null ? new java.util.LinkedHashSet<>() : new java.util.LinkedHashSet<>(languages);
    }

    // Metadata configuration for output files
    private boolean addMetadataInOutput = false;

    // Favicon configuration for output files
    private String faviconPath = null;

    // When true, the data dictionary lists each named complex/simple type only once.
    private boolean deduplicateDataDictionaryByType = false;

    // Where the site is published (ends with '/'), or null: then no sitemap.xml is written.
    private String siteUrl;

    /**
     * Sets the address the site is published at, such as {@code https://example.org/schema/}. With it,
     * {@link #generateSitemap()} writes a sitemap.xml for search engines; without it (null or blank) none is written.
     *
     * @param siteUrl the absolute http(s) address of the folder index.html is served from
     */
    public void setSiteUrl(String siteUrl) {
        this.siteUrl = normalizeSiteUrl(siteUrl);
    }

    /** @return the site address ending with '/', or null */
    public String getSiteUrl() {
        return siteUrl;
    }

    /** A site address ending with '/', or null when blank. */
    static String normalizeSiteUrl(String siteUrl) {
        if (siteUrl == null || siteUrl.isBlank()) {
            return null;
        }
        String url = siteUrl.strip();
        return url.endsWith("/") ? url : url + "/";
    }

    /**
     * Sets the path to a custom favicon file for HTML documentation.
     * Supported formats: .ico, .png, .svg
     *
     * @param faviconPath Path to the favicon file, or null/empty to not include a favicon
     */
    public void setFaviconPath(String faviconPath) {
        this.faviconPath = faviconPath;
    }

    /**
     * Sets whether the data dictionary collapses each named complex/simple type to a single
     * representative row (the first occurrence). Elements with a built-in or no type are always
     * listed individually.
     *
     * @param deduplicateDataDictionaryByType {@code true} to deduplicate by named type
     */
    public void setDeduplicateDataDictionaryByType(boolean deduplicateDataDictionaryByType) {
        this.deduplicateDataDictionaryByType = deduplicateDataDictionaryByType;
    }

    /**
     * Returns the configured favicon path.
     *
     * @return Path to the favicon file, or null if not set
     */
    public String getFaviconPath() {
        return faviconPath;
    }

    /**
     * Sets whether to add metadata comments to generated HTML files.
     *
     * @param addMetadataInOutput true to add metadata comments, false to skip them
     */
    public void setAddMetadataInOutput(boolean addMetadataInOutput) {
        this.addMetadataInOutput = addMetadataInOutput;
    }

    /**
     * Generates an HTML comment containing metadata about the generation.
     *
     * @return HTML comment string with metadata, or empty string if disabled
     */
    private String generateMetadataComment() {
        if (!addMetadataInOutput) {
            return "";
        }
        String appVersion = getClass().getPackage().getImplementationVersion();
        if (appVersion == null || appVersion.isBlank()) {
            appVersion = "Development";
        }

        String sourceFileName = "unknown";
        if (xsdDocumentationData != null && xsdDocumentationData.getXsdFilePath() != null) {
            sourceFileName = Paths.get(xsdDocumentationData.getXsdFilePath()).getFileName().toString();
        }

        return "<!--\n" +
                "  Generated by FreeXmlToolkit\n" +
                "  ==========================\n" +
                "  Timestamp:    " + java.time.ZonedDateTime.now().format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME) + "\n" +
                "  App Version:  " + appVersion + "\n" +
                "  OS:           " + System.getProperty("os.name") + " " + System.getProperty("os.version") + "\n" +
                "  Java:         " + System.getProperty("java.version") + "\n" +
                "  Source File:  " + sourceFileName + "\n" +
                "-->\n";
    }

    /**
     * Injects metadata comment into HTML content if enabled.
     *
     * @param html The HTML content to inject metadata into
     * @return The HTML content with metadata comment injected, or unchanged if disabled
     */
    private String injectMetadataComment(String html) {
        if (!addMetadataInOutput || html == null) {
            return html;
        }
        String comment = generateMetadataComment();
        // Insert after <!DOCTYPE html> if present, otherwise at the beginning
        String lowerHtml = html.toLowerCase();
        if (lowerHtml.startsWith("<!doctype")) {
            int endOfDoctype = html.indexOf('>') + 1;
            return html.substring(0, endOfDoctype) + "\n" + comment + html.substring(endOfDoctype);
        }
        return comment + html;
    }

    void generateRootPage() {
        generateSearchIndex();

        // Filter the list of global elements from the map of all elements.
        // Global elements are those at level 0 that are not container elements.
        List<XsdExtendedElement> globalElements = xsdDocumentationData.getExtendedXsdElementMap().values().stream()
                .filter(e -> e.getLevel() == 0)
                .filter(this::isNotContainerElement)
                .sorted((e1, e2) -> {
                    boolean e1IsNative = e1.getSourceNamespace() == null;
                    boolean e2IsNative = e2.getSourceNamespace() == null;

                    // Native elements (those belonging to the targetNamespace) come first.
                    if (e1IsNative != e2IsNative) {
                        return e1IsNative ? -1 : 1;
                    }

                    // If both are native, sort by their original order.
                    if (e1IsNative) {
                        return Integer.compare(e1.getCounter(), e2.getCounter());
                    }

                    // If both are imported, sort by namespace first, then by name.
                    int nsCompare = e1.getSourceNamespace().compareTo(e2.getSourceNamespace());
                    if (nsCompare != 0) {
                        return nsCompare;
                    }
                    return e1.getElementName().compareTo(e2.getElementName());
                })
                .collect(Collectors.toList());

        // The root element is the first global element that belongs to the schema's targetNamespace.
        // This avoids selecting an imported element as the root element.
        XsdExtendedElement rootExtendedElement = globalElements.stream()
                .filter(e -> e.getSourceNamespace() == null || e.getSourceNamespace().equals(xsdDocumentationData.getTargetNamespace()))
                .findFirst()
                .orElse(globalElements.isEmpty() ? null : globalElements.getFirst()); // Fall back to the first element

        if (rootExtendedElement == null) {
            logger.error("Could not determine a root element. Aborting root page generation.");
            return;
        }

        var context = new Context();
        context.setVariable("date", LocalDate.now());
        context.setVariable("filename", relativeSchemaLink(xsdDocumentationData.getXsdFilePath()));
        context.setVariable("rootElementName", rootExtendedElement.getElementName());
        context.setVariable("version", xsdDocumentationData.getVersion());
        context.setVariable("rootElement", rootExtendedElement); // Pass the XsdExtendedElement
        context.setVariable("xsdComplexTypes", xsdDocumentationData.getGlobalComplexTypes());
        context.setVariable("xsdSimpleTypes", xsdDocumentationData.getGlobalSimpleTypes());
        context.setVariable("namespace", xsdDocumentationData.getNameSpacesAsString());
        context.setVariable("targetNamespace", xsdDocumentationData.getTargetNamespace());
        context.setVariable("rootElementLink", "details/" + rootExtendedElement.getPageName());
        context.setVariable("this", this);

        // Set the variables for the template.
        context.setVariable("xsdGlobalElements", globalElements);
        context.setVariable("attributeFormDefault", xsdDocumentationData.getAttributeFormDefault());
        context.setVariable("elementFormDefault", xsdDocumentationData.getElementFormDefault());
        addFaviconToContext(context);

        final var result = templateEngine.process("templateRootElement", context);
        final var outputFileName = Paths.get(outputDirectory.getPath(), "index.html").toFile().getAbsolutePath();
        logger.debug("Root File: {}", outputFileName);

        try {
            Files.writeString(Paths.get(outputFileName), injectMetadataComment(result), StandardCharsets.UTF_8);
            logger.info("Written {} bytes in File '{}'", new File(outputFileName).length(), outputFileName);
            copyXsdFileToOutput(xsdDocumentationData.getXsdFilePath());
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Copies the main XSD file and all of its transitively referenced schema files
     * (xs:include / local xs:import, plus any downloaded remote imports) into the output
     * directory. The relative layout of all involved files is preserved by copying each file
     * relative to their common base directory, so internal {@code schemaLocation} references keep
     * resolving and the documentation can link directly to a complete schema.
     *
     * @param xsdFilePath the path of the main XSD file
     */
    private void copyXsdFileToOutput(String xsdFilePath) {
        if (xsdFilePath == null || xsdFilePath.isEmpty()) {
            logger.warn("XSD file path is not available, cannot copy file.");
            return;
        }

        java.util.Set<Path> involvedFiles = (xsdDocService != null) ? xsdDocService.getProcessedSchemaFiles() : null;
        if (involvedFiles == null || involvedFiles.isEmpty()) {
            // Fallback: no transitive information available, copy only the main file as before.
            copySingleSchemaFile(new File(xsdFilePath).toPath(), new File(outputDirectory, new File(xsdFilePath).getName()).toPath());
            return;
        }

        Path base = resolveSchemaCopyBaseDir();
        for (Path file : involvedFiles) {
            Path dest;
            try {
                dest = outputDirectory.toPath().resolve(base.relativize(file.normalize()));
            } catch (IllegalArgumentException e) {
                // Different filesystem roots (e.g. C:\ vs D:\ on Windows): cannot preserve layout.
                logger.warn("Schema file '{}' is outside the common base '{}'; copying flat into output root.", file, base);
                dest = new File(outputDirectory, file.getFileName().toString()).toPath();
            }
            copySingleSchemaFile(file, dest);
        }
    }

    /**
     * Copies a single schema file to the given destination, creating parent directories as needed.
     * Failures are logged but do not abort the overall documentation generation.
     *
     * @param source      the source schema file
     * @param destination the destination path inside the output directory
     */
    private void copySingleSchemaFile(Path source, Path destination) {
        try {
            if (destination.getParent() != null) {
                Files.createDirectories(destination.getParent());
            }
            Files.copy(source, destination, StandardCopyOption.REPLACE_EXISTING);
            logger.info("Copied schema file to: {}", destination.toAbsolutePath());
        } catch (IOException e) {
            logger.error("Could not copy schema file '{}' to output directory.", source, e);
        }
    }

    /**
     * Computes the common base directory of all involved schema files. Every file is copied
     * relative to this directory so their relative positions (and thus schemaLocation references)
     * are preserved in the output. In the common case (all files in the main schema's directory
     * or a sub-directory) this is the main schema's parent directory.
     *
     * @return the common base directory for copying schema files
     */
    private Path resolveSchemaCopyBaseDir() {
        java.util.Set<Path> involvedFiles = (xsdDocService != null) ? xsdDocService.getProcessedSchemaFiles() : null;
        Path mainParent = mainSchemaParentDir();
        if (involvedFiles == null || involvedFiles.isEmpty()) {
            return mainParent;
        }

        Path common = null;
        for (Path file : involvedFiles) {
            Path parent = file.normalize().getParent();
            if (parent == null) {
                continue;
            }
            common = (common == null) ? parent : commonAncestor(common, parent);
            if (common == null) {
                // No shared root at all -> fall back to the main schema's parent directory.
                return mainParent;
            }
        }
        return (common != null) ? common : mainParent;
    }

    /**
     * Returns the parent directory of the main XSD file, with a "." fallback when it has none.
     *
     * @return the main schema's parent directory
     */
    private Path mainSchemaParentDir() {
        Path main = new File(xsdDocumentationData.getXsdFilePath()).toPath().toAbsolutePath().normalize();
        Path parent = main.getParent();
        return (parent != null) ? parent : Path.of(".").toAbsolutePath().normalize();
    }

    /**
     * Returns the longest common ancestor directory of two paths, or {@code null} if they share
     * no common root (e.g. different drive letters on Windows).
     *
     * @param a first directory
     * @param b second directory
     * @return the deepest directory that is an ancestor of both, or null if none exists
     */
    private Path commonAncestor(Path a, Path b) {
        if (!java.util.Objects.equals(a.getRoot(), b.getRoot())) {
            return null;
        }
        Path result = a.getRoot();
        int n = Math.min(a.getNameCount(), b.getNameCount());
        for (int i = 0; i < n; i++) {
            if (a.getName(i).equals(b.getName(i))) {
                result = (result == null) ? a.getName(i) : result.resolve(a.getName(i));
            } else {
                break;
            }
        }
        return result;
    }

    /**
     * Builds the output-relative link to the main XSD file, matching where
     * {@link #copyXsdFileToOutput(String)} places it. Uses forward slashes for HTML hrefs.
     * In the common case this is just the bare file name.
     *
     * @param xsdFilePath the path of the main XSD file
     * @return the output-relative link to the copied main XSD
     */
    private String relativeSchemaLink(String xsdFilePath) {
        Path main = new File(xsdFilePath).toPath().toAbsolutePath().normalize();
        try {
            return resolveSchemaCopyBaseDir().relativize(main).toString().replace('\\', '/');
        } catch (IllegalArgumentException e) {
            return main.getFileName().toString();
        }
    }

    void generateComplexTypePages() {
        logger.debug("Generating Complex Type Pages...");
        for (var complexTypeNode : xsdDocumentationData.getGlobalComplexTypes()) {
            generateSingleComplexTypePage(complexTypeNode);
        }
    }

    void generateComplexTypePagesInParallel() {
        logger.debug("Generating Complex Type Pages in parallel...");
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (final var complexTypeNode : xsdDocumentationData.getGlobalComplexTypes()) {
                executor.execute(() -> generateSingleComplexTypePage(complexTypeNode));
            }
        }
    }

    private void generateSingleComplexTypePage(Node complexTypeNode) {
        try {
            String complexTypeName = getAttributeValue(complexTypeNode, "name");
            if (complexTypeName == null || complexTypeName.isEmpty()) {
                logger.warn("Skipping complex type page for a type without a name.");
                return;
            }

            var context = new Context();
            context.setVariable("complexTypeNode", complexTypeNode);
            context.setVariable("this", this);

            // Find elements that use this type
            var usedInElements = xsdDocumentationData.getTypeUsageMap()
                    .getOrDefault(complexTypeName, Collections.emptyList());
            context.setVariable("usedInElements", usedInElements);

            // Find child elements from a representative element
            // Use getFlattenedChildren to skip SEQUENCE/CHOICE/ALL containers
            List<XsdExtendedElement> childElements = new ArrayList<>();
            if (!usedInElements.isEmpty()) {
                XsdExtendedElement representativeElement = usedInElements.getFirst().getDocumentedElement();
                if (representativeElement != null && representativeElement.hasChildren()) {
                    // Use flattened children to skip containers (SEQUENCE, CHOICE, ALL)
                    getFlattenedChildren(representativeElement).stream()
                            .map(xpath -> xsdDocumentationData.getExtendedXsdElementMap().get(xpath))
                            .filter(Objects::nonNull)
                            .forEach(childElements::add);
                }
            }
            context.setVariable("childElements", childElements);
            addFaviconToContext(context);

            final var result = templateEngine.process("complexTypes/templateComplexType", context);
            final var outputFilePath = Paths.get(outputDirectory.getPath(), "complexTypes", typePageFile(complexTypeName));

            Files.writeString(outputFilePath, injectMetadataComment(result), StandardCharsets.UTF_8);
            logger.info("Written Complex Type Page: {}", outputFilePath.getFileName());

        } catch (Exception e) {
            logger.error("ERROR in creating complex Type File for node '{}': {}", getAttributeValue(complexTypeNode, "name"), e.getMessage(), e);
        }
    }

    void generateSimpleTypePages() {
        logger.debug("Generating Simple Type Pages...");
        for (var simpleTypeNode : xsdDocumentationData.getGlobalSimpleTypes()) {
            generateSingleSimpleTypePage(simpleTypeNode);
        }
    }

    void generateSimpleTypePagesInParallel() {
        logger.debug("Generating Simple Type Pages in parallel...");
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (final var simpleTypeNode : xsdDocumentationData.getGlobalSimpleTypes()) {
                executor.execute(() -> generateSingleSimpleTypePage(simpleTypeNode));
            }
        }
    }

    private void generateSingleSimpleTypePage(Node simpleTypeNode) {
        try {
            String typeName = getAttributeValue(simpleTypeNode, "name");
            if (typeName == null || typeName.isEmpty()) {
                logger.warn("Skipping simple type page for a type without a name.");
                return;
            }

            var context = new Context();
            context.setVariable("simpleTypeNode", simpleTypeNode);
            context.setVariable("this", this);

            List<XsdExtendedElement> usedInElements = xsdDocumentationData.getTypeUsageMap()
                    .getOrDefault(typeName, Collections.emptyList());
            context.setVariable("usedInElements", usedInElements);
            addFaviconToContext(context);

            final var result = templateEngine.process("simpleTypes/templateSimpleType", context);
            final var outputFilePath = Paths.get(outputDirectory.getPath(), "simpleTypes", typePageFile(typeName));

            Files.writeString(outputFilePath, injectMetadataComment(result), StandardCharsets.UTF_8);
            logger.info("Written Simple Type Page: {}", outputFilePath.getFileName());

        } catch (Exception e) {
            logger.error("ERROR in creating simple Type File for node '{}': {}", getAttributeValue(simpleTypeNode, "name"), e.getMessage(), e);
        }
    }

    public void generateDetailPages() {
        logger.debug("Generating detail pages for all elements...");
        xsdDocumentationData.getDocumentedElements().stream()
                .filter(this::isNotContainerElement)
                .forEach(this::generateDetailPage);
        logger.debug("Finished generating detail pages.");
    }

    public void generateDetailsPagesInParallel() {
        logger.debug("Generating detail pages for all elements (in parallel)...");
        xsdDocumentationData.getDocumentedElements().parallelStream()
                .filter(this::isNotContainerElement)
                .forEach(this::generateDetailPage);
        logger.debug("Finished generating detail pages (in parallel).");
    }

    /**
     * Checks if an element is NOT a compositor container (CHOICE, SEQUENCE, ALL).
     * These container elements are internal structures for SVG visualization and should not
     * have their own detail pages in the HTML documentation.
     *
     * @param element The element to check
     * @return true if the element is not a container, false if it is a CHOICE/SEQUENCE/ALL container
     */
    private boolean isNotContainerElement(XsdExtendedElement element) {
        if (element == null || element.getElementName() == null) {
            return true;
        }
        String elementName = element.getElementName();
        return !elementName.startsWith("CHOICE") &&
                !elementName.startsWith("SEQUENCE") &&
                !elementName.startsWith("ALL");
    }

    /**
     * The rows of the page's "Referenced by Identity Constraints" section: constraints declared on
     * an ancestor whose field leads to this element (empty unless the option is on).
     */
    List<Map<String, String>> incomingConstraintsOf(XsdExtendedElement element) {
        if (xsdDocumentationImageService == null) {
            return List.of();
        }
        List<Map<String, String>> rows = new ArrayList<>();
        for (IdentityConstraintTargetIndex.Incoming in : xsdDocumentationImageService.incomingConstraints(element)) {
            Map<String, String> row = new java.util.LinkedHashMap<>();
            row.put("type", in.constraint().getType().name());
            row.put("name", in.constraint().getName());
            row.put("owner", in.declaringName());
            XsdExtendedElement owner = xsdDocumentationData.getExtendedXsdElementMap().get(in.declaringXpath());
            row.put("ownerPage", owner == null || owner.getPageName() == null || owner.getPageName().isEmpty()
                    ? null : owner.getPageName() + "#identity-constraints");
            row.put("selector", in.constraint().getSelector());
            row.put("field", in.field());
            row.put("attribute", in.attribute());
            row.put("refer", in.constraint().getRefer());
            rows.add(row);
        }
        return rows;
    }

    private void generateDetailPage(XsdExtendedElement element) {
        try {
            final Context context = new Context();
            context.setVariable("this", this); // Important so that this.* works in the template
            context.setVariable("element", element);

            // Pass the documentation of all selected languages for on-the-fly switching
            // (the template renders each language with a data-lang attribute).
            context.setVariable("documentation", htmlSafeElementDocs(element));
            context.setVariable("sampleData", element.getDisplaySampleData());
            context.setVariable("appInfos", element.getGenericAppInfos());
            context.setVariable("code", element.getSourceCode());
            context.setVariable("referencedTypeCode", element.getReferencedTypeCode());
            context.setVariable("referencedTypeName", element.getReferencedTypeName());

            // Flattened children list (without CHOICE/SEQUENCE/ALL containers)
            context.setVariable("flattenedChildren", getFlattenedChildren(element));
            context.setVariable("incomingConstraints", incomingConstraintsOf(element));
            context.setVariable("usedIn", usedIn(element));

            // Existing variables (derived from other templates)
            context.setVariable("diagramType", xsdDocService.getImageOutputMethod().name());
            context.setVariable("diagramContent", generateDiagram(element));
            context.setVariable("breadCrumbs", generateBreadcrumbs(element));
            context.setVariable("namespace", formatNamespaces(xsdDocumentationData.getNamespaces()));
            addFaviconToContext(context);

            final String html = templateEngine.process("details/templateDetail", context);
            final File outputFile = new File(outputDirectory + "/details", element.getPageName());
            Files.writeString(outputFile.toPath(), injectMetadataComment(html), StandardCharsets.UTF_8);

        } catch (IOException e) {
            logger.error("Failed to generate detail page for element: {}", element.getCurrentXpath(), e);
        }
    }

    /**
     * Generates the diagram for a given element.
     * Depending on the configuration, either an SVG string or the path to a PNG file is returned.
     *
     * @param element The element for which the diagram should be created.
     * @return The SVG content or the relative path to the PNG file.
     */
    private String generateDiagram(XsdExtendedElement element) {
        if (xsdDocumentationImageService == null) {
            logger.warn("XsdDocumentationImageService is not initialized. Cannot generate diagram.");
            return "<!-- Image service not available -->";
        }
        try {
            if (xsdDocService.getImageOutputMethod() == XsdDocumentationService.ImageOutputMethod.SVG) {
                // Returns the raw SVG string directly
                return xsdDocumentationImageService.generateSvgString(element);
            } else if (xsdDocService.getImageOutputMethod() == XsdDocumentationService.ImageOutputMethod.JPG) {
                // Generates a JPG file and returns the relative path
                String relativePath = ASSETS_PATH + "/" + element.getPageName().replace(".html", ".jpg");
                File outputFile = new File(outputDirectory, relativePath);
                xsdDocumentationImageService.generateJpegImage(element, outputFile);
                return relativePath; // e.g. "assets/MyElement_hash.jpg"
            } else {
                // Generates a PNG file and returns the relative path
                String relativePath = ASSETS_PATH + "/" + element.getPageName().replace(".html", ".png");
                File outputFile = new File(outputDirectory, relativePath);
                xsdDocumentationImageService.generateImage(element, outputFile);
                return relativePath; // e.g. "assets/MyElement_hash.png"
            }
        } catch (Exception e) {
            logger.error("Could not generate diagram for element '{}'", element.getCurrentXpath(), e);
            return "<!-- Error generating diagram -->";
        }
    }


    /**
     * Generates the breadcrumb navigation for an element.
     * Container elements (CHOICE/SEQUENCE/ALL) are skipped.
     *
     * @param element The current element.
     * @return An HTML string representing the breadcrumb navigation.
     */
    private String generateBreadcrumbs(XsdExtendedElement element) {
        if (element == null) {
            return "";
        }
        LinkedList<String> crumbs = new LinkedList<>();
        XsdExtendedElement current = element;

        // Traverse up the hierarchy from the current element to the root
        while (current != null) {
            // Skip container elements (CHOICE, SEQUENCE, ALL) in breadcrumbs
            if (isNotContainerElement(current)) {
                String link;
                // The current page's element should not be a link
                if (current == element) {
                    link = "<span class='font-medium text-slate-500'>" + escapeHtml(current.getElementName()) + "</span>";
                } else {
                    // The link needs to be relative from the 'details' subdirectory
                    link = "<a href='" + getPageName(current.getCurrentXpath()) + "' class='text-sky-600 hover:underline'>" + escapeHtml(current.getElementName()) + "</a>";
                }
                crumbs.addFirst(link);
            }
            current = (current.getParentXpath() != null) ? xsdDocumentationData.getExtendedXsdElementMap().get(current.getParentXpath()) : null;
        }

        // Add a "Home" link at the beginning, pointing to the root index.html
        crumbs.addFirst("<a href='../index.html' class='text-sky-600 hover:underline'>Schema</a>");

        return String.join(" <span class='mx-1 text-slate-400'>/</span> ", crumbs);
    }


    /**
     * Formats the list of namespaces into a readable HTML string.
     *
     * @param namespaces A map of namespace prefixes to URIs.
     * @return A formatted HTML string.
     */
    private String formatNamespaces(Map<String, String> namespaces) {
        if (namespaces == null || namespaces.isEmpty()) {
            return "No namespaces defined.";
        }
        return namespaces.entrySet().stream()
                .map(entry -> "<b>" + escapeHtml(entry.getKey()) + "</b>" + " = \"" + escapeHtml(entry.getValue()) + "\"")
                .collect(Collectors.joining("<br />"));
    }

    void generateComplexTypesListPage() {
        final var context = new Context();
        context.setVariable("xsdComplexTypes", xsdDocumentationData.getGlobalComplexTypes());
        context.setVariable("this", this);
        addFaviconToContext(context);
        final var result = templateEngine.process("complexTypes", context);
        final var outputFilePath = Paths.get(outputDirectory.getPath(), "complexTypes.html");
        try {
            Files.writeString(outputFilePath, injectMetadataComment(result), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("Could not write complex types list page", e);
        }
    }

    void generateSimpleTypesListPage() {
        final var context = new Context();
        context.setVariable("xsdSimpleTypes", xsdDocumentationData.getGlobalSimpleTypes());
        context.setVariable("this", this);
        addFaviconToContext(context);
        final var result = templateEngine.process("simpleTypes", context);
        final var outputFilePath = Paths.get(outputDirectory.getPath(), "simpleTypes.html");
        try {
            Files.writeString(outputFilePath, injectMetadataComment(result), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("Could not write simple types list page", e);
        }
    }

    void generateDataDictionaryPage() {
        final var context = new Context();
        // Filter out container elements (SEQUENCE, CHOICE, ALL) - they are internal structures
        List<XsdExtendedElement> filtered = xsdDocumentationData.getDocumentedElements().stream()
                .filter(this::isNotContainerElement)
                .sorted(Comparator.comparing(XsdExtendedElement::getCounter))
                .toList();

        // Optionally collapse the recursive explosion: list each named complex/simple type only
        // once (its first occurrence by counter). Elements with a built-in (xs:*) or no type are
        // always kept individually, so leaf fields are not merged.
        if (deduplicateDataDictionaryByType) {
            java.util.Set<String> seenTypes = new java.util.HashSet<>();
            List<XsdExtendedElement> deduped = filtered.stream()
                    .filter(element -> {
                        String type = element.getElementType();
                        if (type == null || type.isBlank()
                                || type.startsWith("xs:") || type.startsWith("xsd:")) {
                            return true;
                        }
                        return seenTypes.add(xsdDocService.stripNamespace(type));
                    })
                    .toList();
            logger.info("Data dictionary deduplicated by type: {} -> {} rows", filtered.size(), deduped.size());
            filtered = deduped;
        }
        final List<XsdExtendedElement> allElements = filtered;

        // Kick off the Excel export on a background thread so it runs in parallel with the (much
        // faster) HTML rendering instead of blocking it. It is awaited later via
        // awaitDataDictionaryExcel(). The shared lookup caches it touches are thread-safe.
        String excelFileName = "dataDictionary.xlsx";
        // futures read by the caller: awaitDataDictionaryExcel reports a failure itself (ExecutorGuardTest)
        excelExecutor = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "data-dictionary-excel");
            t.setDaemon(true);
            return t;
        });
        excelExportFuture = excelExecutor.submit(() -> generateDataDictionaryExcel(allElements, excelFileName));

        // Pre-compute everything the template needs (clean XPath, per-language documentation and
        // type documentation) once per element - in parallel - so the Thymeleaf template only reads
        // plain properties instead of invoking expensive service methods via SpEL reflection on
        // every table row. This turns the previous O(rows x method-calls) render into a flat pass.
        List<DataDictionaryRow> rows = allElements.parallelStream()
                .map(element -> new DataDictionaryRow(
                        element.getPageName(),
                        getCleanXPath(element),
                        isMandatoryEverywhere(element),
                        element.getElementType(),
                        getChildDocumentations(element.getCurrentXpath()),
                        getTypeDocumentations(element.getCurrentXpath())))
                .toList();

        context.setVariable("rows", rows);
        context.setVariable("hasExcelExport", true);
        context.setVariable("excelFileName", excelFileName);
        context.setVariable("this", this);
        addFaviconToContext(context);
        final var result = templateEngine.process("dataDictionary", context);
        final var outputFilePath = Paths.get(outputDirectory.getPath(), "dataDictionary.html");
        try {
            Files.writeString(outputFilePath, injectMetadataComment(result), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("Could not write data dictionary page", e);
        }
    }

    /**
     * Pre-computed, render-ready data for a single Data Dictionary table row. All expensive lookups
     * (clean XPath, per-language documentation, type documentation) are resolved up front so the
     * Thymeleaf template only performs plain property reads. Getters are public because Thymeleaf
     * accesses them via the JavaBeans convention.
     */
    public static final class DataDictionaryRow {
        private final String pageName;
        private final String cleanXpath;
        private final boolean mandatory;
        private final String elementType;
        private final Map<String, String> childDocs;
        private final Map<String, String> typeDocs;

        DataDictionaryRow(String pageName, String cleanXpath, boolean mandatory, String elementType,
                          Map<String, String> childDocs, Map<String, String> typeDocs) {
            this.pageName = pageName;
            this.cleanXpath = cleanXpath;
            this.mandatory = mandatory;
            this.elementType = elementType;
            this.childDocs = childDocs;
            this.typeDocs = typeDocs;
        }

        public String getPageName() {
            return pageName;
        }

        public String getCleanXpath() {
            return cleanXpath;
        }

        public boolean isMandatory() {
            return mandatory;
        }

        public String getElementType() {
            return elementType;
        }

        public Map<String, String> getChildDocs() {
            return childDocs;
        }

        public Map<String, String> getTypeDocs() {
            return typeDocs;
        }
    }

    /**
     * Generates the Data Dictionary Excel export file.
     * Uses the same language filter as the HTML documentation.
     */
    private void generateDataDictionaryExcel(List<XsdExtendedElement> elements, String fileName) {
        try {
            DataDictionaryExcelExporter exporter = new DataDictionaryExcelExporter(xsdDocumentationData, this);
            File excelFile = new File(outputDirectory, fileName);
            // Pass includedLanguages to ensure Excel uses the same language filter as HTML
            exporter.exportToExcel(excelFile, elements, includedLanguages);
            logger.info("Generated Data Dictionary Excel: {}", excelFile.getAbsolutePath());
        } catch (Exception e) {
            logger.error("Failed to generate Data Dictionary Excel", e);
            // Don't fail the entire documentation generation if Excel export fails
        }
    }

    /**
     * Waits for the background Data Dictionary Excel export (started in
     * {@link #generateDataDictionaryPage()}) to finish and releases its executor. Safe to call even
     * if no export was started. Never fails the documentation run - Excel errors are only logged.
     */
    void awaitDataDictionaryExcel() {
        if (excelExportFuture == null) {
            return;
        }
        try {
            excelExportFuture.get();
        } catch (java.util.concurrent.ExecutionException e) {
            logger.error("Data Dictionary Excel export failed", e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            logger.warn("Interrupted while waiting for Data Dictionary Excel export");
        } finally {
            if (excelExecutor != null) {
                excelExecutor.shutdown();
                excelExecutor = null;
            }
            excelExportFuture = null;
        }
    }

    /**
     * Writes sitemap.xml when a {@link #setSiteUrl site address} is set: the overview pages (start page, type
     * lists, data dictionary, schema diagram) and the page of every named complex and simple type. The element
     * pages under details/ are left out: there are tens of thousands of them and their file names carry a hash.
     */
    void generateSitemap() {
        if (siteUrl == null) {
            return;
        }
        List<String> pages = new ArrayList<>();
        pages.add("");
        for (String page : List.of("complexTypes.html", "simpleTypes.html", "dataDictionary.html", "schema-svg.html")) {
            if (Files.isRegularFile(outputDirectory.toPath().resolve(page))) {
                pages.add(page);
            }
        }
        pages.addAll(typePages("complexTypes", xsdDocumentationData.getGlobalComplexTypes()));
        pages.addAll(typePages("simpleTypes", xsdDocumentationData.getGlobalSimpleTypes()));
        String today = LocalDate.now().toString();
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">\n");
        for (String page : pages) {
            xml.append("  <url><loc>").append(xmlEscape(siteUrl + urlPath(page))).append("</loc><lastmod>")
                    .append(today).append("</lastmod></url>\n");
        }
        xml.append("</urlset>\n");
        try {
            Files.writeString(outputDirectory.toPath().resolve("sitemap.xml"), xml.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("Could not write sitemap.xml", e);
        }
    }

    /** The pages of the named types, written to folder/&lt;name&gt;.html, sorted by name. */
    private List<String> typePages(String folder, List<Node> types) {
        if (types == null) {
            return List.of();
        }
        return types.stream()
                .map(type -> getAttributeValue(type, "name"))
                .filter(name -> name != null && !name.isBlank())
                .distinct()
                .sorted()
                .filter(name -> Files.isRegularFile(outputDirectory.toPath().resolve(folder).resolve(typePageFile(name))))
                .map(name -> folder + "/" + typePageFile(name))
                .toList();
    }

    /** A relative path as it goes into a URL: every segment percent-encoded, '/' kept. */
    static String urlPath(String path) {
        return java.util.Arrays.stream(path.split("/", -1))
                .map(segment -> java.net.URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20"))
                .collect(Collectors.joining("/"));
    }

    private static String xmlEscape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    void generateSearchIndex() {
        List<Map<String, String>> searchData = new ArrayList<>();
        for (XsdExtendedElement element : xsdDocumentationData.getDocumentedElements()) {
            // Skip container elements (CHOICE, SEQUENCE, ALL) from search index
            if (!isNotContainerElement(element)) {
                continue;
            }

            Map<String, String> item = new LinkedHashMap<>();
            item.put("name", element.getElementName());
            item.put("url", "details/" + element.getPageName());
            // Use clean XPath without container elements for searching
            item.put("xpath", getCleanXPath(element));
            String docText = String.join(" ",
                    element.getFilteredLanguageDocumentation(includedLanguages).values());
            item.put("doc", docText);
            searchData.add(item);
        }

        StringBuilder jsonBuilder = new StringBuilder("[\n");
        for (int i = 0; i < searchData.size(); i++) {
            Map<String, String> item = searchData.get(i);
            jsonBuilder.append("  {\n");
            jsonBuilder.append("    \"name\": \"").append(escapeJson(item.get("name"))).append("\",\n");
            jsonBuilder.append("    \"url\": \"").append(escapeJson(item.get("url"))).append("\",\n");
            jsonBuilder.append("    \"xpath\": \"").append(escapeJson(item.get("xpath"))).append("\",\n");
            jsonBuilder.append("    \"doc\": \"").append(escapeJson(item.get("doc"))).append("\"\n");
            jsonBuilder.append(i < searchData.size() - 1 ? "  },\n" : "  }\n");
        }
        jsonBuilder.append("]");

        final var outputFilePath = Paths.get(outputDirectory.getPath(), "search_index.json");
        try {
            Files.writeString(outputFilePath, jsonBuilder.toString(), StandardCharsets.UTF_8);
            // The same index as a script: browsers refuse fetch() on file:// pages, a <script> loads anywhere
            Files.writeString(Paths.get(outputDirectory.getPath(), "search_index.js"),
                    "window.FXT_SEARCH_INDEX = " + jsonBuilder + ";\n", StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("Could not write search index file", e);
        }
    }

    /**
     * Creates the folders and copies the assets. Deletes nothing: the folder is the user's choice
     * and may hold their own files (GitHub issue #61); {@link DocumentationOutputFolder} removes
     * what an earlier run wrote.
     */
    void copyResources() {
        try {
            Files.createDirectories(outputDirectory.toPath());
            Files.createDirectories(Paths.get(outputDirectory.getPath(), ASSETS_PATH));
            Files.createDirectories(Paths.get(outputDirectory.getPath(), "details"));
            Files.createDirectories(Paths.get(outputDirectory.getPath(), "complexTypes"));
            Files.createDirectories(Paths.get(outputDirectory.getPath(), "simpleTypes"));

            copyAssets("/xsdDocumentation/assets/prism.js", outputDirectory);
            copyAssets("/xsdDocumentation/assets/prism.css", outputDirectory);
            copyAssets("/xsdDocumentation/assets/freexmltoolkit-docs.css", outputDirectory);
            copyAssets("/xsdDocumentation/assets/search.js", outputDirectory);
            copyAssets("/xsdDocumentation/assets/language-switcher.js", outputDirectory);
            copyAssets("/xsdDocumentation/assets/logo.png", outputDirectory);
            copyAssets("/xsdDocumentation/assets/Roboto-Regular.ttf", outputDirectory);
            copyAssets("/xsdDocumentation/assets/Inter.ttf", outputDirectory);
            copyAssets("/xsdDocumentation/assets/Inter-Italic.ttf", outputDirectory);

            // Copy custom favicon if provided
            if (faviconPath != null && !faviconPath.isBlank()) {
                File faviconFile = new File(faviconPath);
                if (faviconFile.exists() && faviconFile.isFile()) {
                    String faviconFileName = faviconFile.getName();
                    Files.copy(faviconFile.toPath(),
                            Paths.get(outputDirectory.getPath(), ASSETS_PATH, faviconFileName),
                            StandardCopyOption.REPLACE_EXISTING);
                    logger.info("Copied favicon: {}", faviconFileName);
                } else {
                    logger.warn("Favicon file not found or not readable: {}", faviconPath);
                }
            }
        } catch (Exception e) {
            logger.error("Could not copy resources. Error: {}", e.getMessage());
            throw new RuntimeException(e.getMessage(), e);
        }
    }

    private void copyAssets(String resourcePath, File assetsDirectory) throws Exception {
        copyResource(resourcePath, assetsDirectory, ASSETS_PATH);
    }

    /**
     * Adds favicon information to the Thymeleaf context.
     *
     * @param context The Thymeleaf context to add favicon info to
     */
    private void addFaviconToContext(Context context) {
        if (faviconPath != null && !faviconPath.isBlank()) {
            File faviconFile = new File(faviconPath);
            if (faviconFile.exists() && faviconFile.isFile()) {
                context.setVariable("hasFavicon", true);
                context.setVariable("faviconFileName", faviconFile.getName());
                context.setVariable("faviconMimeType", faviconMimeType(faviconFile.getName()));
            } else {
                context.setVariable("hasFavicon", false);
            }
        } else {
            context.setVariable("hasFavicon", false);
        }
    }

    /**
     * Resolves the appropriate {@code <link rel="icon">} MIME type for a favicon
     * based on its file extension. Returns {@code image/x-icon} for unknown
     * extensions so that classic {@code .ico} files keep working.
     *
     * @param fileName The favicon file name
     * @return The MIME type to declare in the HTML {@code type} attribute
     */
    static String faviconMimeType(String fileName) {
        String lower = fileName.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        return "image/x-icon";
    }

    private void copyResource(String resourcePath, File outputDirectory, String targetPath) throws IOException {
        Files.copy(Objects.requireNonNull(getClass().getResourceAsStream(resourcePath)), Paths.get(outputDirectory.getPath(), targetPath, new File(resourcePath).getName()), StandardCopyOption.REPLACE_EXISTING);
    }

    // =================================================================================
    // Helper methods for Thymeleaf to interact with DOM Nodes
    // =================================================================================
    public synchronized String getAttributeValue(Node node, String attrName) {
        return getAttributeValue(node, attrName, null);
    }

    /**
     * Joins the documentation texts of a node (type overview pages), honouring the user's
     * language selection like {@link #getDocumentationsFromNode(Node)}.
     */
    public synchronized String getDocumentationFromNode(Node node) {
        return String.join("\n", getDocumentationsFromNode(node).values());
    }

    /**
     * Gets all documentation from a node as a Map with language keys, restricted to the
     * user-selected languages (see {@link #setIncludedLanguages(Set)}). Used directly by the
     * complex/simple type templates for type, attribute and enumeration documentation.
     *
     * @param node The XSD node to get documentation from
     * @return A LinkedHashMap of language codes to documentation content (preserves order).
     *         If no xml:lang attribute, uses "default" as key.
     */
    public synchronized Map<String, String> getDocumentationsFromNode(Node node) {
        return filterByIncludedLanguages(getAllDocumentationsFromNode(node));
    }

    /**
     * Gets all documentation from a node as a Map with language keys, ignoring the language
     * selection.
     *
     * @param node The XSD node to get documentation from
     * @return A LinkedHashMap of language codes to documentation content (preserves order).
     */
    private synchronized Map<String, String> getAllDocumentationsFromNode(Node node) {
        Map<String, String> result = new LinkedHashMap<>();
        if (node == null) {
            return result;
        }

        Node annotationNode = getDirectChildElement(node, "annotation");
        if (annotationNode == null) {
            return result;
        }

        for (Node docNode : getDirectChildElements(annotationNode, "documentation")) {
            // Get xml:lang attribute
            String lang = "default";
            if (docNode.getAttributes() != null) {
                Node langAttr = docNode.getAttributes().getNamedItemNS("http://www.w3.org/XML/1998/namespace", "lang");
                if (langAttr == null) {
                    langAttr = docNode.getAttributes().getNamedItem("xml:lang");
                }
                if (langAttr != null && langAttr.getNodeValue() != null && !langAttr.getNodeValue().isBlank()) {
                    lang = langAttr.getNodeValue().toLowerCase();
                }
            }

            String content = docNode.getTextContent();
            if (content != null && !content.isBlank()) {
                // If same language already exists, append content
                result.merge(lang, content, (existing, newContent) -> existing + "\n" + newContent);
            }
        }

        // Render after merging, so a Markdown block spanning two xs:documentation entries of the
        // same language still parses. The plain branch is HTML-escaped, which is what makes the
        // templates' th:utext safe for either branch.
        boolean markdown = renderMarkdownFor(node);
        result.replaceAll((lang, content) -> MarkdownSupport.renderOrEscape(content, markdown));

        return result;
    }

    /**
     * Decides whether the documentation of this node renders as Markdown, mirroring the element
     * pipeline: {@link XsdDocumentationService.MarkdownMode#OFF} is a hard kill switch, otherwise
     * the node's own {@code @markdown} beats the mode's default.
     *
     * <p>Type, attribute and enumeration nodes each carry their own annotation, so each decides
     * for itself; there is no inheritance from an enclosing type here.
     *
     * @param node the XSD node whose documentation is being read
     * @return true when the documentation of this node is Markdown
     */
    private synchronized boolean renderMarkdownFor(Node node) {
        XsdDocumentationService.MarkdownMode mode = (xsdDocService == null)
                ? XsdDocumentationService.MarkdownMode.OFF      // safe default for bare instances
                : xsdDocService.getMarkdownMode();
        if (mode == XsdDocumentationService.MarkdownMode.OFF) {
            return false;
        }
        Boolean flag = MarkdownSupport.markdownFlag(getDirectChildElement(node, "annotation"));
        return (flag != null) ? flag : mode == XsdDocumentationService.MarkdownMode.ALL;
    }

    public synchronized String getRestrictionBase(Node simpleTypeNode) {
        Node restrictionNode = getDirectChildElement(simpleTypeNode, "restriction");
        return (restrictionNode != null) ? getAttributeValue(restrictionNode, "base") : "";
    }

    public synchronized List<Node> getRestrictionFacets(Node simpleTypeNode) {
        Node restrictionNode = getDirectChildElement(simpleTypeNode, "restriction");
        if (restrictionNode == null) {
            return Collections.emptyList();
        }
        List<Node> facets = new ArrayList<>();
        for (Node child = restrictionNode.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child.getNodeType() == Node.ELEMENT_NODE && !"annotation".equals(child.getLocalName())) {
                facets.add(child);
            }
        }
        return facets;
    }

    private synchronized Node getDirectChildElement(Node parent, String childName) {
        if (parent == null) {
            return null;
        }
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child.getNodeType() == Node.ELEMENT_NODE && childName.equals(child.getLocalName())) {
                return child;
            }
        }
        return null;
    }

    /**
     * Collects all attributes for a given complexType, including the attributes
     * from base types (inheritance) and referenced attribute groups.
     *
     * @param complexTypeNode The DOM node of the complexType.
     * @return A list of DOM nodes representing the attributes.
     */
    public synchronized List<Node> getAttributes(Node complexTypeNode) {
        if (complexTypeNode == null) {
            return Collections.emptyList();
        }

        List<Node> attributes = new ArrayList<>();
        Set<String> processedAttributeNames = new HashSet<>();

        // Iteratively process the inheritance hierarchy using a stack
        Deque<Node> nodesToProcess = new ArrayDeque<>();
        nodesToProcess.push(complexTypeNode);

        while (!nodesToProcess.isEmpty()) {
            Node currentNode = nodesToProcess.pop();
            Node attributeContainer = currentNode;
            String baseTypeName = null;

            // Check whether this is an extension (<complexContent> or <simpleContent>)
            Node complexContent = getDirectChildElement(currentNode, "complexContent");
            if (complexContent != null) {
                Node extension = getDirectChildElement(complexContent, "extension");
                if (extension != null) {
                    attributeContainer = extension;
                    baseTypeName = getAttributeValue(extension, "base");
                }
            } else {
                Node simpleContent = getDirectChildElement(currentNode, "simpleContent");
                if (simpleContent != null) {
                    Node extension = getDirectChildElement(simpleContent, "extension");
                    if (extension != null) {
                        attributeContainer = extension;
                        baseTypeName = getAttributeValue(extension, "base");
                    }
                }
            }

            // Collect attributes from the current container (type or extension)
            processAttributesInContainer(attributeContainer, attributes, processedAttributeNames);

            // Push the base type onto the stack for further processing
            if (baseTypeName != null) {
                Node baseTypeNode = xsdDocService.findTypeNodeByName(baseTypeName);
                if (baseTypeNode != null) {
                    nodesToProcess.push(baseTypeNode);
                }
            }
        }

        // Display attributes in inheritance order (base first)
        Collections.reverse(attributes);
        return attributes;
    }

    /**
     * A helper method that processes attributes and attribute groups within a node.
     */
    private synchronized void processAttributesInContainer(Node containerNode, List<Node> attributes, Set<String> processedAttributeNames) {
        // Direct attributes
        for (Node attrNode : getDirectChildElements(containerNode, "attribute")) {
            String attrName = getAttributeValue(attrNode, "name");
            if (attrName != null && processedAttributeNames.add(attrName)) {
                attributes.add(attrNode);
            }
        }
        // Referenced attribute groups
        for (Node attrGroupRefNode : getDirectChildElements(containerNode, "attributeGroup")) {
            String ref = getAttributeValue(attrGroupRefNode, "ref");
            if (ref != null) {
                Node attributeGroupNode = xsdDocService.findReferencedNode("attributeGroup", ref);
                if (attributeGroupNode != null) {
                    processAttributesInContainer(attributeGroupNode, attributes, processedAttributeNames);
                }
            }
        }
    }

    public synchronized List<Node> getDirectChildElements(Node parent, String childName) {
        if (parent == null) {
            return Collections.emptyList();
        }
        List<Node> children = new ArrayList<>();
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child.getNodeType() == Node.ELEMENT_NODE && childName.equals(child.getLocalName())) {
                children.add(child);
            }
        }
        return children;
    }

    /**
     * Determines the cardinality of an element (e.g. "0..1", "1..*", "1").
     *
     * @param element The XsdExtendedElement.
     * @return A string representing the cardinality.
     */
    public synchronized String getCardinality(XsdExtendedElement element) {
        if (element == null || element.getCurrentNode() == null) {
            return "1"; // Default
        }
        return xsdDocumentationData.isDocumentedByDeclaration()
                ? XsdDocumentationExportSupport.placesOf(element).map(this::cardinalityAt).distinct()
                        .collect(Collectors.joining(" / "))
                : cardinalityOf(element.getCurrentNode());
    }

    private String cardinalityOf(Node node) {
        // For attributes, the cardinality is determined by "use"
        if ("attribute".equals(node.getLocalName())) {
            String use = getAttributeValue(node, "use", "optional");
            return "required".equals(use) ? "1" : "0..1";
        }

        // For elements, minOccurs/maxOccurs is used
        String minOccurs = getAttributeValue(node, "minOccurs", "1");
        String maxOccurs = getAttributeValue(node, "maxOccurs", "1");

        if (minOccurs.equals(maxOccurs)) {
            return minOccurs;
        }
        if ("unbounded".equals(maxOccurs)) {
            return minOccurs + "..*";
        }
        return minOccurs + ".." + maxOccurs;
    }

    /**
     * Retrieves the data type of a child element by its XPath.
     *
     * @param childXpath The XPath of the child element.
     * @return The type name or an empty string.
     */
    public String getChildType(String childXpath) {
        XsdExtendedElement child = xsdDocService.xsdDocumentationData.getExtendedXsdElementMap().get(childXpath);
        return (child != null) ? child.getElementType() : "";
    }

    /**
     * Retrieves the sample data for a child element by its XPath: its example values first (as on its own page),
     * else the generated value.
     *
     * @param childXpath The XPath of the child element.
     * @return The sample data or an empty string.
     */
    public String getChildSampleData(String childXpath) {
        XsdExtendedElement child = xsdDocService.xsdDocumentationData.getExtendedXsdElementMap().get(childXpath);
        return (child != null) ? child.getDisplaySampleData() : "";
    }

    /**
     * Returns a flattened list of children for an element, with CHOICE/SEQUENCE/ALL containers
     * removed and replaced by their actual child elements.
     * This ensures that container elements used for SVG visualization don't appear in the
     * HTML documentation's child element tables.
     *
     * @param element The parent element
     * @return A list of child XPaths with container elements flattened
     */
    public List<String> getFlattenedChildren(XsdExtendedElement element) {
        if (element == null || element.getChildren() == null) {
            return Collections.emptyList();
        }

        List<String> flattenedChildren = new ArrayList<>();
        for (String childXpath : element.getChildren()) {
            XsdExtendedElement child = xsdDocumentationData.getExtendedXsdElementMap().get(childXpath);
            if (child == null) {
                continue;
            }

            String childName = child.getElementName();
            // If it's a container element (CHOICE, SEQUENCE, ALL), add its children instead
            if (childName != null && (childName.startsWith("CHOICE") ||
                    childName.startsWith("SEQUENCE") ||
                    childName.startsWith("ALL"))) {
                // Recursively flatten in case of nested containers
                flattenedChildren.addAll(getFlattenedChildren(child));
            } else {
                // Regular element, add it directly
                flattenedChildren.add(childXpath);
            }
        }
        return flattenedChildren;
    }

    /**
     * Determines the compositor type (CHOICE, SEQUENCE, ALL, or null) for a child element's parent.
     * Returns the compositor type if the element's direct parent is a compositor container,
     * which can be used to display visual indicators in the documentation.
     *
     * @param childXpath The XPath of the child element
     * @return The compositor type ("CHOICE", "SEQUENCE", "ALL") or null if not in a compositor
     */
    public String getChildCompositorType(String childXpath) {
        XsdExtendedElement child = xsdDocumentationData.getExtendedXsdElementMap().get(childXpath);
        if (child == null || child.getParentXpath() == null) {
            return null;
        }

        XsdExtendedElement parent = xsdDocumentationData.getExtendedXsdElementMap().get(child.getParentXpath());
        if (parent == null || parent.getElementName() == null) {
            return null;
        }

        String parentName = parent.getElementName();
        if (parentName.startsWith("CHOICE")) {
            return "CHOICE";
        } else if (parentName.startsWith("SEQUENCE")) {
            return "SEQUENCE";
        } else if (parentName.startsWith("ALL")) {
            return "ALL";
        }
        return null;
    }

    public synchronized String getAttributeValue(Node node, String attrName, String defaultValue) {
        if (node == null || node.getAttributes() == null) {
            return defaultValue;
        }
        Node attrNode = node.getAttributes().getNamedItem(attrName);
        return (attrNode != null) ? attrNode.getNodeValue() : defaultValue;
    }

    /**
     * Safe method to get the local name of a DOM node.
     * This avoids Thymeleaf security restrictions when accessing localName directly.
     *
     * @param node The DOM node
     * @return The local name of the node, or empty string if node is null
     */
    public synchronized String getLocalName(Node node) {
        if (node == null) {
            return "";
        }
        return node.getLocalName() != null ? node.getLocalName() : "";
    }

    /**
     * Safe method to get the parent node of a DOM node.
     * This avoids Thymeleaf security restrictions when accessing parentNode directly.
     *
     * @param node The DOM node
     * @return The parent node, or null if node is null or has no parent
     */
    public synchronized Node getParentNode(Node node) {
        if (node == null) {
            return null;
        }
        return node.getParentNode();
    }

    /**
     * Checks whether the type of an attribute is a user-defined SimpleType
     * for which a detail page exists.
     *
     * @param attrNode The attribute node.
     * @return true if the type is linkable.
     */
    public synchronized boolean isAttributeTypeLinkable(Node attrNode) {
        if (attrNode == null) {
            return false;
        }
        String typeName = getAttributeValue(attrNode, "type");
        if (typeName == null || typeName.isEmpty() || typeName.startsWith("xs:") || typeName.startsWith("xsd:")) {
            return false;
        }
        // Checks whether the type is known in the list of global (simple) types.
        return xsdDocService.findTypeNodeByName(typeName) != null;
    }

    /**
     * Generates the relative path to the detail page of the attribute's type.
     *
     * @param attrNode The attribute node.
     * @return The path to the HTML page, e.g. "../simpleTypes/MySimpleType.html".
     */
    public synchronized String getAttributeTypePageName(Node attrNode) {
        if (attrNode == null) {
            return "";
        }
        String typeName = getAttributeValue(attrNode, "type");
        if (typeName == null || typeName.isEmpty()) {
            return "";
        }
        String cleanTypeName = xsdDocService.stripNamespace(typeName);
        return "../simpleTypes/" + typePageFile(cleanTypeName);
    }

    // =================================================================================
    // Helper methods for linking and data retrieval from templates
    // =================================================================================

    public String getPageName(String xpath) {
        XsdExtendedElement element = xsdDocumentationData.getExtendedXsdElementMap().get(xpath);
        return (element != null) ? element.getPageName() : "#";
    }


    /**
     * The documentation of an element, safe to emit with {@code th:utext}.
     *
     * <p>When the documentation was rendered as Markdown it is already HTML. When it was not, the
     * raw {@code xs:documentation} text would otherwise reach the page as markup, so it is escaped
     * here - the same rule {@link #getAllDocumentationsFromNode(Node)} applies to type, attribute
     * and enumeration documentation.
     *
     * <p>Deliberately applied at the HTML boundary rather than in {@link XsdExtendedElement}: the
     * PDF, Word and Excel exporters read the unescaped getters and flatten them with
     * {@link MarkdownSupport#toPlainText(String)}, which would decode the entities again and turn
     * stripped markup into visible tags.
     *
     * @param element the element whose documentation is rendered
     * @return the language map, escaped where the documentation is not Markdown
     */
    private Map<String, String> htmlSafeElementDocs(XsdExtendedElement element) {
        Map<String, String> rendered = element.getFilteredLanguageDocumentation(includedLanguages);
        if (rendered.isEmpty() || !Boolean.FALSE.equals(element.getUseMarkdownRenderer())) {
            return rendered;
        }
        Map<String, String> safe = new LinkedHashMap<>(rendered);
        safe.replaceAll((lang, content) -> MarkdownSupport.escapeHtml(content));
        return safe;
    }

    public String getChildDocumentation(String xpath) {
        XsdExtendedElement element = xsdDocumentationData.getExtendedXsdElementMap().get(xpath);
        if (element == null) {
            return "";
        }

        // Only the selected languages (plus the "default" fallback) are eligible
        Map<String, String> allDocs = htmlSafeElementDocs(element);
        if (allDocs.isEmpty()) {
            return "";
        }

        // For table cells, prefer "default" language, fallback to first available
        if (allDocs.containsKey("default")) {
            return allDocs.get("default");
        }
        return allDocs.values().iterator().next();
    }

    /**
     * Get all language documentations for a child element.
     * Returns a map with language codes as keys and documentation as values.
     * Used for multi-language support in the child elements table.
     *
     * @param xpath The XPath of the child element
     * @return Map of language codes to documentation strings
     */
    public Map<String, String> getChildDocumentations(String xpath) {
        XsdExtendedElement element = xsdDocumentationData.getExtendedXsdElementMap().get(xpath);
        if (element == null) {
            return java.util.Collections.emptyMap();
        }

        // Honour the user's language selection (mirrors the Excel exporter / detail pages).
        Map<String, String> docs = htmlSafeElementDocs(element);
        if (docs.isEmpty()) {
            return java.util.Collections.emptyMap();
        }

        return docs;
    }

    /**
     * Check if a child element has multi-language documentation.
     *
     * @param xpath The XPath of the child element
     * @return true if the element has documentation in more than one language
     */
    public boolean hasMultiLanguageChildDocumentation(String xpath) {
        Map<String, String> docs = getChildDocumentations(xpath);
        return docs.size() > 1;
    }

    public boolean isChildTypeLinkable(String childXPath) {
        XsdExtendedElement childElement = xsdDocumentationData.getExtendedXsdElementMap().get(childXPath);
        if (childElement != null && childElement.getElementType() != null) {
            // built-in types have no page, whatever prefix the schema binds to the XSD namespace
            return !childElement.getElementType().startsWith("xs:") && !"#".equals(getChildTypePageName(childXPath));
        }
        return false;
    }

    public String getChildTypePageName(String childXPath) {
        XsdExtendedElement childElement = xsdDocumentationData.getExtendedXsdElementMap().get(childXPath);
        if (childElement == null || childElement.getElementType() == null) {
            return "#";
        }

        String typeName = childElement.getElementType();
        boolean isSimpleType = xsdDocumentationData.getGlobalSimpleTypes().stream()
                .anyMatch(st -> typeName.equals(getAttributeValue(st, "name")));
        if (isSimpleType) {
            return "../simpleTypes/" + typePageFile(typeName);
        }

        boolean isComplexType = xsdDocumentationData.getGlobalComplexTypes().stream()
                .anyMatch(ct -> typeName.equals(getAttributeValue(ct, "name")));
        if (isComplexType) {
            return "../complexTypes/" + typePageFile(typeName);
        }

        return "#";
    }

    /** The file name of a type's page (also used by the templates). */
    public String typePageFile(String typeName) {
        return typeName == null ? "" : org.fxt.freexmltoolkit.util.PageFileNames.of(typeName) + ".html";
    }

    /** The text as HTML: everything escaped, <code>{&#64;link …}</code> turned into links. */
    public String parseJavadocLinks(String content) {
        if (content == null || content.isEmpty()) {
            return "";
        }
        // Regex to find {@link SomeElementName} or {@link /xpath/to/element}
        Pattern linkPattern = Pattern.compile("\\{@link\\s+([^}]+)\\}");
        Matcher matcher = linkPattern.matcher(escapeHtml(content));

        // Replace each found link with a proper HTML <a> tag
        return matcher.replaceAll(matchResult -> Matcher.quoteReplacement(linkTo(matchResult.group(1).trim())));
    }

    /** @param target the escaped link target */
    private String linkTo(String target) {
            XsdExtendedElement targetElement;

            // Check if target is an XPath (starts with /)
            if (target.startsWith("/")) {
                // Direct XPath lookup
                targetElement = xsdDocumentationData.getExtendedXsdElementMap().get(target);

                // If not found, try clean XPath (without CHOICE/SEQUENCE/ALL containers)
                if (targetElement == null) {
                    targetElement = findElementByCleanXPath(target);
                }
            } else {
                // Element name lookup - find first match
                targetElement = xsdDocumentationData.getDocumentedElements().stream()
                        .filter(e -> target.equals(e.getElementName()))
                        .findFirst()
                        .orElse(null);
            }

            if (targetElement != null) {
                // If found, create a link to its detail page
                String displayName = target.startsWith("/") ? target.substring(target.lastIndexOf('/') + 1) : target;
                String url = targetElement.getPageName();
                return "<a href='" + url + "' class='text-sky-600 hover:text-sky-800 hover:underline'><code>" + displayName + "</code></a>";
            } else {
                // If the link target is not found, just return the name as plain code text.
                String displayName = target.startsWith("/") ? target.substring(target.lastIndexOf('/') + 1) : target;
                return "<code>" + displayName + "</code>";
            }
    }

    /**
     * Finds an element by its clean XPath (without CHOICE/SEQUENCE/ALL container elements).
     * This is useful for linking to elements in documentation where container elements are filtered out.
     */
    private XsdExtendedElement findElementByCleanXPath(String cleanXPath) {
        // Iterate through all elements and compare their clean XPath
        for (XsdExtendedElement element : xsdDocumentationData.getExtendedXsdElementMap().values()) {
            String elementCleanXPath = getCleanXPath(element);
            if (cleanXPath.equals(elementCleanXPath)) {
                return element;
            }
        }
        return xsdDocumentationData.isDocumentedByDeclaration() ? findBelowRepeatedPlaces(cleanXPath) : null;
    }

    /** Follows a path step by step: below a repeated place the content is that of the declaration's own entry. */
    private XsdExtendedElement findBelowRepeatedPlaces(String cleanXPath) {
        String[] steps = cleanXPath.substring(1).split("/");
        XsdExtendedElement current = xsdDocumentationData.getExtendedXsdElementMap().get("/" + steps[0]);
        for (int i = 1; i < steps.length && current != null; i++) {
            String step = steps[i];
            current = getFlattenedChildren(current.getDocumentedElement()).stream()
                    .map(xsdDocumentationData.getExtendedXsdElementMap()::get)
                    .filter(child -> step.equals(child.getElementName()))
                    .findFirst().orElse(null);
        }
        return current;
    }

    /**
     * A place an element declaration is used in.
     *
     * @param page        page of the element it is used in, {@code null} for a global element itself
     * @param xpath       path of that element
     * @param cardinality how often the element may occur there
     */
    public record UsedIn(String page, String xpath, String cardinality) { }

    /** The places of an element when each declaration is documented once, in document order; empty otherwise. */
    private List<UsedIn> usedIn(XsdExtendedElement element) {
        if (!xsdDocumentationData.isDocumentedByDeclaration()) {
            return List.of();
        }
        return java.util.stream.Stream.concat(java.util.stream.Stream.of(element), element.getOtherPlaces().stream())
                .sorted(Comparator.comparing(XsdExtendedElement::getCounter))
                .map(place -> {
                    XsdExtendedElement parent = place;
                    do {
                        parent = parent.getParentXpath() == null ? null
                                : xsdDocumentationData.getExtendedXsdElementMap().get(parent.getParentXpath());
                    } while (parent != null && !isNotContainerElement(parent));
                    return parent == null ? null
                            : new UsedIn(parent.getPageName(), getCleanXPath(parent), cardinalityAt(place));
                })
                .filter(Objects::nonNull).distinct().toList();
    }

    /** Whether the element is mandatory in every place it is documented for. */
    static boolean isMandatoryEverywhere(XsdExtendedElement element) {
        return XsdDocumentationExportSupport.placesOf(element).allMatch(XsdExtendedElement::isMandatory);
    }

    /** The cardinality of one place: a reference's own bounds, not those of the declaration it points to. */
    private String cardinalityAt(XsdExtendedElement place) {
        return cardinalityOf(place.getCardinalityNode() != null ? place.getCardinalityNode() : place.getCurrentNode());
    }

    public String getBreadCrumbs(XsdExtendedElement element) {
        if (element == null) {
            return "";
        }
        LinkedList<String> crumbs = new LinkedList<>();
        XsdExtendedElement current = element;

        // Traverse up the hierarchy from the current element to the root
        while (current != null) {
            // Skip container elements (CHOICE, SEQUENCE, ALL) in breadcrumbs
            if (isNotContainerElement(current)) {
                String link;
                // The current page's element should not be a link
                if (current == element) {
                    link = "<span class='text-slate-500'>" + escapeHtml(current.getElementName()) + "</span>";
                } else {
                    link = "<a href='" + getPageName(current.getCurrentXpath()) + "' class='text-sky-600 hover:underline'>" + escapeHtml(current.getElementName()) + "</a>";
                }
                crumbs.addFirst(link);
            }
            current = (current.getParentXpath() != null) ? xsdDocumentationData.getExtendedXsdElementMap().get(current.getParentXpath()) : null;
        }

        // Add a "Home" link at the beginning
        crumbs.addFirst("<a href='../index.html' class='text-sky-600 hover:underline'>Schema</a>");

        return String.join(" <span class='text-slate-400'>/</span> ", crumbs);
    }

    /**
     * Returns the XPath of an element without container elements (CHOICE, SEQUENCE, ALL).
     * This is used for displaying clean XPaths to users without internal container references.
     *
     * @param element The element whose clean XPath should be returned
     * @return The XPath string without container elements
     */
    public String getCleanXPath(XsdExtendedElement element) {
        if (element == null) {
            return "";
        }

        // Reuse the cached value if it was already computed (by any exporter) in this run.
        String cached = element.getCleanXPathCache();
        if (cached != null) {
            return cached;
        }

        List<String> pathParts = new ArrayList<>();
        XsdExtendedElement current = element;

        // Traverse up the hierarchy and collect only non-container elements
        while (current != null) {
            if (isNotContainerElement(current)) {
                pathParts.add(0, current.getElementName());
            }
            current = (current.getParentXpath() != null) ?
                    xsdDocumentationData.getExtendedXsdElementMap().get(current.getParentXpath()) : null;
        }

        // Join with "/" to create XPath
        String cleanXPath = "/" + String.join("/", pathParts);
        element.setCleanXPathCache(cleanXPath);
        return cleanXPath;
    }

    /**
     * Returns the XPath without container elements (CHOICE, SEQUENCE, ALL) for a given raw XPath string.
     * This overload is used in templates where only the xpath string is available.
     *
     * @param xpath The raw XPath string that may contain container elements
     * @return The XPath string without container elements
     */
    public String getCleanXPath(String xpath) {
        if (xpath == null || xpath.isEmpty()) {
            return "";
        }
        XsdExtendedElement element = xsdDocumentationData.getExtendedXsdElementMap().get(xpath);
        if (element == null) {
            // Fallback: try to clean the xpath string directly by removing container segments
            return cleanXPathString(xpath);
        }
        return getCleanXPath(element);
    }

    /**
     * Cleans an XPath string by removing container element segments (CHOICE_*, SEQUENCE_*, ALL_*).
     * This is a fallback for when the element is not found in the map.
     *
     * @param xpath The raw XPath string
     * @return The cleaned XPath string
     */
    private String cleanXPathString(String xpath) {
        if (xpath == null || xpath.isEmpty()) {
            return "";
        }
        // Split the path and filter out container segments
        String[] parts = xpath.split("/");
        List<String> cleanParts = new ArrayList<>();
        for (String part : parts) {
            if (!part.isEmpty() &&
                !part.startsWith("CHOICE") &&
                !part.startsWith("SEQUENCE") &&
                !part.startsWith("ALL")) {
                cleanParts.add(part);
            }
        }
        return "/" + String.join("/", cleanParts);
    }

    /**
     * Retrieves the documentation for the type of an element identified by its XPath.
     * This method is now robust and handles built-in XSD types (e.g. "xs:string") correctly
     * by returning an empty string for them.
     *
     * @param xpath The XPath of the element.
     * @return The documentation of the element's type, or an empty string if no
     * user-defined documentation was found or the type is a built-in one.
     */
    public String getTypeDocumentation(String xpath) {
        if (xpath == null || xpath.isEmpty()) {
            return "";
        }

        // 1. Find the element by its XPath.
        XsdExtendedElement element = xsdDocumentationData.getExtendedXsdElementMap().get(xpath);
        if (element == null) {
            return ""; // Element not found in the service.
        }

        // 2. Retrieve the element's type name.
        String typeName = element.getElementType();
        if (typeName == null || typeName.isEmpty()) {
            return ""; // Element has no defined type.
        }

        // 3. IMPORTANT: Ignore built-in XSD types, as they have no local documentation.
        if (typeName.startsWith("xs:") || typeName.startsWith("xsd:")) {
            return ""; // This prevents the NullPointerException.
        }

        // 4. Find the definition node for the user-defined type.
        Node typeNode = xsdDocService.findTypeNodeByName(typeName);
        if (typeNode == null) {
            // Type was not found in the schema map.
            return "";
        }

        // 5. Safely retrieve the documentation from the found type node.
        return getDocumentationFromNode(typeNode);
    }

    /**
     * Get all language documentations for the type of an element.
     * Returns a map with language codes as keys and documentation as values.
     * Used for multi-language support in the Data Dictionary.
     *
     * @param xpath The XPath of the element
     * @return Map of language codes to documentation strings for the element's type
     */
    public Map<String, String> getTypeDocumentations(String xpath) {
        if (xpath == null || xpath.isEmpty()) {
            return java.util.Collections.emptyMap();
        }

        XsdExtendedElement element = xsdDocumentationData.getExtendedXsdElementMap().get(xpath);
        if (element == null) {
            return java.util.Collections.emptyMap();
        }

        String typeName = element.getElementType();
        if (typeName == null || typeName.isEmpty()) {
            return java.util.Collections.emptyMap();
        }

        // Skip built-in XSD types
        if (typeName.startsWith("xs:") || typeName.startsWith("xsd:")) {
            return java.util.Collections.emptyMap();
        }

        // Reuse the documentation for this named type across all elements that use it.
        return typeDocumentationCache.computeIfAbsent(xsdDocService.stripNamespace(typeName), key -> {
            Node typeNode = xsdDocService.findTypeNodeByName(key);
            if (typeNode == null) {
                return java.util.Collections.emptyMap();
            }
            return getDocumentationsFromNode(typeNode);
        });
    }

    /**
     * Restricts a language-keyed documentation map to the user-selected languages.
     * Comparison is case-insensitive and the "default" (no xml:lang) entry is always kept
     * as a fallback. If no filter is configured, the map is returned unchanged.
     * Mirrors {@link XsdExtendedElement#getFilteredLanguageDocumentation(java.util.Set)} and the
     * filtering done by the Excel exporter, so all Data Dictionary outputs stay consistent.
     *
     * @param docs Map of language codes to documentation content
     * @return The filtered map (preserving insertion order)
     */
    private Map<String, String> filterByIncludedLanguages(Map<String, String> docs) {
        if (docs == null || docs.isEmpty() || includedLanguages == null || includedLanguages.isEmpty()) {
            return docs;
        }
        Set<String> filter = includedLanguages.stream()
                .filter(Objects::nonNull)
                .map(String::toLowerCase)
                .collect(Collectors.toSet());
        Map<String, String> result = new LinkedHashMap<>();
        docs.forEach((lang, value) -> {
            String normalized = lang == null ? "default" : lang.toLowerCase();
            if (filter.contains(normalized) || "default".equals(normalized)) {
                result.put(lang, value);
            }
        });
        return result;
    }

    /**
     * Check if an element's type has multi-language documentation.
     *
     * @param xpath The XPath of the element
     * @return true if the type has documentation in more than one language
     */
    public boolean hasMultiLanguageTypeDocumentation(String xpath) {
        Map<String, String> docs = getTypeDocumentations(xpath);
        return docs.size() > 1;
    }

    private String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\b", "\\b")
                .replace("\f", "\\f")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

    private String escapeHtml(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}
