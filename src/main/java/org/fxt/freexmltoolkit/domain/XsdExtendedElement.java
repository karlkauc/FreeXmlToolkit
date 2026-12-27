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
package org.fxt.freexmltoolkit.domain;

import java.io.Serial;
import java.io.Serializable;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.fxt.freexmltoolkit.util.MarkdownSupport;
import org.w3c.dom.Node;

/**
 * Represents an extended XSD element with additional properties and methods,
 * now based on a native DOM Node.
 */
public class XsdExtendedElement implements Serializable {

    @Serial
    private static final long serialVersionUID = 2L;

    // Core data based on DOM
    private Node currentNode;
    private Node cardinalityNode;  // For element references: the ref node with minOccurs/maxOccurs
    private String elementName;
    private String elementType;
    private String currentXpath;
    private String parentXpath;
    private int level;
    private int counter;
    private String sourceCode;
    private String referencedTypeCode;
    private String referencedTypeName;
    // Lists: the shared empty list until something is added - most elements of a large schema have none
    private List<String> children = Collections.emptyList();
    /** Adds {@link #children} on the first read when the schema was loaded on demand; {@code null} once they are there. */
    private transient volatile Runnable contentLoader;

    /** The place whose entry documents this declaration, when each is documented once; {@code null} if it is this one. */
    private XsdExtendedElement documentedElement;
    /** The other places of the declaration this entry documents. */
    private List<XsdExtendedElement> otherPlaces = Collections.emptyList();

    // List and Union type information
    private String listItemType;           // For xs:list - the itemType
    private List<String> unionMemberTypes; // For xs:union - the member types

    // Parsed and structured data from the currentNode
    private List<DocumentationInfo> documentations = Collections.emptyList();
    private RestrictionInfo restrictionInfo;
    private XsdDocInfo xsdDocInfo;
    private List<String> genericAppInfos;
    private List<String> exampleValues = Collections.emptyList();

    // XSD 1.0 and 1.1 advanced features
    private List<IdentityConstraint> identityConstraints = Collections.emptyList();
    private List<XsdAssertion> assertions = Collections.emptyList();
    private List<TypeAlternative> typeAlternatives = Collections.emptyList();
    private List<Wildcard> wildcards = Collections.emptyList();
    private OpenContent openContent;  // XSD 1.1 open content on this type

    // atrificial sample values:
    private String sampleData;
    /** Produces {@link #sampleData} on first read when the schema was loaded without eager samples. */
    private java.util.function.Supplier<String> sampleDataSupplier;

    // Lazily computed "clean" XPath (without CHOICE/SEQUENCE/ALL container segments).
    // Computing it walks the whole parent chain, so the result is cached here and shared across
    // the HTML, Excel, PDF and Word exporters within a single documentation run. Transient because
    // it is a derived value and must not be serialized.
    private transient String cleanXPathCache;

    // Markdown rendering
    private Boolean useMarkdownRenderer = true;

    // Namespace
    private String sourceNamespace;
    private String sourceNamespacePrefix;

    // External namespace reference (e.g., ds:Signature from xs:import)
    private boolean externalNamespaceReference = false;
    private String externalNamespaceUri;

    // Sample generation only: the concrete type emitted as xsi:type for an element whose declared type is abstract
    private String xsiType;
    private String xsiTypeNamespace;
    private String xsiTypePrefix;

    // Sample generation: the namespace this element or attribute is emitted in ("" for none) and its prefix
    private String emitNamespace;
    private String emitPrefix;

    // Sample expansions only: a required particle below this entry could not be expanded
    private boolean sampleContentIncomplete;

    public void setSourceNamespace(String sourceNamespace) {
        this.sourceNamespace = sourceNamespace;
    }

    public String getSourceNamespace() {
        return sourceNamespace;
    }

    public void setSourceNamespacePrefix(String sourceNamespacePrefix) {
        this.sourceNamespacePrefix = sourceNamespacePrefix;
    }

    public String getSourceNamespacePrefix() {
        return sourceNamespacePrefix;
    }

    public boolean isExternalNamespaceReference() {
        return externalNamespaceReference;
    }

    public void setExternalNamespaceReference(boolean externalNamespaceReference) {
        this.externalNamespaceReference = externalNamespaceReference;
    }

    public String getExternalNamespaceUri() {
        return externalNamespaceUri;
    }

    public void setExternalNamespaceUri(String externalNamespaceUri) {
        this.externalNamespaceUri = externalNamespaceUri;
    }

    /**
     * The {@code xsi:type} value a sample emits for this element, a concrete type derived from its abstract declared
     * type; {@code null} when the declared type is used.
     */
    public String getXsiType() {
        return xsiType;
    }

    /** The namespace of {@link #getXsiType()}, or {@code null}. */
    public String getXsiTypeNamespace() {
        return xsiTypeNamespace;
    }

    /** The prefix {@link #getXsiType()} is written with, or {@code null} when it is unprefixed. */
    public String getXsiTypePrefix() {
        return xsiTypePrefix;
    }

    /**
     * Sets the {@code xsi:type} a sample emits for this element.
     *
     * @param qName     the type name as written in the instance, prefixed when {@code prefix} is set
     * @param namespace the type's namespace, or {@code null}
     * @param prefix    the prefix the instance must declare for {@code namespace}, or {@code null}
     */
    /**
     * The namespace a sample emits this element or attribute in, as its declaration gives it: {@code ""} for no
     * namespace, {@code null} when unknown (the legacy {@link #getSourceNamespacePrefix()} applies).
     */
    public String getEmitNamespace() {
        return emitNamespace;
    }

    /** The prefix of {@link #getEmitNamespace()}, or {@code null} when the element is written unprefixed. */
    public String getEmitPrefix() {
        return emitPrefix;
    }

    /**
     * Sets the namespace and prefix a sample emits this element or attribute with.
     *
     * @param namespace the namespace, {@code ""} for none
     * @param prefix    the prefix, or {@code null} for an unprefixed element (default namespace) or a
     *                  no-namespace attribute
     */
    public void setEmission(String namespace, String prefix) {
        this.emitNamespace = namespace;
        this.emitPrefix = prefix;
    }

    /**
     * Whether a sample expansion could not expand a required particle below this entry: recursion through the same
     * declaration or group was cut, a strict wildcard needs a declaration, or an abstract element has no member.
     */
    public boolean isSampleContentIncomplete() {
        return sampleContentIncomplete;
    }

    public void markSampleContentIncomplete() {
        this.sampleContentIncomplete = true;
    }

    public void setXsiType(String qName, String namespace, String prefix) {
        this.xsiType = qName;
        this.xsiTypeNamespace = namespace;
        this.xsiTypePrefix = prefix;
    }

    // Helper records for structured data
    public record DocumentationInfo(String lang, String content) implements Serializable {
        @Serial
        private static final long serialVersionUID = 1L;
    }

    public record RestrictionInfo(String base, Map<String, List<String>> facets) implements Serializable {
        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * Compact constructor that creates a defensive copy of the facets map.
         */
        public RestrictionInfo {
            if (facets != null) {
                var copy = new LinkedHashMap<String, List<String>>();
                for (var entry : facets.entrySet()) {
                    copy.put(entry.getKey(), entry.getValue() != null
                            ? Collections.unmodifiableList(new ArrayList<>(entry.getValue()))
                            : List.of());
                }
                facets = Collections.unmodifiableMap(copy);
            }
        }
    }

    /**
     * Constructs an XsdExtendedElement with default settings for Markdown.
     */
    public XsdExtendedElement() {
    }

    /**
     * Retrieves the language-specific documentation.
     * Language codes are normalized to lowercase for case-insensitive handling.
     *
     * @return A map of language codes to documentation content.
     */
    public Map<String, String> getLanguageDocumentation() {
        if (documentations == null) {
            return Map.of();
        }
        return documentations.stream()
                .collect(Collectors.toMap(
                        doc -> doc.lang() != null ? doc.lang().toLowerCase() : "default",
                        doc -> useMarkdownRenderer ? MarkdownSupport.render(doc.content()) : doc.content(),
                        (existing, replacement) -> existing // In case of duplicate langs, keep first
                ));
    }

    /**
     * Retrieves language-specific documentation filtered by the provided languages.
     * Strictly filters to only the selected languages (no automatic fallback).
     * Language comparison is case-insensitive ("en", "EN", "En" are treated as the same).
     *
     * @param includedLanguages Set of languages to include. If null or empty, returns all languages.
     * @return A LinkedHashMap of language codes to documentation content (preserves order).
     */
    public Map<String, String> getFilteredLanguageDocumentation(Set<String> includedLanguages) {
        if (documentations == null || documentations.isEmpty()) {
            return Map.of();
        }

        // If no filter specified, return all languages
        if (includedLanguages == null || includedLanguages.isEmpty()) {
            return getLanguageDocumentation();
        }

        // Create lowercase set for case-insensitive comparison
        Set<String> lowerCaseFilter = includedLanguages.stream()
                .map(String::toLowerCase)
                .collect(Collectors.toSet());

        // Filter documentation by included languages, always including "default" as fallback
        return documentations.stream()
                .filter(doc -> {
                    String lang = doc.lang() != null ? doc.lang().toLowerCase() : "default";
                    // Include if it matches the filter OR if it's the "default" language (fallback)
                    return lowerCaseFilter.contains(lang) || "default".equals(lang);
                })
                .collect(Collectors.toMap(
                        doc -> doc.lang() != null ? doc.lang().toLowerCase() : "default",
                        doc -> useMarkdownRenderer ? MarkdownSupport.render(doc.content()) : doc.content(),
                        (existing, replacement) -> existing, // In case of duplicate langs, keep first
                        LinkedHashMap::new // Preserve insertion order
                ));
    }

    /**
     * Retrieves ALL language-specific documentation without any filtering.
     * Each language entry includes metadata for frontend language switching.
     * Language codes are normalized to lowercase for consistent handling.
     *
     * @return A LinkedHashMap of language codes to documentation content (preserves order).
     */
    public Map<String, String> getAllLanguageDocumentation() {
        if (documentations == null || documentations.isEmpty()) {
            return Map.of();
        }

        return documentations.stream()
                .collect(Collectors.toMap(
                        doc -> doc.lang() != null ? doc.lang().toLowerCase() : "default",
                        doc -> useMarkdownRenderer ? MarkdownSupport.render(doc.content()) : doc.content(),
                        (existing, replacement) -> existing, // In case of duplicate langs, keep first
                        LinkedHashMap::new // Preserve insertion order
                ));
    }

    /**
     * Retrieves all documentation content as a single string, as written in the schema (no
     * Markdown rendering). For plain-text uses such as completion tooltips: rendering Markdown
     * there for every candidate froze the UI for 10 s (telemetry 27b03e3b).
     *
     * @return the raw documentation text, or an empty string
     */
    public String getDocumentationAsText() {
        if (documentations == null || documentations.isEmpty()) {
            return "";
        }
        return documentations.stream()
                .map(DocumentationInfo::content)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.joining("\n\n"));
    }

    /**
     * Retrieves all documentation content as a single string, rendered as HTML if enabled.
     *
     * @return The documentation string, potentially as HTML.
     */
    public String getDocumentationAsHtml() {
        if (documentations == null || documentations.isEmpty()) {
            return "";
        }
        String rawContent = documentations.stream()
                .map(DocumentationInfo::content)
                .collect(Collectors.joining("\n\n"));

        return useMarkdownRenderer ? MarkdownSupport.render(rawContent) : rawContent;
    }

    /**
     * Generates a unique page name for the element's detail page.
     *
     * @return The page name (e.g., "elementName_hash.html").
     */
    public String getPageName() {
        if (documentedElement != null) {
            return documentedElement.getPageName();
        }
        return org.fxt.freexmltoolkit.util.PageFileNames.of(elementName.replace("@", "attr_")) + "_" + getMD5Hex(currentXpath) + ".html";
    }

    /** @return the entry that documents this element's declaration: this one, unless it {@link #isRepeated()} */
    public XsdExtendedElement getDocumentedElement() {
        return documentedElement != null ? documentedElement : this;
    }

    /** @return whether another entry documents this declaration; this one then has a place, but no content */
    public boolean isRepeated() {
        return documentedElement != null;
    }

    /** @return the other places of the declaration this entry documents, empty when every path is documented */
    public List<XsdExtendedElement> getOtherPlaces() {
        return Collections.unmodifiableList(otherPlaces);
    }

    /** Makes this entry a mere place of a declaration that {@code first} documents: its content is never read. */
    public void repeats(XsdExtendedElement first) {
        documentedElement = first;
        contentLoader = null;
        if (first.otherPlaces.isEmpty()) {
            first.otherPlaces = new ArrayList<>();
        }
        first.otherPlaces.add(this);
        synchronized (this) {
            if (sampleDataSupplier != null) {
                sampleDataSupplier = first::getSampleData;
            }
        }
    }

    public boolean hasChildren() {
        return children != null && !children.isEmpty();
    }

    /**
     * Retrieves the string representation of the XSD restriction facets.
     *
     * @return The XSD restriction string, formatted as HTML.
     */
    public String getXsdRestrictionString() {
        if (restrictionInfo == null || restrictionInfo.facets().isEmpty()) {
            return "";
        }

        StringWriter stringWriter = new StringWriter();
        final String lineBreak = "<br />";

        // Add base type first if it exists
        if (restrictionInfo.base() != null && !restrictionInfo.base().isBlank()) {
            stringWriter.append("Base: ").append(escapeHtml(restrictionInfo.base())).append(lineBreak);
        }

        // Add all other facets
        restrictionInfo.facets().forEach((key, values) -> {
            if ("enumeration".equals(key)) {
                // Special handling for enumeration - format as HTML unordered list
                stringWriter.append(capitalize(key)).append(": ");
                stringWriter.append("<ul class=\"list-disc list-inside space-y-1\">");
                for (String value : values) {
                    stringWriter.append("<li><code class=\"font-mono bg-slate-100 text-slate-800 px-2 py-1 rounded-md\">")
                            .append(escapeHtml(value))
                            .append("</code></li>");
                }
                stringWriter.append("</ul>");
            } else if ("explicitTimezone".equals(key)) {
                // XSD 1.1: Special handling for explicitTimezone facet
                String value = values.isEmpty() ? "optional" : values.get(0);
                stringWriter.append("<span class=\"font-semibold\">Timezone</span>: ");

                // Add colored badge based on value
                String badgeClass = switch (value.toLowerCase()) {
                    case "required" -> "bg-emerald-100 text-emerald-800 border-emerald-300";
                    case "prohibited" -> "bg-red-100 text-red-800 border-red-300";
                    default -> "bg-slate-100 text-slate-700 border-slate-300"; // optional
                };

                stringWriter.append("<span class=\"inline-flex items-center px-2.5 py-0.5 rounded-md text-xs font-semibold border ")
                        .append(badgeClass)
                        .append("\">")
                        .append(escapeHtml(capitalize(value)))
                        .append("</span>");

                // Add explanation
                String explanation = switch (value.toLowerCase()) {
                    case "required" -> " - Timezone must be present";
                    case "prohibited" -> " - Timezone must not be present";
                    default -> " - Timezone is optional";
                };
                stringWriter.append("<span class=\"text-slate-600 ml-2\">")
                        .append(explanation)
                        .append("</span>")
                        .append(lineBreak);
            } else {
                // Join the list of values into a single string (e.g., "A, B, C")
                String combinedValue = String.join(", ", values);
                stringWriter.append(capitalize(key)).append(": ").append(escapeHtml(combinedValue)).append(lineBreak);
            }
        });

        return stringWriter.toString();
    }

    private String capitalize(String str) {
        if (str == null || str.isEmpty()) {
            return str;
        }
        return str.substring(0, 1).toUpperCase() + str.substring(1);
    }

    private String escapeHtml(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    public boolean isMandatory() {
        if (this.currentNode == null) {
            return false;
        }

        // Default for element is "1", for attribute it's based on "use"
        if (elementName != null && elementName.startsWith("@")) {
            // For attribute references, use="required" is on the reference
            String use = cardinalityNode != null ? getAttributeValue(cardinalityNode, "use") : null;
            if (use == null) {
                use = getAttributeValue(currentNode, "use");
            }
            return "required".equals(use);
        }

        // For element references, minOccurs is on the cardinalityNode (the ref node), not on currentNode
        // Check cardinalityNode first, then fall back to currentNode
        String minOccurs = null;
        if (cardinalityNode != null) {
            minOccurs = getAttributeValue(cardinalityNode, "minOccurs");
        }
        if (minOccurs == null) {
            minOccurs = getAttributeValue(currentNode, "minOccurs");
        }

        // Check if minOccurs > 0 (not just equals 1)
        if (minOccurs == null) {
            return true; // Default minOccurs is 1, so mandatory
        }
        try {
            return Integer.parseInt(minOccurs) > 0;
        } catch (NumberFormatException e) {
            return true; // If can't parse, assume mandatory
        }
    }

    private String getAttributeValue(Node node, String attrName) {
        if (node == null || node.getAttributes() == null) {
            return null;
        }
        Node attrNode = node.getAttributes().getNamedItem(attrName);
        return (attrNode != null) ? attrNode.getNodeValue() : null;
    }

    // --- Static utility methods ---

    public static String getMD5Hex(final String inputString) {
        try {
            var md = MessageDigest.getInstance("MD5");
            md.update(inputString.getBytes(StandardCharsets.UTF_8));
            return convertByteToHex(md.digest());
        } catch (Exception e) {
            return UUID.randomUUID().toString().replace("-", "");
        }
    }

    private static String convertByteToHex(byte[] byteData) {
        var sb = new StringBuilder();
        for (byte b : byteData) {
            sb.append(Integer.toString((b & 0xff) + 0x100, 16).substring(1));
        }
        return sb.toString();
    }

    // --- Standard Getters and Setters ---

    public Node getCurrentNode() {
        return currentNode;
    }

    public void setCurrentNode(Node currentNode) {
        this.currentNode = currentNode;
    }

    public Node getCardinalityNode() {
        return cardinalityNode;
    }

    /**
     * The node that says how often the element occurs at its place: the reference when it is included by {@code ref},
     * otherwise its declaration.
     *
     * @return the node with {@code minOccurs}/{@code maxOccurs} or {@code use}
     */
    public Node getOccurrenceNode() {
        return cardinalityNode != null ? cardinalityNode : currentNode;
    }

    public void setCardinalityNode(Node cardinalityNode) {
        this.cardinalityNode = cardinalityNode;
    }

    public String getElementName() {
        return elementName;
    }

    public void setElementName(String elementName) {
        this.elementName = elementName;
    }

    public String getElementType() {
        return elementType;
    }

    public void setElementType(String elementType) {
        this.elementType = elementType;
    }

    public String getCurrentXpath() {
        return currentXpath;
    }

    public void setCurrentXpath(String currentXpath) {
        this.currentXpath = currentXpath;
    }

    public String getParentXpath() {
        return parentXpath;
    }

    public void setParentXpath(String parentXpath) {
        this.parentXpath = parentXpath;
    }

    /**
     * Returns the cached "clean" XPath (without container segments), or {@code null} if it has
     * not been computed yet. Populated by the documentation exporters via {@link #setCleanXPathCache(String)}.
     *
     * @return the cached clean XPath, or {@code null} if not yet computed
     */
    public String getCleanXPathCache() {
        return cleanXPathCache;
    }

    /**
     * Stores the computed clean XPath so repeated lookups within a documentation run can reuse it.
     *
     * @param cleanXPathCache the clean XPath to cache
     */
    public void setCleanXPathCache(String cleanXPathCache) {
        this.cleanXPathCache = cleanXPathCache;
    }

    public int getLevel() {
        return level;
    }

    public void setLevel(int level) {
        this.level = level;
    }

    public int getCounter() {
        return counter;
    }

    public void setCounter(int counter) {
        this.counter = counter;
    }

    public String getSourceCode() {
        return sourceCode;
    }

    public void setSourceCode(String sourceCode) {
        this.sourceCode = sourceCode;
    }

    public String getReferencedTypeCode() {
        return referencedTypeCode;
    }

    public void setReferencedTypeCode(String referencedTypeCode) {
        this.referencedTypeCode = referencedTypeCode;
    }

    public String getReferencedTypeName() {
        return referencedTypeName;
    }

    public void setReferencedTypeName(String referencedTypeName) {
        this.referencedTypeName = referencedTypeName;
    }

    /**
     * Retrieves the sample data for the element and ensures it is free of invalid XML characters.
     * This method filters out control characters (except tab, line feed, and carriage return)
     * to prevent errors when writing the data to HTML files.
     *
     * @return The cleaned sample data or an empty string if none are available.
     */
    public synchronized String getSampleData() {
        String sampleData = materializedSampleData();
        if (sampleData == null || sampleData.isEmpty()) {
            return "";
        }
        // This regular expression removes all characters categorized as "control characters" (`\p{C}`),
        // except for the allowed whitespace characters: tab (\t), line feed (\n), and carriage return (\r).
        // This prevents an "UnmappableCharacterException" when writing files that contain such characters.
        return sampleData.replaceAll("[\\p{C}&&[^\\r\\n\\t]]", "");
    }

    /**
     * Returns the final sample data for display.
     * Prioritizes predefined example values from the XSD (`exampleValues`).
     * If none are available, falls back to the artificially generated data (`sampleData`).
     *
     * @return The best available sample data as a cleaned string.
     */
    public String getDisplaySampleData() {
        // Priority 1: Predefined values from the XSD, if available.
        if (exampleValues != null && !exampleValues.isEmpty()) {
            // Take the first value and clean it of invalid characters.
            String firstExample = exampleValues.getFirst();
            if (firstExample == null) {
                return "";
            }
            // Use the same cleaning as for generated data.
            return firstExample.replaceAll("[\\p{C}&&[^\\r\\n\\t]]", "");
        }

        // Priority 2: Artificially generated data as fallback.
        return getSampleData(); // This method already contains the cleaning.
    }


    public synchronized void setSampleData(String sampleData) {
        this.sampleData = sampleData;
        this.sampleDataSupplier = null;
    }

    /**
     * Defers sample generation to the first {@link #getSampleData()} call. Schema loads for the editor use this:
     * generating a sample for every element up front cost seconds to minutes on large schemas, while the editor
     * only ever shows the samples of the few elements a completion popup lists.
     */
    public synchronized void setSampleDataSupplier(java.util.function.Supplier<String> supplier) {
        this.sampleData = null;
        this.sampleDataSupplier = supplier;
    }

    private synchronized String materializedSampleData() {
        if (sampleDataSupplier != null) {
            java.util.function.Supplier<String> supplier = sampleDataSupplier;
            sampleDataSupplier = null; // once, even if it fails
            sampleData = supplier.get();
        }
        return sampleData;
    }

    private static <T> List<T> copyOf(List<T> list) {
        return list == null || list.isEmpty() ? Collections.emptyList() : new ArrayList<>(list);
    }

    /** The list with the entry added: the same list, or the first real one in place of the shared empty list. */
    private static <T> List<T> with(List<T> list, T entry) {
        List<T> target = list.isEmpty() ? new ArrayList<>(2) : list;
        target.add(entry);
        return target;
    }

    public List<String> getChildren() {
        Runnable loader = contentLoader;
        if (loader != null) {
            loader.run();
        }
        return Collections.unmodifiableList(children);
    }

    /**
     * @param contentLoader adds the children (and their map entries) when they are first read and then clears itself
     *                      with {@code null}; it may be run by several threads at once
     */
    public void setContentLoader(Runnable contentLoader) {
        this.contentLoader = contentLoader;
    }

    /** @return whether the children still have to be loaded */
    public boolean isContentPending() {
        return contentLoader != null;
    }

    public void setChildren(List<String> children) {
        this.children = copyOf(children);
    }

    /**
     * Adds a child XPath to the children list if not already present.
     *
     * @param childXPath the child XPath to add
     */
    public void addChild(String childXPath) {
        if (!children.contains(childXPath)) {
            children = with(children, childXPath);
        }
    }

    public List<DocumentationInfo> getDocumentations() {
        return Collections.unmodifiableList(documentations);
    }

    public void setDocumentations(List<DocumentationInfo> documentations) {
        this.documentations = copyOf(documentations);
    }

    /**
     * Adds a documentation entry to the documentations list.
     *
     * @param docInfo the documentation info to add
     */
    public void addDocumentation(DocumentationInfo docInfo) {
        documentations = with(documentations, docInfo);
    }

    /**
     * Clears all documentation entries.
     */
    public void clearDocumentations() {
        documentations = Collections.emptyList();
    }

    public RestrictionInfo getRestrictionInfo() {
        return restrictionInfo;
    }

    public void setRestrictionInfo(RestrictionInfo restrictionInfo) {
        this.restrictionInfo = restrictionInfo;
    }

    public XsdDocInfo getXsdDocInfo() {
        return xsdDocInfo;
    }

    public void setXsdDocInfo(XsdDocInfo xsdDocInfo) {
        this.xsdDocInfo = xsdDocInfo;
    }

    public List<String> getGenericAppInfos() {
        return genericAppInfos != null ? Collections.unmodifiableList(genericAppInfos) : null;
    }

    public void setGenericAppInfos(List<String> genericAppInfos) {
        this.genericAppInfos = genericAppInfos != null ? new ArrayList<>(genericAppInfos) : null;
    }

    public List<String> getExampleValues() {
        return Collections.unmodifiableList(exampleValues);
    }

    public void setExampleValues(List<String> exampleValues) {
        this.exampleValues = copyOf(exampleValues);
    }

    public List<IdentityConstraint> getIdentityConstraints() {
        return Collections.unmodifiableList(identityConstraints);
    }

    public void setIdentityConstraints(List<IdentityConstraint> identityConstraints) {
        this.identityConstraints = copyOf(identityConstraints);
    }

    public List<XsdAssertion> getAssertions() {
        return Collections.unmodifiableList(assertions);
    }

    public void setAssertions(List<XsdAssertion> assertions) {
        this.assertions = copyOf(assertions);
    }

    public List<TypeAlternative> getTypeAlternatives() {
        return Collections.unmodifiableList(typeAlternatives);
    }

    public void setTypeAlternatives(List<TypeAlternative> typeAlternatives) {
        this.typeAlternatives = copyOf(typeAlternatives);
    }

    public List<Wildcard> getWildcards() {
        return Collections.unmodifiableList(wildcards);
    }

    public void setWildcards(List<Wildcard> wildcards) {
        this.wildcards = copyOf(wildcards);
    }

    public OpenContent getOpenContent() {
        return openContent;
    }

    public void setOpenContent(OpenContent openContent) {
        this.openContent = openContent;
    }

    public String getListItemType() {
        return listItemType;
    }

    public void setListItemType(String listItemType) {
        this.listItemType = listItemType;
    }

    public List<String> getUnionMemberTypes() {
        return unionMemberTypes != null ? Collections.unmodifiableList(unionMemberTypes) : null;
    }

    public void setUnionMemberTypes(List<String> unionMemberTypes) {
        this.unionMemberTypes = unionMemberTypes != null ? new ArrayList<>(unionMemberTypes) : null;
    }

    /**
     * Returns true if this element is a list type.
     */
    public boolean isListType() {
        return listItemType != null && !listItemType.isEmpty();
    }

    /**
     * Returns true if this element is a union type.
     */
    public boolean isUnionType() {
        return unionMemberTypes != null && !unionMemberTypes.isEmpty();
    }

    /**
     * Gets a display string for the type, including list/union information.
     */
    public String getTypeDisplayString() {
        if (isListType()) {
            return "List of " + listItemType;
        } else if (isUnionType()) {
            return "Union of " + String.join(" | ", unionMemberTypes);
        } else if (elementType != null) {
            return elementType;
        }
        return "";
    }

    public Boolean getUseMarkdownRenderer() {
        return useMarkdownRenderer;
    }

    public void setUseMarkdownRenderer(Boolean useMarkdownRenderer) {
        this.useMarkdownRenderer = useMarkdownRenderer;
    }

    /**
     * Extracts the base type from a simpleContent extension if present.
     * This is used for elements like FXRate that have simpleContent with extension
     * where the text content is a decimal value but the type is not directly visible.
     *
     * <p>Example XSD structure:</p>
     * <pre>{@code
     * <xs:element name="FXRate">
     *   <xs:complexType>
     *     <xs:simpleContent>
     *       <xs:extension base="xs:decimal">
     *         <xs:attribute name="fromCcy" type="CurrencyCodeType"/>
     *       </xs:extension>
     *     </xs:simpleContent>
     *   </xs:complexType>
     * </xs:element>
     * }</pre>
     *
     * @return The base type from simpleContent extension (e.g., "xs:decimal"), or null if not applicable.
     */
    public String getSimpleContentExtensionBase() {
        if (currentNode == null) {
            return null;
        }

        // Look for inline complexType > simpleContent > extension
        Node complexType = getDirectChildElement(currentNode, "complexType");
        if (complexType == null) {
            return null;
        }

        Node simpleContent = getDirectChildElement(complexType, "simpleContent");
        if (simpleContent == null) {
            return null;
        }

        Node extension = getDirectChildElement(simpleContent, "extension");
        if (extension == null) {
            return null;
        }

        return getAttributeValue(extension, "base");
    }

    /**
     * Gets the first direct child element with the specified local name.
     * This method only looks at immediate children, not descendants.
     *
     * @param parent The parent node to search in.
     * @param localName The local name of the child element (without namespace prefix).
     * @return The first matching child element, or null if not found.
     */
    private Node getDirectChildElement(Node parent, String localName) {
        if (parent == null) {
            return null;
        }

        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child.getNodeType() == Node.ELEMENT_NODE) {
                String childLocalName = child.getLocalName();
                if (childLocalName == null) {
                    // Fallback for non-namespace-aware parsing
                    String nodeName = child.getNodeName();
                    int colonPos = nodeName.indexOf(':');
                    childLocalName = colonPos >= 0 ? nodeName.substring(colonPos + 1) : nodeName;
                }
                if (localName.equals(childLocalName)) {
                    return child;
                }
            }
        }
        return null;
    }
}
