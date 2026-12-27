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

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.w3c.dom.Node;

/**
 * DTO to hold all relevant data parsed from an XSD for documentation generation.
 * This version uses native Java XML (DOM) types instead of external libraries.
 */
public class XsdDocumentationData {

    // Maps an XPath to its corresponding detailed element information.
    private Map<String, XsdExtendedElement> extendedXsdElementMap = new HashMap<>();

    /** On demand only: the declarations of a local element name anywhere in the schema; {@code null} otherwise. */
    private Function<String, List<XsdExtendedElement>> declarationLookup;

    private boolean documentedByDeclaration;

    // Caches which elements use a specific type for faster lookups.
    private Map<String, List<XsdExtendedElement>> typeUsageMap = new HashMap<>();

    // Holds all global <xs:element> nodes.
    private List<Node> globalElements = new ArrayList<>();

    // Holds all global <xs:complexType> nodes.
    private List<Node> globalComplexTypes = new ArrayList<>();

    // Holds all global <xs:simpleType> nodes.
    private List<Node> globalSimpleTypes = new ArrayList<>();

    // Holds all namespaces found in the schema (prefix -> URI).
    private Map<String, String> namespaces = new HashMap<>();

    private String version;
    private String targetNamespace;
    private String xsdFilePath;

    private String attributeFormDefault;
    private String elementFormDefault;

    // XSD 1.1 default open content (applies to all types in schema)
    private OpenContent defaultOpenContent;
    /** Resolves named types for sample values; set by the schema processing service. */
    private NamedTypeResolver namedTypeResolver;
    /** Finds global declarations by QName; set by the schema processing service. */
    private GlobalDefinitionLookup globalDefinitionLookup;

    public OpenContent getDefaultOpenContent() {
        return defaultOpenContent;
    }

    public void setDefaultOpenContent(OpenContent defaultOpenContent) {
        this.defaultOpenContent = defaultOpenContent;
    }

    /**
     * The resolver of named types the schema processing service provides, or {@code null} when this data was not
     * produced by it.
     */
    public NamedTypeResolver getNamedTypeResolver() {
        return namedTypeResolver;
    }

    public void setNamedTypeResolver(NamedTypeResolver namedTypeResolver) {
        this.namedTypeResolver = namedTypeResolver;
    }

    /**
     * The lookup of global declarations the schema processing service provides, or {@code null} when this data was
     * not produced by it.
     */
    public GlobalDefinitionLookup getGlobalDefinitionLookup() {
        return globalDefinitionLookup;
    }

    public void setGlobalDefinitionLookup(GlobalDefinitionLookup globalDefinitionLookup) {
        this.globalDefinitionLookup = globalDefinitionLookup;
    }

    public String getAttributeFormDefault() {
        return attributeFormDefault;
    }

    public void setAttributeFormDefault(String attributeFormDefault) {
        this.attributeFormDefault = attributeFormDefault;
    }

    public String getElementFormDefault() {
        return elementFormDefault;
    }

    public void setElementFormDefault(String elementFormDefault) {
        this.elementFormDefault = elementFormDefault;
    }

    // --- Getters and Setters ---

    public Map<String, List<XsdExtendedElement>> getTypeUsageMap() {
        return Collections.unmodifiableMap(typeUsageMap);
    }

    public void setTypeUsageMap(Map<String, List<XsdExtendedElement>> typeUsageMap) {
        this.typeUsageMap = typeUsageMap != null ? new HashMap<>(typeUsageMap) : new HashMap<>();
    }

    public List<Node> getGlobalComplexTypes() {
        return Collections.unmodifiableList(globalComplexTypes);
    }

    public void setGlobalComplexTypes(List<Node> globalComplexTypes) {
        this.globalComplexTypes = globalComplexTypes != null ? new ArrayList<>(globalComplexTypes) : new ArrayList<>();
    }

    public List<Node> getGlobalSimpleTypes() {
        return Collections.unmodifiableList(globalSimpleTypes);
    }

    public void setGlobalSimpleTypes(List<Node> globalSimpleTypes) {
        this.globalSimpleTypes = globalSimpleTypes != null ? new ArrayList<>(globalSimpleTypes) : new ArrayList<>();
    }

    public List<Node> getGlobalElements() {
        return Collections.unmodifiableList(globalElements);
    }

    public void setGlobalElements(List<Node> globalElements) {
        this.globalElements = globalElements != null ? new ArrayList<>(globalElements) : new ArrayList<>();
    }

    public Map<String, String> getNamespaces() {
        return Collections.unmodifiableMap(namespaces);
    }

    public void setNamespaces(Map<String, String> namespaces) {
        this.namespaces = namespaces != null ? new HashMap<>(namespaces) : new HashMap<>();
    }

    public Map<String, XsdExtendedElement> getExtendedXsdElementMap() {
        return Collections.unmodifiableMap(extendedXsdElementMap);
    }

    /**
     * The elements that are documented: every path, or, when each declaration is documented once, the first place of
     * each. Compositors are included.
     */
    public java.util.Collection<XsdExtendedElement> getDocumentedElements() {
        java.util.Collection<XsdExtendedElement> all = getExtendedXsdElementMap().values();
        return documentedByDeclaration ? all.stream().filter(element -> !element.isRepeated()).toList() : all;
    }

    /** @return whether each declaration is documented once instead of every path that leads to it */
    public boolean isDocumentedByDeclaration() {
        return documentedByDeclaration;
    }

    public void setDocumentedByDeclaration(boolean documentedByDeclaration) {
        this.documentedByDeclaration = documentedByDeclaration;
    }

    public void setExtendedXsdElementMap(Map<String, XsdExtendedElement> extendedXsdElementMap) {
        this.extendedXsdElementMap = extendedXsdElementMap != null ? new HashMap<>(extendedXsdElementMap) : new HashMap<>();
    }

    /**
     * Switches to an element map that holds only what was asked for: reading an element's children adds their entries.
     * Walk it from a root ({@link XsdElementPaths}); iterating it shows just the part read so far.
     *
     * @param declarationLookup finds the declarations of a local element name, wherever they are in the schema
     */
    public void expandOnDemand(Function<String, List<XsdExtendedElement>> declarationLookup) {
        this.extendedXsdElementMap = new ConcurrentHashMap<>();
        this.declarationLookup = declarationLookup;
    }

    /** @return whether the element map is filled on demand, so it must not be searched by iterating it */
    public boolean isExpandedOnDemand() {
        return declarationLookup != null;
    }

    /**
     * @param localName a local element name
     * @return every declaration of that name in the schema files, global ones first; empty unless expanded on demand
     */
    public List<XsdExtendedElement> declarationsNamed(String localName) {
        return declarationLookup == null || localName == null ? List.of() : declarationLookup.apply(localName);
    }

    /**
     * Adds or replaces an element in the extended XSD element map.
     *
     * @param xpath   the XPath key
     * @param element the extended element to store
     */
    public void putExtendedXsdElement(String xpath, XsdExtendedElement element) {
        extendedXsdElementMap.put(xpath, element);
    }

    public String getXsdFilePath() {
        return xsdFilePath;
    }

    public void setXsdFilePath(String xsdFilePath) {
        this.xsdFilePath = xsdFilePath;
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public String getTargetNamespace() {
        return targetNamespace;
    }

    public void setTargetNamespace(String targetNamespace) {
        this.targetNamespace = targetNamespace;
    }

    /**
     * Returns a string representation of the namespaces for display.
     *
     * @return A formatted string of namespaces.
     */
    public String getNameSpacesAsString() {
        if (namespaces == null || namespaces.isEmpty()) {
            return "";
        }
        // The result is rendered as raw HTML (th:utext) because of the <br /> separators, so the
        // schema-derived prefixes and URIs MUST be HTML-escaped to prevent stored XSS in the
        // generated documentation.
        return namespaces.entrySet().stream()
                .map(entry -> escapeHtml(entry.getKey()) + "='" + escapeHtml(entry.getValue()) + "'")
                .collect(Collectors.joining("<br />"));
    }

    /**
     * Escapes HTML special characters to prevent injection when the value is rendered as raw HTML.
     *
     * @param text the text to escape (may be {@code null})
     * @return the escaped text, or an empty string if {@code text} is {@code null}
     */
    private static String escapeHtml(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#x27;");
    }
}
