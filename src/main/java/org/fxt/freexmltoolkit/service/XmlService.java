/*
 * FreeXMLToolkit - Universal Toolkit for XML
 * Copyright (c) Karl Kauc 2023.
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

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Source;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;

import org.apache.logging.log4j.LogManager;
import org.fxt.freexmltoolkit.domain.XsdDocInfo;
import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXParseException;

public interface XmlService {

    // XML Var
    File getCurrentXmlFile();
    void setCurrentXmlFile(File currentXmlFile);

    String getFormatedXmlFile();

    void prettyFormatCurrentFile();

    // XSLT Var
    File getCurrentXsltFile();
    void setCurrentXsltFile(File currentXsltFile);

    String getXsltOutputMethod();

    // XSD Var
    File getCurrentXsdFile();
    String getCurrentXsdString() throws IOException;
    String getRemoteXsdLocation();
    void setCurrentXsdFile(File xsdFile);

    String getLastXsdError();

    String performXsltTransformation();

    Document getXmlDocument();

    // Schema Validation Methods
    List<SAXParseException> validate();

    List<SAXParseException> validateText(String xmlString);

    List<SAXParseException> validateText(String xmlString, File schemaFile);

    /**
     * As {@link #validateText(String, File)} with the XSD version chosen ({@code AUTO} = detected from the
     * schema, as before). Implementations without version support ignore the mode.
     */
    default List<SAXParseException> validateText(String xmlString, File schemaFile,
                                                 org.fxt.freexmltoolkit.service.standards.XsdVersionMode mode) {
        return validateText(xmlString, schemaFile);
    }

    List<SAXParseException> validateFile(File xml);

    List<SAXParseException> validateFile(File xml, File schemaFile);

    Optional<String> getSchemaNameFromCurrentXMLFile();

    /**
     * Extracts the schema location declared on the root element of the given XML text
     * ({@code xsi:schemaLocation}, {@code xsi:noNamespaceSchemaLocation}, or an
     * {@code xmlns} value ending in {@code .xsd}) without touching the file system.
     * Cheap streaming prescan — only the prolog and the root start tag are read.
     *
     * @param xmlContent the XML text (e.g. the live editor buffer)
     * @param baseDir    directory relative locations resolve against, or {@code null}
     *                   for an unsaved document (raw values are returned as-is then)
     * @return the resolved location (URL, file URI, or raw value), or empty if none
     * is declared or the text is not parsable up to the root element
     */
    Optional<String> getSchemaNameFromXmlContent(String xmlContent, File baseDir);

    /**
     * Extracts linked XSLT stylesheet href from xml-stylesheet processing instruction in the current XML file.
     * Supports local (relative/absolute) paths and remote URLs.
     *
     * @return Optional containing resolved stylesheet path/URL, or empty if none found or if user has already loaded a stylesheet
     */
    Optional<String> getLinkedStylesheetFromCurrentXMLFile();

    boolean loadSchemaFromXMLFile();

    /**
     * Resolves a schema location (as returned by {@link #getSchemaNameFromCurrentXMLFile()}
     * or {@link #getSchemaNameFromXmlContent(String, File)}) to a local XSD file and binds
     * it as the current XSD: {@code file:} URLs are used directly, {@code http(s)} URLs are
     * downloaded into the schema cache (cache hits skip the download, imported schemas are
     * fetched recursively).
     *
     * @return {@code true} if the schema was resolved and set as current XSD file
     */
    boolean loadSchemaFromLocation(String schemaLocation);

    /** Why a schema location could not be loaded ({@link #loadSchemaFromLocationResult}). */
    enum SchemaLoadReason {
        /** Loaded. */
        LOADED,
        /** A local file that does not exist (or a relative location that could not be resolved). */
        NOT_FOUND,
        /** The download failed (see the cause). */
        DOWNLOAD_FAILED,
        /** Downloaded, but not a schema (an HTML error page, …). */
        NOT_A_SCHEMA,
        /** A local file that is not a valid schema. */
        INVALID_SCHEMA,
        /** Not fetched: a private or loopback address. */
        BLOCKED,
        /** Not tried again: the location failed a moment ago. */
        SKIPPED,
        /** A location that is neither a file nor an http(s) URL. */
        UNSUPPORTED
    }

    /**
     * The outcome of {@link #loadSchemaFromLocation}: whether it loaded and, if not, why.
     *
     * @param cause the failure of a download, or {@code null}
     */
    record SchemaLoadResult(SchemaLoadReason reason, Throwable cause) {
        /** @return whether the schema was loaded */
        public boolean loaded() {
            return reason == SchemaLoadReason.LOADED;
        }

        static SchemaLoadResult of(SchemaLoadReason reason) {
            return new SchemaLoadResult(reason, null);
        }
    }

    /** As {@link #loadSchemaFromLocation(String)}, telling why it failed. */
    default SchemaLoadResult loadSchemaFromLocationResult(String schemaLocation) {
        return SchemaLoadResult.of(loadSchemaFromLocation(schemaLocation) ? SchemaLoadReason.LOADED
                : SchemaLoadReason.NOT_FOUND);
    }

    Node getNodeFromXpath(String xPath);

    Node getNodeFromXpath(String xPath, Node currentNode);

    String getNodeAsString(Node node);

    // XML Path Operations
    String getXmlFromXpath(String xml, String xPath);

    /**
     * Evaluates {@code xPath} on {@code xml} in the given XPath version (1.0 on the JDK's XPath 1.0 engine,
     * 2.0/3.0/3.1 on Saxon with that language level). Implementations without version support evaluate 3.1.
     */
    default String getXmlFromXpath(String xml, String xPath,
                                   org.fxt.freexmltoolkit.service.standards.XPathVersion version) {
        return getXmlFromXpath(xml, xPath);
    }

    /**
     * As {@link #getXmlFromXpath(String, String, org.fxt.freexmltoolkit.service.standards.XPathVersion)} for a
     * document with a location: {@code baseUri} (a {@code file:} URI, or {@code null}) is the expression's static
     * base URI and the document's base URI, so relative {@code doc()} / {@code unparsed-text()} resolve next to it.
     */
    default String getXmlFromXpath(String xml, String xPath,
                                   org.fxt.freexmltoolkit.service.standards.XPathVersion version, String baseUri) {
        return getXmlFromXpath(xml, xPath, version);
    }

    /**
     * Evaluates {@code xPath} once: the console's text and, with {@code keepResult}, the line-numbered document and
     * the result value (for hits and a table without evaluating again).
     *
     * @param namespaces              prefixes declared for the expression; nullable
     * @param defaultElementNamespace the namespace unprefixed element names are in, or {@code null}
     */
    default XPathOutcome evaluateXPath(String xml, String xPath,
                                       org.fxt.freexmltoolkit.service.standards.XPathVersion version, String baseUri,
                                       java.util.Map<String, String> namespaces, String defaultElementNamespace,
                                       boolean keepResult) {
        return new XPathOutcome(getXmlFromXpath(xml, xPath, version, baseUri), null, null);
    }

    /**
     * An XPath run: the text, and the document and value when they were kept (else {@code null}).
     */
    record XPathOutcome(String text, net.sf.saxon.s9api.XdmNode document, net.sf.saxon.s9api.XdmValue value) {
    }

    String getXmlFromXpath(String xPath, Node node);

    String getXmlFromXpath(String xPath);

    List<String> getXQueryResult(String xQuery);

    /**
     * Maximum safe line length before performance issues arise (100KB).
     * Lines longer than this threshold can cause O(n^2) regex behavior in folding/highlighting.
     */
    int MAX_SAFE_LINE_LENGTH = 100 * 1024;

    /**
     * Checks if the XML content has any line exceeding the safe length threshold.
     * Files with extremely long lines cause performance issues with folding and syntax highlighting
     * due to regex patterns that exhibit O(n^2) behavior on long lines.
     * Handles LF, CRLF, and CR line endings.
     *
     * @param content the XML content to check
     * @return true if any line exceeds {@link #MAX_SAFE_LINE_LENGTH}
     */
    static boolean hasProblematicLineLength(String content) {
        if (content == null || content.isEmpty()) {
            return false;
        }
        int currentLineLength = 0;
        for (int i = 0; i < content.length(); i++) {
            char c = content.charAt(i);
            if (c == '\n' || c == '\r') {
                if (currentLineLength > MAX_SAFE_LINE_LENGTH) {
                    return true;
                }
                currentLineLength = 0;
                // Skip \n after \r for \r\n
                if (c == '\r' && i + 1 < content.length() && content.charAt(i + 1) == '\n') {
                    i++;
                }
            } else {
                currentLineLength++;
            }
        }
        return currentLineLength > MAX_SAFE_LINE_LENGTH;
    }

    static String prettyFormat(File input, int indent) {
        List<String> allLines;
        try {
            allLines = Files.readAllLines(input.toPath());
            final var temp = String.join(System.lineSeparator(), allLines);
            return prettyFormat(temp, indent);
        } catch (Exception e) {
            // null = "not formatted"; a document that does not parse is the user's, a formatter bug is counted
            org.fxt.freexmltoolkit.service.telemetry.Telemetry.reportUnlessUserInput(e, "xml.pretty_format");
            return null;
        }
    }

    static String prettyFormat(String input, int indent) {
        try {
            return prettyFormatOrThrow(input, indent);
        } catch (Exception e) {
            LogManager.getLogger(XmlService.class).error("Error formatting XML: {}", e.getMessage());
            return input;
        }
    }

    /**
     * Pretty-prints XML like {@link #prettyFormat(String, int)}, but a document that does not parse is an error
     * (a {@link org.xml.sax.SAXParseException} with line and column) instead of the unchanged text - so the caller can
     * tell "not well-formed" from "already formatted".
     *
     * @throws Exception when the text is not well-formed XML or cannot be written
     */
    static String prettyFormatOrThrow(String input, int indent) throws Exception {
        // First parse the XML to a DOM to normalize whitespace
        DocumentBuilderFactory dbf = org.fxt.freexmltoolkit.util.SecureXmlFactory.createSecureDocumentBuilderFactory();
        DocumentBuilder db = dbf.newDocumentBuilder();
        Document doc = db.parse(new InputSource(new StringReader(input)));

        // Remove whitespace-only text nodes to ensure clean formatting
        normalizeWhitespace(doc.getDocumentElement());

        // Now transform with indentation. The XML declaration is written by hand: the
        // JDK serializer would glue the root start tag onto the declaration's line.
        Transformer transformer = prettyPrintTransformerFactory().newTransformer();
        transformer.setOutputProperty(OutputKeys.INDENT, "yes");
        transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", String.valueOf(indent));
        transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
        transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");

        DOMSource source = new DOMSource(doc);
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        StreamResult res = new StreamResult(outputStream);
        transformer.transform(source, res);
        String body = outputStream.toString("UTF-8").stripLeading();
        String version = doc.getXmlVersion() != null ? doc.getXmlVersion() : "1.0";
        String standalone = doc.getXmlStandalone() ? " standalone=\"yes\"" : "";
        return "<?xml version=\"" + version + "\" encoding=\"UTF-8\"" + standalone + "?>\n" + body;
    }

    /**
     * The JDK's built-in (Xalan XSLTC) transformer factory for pretty-printing: it honours
     * {@code indent-amount} and keeps every start tag on one line. The default factory on
     * the classpath is Saxon-HE, which ignores {@code indent-amount} (always 3 spaces) and
     * wraps start tags longer than 80 characters onto several attribute lines; its own
     * {@code saxon:indent-spaces} / {@code saxon:line-length} parameters are PE/EE-only.
     * Falls back to the secure default factory should the JDK class be unavailable.
     */
    private static javax.xml.transform.TransformerFactory prettyPrintTransformerFactory() {
        javax.xml.transform.TransformerFactory factory;
        try {
            factory = javax.xml.transform.TransformerFactory.newInstance(
                    "com.sun.org.apache.xalan.internal.xsltc.trax.TransformerFactoryImpl", null);
        } catch (javax.xml.transform.TransformerFactoryConfigurationError e) {
            return org.fxt.freexmltoolkit.util.SecureXmlFactory.createSecureTransformerFactory();
        }
        try {
            factory.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
        } catch (Exception e) {
            LogManager.getLogger(XmlService.class).debug("Pretty-print factory security setup: {}", e.getMessage());
        }
        return factory;
    }

    /**
     * Recursively removes whitespace-only text nodes from the DOM tree.
     * This ensures clean formatting by removing insignificant whitespace.
     */
    private static void normalizeWhitespace(Node node) {
        NodeList children = node.getChildNodes();
        for (int i = children.getLength() - 1; i >= 0; i--) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.TEXT_NODE) {
                String text = child.getTextContent();
                if (text != null && text.trim().isEmpty()) {
                    // Remove whitespace-only text nodes
                    node.removeChild(child);
                } else if (text != null) {
                    // Trim text nodes that have actual content
                    child.setTextContent(text.trim());
                }
            } else if (child.getNodeType() == Node.ELEMENT_NODE) {
                normalizeWhitespace(child);
            }
        }
    }

    static String convertXmlToOneLine(String xml) throws TransformerException {
        if (xml == null || xml.isEmpty()) {
            return xml;
        }
        // This XSLT stylesheet copies the entire XML document while removing
        // ignorable whitespace and outputting the result without any indentation.
        // It robustly converts XML to a single line by stripping space between
        // elements and normalizing text content within elements to remove extra whitespace.
        final String xslt =
                "<xsl:stylesheet version=\"1.0\" xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\">" +
                        "    <xsl:output indent=\"no\"/>" +
                        "    <xsl:strip-space elements=\"*\"/>" +
                        "    <!-- Identity template for attributes and all node types except text nodes -->" +
                        "    <xsl:template match=\"@*|*|comment()|processing-instruction()\">" +
                        "        <xsl:copy>" +
                        "            <xsl:apply-templates select=\"@*|node()\"/>" +
                        "        </xsl:copy>" +
                        "    </xsl:template>" +
                        "    <!-- For text nodes, normalize them to trim whitespace -->" +
                        "    <xsl:template match=\"text()\">" +
                        "        <xsl:value-of select=\"normalize-space(.)\"/>" +
                        "    </xsl:template>" +
                        "</xsl:stylesheet>";

        Source xsltSource = new StreamSource(new StringReader(xslt));
        Transformer transformer = org.fxt.freexmltoolkit.util.SecureXmlFactory.createSecureTransformerFactory().newTransformer(xsltSource);
        StringWriter writer = new StringWriter();
        transformer.transform(new StreamSource(new StringReader(xml)), new StreamResult(writer));
        return writer.toString();
    }



    String removeBom(String s);

    void removeBom(Path path);

    void updateRootDocumentation(File xsdFile, String documentationContent) throws Exception;

    void updateElementDocumentation(File xsdFile, String elementXpath, String documentation, String javadoc) throws Exception;

    void updateExampleValues(File xsdFile, String elementXpath, List<String> exampleValues) throws Exception;

    XsdDocInfo getElementDocInfo(File xsdFile, String elementXpath) throws Exception;

    /**
     * Directories of the legacy auto-detected schema cache ({@code ~/.freeXmlToolkit/cache/<MD5>/}).
     * @return list of MD5-named subdirectories within the schema cache directory
     */
    List<Path> listAutoDetectedSchemaCacheDirs();

    /**
     * Deletes the legacy auto-detected schema cache.
     * @return number of files deleted
     */
    int clearAutoDetectedSchemaCache();
}
