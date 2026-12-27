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
 */

package org.fxt.freexmltoolkit.service;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.domain.XsdDocumentationData;
import org.fxt.freexmltoolkit.domain.XsdExtendedElement;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.w3c.dom.Node;

/**
 * Service for generating SVG-based XSD documentation.
 *
 * <p>This service creates interactive SVG diagrams from XSD schema documentation data,
 * rendering the schema structure with visual representations of elements, attributes,
 * compositors (sequence, choice, all), and their relationships.</p>
 *
 * <p>Features include:</p>
 * <ul>
 *   <li>Type-specific icons and colors matching XsdDiagramView styles</li>
 *   <li>Visual indicators for cardinality (optional, mandatory, repeatable)</li>
 *   <li>Badges for XSD 1.1 features (assertions, type alternatives, open content)</li>
 *   <li>Interactive zoom and pan support via embedded JavaScript</li>
 *   <li>Gradient fills and drop shadows for professional appearance</li>
 * </ul>
 */
public class XsdDocumentationSvgService {

    private static final Logger logger = LogManager.getLogger(XsdDocumentationSvgService.class);

    ClassLoaderTemplateResolver resolver;
    TemplateEngine templateEngine;

    private File outputDirectory;
    XsdDocumentationData xsdDocumentationData;

    // Favicon configuration for output files
    private String faviconPath = null;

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
     * Resolves the appropriate {@code <link rel="icon">} MIME type for a favicon
     * based on its file extension. Returns {@code image/x-icon} for unknown
     * extensions so that classic {@code .ico} files keep working.
     *
     * @param fileName The favicon file name
     * @return The MIME type to declare in the HTML {@code type} attribute
     */
    private static String faviconMimeType(String fileName) {
        String lower = fileName.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        return "image/x-icon";
    }

    // SVG Layout Constants
    private static final int NODE_WIDTH = 200;
    private static final int NODE_HEIGHT = 80;
    private static final int HORIZONTAL_SPACING = 350;  // Increased from 250 for better spacing
    private static final int VERTICAL_SPACING = 150;    // Increased from 120 for better spacing
    private static final int START_X = 50;
    private static final int START_Y = 50;
    private static final int FONT_SIZE = 12;
    private static final int TITLE_FONT_SIZE = 14;

    // Colors matching XsdDiagramView styles
    private static final String COLOR_ROOT = "#2a284c";
    private static final String COLOR_ELEMENT = "#1373d9"; // NODE_LABEL_STYLE
    /** Inner border of repeatable elements (maxOccurs &gt; 1). */
    private static final String COLOR_REPEATABLE_INNER = "#c4dcf8";
    private static final String COLOR_ATTRIBUTE = "#12a594"; // ATTRIBUTE_LABEL_STYLE
    private static final String COLOR_SEQUENCE = "#5a6472"; // SEQUENCE_NODE_STYLE
    private static final String COLOR_CHOICE = "#f08c2e"; // CHOICE_NODE_STYLE
    private static final String COLOR_ANY = "#9ba6b3"; // ANY_NODE_STYLE
    private static final String COLOR_OPTIONAL = "#e03131";
    private static final String COLOR_MANDATORY = "#2f9e44";
    private static final String COLOR_BORDER = "#5a6472";
    private static final String COLOR_TEXT = "#1a1d21";
    private static final String COLOR_BACKGROUND = "#f5f7fa";

    // Type-specific colors from XsdDiagramView
    private static final String COLOR_STRING_TYPE = "#2f9e44";
    private static final String COLOR_NUMERIC_TYPE = "#1373d9";
    private static final String COLOR_DATE_TYPE = "#f08c2e";
    private static final String COLOR_BOOLEAN_TYPE = "#6f42c1";
    private static final String COLOR_BINARY_TYPE = "#5a6472";
    private static final String COLOR_URI_TYPE = "#1098ad";
    private static final String COLOR_QNAME_TYPE = "#d6336c";
    private static final String COLOR_LANGUAGE_TYPE = "#12a594";
    private static final String COLOR_COMPLEX_TYPE = "#4c5fd5";
    private static final String COLOR_DEFAULT_TYPE = "#1373d9";

    public XsdDocumentationSvgService() {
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

    public void setDocumentationData(XsdDocumentationData xsdDocumentationData) {
        this.xsdDocumentationData = xsdDocumentationData;
    }

    public void generateSvgPage() {
        final var context = new Context();
        context.setVariable("date", LocalDate.now());
        context.setVariable("filename", Paths.get(xsdDocumentationData.getXsdFilePath()).getFileName().toString());
        context.setVariable("version", xsdDocumentationData.getVersion());
        context.setVariable("targetNamespace", xsdDocumentationData.getTargetNamespace());

        final var svgContent = generateCompleteSvgDiagram();
        context.setVariable("svgContent", svgContent);

        // Add favicon info to context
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

        final var result = templateEngine.process("templateSvg", context);
        final var outputFileName = Paths.get(outputDirectory.getPath(), "schema-svg.html").toFile().getAbsolutePath();
        logger.debug("SVG File: {}", outputFileName);

        try {
            Files.writeString(Paths.get(outputFileName), result, StandardCharsets.UTF_8);
            logger.info("Written {} bytes in File '{}'", new File(outputFileName).length(), outputFileName);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * The overview diagram of the whole schema as a standalone SVG for print: as on the HTML
     * overview page, without its hover styles and the drop-shadow filter (an SVG 2 filter that
     * print renderers do not support).
     *
     * @return the SVG markup
     */
    String printOverviewSvg() {
        return generateCompleteSvgDiagram()
                .replaceAll("(?s)<filter id='dropShadow'.*?</filter>", "")
                .replace("filter: url(#dropShadow);", "")
                .replaceAll("[^{}]*:hover\\s*\\{[^}]*}", "");
    }

    private String generateCompleteSvgDiagram() {
        StringBuilder svgBuilder = new StringBuilder();

        // Calculate layout
        LayoutInfo layoutInfo = calculateLayout();

        // Add SVG container with zoom and pan support. Its size and view box are filled in once the
        // nodes are drawn: children are centred on their parent, so they reach above and left of the
        // start point, and an estimate drawn at 0,0 left them outside the background.
        svgBuilder.append("<svg width=\"" + VB_W + "\" height=\"" + VB_H + "\" viewBox=\""
                + VB_X + " " + VB_Y + " " + VB_W + " " + VB_H + "\" xmlns=\"http://www.w3.org/2000/svg\">");

        // Add zoom and pan functionality with enhanced styles
        svgBuilder.append("<defs>");

        // Define gradients for different element types
        svgBuilder.append("<linearGradient id='elementGrad' x1='0%' y1='0%' x2='0%' y2='100%'>");
        svgBuilder.append("<stop offset='0%' style='stop-color:#ffffff;stop-opacity:1' />");
        svgBuilder.append("<stop offset='100%' style='stop-color:#eaf2fd;stop-opacity:1' />");
        svgBuilder.append("</linearGradient>");

        svgBuilder.append("<linearGradient id='attributeGrad' x1='0%' y1='0%' x2='0%' y2='100%'>");
        svgBuilder.append("<stop offset='0%' style='stop-color:#f4fdf9;stop-opacity:1' />");
        svgBuilder.append("<stop offset='100%' style='stop-color:#e6fcf5;stop-opacity:1' />");
        svgBuilder.append("</linearGradient>");

        svgBuilder.append("<linearGradient id='sequenceGrad' x1='0%' y1='0%' x2='0%' y2='100%'>");
        svgBuilder.append("<stop offset='0%' style='stop-color:#f5f7fa;stop-opacity:1' />");
        svgBuilder.append("<stop offset='100%' style='stop-color:#f2f4f8;stop-opacity:1' />");
        svgBuilder.append("</linearGradient>");

        svgBuilder.append("<linearGradient id='choiceGrad' x1='0%' y1='0%' x2='0%' y2='100%'>");
        svgBuilder.append("<stop offset='0%' style='stop-color:#fef8f1;stop-opacity:1' />");
        svgBuilder.append("<stop offset='100%' style='stop-color:#fdf0e6;stop-opacity:1' />");
        svgBuilder.append("</linearGradient>");

        svgBuilder.append("<linearGradient id='anyGrad' x1='0%' y1='0%' x2='0%' y2='100%'>");
        svgBuilder.append("<stop offset='0%' style='stop-color:#f5f7fa;stop-opacity:1' />");
        svgBuilder.append("<stop offset='100%' style='stop-color:#dde1e7;stop-opacity:1' />");
        svgBuilder.append("</linearGradient>");

        // Define drop shadow filter
        svgBuilder.append("<filter id='dropShadow' x='-20%' y='-20%' width='140%' height='140%'>");
        svgBuilder.append("<feDropShadow dx='1' dy='1' stdDeviation='1' flood-color='rgba(0,0,0,0.2)'/>");
        svgBuilder.append("</filter>");
        
        svgBuilder.append("<style>");
        svgBuilder.append(".node { cursor: pointer; filter: url(#dropShadow); }");
        svgBuilder.append(".node:hover { opacity: 0.8; }");
        svgBuilder.append(".connection { stroke-width: 2; }");
        svgBuilder.append(".text { font-family: 'Segoe UI', Arial, sans-serif; font-size: ").append(FONT_SIZE).append("px; }");
        svgBuilder.append(".title { font-family: 'Segoe UI', Arial, sans-serif; font-size: ").append(TITLE_FONT_SIZE).append("px; font-weight: bold; }");
        svgBuilder.append(".cardinality { font-family: 'Consolas', 'Monaco', monospace; font-size: 10px; }");
        svgBuilder.append("</style>");
        svgBuilder.append("</defs>");

        // Background and title, placed around the drawn nodes below
        svgBuilder.append("<rect x=\"" + VB_X + "\" y=\"" + VB_Y + "\" width=\"" + VB_W + "\" height=\"" + VB_H
                + "\" fill=\"" + COLOR_BACKGROUND + "\" stroke=\"" + COLOR_BORDER + "\" stroke-width=\"1\"/>");
        svgBuilder.append("<text x=\"" + TITLE_X + "\" y=\"" + TITLE_Y + "\" class=\"title\" fill=\"" + COLOR_TEXT
                + "\">XSD Schema Diagram</text>");
        int contentStart = svgBuilder.length();

        // Draw all elements
        Set<String> drawnElements = new HashSet<>();
        int currentY = START_Y;

        // Draw root elements first
        for (XsdExtendedElement element : xsdDocumentationData.getExtendedXsdElementMap().values()) {
            if (element.getLevel() == 0 && !drawnElements.contains(element.getCurrentXpath())) {
                currentY = drawElement(element, svgBuilder, drawnElements, START_X, currentY, null, layoutInfo);
                currentY += VERTICAL_SPACING;
            }
        }

        // Draw remaining elements
        for (XsdExtendedElement element : xsdDocumentationData.getExtendedXsdElementMap().values()) {
            if (!drawnElements.contains(element.getCurrentXpath())) {
                currentY = drawElement(element, svgBuilder, drawnElements, START_X, currentY, null, layoutInfo);
                currentY += VERTICAL_SPACING;
            }
        }

        int[] box = viewBoxAround(svgBuilder.substring(contentStart));

        // Add zoom and pan JavaScript. It acts on the SVG it sits in (the documentation page has other
        // SVGs before it, e.g. the search icon) and reads the current view box at every interaction,
        // so the page's Reset Zoom / Fit to Screen and this script never work on different boxes.
        // CDATA: the script has "&&" and "<", which an XML reader (FOP for the PDF overview) refuses otherwise
        svgBuilder.append("<script type=\"text/javascript\"><![CDATA[");
        svgBuilder.append("(function () {");
        svgBuilder.append("var svg = (document.currentScript && document.currentScript.closest('svg')) || document.querySelector('svg');");
        svgBuilder.append("var isPanning = false;");
        svgBuilder.append("var startPoint = { x: 0, y: 0 };");
        svgBuilder.append("function readViewBox() {");
        svgBuilder.append("  var v = svg.getAttribute('viewBox').split(/[\\s,]+/).map(Number);");
        svgBuilder.append("  return { x: v[0], y: v[1], width: v[2], height: v[3] };");
        svgBuilder.append("}");
        svgBuilder.append("function writeViewBox(b) {");
        svgBuilder.append("  svg.setAttribute('viewBox', b.x + ' ' + b.y + ' ' + b.width + ' ' + b.height);");
        svgBuilder.append("}");
        svgBuilder.append("svg.addEventListener('mousedown', function (e) {");
        svgBuilder.append("  isPanning = true;");
        svgBuilder.append("  startPoint = { x: e.clientX, y: e.clientY };");
        svgBuilder.append("});");
        svgBuilder.append("svg.addEventListener('mousemove', function (e) {");
        svgBuilder.append("  if (!isPanning) { return; }");
        svgBuilder.append("  var b = readViewBox();");
        svgBuilder.append("  var rect = svg.getBoundingClientRect();");
        svgBuilder.append("  b.x -= (e.clientX - startPoint.x) * b.width / rect.width;");
        svgBuilder.append("  b.y -= (e.clientY - startPoint.y) * b.height / rect.height;");
        svgBuilder.append("  writeViewBox(b);");
        svgBuilder.append("  startPoint = { x: e.clientX, y: e.clientY };");
        svgBuilder.append("});");
        svgBuilder.append("window.addEventListener('mouseup', function () { isPanning = false; });");
        svgBuilder.append("svg.addEventListener('wheel', function (e) {");
        svgBuilder.append("  e.preventDefault();");
        svgBuilder.append("  var b = readViewBox();");
        svgBuilder.append("  var zoom = e.deltaY > 0 ? 1.1 : 1 / 1.1;");
        svgBuilder.append("  var rect = svg.getBoundingClientRect();");
        svgBuilder.append("  var x = (e.clientX - rect.left) / rect.width * b.width + b.x;");
        svgBuilder.append("  var y = (e.clientY - rect.top) / rect.height * b.height + b.y;");
        svgBuilder.append("  b.x = x - (x - b.x) * zoom;");
        svgBuilder.append("  b.y = y - (y - b.y) * zoom;");
        svgBuilder.append("  b.width *= zoom;");
        svgBuilder.append("  b.height *= zoom;");
        svgBuilder.append("  writeViewBox(b);");
        svgBuilder.append("}, { passive: false });");
        svgBuilder.append("})();");
        svgBuilder.append("]]></script>");

        svgBuilder.append("</svg>");

        return svgBuilder.toString()
                .replace(VB_X, Integer.toString(box[0])).replace(VB_Y, Integer.toString(box[1]))
                .replace(VB_W, Integer.toString(box[2])).replace(VB_H, Integer.toString(box[3]))
                .replace(TITLE_X, Integer.toString(box[0] + DIAGRAM_PADDING))
                .replace(TITLE_Y, Integer.toString(box[1] + DIAGRAM_PADDING + TITLE_FONT_SIZE));
    }

    // Placeholders for the view box, replaced once the nodes are drawn
    private static final String VB_X = "@@vbX@@";
    private static final String VB_Y = "@@vbY@@";
    private static final String VB_W = "@@vbW@@";
    private static final String VB_H = "@@vbH@@";
    private static final String TITLE_X = "@@titleX@@";
    private static final String TITLE_Y = "@@titleY@@";
    /** Space around the drawn nodes inside the background. */
    static final int DIAGRAM_PADDING = 30;
    /** Room above the nodes for the title line. */
    private static final int TITLE_SPACE = 30;
    private static final java.util.regex.Pattern NUMBER_ATTRIBUTE =
            java.util.regex.Pattern.compile("\\s(x|y|x1|y1|x2|y2|cx|cy|width|height|r)=[\"'](-?[0-9.]+)[\"']");
    private static final java.util.regex.Pattern SHAPE =
            java.util.regex.Pattern.compile("<(rect|text|line|circle)\\b[^>]*>");

    /**
     * The view box that holds every drawn shape with {@link #DIAGRAM_PADDING} around it and room for
     * the title above: x, y, width, height.
     */
    static int[] viewBoxAround(String content) {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        var shapes = SHAPE.matcher(content);
        while (shapes.find()) {
            java.util.Map<String, Double> a = new java.util.HashMap<>();
            var attrs = NUMBER_ATTRIBUTE.matcher(shapes.group());
            while (attrs.find()) {
                a.putIfAbsent(attrs.group(1), Double.parseDouble(attrs.group(2)));
            }
            double[][] points = switch (shapes.group(1)) {
                case "rect" -> new double[][]{{a.getOrDefault("x", 0.0), a.getOrDefault("y", 0.0)},
                        {a.getOrDefault("x", 0.0) + a.getOrDefault("width", 0.0),
                                a.getOrDefault("y", 0.0) + a.getOrDefault("height", 0.0)}};
                case "line" -> new double[][]{{a.getOrDefault("x1", 0.0), a.getOrDefault("y1", 0.0)},
                        {a.getOrDefault("x2", 0.0), a.getOrDefault("y2", 0.0)}};
                case "circle" -> new double[][]{{a.getOrDefault("cx", 0.0) - a.getOrDefault("r", 0.0),
                        a.getOrDefault("cy", 0.0) - a.getOrDefault("r", 0.0)},
                        {a.getOrDefault("cx", 0.0) + a.getOrDefault("r", 0.0),
                                a.getOrDefault("cy", 0.0) + a.getOrDefault("r", 0.0)}};
                default -> a.containsKey("x") && a.containsKey("y")
                        ? new double[][]{{a.get("x"), a.get("y") - FONT_SIZE}, {a.get("x"), a.get("y") + 4}}
                        : new double[0][];
            };
            for (double[] p : points) {
                minX = Math.min(minX, p[0]);
                minY = Math.min(minY, p[1]);
                maxX = Math.max(maxX, p[0]);
                maxY = Math.max(maxY, p[1]);
            }
        }
        if (minX == Double.MAX_VALUE) {
            return new int[]{0, 0, 400, 200};
        }
        int x = (int) Math.floor(minX) - DIAGRAM_PADDING;
        int y = (int) Math.floor(minY) - DIAGRAM_PADDING - TITLE_SPACE;
        int w = (int) Math.ceil(maxX - minX) + 2 * DIAGRAM_PADDING;
        int h = (int) Math.ceil(maxY - minY) + 2 * DIAGRAM_PADDING + TITLE_SPACE;
        return new int[]{x, y, w, h};
    }

    private static class LayoutInfo {
        int totalWidth = 2000;
        int totalHeight = 2000;
        Map<String, Position> elementPositions = new HashMap<>();
    }

    private static class Position {
        int x, y;

        Position(int x, int y) {
            this.x = x;
            this.y = y;
        }
    }

    private LayoutInfo calculateLayout() {
        LayoutInfo layoutInfo = new LayoutInfo();
        Map<String, Integer> elementDepths = new HashMap<>();
        Map<String, Integer> elementWidths = new HashMap<>();

        // Calculate depths and widths for all elements
        for (XsdExtendedElement element : xsdDocumentationData.getExtendedXsdElementMap().values()) {
            calculateElementMetrics(element, elementDepths, elementWidths, new HashSet<>());
        }

        // Find maximum depth and width
        int maxDepth = elementDepths.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        int maxWidth = elementWidths.values().stream().mapToInt(Integer::intValue).max().orElse(0);

        layoutInfo.totalWidth = Math.max(2000, (maxDepth + 1) * HORIZONTAL_SPACING + 100);
        layoutInfo.totalHeight = Math.max(2000, maxWidth * VERTICAL_SPACING + 200);

        return layoutInfo;
    }

    private void calculateElementMetrics(XsdExtendedElement element, Map<String, Integer> depths, Map<String, Integer> widths, Set<String> visited) {
        if (visited.contains(element.getCurrentXpath())) {
            return;
        }
        visited.add(element.getCurrentXpath());

        int currentDepth = element.getLevel();
        depths.put(element.getCurrentXpath(), currentDepth);
        
        List<String> children = element.getChildren();
        if (children.isEmpty()) {
            widths.put(element.getCurrentXpath(), 1);
        } else {
            int totalWidth = 0;
            for (String childXPath : children) {
                XsdExtendedElement child = xsdDocumentationData.getExtendedXsdElementMap().get(childXPath);
                if (child != null) {
                    calculateElementMetrics(child, depths, widths, visited);
                    totalWidth += widths.getOrDefault(childXPath, 1);
                }
            }
            widths.put(element.getCurrentXpath(), Math.max(1, totalWidth));
        }

        visited.remove(element.getCurrentXpath());
    }

    private int drawElement(XsdExtendedElement element, StringBuilder svgBuilder, Set<String> drawnElements, int x, int y, XsdExtendedElement parent, LayoutInfo layoutInfo) {
        if (drawnElements.contains(element.getCurrentXpath())) {
            return y;
        }

        drawnElements.add(element.getCurrentXpath());
        layoutInfo.elementPositions.put(element.getCurrentXpath(), new Position(x, y));

        // Determine element visual properties based on type and cardinality
        ElementVisualInfo visualInfo = getElementVisualInfo(element);

        // Draw element box with appropriate styling
        svgBuilder.append(String.format(
                "<rect x=\"%d\" y=\"%d\" width=\"%d\" height=\"%d\" rx=\"4\" ry=\"4\" fill=\"%s\" stroke=\"%s\" stroke-width=\"%s\" stroke-dasharray=\"%s\" class=\"node\"/>",
                x - NODE_WIDTH / 2, y - NODE_HEIGHT / 2, NODE_WIDTH, NODE_HEIGHT,
                visualInfo.fillColor, visualInfo.borderColor, visualInfo.borderWidth, visualInfo.dashArray
        ));
        if (visualInfo.innerBorderColor != null) {
            // Repeatable: a second border inside the first (a stroke takes one colour only)
            svgBuilder.append(String.format(
                    "<rect x=\"%d\" y=\"%d\" width=\"%d\" height=\"%d\" rx=\"3\" ry=\"3\" fill=\"none\" stroke=\"%s\" stroke-width=\"1\" stroke-dasharray=\"%s\"/>",
                    x - NODE_WIDTH / 2 + 3, y - NODE_HEIGHT / 2 + 3, NODE_WIDTH - 6, NODE_HEIGHT - 6,
                    visualInfo.innerBorderColor, visualInfo.dashArray
            ));
        }

        // Draw element name (centered, without icon)
        String elementName = element.getElementName();
        if (elementName.startsWith("@")) {
            elementName = elementName.substring(1); // Remove @ for attributes
        }

        // Check if this is a container element (SEQUENCE, CHOICE, ALL)
        boolean isContainer = elementName.equals("SEQUENCE") || elementName.startsWith("SEQUENCE_") ||
                elementName.equals("CHOICE") || elementName.startsWith("CHOICE_") ||
                elementName.equals("ALL") || elementName.startsWith("ALL_");

        if (isContainer) {
            // For container elements, show only the base name (e.g., "CHOICE" instead of "CHOICE_123")
            String baseName = elementName.contains("_") ? elementName.substring(0, elementName.indexOf("_")) : elementName;

            // Draw the container name
            svgBuilder.append(String.format(
                    "<text x=\"%d\" y=\"%d\" class=\"title\" fill=\"%s\" text-anchor=\"middle\">%s</text>",
                    x, y - 5, visualInfo.textColor, escapeXml(baseName)
            ));

            // For ANY elements, add wildcard details (namespace) below the name
            if (baseName.equals("ANY") && element.getWildcards() != null && !element.getWildcards().isEmpty()) {
                var wildcard = element.getWildcards().get(0);
                String namespaceDisplay = wildcard.getNamespace();
                if (namespaceDisplay != null && !namespaceDisplay.isEmpty()) {
                    // Shorten common namespace patterns for display
                    String shortNamespace = switch (namespaceDisplay) {
                        case "##any" -> "any ns";
                        case "##other" -> "other ns";
                        case "##local" -> "no ns";
                        case "##targetNamespace" -> "target ns";
                        default ->
                                namespaceDisplay.length() > 20 ? namespaceDisplay.substring(0, 17) + "..." : namespaceDisplay;
                    };

                    svgBuilder.append(String.format(
                            "<text x=\"%d\" y=\"%d\" class=\"text\" fill=\"%s\" text-anchor=\"middle\" font-size=\"9\">%s</text>",
                            x, y + 5, "#5a6472", escapeXml(shortNamespace)
                    ));
                }
            }

            // Draw icon centered below the text
            drawIcon(svgBuilder, x - 8, y + 8, visualInfo.iconPath, visualInfo.iconColor);
        } else {
            // Regular element - draw name at top
            svgBuilder.append(String.format(
                    "<text x=\"%d\" y=\"%d\" class=\"title\" fill=\"%s\" text-anchor=\"middle\">%s</text>",
                    x, y - 15, visualInfo.textColor, escapeXml(elementName)
            ));

            // Draw data type with icon before it
            String dataType = element.getElementType();

            // Check for List or Union types and display accordingly
            String displayType = dataType;
            String typeIconPath = visualInfo.iconPath;
            String typeIconColor = visualInfo.iconColor;

            if (element.isListType()) {
                // List type: show "List of [itemType]"
                displayType = "List of " + element.getListItemType();
                typeIconPath = "M3,4H7V8H3V4M9,5V7H21V5H9M3,10H7V14H3V10M9,11V13H21V11H9M3,16H7V20H3V16M9,17V19H21V17H9"; // list icon
                typeIconColor = "#4c5fd5"; // Indigo
            } else if (element.isUnionType()) {
                // Union type: show "type1 | type2 | ..."
                displayType = String.join(" | ", element.getUnionMemberTypes());
                typeIconPath = "M5,3V19H11V21H3V1H11V3H5M13,3H21V5H13V3M13,19H21V21H13V19M13,11H21V13H13V11Z"; // union icon
                typeIconColor = "#d6336c"; // Pink
            }

            if (displayType != null && !displayType.isEmpty() && !"(container)".equals(displayType)) {
                // Calculate text width to center icon + text combination
                int textWidth = displayType.length() * 7; // Approximate character width
                int iconWidth = 16;
                int totalWidth = iconWidth + 5 + textWidth; // icon + spacing + text
                int startX = x - totalWidth / 2;

                // Draw icon before the data type
                drawIcon(svgBuilder, startX, y + 5 - 6, typeIconPath, typeIconColor);

                // Draw data type text next to the icon
                svgBuilder.append(String.format(
                        "<text x=\"%d\" y=\"%d\" class=\"text\" fill=\"%s\" text-anchor=\"start\">%s</text>",
                        startX + iconWidth + 5, y + 5, COLOR_TEXT, escapeXml(displayType)
                ));
            }

            // Draw List/Union badge in top right corner
            if (element.isListType()) {
                int badgeX = x + NODE_WIDTH / 2 - 28;
                int badgeY = y - NODE_HEIGHT / 2 + 8;

                // List badge background
                svgBuilder.append(String.format(
                        "<rect x=\"%d\" y=\"%d\" width=\"20\" height=\"14\" rx=\"3\" ry=\"3\" fill=\"#eceefc\" stroke=\"#4c5fd5\" stroke-width=\"1\"/>",
                        badgeX, badgeY
                ));
                // List badge text "[]"
                svgBuilder.append(String.format(
                        "<text x=\"%d\" y=\"%d\" class=\"text\" fill=\"#4c5fd5\" text-anchor=\"middle\" font-size=\"10\" font-weight=\"bold\">[]</text>",
                        badgeX + 10, badgeY + 10
                ));
            } else if (element.isUnionType()) {
                int badgeX = x + NODE_WIDTH / 2 - 28;
                int badgeY = y - NODE_HEIGHT / 2 + 8;

                // Union badge background
                svgBuilder.append(String.format(
                        "<rect x=\"%d\" y=\"%d\" width=\"20\" height=\"14\" rx=\"3\" ry=\"3\" fill=\"#fff0f6\" stroke=\"#d6336c\" stroke-width=\"1\"/>",
                        badgeX, badgeY
                ));
                // Union badge text "|"
                svgBuilder.append(String.format(
                        "<text x=\"%d\" y=\"%d\" class=\"text\" fill=\"#d6336c\" text-anchor=\"middle\" font-size=\"10\" font-weight=\"bold\">∪</text>",
                        badgeX + 10, badgeY + 10
                ));
            }
        }

        // Draw cardinality with proper styling
        String cardinality = getCardinality(element);
        if (!cardinality.isEmpty()) {
            // Draw cardinality background
            int cardWidth = cardinality.length() * 7 + 8;
            int cardY = isContainer ? y + 20 : y + 12; // Position lower for container elements

            svgBuilder.append(String.format(
                    "<rect x=\"%d\" y=\"%d\" width=\"%d\" height=\"16\" rx=\"3\" ry=\"3\" fill=\"#f5f7fa\" stroke=\"#dde1e7\" stroke-width=\"1\"/>",
                    x - cardWidth / 2, cardY, cardWidth
            ));
            svgBuilder.append(String.format(
                    "<text x=\"%d\" y=\"%d\" class=\"cardinality\" fill=\"%s\" text-anchor=\"middle\">%s</text>",
                    x, cardY + 11, "#5a6472", cardinality
            ));

            // Draw explicitTimezone badge next to cardinality (if applicable)
            if (element.getRestrictionInfo() != null &&
                    element.getRestrictionInfo().facets() != null &&
                    element.getRestrictionInfo().facets().containsKey("explicitTimezone")) {

                var tzValues = element.getRestrictionInfo().facets().get("explicitTimezone");
                if (tzValues != null && !tzValues.isEmpty()) {
                    String tzValue = tzValues.get(0);
                    String badgeText;
                    String badgeColor;
                    String backgroundColor;

                    switch (tzValue.toLowerCase()) {
                        case "required" -> {
                            badgeText = "TZ✓";
                            badgeColor = "#2f9e44"; // Green
                            backgroundColor = "#eaf6ee";
                        }
                        case "prohibited" -> {
                            badgeText = "TZ✗";
                            badgeColor = "#e03131"; // Red
                            backgroundColor = "#fdecec";
                        }
                        case "optional" -> {
                            badgeText = "TZ?";
                            badgeColor = "#5a6472"; // Gray
                            backgroundColor = "#f2f4f8";
                        }
                        default -> {
                            badgeText = "TZ";
                            badgeColor = "#5a6472";
                            backgroundColor = "#f2f4f8";
                        }
                    }

                    int tzBadgeX = x + cardWidth / 2 + 4;
                    int tzBadgeY = cardY;

                    // Timezone badge background
                    svgBuilder.append(String.format(
                            "<rect x=\"%d\" y=\"%d\" width=\"26\" height=\"16\" rx=\"3\" ry=\"3\" fill=\"%s\" stroke=\"%s\" stroke-width=\"1\"/>",
                            tzBadgeX, tzBadgeY, backgroundColor, badgeColor
                    ));
                    // Timezone badge text
                    svgBuilder.append(String.format(
                            "<text x=\"%d\" y=\"%d\" class=\"text\" fill=\"%s\" text-anchor=\"middle\" font-size=\"9\" font-weight=\"bold\">%s</text>",
                            tzBadgeX + 13, tzBadgeY + 11, badgeColor, badgeText
                    ));
                }
            }
        }

        // Draw mandatory/optional indicator
        if (element.isMandatory()) {
            svgBuilder.append(String.format(
                    "<circle cx=\"%d\" cy=\"%d\" r=\"4\" fill=\"%s\"/>",
                    x + NODE_WIDTH / 2 - 10, y - NODE_HEIGHT / 2 + 10, COLOR_MANDATORY
            ));
        } else {
            svgBuilder.append(String.format(
                    "<circle cx=\"%d\" cy=\"%d\" r=\"4\" fill=\"%s\" stroke=\"%s\" stroke-width=\"1\"/>",
                    x + NODE_WIDTH / 2 - 10, y - NODE_HEIGHT / 2 + 10, COLOR_OPTIONAL, COLOR_BORDER
            ));
        }

        // Draw Assertions badge (left side, top corner)
        if (element.getAssertions() != null && !element.getAssertions().isEmpty()) {
            int badgeX = x - NODE_WIDTH / 2 + 8;
            int badgeY = y - NODE_HEIGHT / 2 + 8;

            // Assertion badge background (amber/orange)
            svgBuilder.append(String.format(
                    "<rect x=\"%d\" y=\"%d\" width=\"18\" height=\"14\" rx=\"3\" ry=\"3\" fill=\"#fff4d6\" stroke=\"#f08c00\" stroke-width=\"1.5\"/>",
                    badgeX, badgeY
            ));
            // Assertion badge text "!"
            svgBuilder.append(String.format(
                    "<text x=\"%d\" y=\"%d\" class=\"text\" fill=\"#f08c00\" text-anchor=\"middle\" font-size=\"12\" font-weight=\"bold\">!</text>",
                    badgeX + 9, badgeY + 11
            ));
        }

        // Draw ProcessContents badge for Wildcards (left side, top corner, right of assertion badge if present)
        if (element.getWildcards() != null && !element.getWildcards().isEmpty()) {
            var wildcard = element.getWildcards().get(0);
            if (wildcard.getProcessContents() != null) {
                // Position right of assertion badge if it exists
                boolean hasAssertion = element.getAssertions() != null && !element.getAssertions().isEmpty();
                int badgeX = hasAssertion ? x - NODE_WIDTH / 2 + 28 : x - NODE_WIDTH / 2 + 8;
                int badgeY = y - NODE_HEIGHT / 2 + 8;

                String badgeText;
                String badgeColor;
                String backgroundColor;

                switch (wildcard.getProcessContents()) {
                    case STRICT -> {
                        badgeText = "S";
                        badgeColor = "#2f9e44"; // Green
                        backgroundColor = "#eaf6ee";
                    }
                    case LAX -> {
                        badgeText = "L";
                        badgeColor = "#f08c00"; // Orange
                        backgroundColor = "#fff4d6";
                    }
                    case SKIP -> {
                        badgeText = "×";
                        badgeColor = "#e03131"; // Red
                        backgroundColor = "#fdecec";
                    }
                    default -> {
                        badgeText = "?";
                        badgeColor = "#5a6472"; // Gray
                        backgroundColor = "#f2f4f8";
                    }
                }

                // ProcessContents badge background
                svgBuilder.append(String.format(
                        "<rect x=\"%d\" y=\"%d\" width=\"16\" height=\"14\" rx=\"3\" ry=\"3\" fill=\"%s\" stroke=\"%s\" stroke-width=\"1.5\"/>",
                        badgeX, badgeY, backgroundColor, badgeColor
                ));
                // ProcessContents badge text
                svgBuilder.append(String.format(
                        "<text x=\"%d\" y=\"%d\" class=\"text\" fill=\"%s\" text-anchor=\"middle\" font-size=\"10\" font-weight=\"bold\">%s</text>",
                        badgeX + 8, badgeY + 10, badgeColor, badgeText
                ));
            }
        }

        // Draw Identity Constraints badges (bottom left corner)
        if (element.getIdentityConstraints() != null && !element.getIdentityConstraints().isEmpty()) {
            int badgeStartX = x - NODE_WIDTH / 2 + 8;
            int badgeY = y + NODE_HEIGHT / 2 - 20;

            // Display multiple badges if element has multiple constraints (e.g., key + unique)
            int offsetX = 0;
            for (var constraint : element.getIdentityConstraints()) {
                String badgeText = "";
                String badgeColor = "";
                String backgroundColor = "";

                // Determine badge text and colors based on constraint type
                switch (constraint.getType()) {
                    case KEY -> {
                        badgeText = "K";
                        badgeColor = "#1373d9"; // Blue
                        backgroundColor = "#e8f1fc";
                    }
                    case KEYREF -> {
                        badgeText = "R";
                        badgeColor = "#6f42c1"; // Purple
                        backgroundColor = "#f3f0ff";
                    }
                    case UNIQUE -> {
                        badgeText = "U";
                        badgeColor = "#2f9e44"; // Green
                        backgroundColor = "#eaf6ee";
                    }
                    default -> throw new IllegalStateException("Unexpected value: " + constraint.getType());
                }

                int currentBadgeX = badgeStartX + offsetX;

                // Identity constraint badge background
                svgBuilder.append(String.format(
                        "<rect x=\"%d\" y=\"%d\" width=\"16\" height=\"14\" rx=\"3\" ry=\"3\" fill=\"%s\" stroke=\"%s\" stroke-width=\"1.5\"/>",
                        currentBadgeX, badgeY, backgroundColor, badgeColor
                ));
                // Identity constraint badge text
                svgBuilder.append(String.format(
                        "<text x=\"%d\" y=\"%d\" class=\"text\" fill=\"%s\" text-anchor=\"middle\" font-size=\"10\" font-weight=\"bold\">%s</text>",
                        currentBadgeX + 8, badgeY + 10, badgeColor, badgeText
                ));

                offsetX += 20; // Space between badges
            }
        }

        // Draw Type Alternatives badge (bottom right corner)
        if (element.getTypeAlternatives() != null && !element.getTypeAlternatives().isEmpty()) {
            int badgeX = x + NODE_WIDTH / 2 - 34;
            int badgeY = y + NODE_HEIGHT / 2 - 20;

            // Type alternative badge background (violet)
            svgBuilder.append(String.format(
                    "<rect x=\"%d\" y=\"%d\" width=\"26\" height=\"14\" rx=\"3\" ry=\"3\" fill=\"#f3f0ff\" stroke=\"#6f42c1\" stroke-width=\"1.5\"/>",
                    badgeX, badgeY
            ));
            // Type alternative badge text "ALT"
            svgBuilder.append(String.format(
                    "<text x=\"%d\" y=\"%d\" class=\"text\" fill=\"#6f42c1\" text-anchor=\"middle\" font-size=\"9\" font-weight=\"bold\">ALT</text>",
                    badgeX + 13, badgeY + 10
            ));
        }

        // Draw Open Content badge (bottom right, left of ALT badge if present)
        if (element.getOpenContent() != null) {
            // Position left of ALT badge if it exists, otherwise at right bottom
            boolean hasAltBadge = element.getTypeAlternatives() != null && !element.getTypeAlternatives().isEmpty();
            int badgeX = hasAltBadge ? x + NODE_WIDTH / 2 - 62 : x + NODE_WIDTH / 2 - 30;
            int badgeY = y + NODE_HEIGHT / 2 - 20;

            // Open content badge background (violet)
            svgBuilder.append(String.format(
                    "<rect x=\"%d\" y=\"%d\" width=\"24\" height=\"14\" rx=\"3\" ry=\"3\" fill=\"#f3f0ff\" stroke=\"#6f42c1\" stroke-width=\"1.5\"/>",
                    badgeX, badgeY
            ));
            // Open content badge text "OC"
            svgBuilder.append(String.format(
                    "<text x=\"%d\" y=\"%d\" class=\"text\" fill=\"#6f42c1\" text-anchor=\"middle\" font-size=\"9\" font-weight=\"bold\">OC</text>",
                    badgeX + 12, badgeY + 10
            ));
        }

        // Draw connection to parent with styling based on parent structural type (Sequence/Choice)
        if (parent != null) {
            Position parentPos = layoutInfo.elementPositions.get(parent.getCurrentXpath());
            if (parentPos != null) {
                String connectorColor = COLOR_BORDER;
                String connectorDash = "";
                String parentName = parent.getElementName();
                if ("SEQUENCE".equals(parentName) || parentName.startsWith("SEQUENCE_")) {
                    connectorColor = COLOR_SEQUENCE;
                } else if ("CHOICE".equals(parentName) || parentName.startsWith("CHOICE_")) {
                    connectorColor = COLOR_CHOICE;
                    connectorDash = " stroke-dasharray=\"5,5\"";
                } else if ("ALL".equals(parentName) || parentName.startsWith("ALL_")) {
                    connectorColor = COLOR_SEQUENCE; // Same color as sequence but could be different
                    connectorDash = " stroke-dasharray=\"3,3\""; // Different dash pattern for ALL
                }

                // Draw L-shaped connector: right side of parent → left side of child
                int startX = parentPos.x + NODE_WIDTH / 2;  // Right edge of parent
                int startY = parentPos.y;                   // Vertical center of parent
                int endX = x - NODE_WIDTH / 2;              // Left edge of child
                int endY = y;                               // Vertical center of child

                // Create L-shaped path: horizontal line, then vertical line, then horizontal to child
                int midX = startX + (endX - startX) / 2;    // Midpoint for the corner

                svgBuilder.append(String.format(
                        "<path d=\"M %d %d L %d %d L %d %d L %d %d\" stroke=\"%s\" stroke-width=\"2\" fill=\"none\" class=\"connection\"%s/>",
                        startX, startY,      // Start at right of parent
                        midX, startY,        // Horizontal line to midpoint
                        midX, endY,          // Vertical line to child level
                        endX, endY,          // Horizontal line to left of child
                        connectorColor, connectorDash
                )).append('\n');
            }
        }

        // Draw children
        List<String> children = element.getChildren();
        if (!children.isEmpty()) {
            int childX = x + HORIZONTAL_SPACING;
            int childStartY = y - (children.size() - 1) * VERTICAL_SPACING / 2;
            
            for (int i = 0; i < children.size(); i++) {
                XsdExtendedElement child = xsdDocumentationData.getExtendedXsdElementMap().get(children.get(i));
                if (child != null) {
                    int childY = childStartY + i * VERTICAL_SPACING;
                    drawElement(child, svgBuilder, drawnElements, childX, childY, element, layoutInfo);
                }
            }
        }

        // If repeatable, render an inner secondary border (double border effect like REPEATABLE_NODE_LABEL_STYLE)
        boolean isAttribute = element.getElementName().startsWith("@");
        boolean isOptional = isElementOptional(element);
        boolean isRepeatable = isElementRepeatable(element);
        if (!isAttribute && isRepeatable) {
            int inset = 2;
            String secondaryColor = "#c4dcf8"; // light blue (brand)
            svgBuilder.append(String.format(
                    "<rect x=\"%d\" y=\"%d\" width=\"%d\" height=\"%d\" rx=\"4\" ry=\"4\" fill=\"none\" stroke=\"%s\" stroke-width=\"1\"/>",
                    x - NODE_WIDTH / 2 + inset, y - NODE_HEIGHT / 2 + inset, NODE_WIDTH - inset * 2, NODE_HEIGHT - inset * 2, secondaryColor
            ));
        }

        // If optional, apply a dashed outline overlay (to mimic dashed border style)
        if (!isAttribute && isOptional) {
            svgBuilder.append(String.format(
                    "<rect x=\"%d\" y=\"%d\" width=\"%d\" height=\"%d\" rx=\"4\" ry=\"4\" fill=\"none\" stroke=\"%s\" stroke-width=\"2\" stroke-dasharray=\"5,2\"/>",
                    x - NODE_WIDTH / 2, y - NODE_HEIGHT / 2, NODE_WIDTH, NODE_HEIGHT, COLOR_ELEMENT
            ));
        }

        return y + NODE_HEIGHT + VERTICAL_SPACING;
    }

    /**
     * Visual information container for SVG elements
     */
    private static class ElementVisualInfo {
        String fillColor;
        String borderColor;
        String borderWidth;
        String dashArray;
        String textColor;
        String iconPath;
        String iconColor;
        /** Colour of a second, inner border (repeatable elements), {@code null} for none. */
        String innerBorderColor;

        ElementVisualInfo(String fillColor, String borderColor, String borderWidth, String dashArray,
                          String textColor, String iconPath, String iconColor) {
            this.fillColor = fillColor;
            this.borderColor = borderColor;
            this.borderWidth = borderWidth;
            this.dashArray = dashArray;
            this.textColor = textColor;
            this.iconPath = iconPath;
            this.iconColor = iconColor;
        }
    }

    /**
     * Get comprehensive visual information for an element matching XsdDiagramView styles
     */
    private ElementVisualInfo getElementVisualInfo(XsdExtendedElement element) {
        boolean isAttribute = element.getElementName().startsWith("@");
        boolean isOptional = isElementOptional(element);
        boolean isRepeatable = isElementRepeatable(element);

        String fillColor;
        String borderColor;
        String borderWidth;
        String dashArray = "none";
        String textColor;
        String iconPath;
        String iconColor;
        String innerBorderColor = null;

        // Determine element type and get appropriate icon/color
        IconInfo iconInfo = getTypeSpecificIconInfo(element.getElementType());
        iconPath = iconInfo.path;
        iconColor = iconInfo.color;
        
        if (element.getLevel() == 0) {
            // Root element
            fillColor = "url(#elementGrad)";
            borderColor = COLOR_ROOT;
            borderWidth = "2";
            textColor = "#1068c4";
        } else if (isAttribute) {
            // Attribute styling
            fillColor = "url(#attributeGrad)";
            borderColor = COLOR_ATTRIBUTE;
            borderWidth = isOptional ? "1" : "1.5";
            textColor = "#0b7a6e";
            dashArray = isOptional ? "5,2" : "none";
            iconPath = "M8,12H16V14H8V12M10,20H6V4H13V9H18V12.1L20,10.1V8L14,2H6A2,2 0 0,0 4,4V20A2,2 0 0,0 6,22H10V20Z"; // @ symbol path
            iconColor = COLOR_ATTRIBUTE;
        } else if (element.getElementName().equals("SEQUENCE") || element.getElementName().startsWith("SEQUENCE_")) {
            // Sequence styling matching XsdDiagramView (bi-list-ol icon)
            fillColor = "url(#sequenceGrad)";
            borderColor = COLOR_SEQUENCE;
            borderWidth = "2";
            textColor = "#5a6472";
            iconPath = "M2,17H4V19H2V17M2,13H4V15H2V13M2,9H4V11H2V9M2,5H4V7H2V5M7,5H22V7H7V5M7,9H22V11H7V9M7,13H22V15H7V13M7,17H22V19H7V17Z"; // bi-list-ol path
            iconColor = COLOR_SEQUENCE;
        } else if (element.getElementName().equals("CHOICE") || element.getElementName().startsWith("CHOICE_")) {
            // Choice styling matching XsdDiagramView (bi-option icon)
            fillColor = "url(#choiceGrad)";
            borderColor = COLOR_CHOICE;
            borderWidth = "2";
            textColor = "#ac560d";
            dashArray = "5,5";
            iconPath = "M8,10V12H16V10H8M8,14V16H16V14H8M18,8C19.11,8 20,8.9 20,10V14C20,15.11 19.11,16 18,16H16V14H18V10H16V8H18M6,8V10H4V14H6V16H4C2.89,16 2,15.11 2,14V10C2,8.9 2.89,8 4,8H6Z"; // bi-option path
            iconColor = COLOR_CHOICE;
        } else if (element.getElementName().equals("ALL") || element.getElementName().startsWith("ALL_")) {
            // All styling similar to sequence but with different icon
            fillColor = "url(#sequenceGrad)";
            borderColor = COLOR_SEQUENCE;
            borderWidth = "2";
            textColor = "#5a6472";
            iconPath = "M3,5H9V11H3V5M5,7V9H7V7H5M11,7H21V9H11V7M11,15H21V17H11V15M5,20L1.5,16.5L2.91,15.09L5,17.17L9.59,12.59L11,14L5,20Z"; // checklist icon
            iconColor = COLOR_SEQUENCE;
        } else if (element.getElementName().equals("ANY") || element.getElementName().contains("any")) {
            // ANY element styling matching XsdDiagramView (bi-asterisk icon)
            fillColor = "url(#anyGrad)";
            borderColor = COLOR_ANY;
            borderWidth = "1.5";
            textColor = "#5a6472";
            dashArray = "3,3"; // dotted style
            iconPath = "M12,2L13.09,8.26L22,9L13.09,9.74L12,16L10.91,9.74L2,9L10.91,8.26L12,2M12,6.5L11.3,9.5H12.7L12,6.5M8.5,11.5L11.5,12.5L8.5,13.5L11.5,12.5L8.5,11.5M15.5,11.5L12.5,12.5L15.5,13.5L12.5,12.5L15.5,11.5Z"; // bi-asterisk path
            iconColor = COLOR_ANY;
        } else {
            // Regular element styling
            fillColor = "url(#elementGrad)";
            borderColor = COLOR_ELEMENT;
            borderWidth = "2";
            textColor = "#1068c4";

            // Apply cardinality-based styling
            if (isOptional && isRepeatable) {
                dashArray = "5,2";
                innerBorderColor = COLOR_REPEATABLE_INNER;
                borderWidth = "2";
            } else if (isOptional) {
                dashArray = "5,2";
            } else if (isRepeatable) {
                innerBorderColor = COLOR_REPEATABLE_INNER;
                borderWidth = "2";
            }
        }

        // Check for Open Content - override dashArray to show extensibility
        if (element.getOpenContent() != null) {
            dashArray = "5,5";
            borderColor = "#6f42c1"; // Violet for open content
            borderWidth = "2";
        }

        ElementVisualInfo info = new ElementVisualInfo(fillColor, borderColor, borderWidth, dashArray, textColor,
                iconPath, iconColor);
        info.innerBorderColor = innerBorderColor;
        return info;
    }

    /**
     * Icon information container
     */
    private static class IconInfo {
        String path;
        String color;

        IconInfo(String path, String color) {
            this.path = path;
            this.color = color;
        }
    }

    /**
     * Get type-specific icon info matching XsdDiagramView logic
     */
    private IconInfo getTypeSpecificIconInfo(String type) {
        if (type == null || type.isEmpty()) {
            return new IconInfo("M12,2A10,10 0 0,0 2,12A10,10 0 0,0 12,22A10,10 0 0,0 22,12A10,10 0 0,0 12,2M11,16.5L6.5,12L7.91,10.59L11,13.67L16.59,8.09L18,9.5L11,16.5Z", COLOR_DEFAULT_TYPE);
        }

        String cleanType = type.contains(":") ? type.substring(type.indexOf(":") + 1) : type;

        return switch (cleanType.toLowerCase()) {
            // String types
            case "string", "normalizedstring", "token", "nmtoken", "name", "ncname", "id", "idref", "idrefs",
                 "entity", "entities" ->
                    new IconInfo("M8,15H16V16.5H8V15M8,10.5H16V12H8V10.5M10,6H14V7.5H10V6M4,3A1,1 0 0,0 3,4V20A1,1 0 0,0 4,21H20A1,1 0 0,0 21,20V4A1,1 0 0,0 20,3H4M5,5H19V19H5V5Z", COLOR_STRING_TYPE);

            // Numeric types  
            case "int", "integer", "long", "short", "byte", "positiveinteger", "negativeinteger",
                 "nonpositiveinteger", "nonnegativeinteger", "unsignedlong", "unsignedint",
                 "unsignedshort", "unsignedbyte" ->
                    new IconInfo("M19,13H13V19H11V13H5V11H11V5H13V11H19V13Z", COLOR_NUMERIC_TYPE);

            // Decimal/Float types
            case "decimal", "float", "double" ->
                    new IconInfo("M7,2H17A2,2 0 0,1 19,4V20A2,2 0 0,1 17,22H7A2,2 0 0,1 5,20V4A2,2 0 0,1 7,2M7,4V8H17V4H7M7,10V14H17V10H7M7,16V20H17V16H7Z", COLOR_NUMERIC_TYPE);

            // Date/Time types
            case "date", "datetime", "time", "gyear", "gmonth", "gday", "gyearmonth", "gmonthday", "duration" ->
                    new IconInfo("M19,3H18V1H16V3H8V1H6V3H5A2,2 0 0,0 3,5V19A2,2 0 0,0 5,21H19A2,2 0 0,0 21,19V5A2,2 0 0,0 19,3M19,19H5V8H19V19M5,6V5H19V6H5Z", COLOR_DATE_TYPE);

            // Boolean type
            case "boolean" ->
                    new IconInfo("M10,17L5,12L6.41,10.59L10,14.17L17.59,6.58L19,8M19,3H5A2,2 0 0,0 3,5V19A2,2 0 0,0 5,21H19A2,2 0 0,0 21,19V5A2,2 0 0,0 19,3Z", COLOR_BOOLEAN_TYPE);

            // Binary types
            case "base64binary", "hexbinary" ->
                    new IconInfo("M14,2H6A2,2 0 0,0 4,4V20A2,2 0 0,0 6,22H18A2,2 0 0,0 20,20V8L14,2M18,20H6V4H13V9H18V20Z", COLOR_BINARY_TYPE);

            // URI type
            case "anyuri" ->
                    new IconInfo("M10.59,13.41C11,13.8 11,14.4 10.59,14.81C10.2,15.2 9.6,15.2 9.19,14.81L7.77,13.39L7.77,13.39L6.36,12L7.77,10.61L9.19,9.19C9.6,8.8 10.2,8.8 10.59,9.19C11,9.6 11,10.2 10.59,10.61L9.88,11.32L14.68,11.32L13.97,10.61C13.56,10.2 13.56,9.6 13.97,9.19C14.38,8.8 14.98,8.8 15.39,9.19L16.8,10.61L18.22,12L16.8,13.39L15.39,14.81C14.98,15.2 14.38,15.2 13.97,14.81C13.56,14.4 13.56,13.8 13.97,13.39L14.68,12.68L9.88,12.68L10.59,13.41Z", COLOR_URI_TYPE);

            // QName type
            case "qname" ->
                    new IconInfo("M5.5,7A1.5,1.5 0 0,1 4,5.5A1.5,1.5 0 0,1 5.5,4A1.5,1.5 0 0,1 7,5.5A1.5,1.5 0 0,1 5.5,7M21.41,11.58L12.41,2.58C12.05,2.22 11.55,2 11,2H4C2.9,2 2,2.9 2,4V11C2,11.55 2.22,12.05 2.59,12.41L11.58,21.41C11.95,21.78 12.45,22 13,22C13.55,22 14.05,21.78 14.41,21.41L21.41,14.41C21.78,14.05 22,13.55 22,13C22,12.45 21.78,11.95 21.41,11.58Z", COLOR_QNAME_TYPE);

            // Language type
            case "language" ->
                    new IconInfo("M17.9,17.39C17.64,16.59 16.89,16 16,16H15V13A1,1 0 0,0 14,12H8V10H10A1,1 0 0,0 11,9V7H13A2,2 0 0,0 15,5V4.59C17.93,5.77 20,8.64 20,12C20,14.08 19.2,15.97 17.9,17.39M11,19.93C7.05,19.44 4,16.08 4,12C4,11.38 4.08,10.78 4.21,10.21L9,15V16A2,2 0 0,0 11,18M12,2A10,10 0 0,0 2,12A10,10 0 0,0 12,22A10,10 0 0,0 22,12A10,10 0 0,0 12,2Z", COLOR_LANGUAGE_TYPE);

            // Complex or custom types
            default -> {
                if (cleanType.endsWith("type") || cleanType.contains("complex")) {
                    yield new IconInfo("M13,9V3.5L18.5,9M6,2C4.89,2 4,2.89 4,4V20A2,2 0 0,0 6,22H18A2,2 0 0,0 20,20V8L14,2H6Z", COLOR_COMPLEX_TYPE);
                } else {
                    yield new IconInfo("M12,2A10,10 0 0,0 2,12A10,10 0 0,0 12,22A10,10 0 0,0 22,12A10,10 0 0,0 12,2M11,16.5L6.5,12L7.91,10.59L11,13.67L16.59,8.09L18,9.5L11,16.5Z", COLOR_DEFAULT_TYPE);
                }
            }
        };
    }

    /**
     * Draw SVG icon using path data
     */
    private void drawIcon(StringBuilder svgBuilder, int x, int y, String iconPath, String iconColor) {
        svgBuilder.append(String.format(
                "<path d=\"%s\" transform=\"translate(%d,%d) scale(0.7,0.7)\" fill=\"%s\"/>",
                iconPath, x, y, iconColor
        ));
    }

    /**
     * Check if element is optional (minOccurs = 0 or use = optional for attributes)
     */
    private boolean isElementOptional(XsdExtendedElement element) {
        Node node = element.getOccurrenceNode();
        if (node == null) {
            return false;
        }

        if (element.getElementName().startsWith("@")) {
            String use = getAttributeValue(node, "use", "optional");
            return "optional".equals(use);
        } else {
            String minOccurs = getAttributeValue(node, "minOccurs", "1");
            return "0".equals(minOccurs);
        }
    }

    /**
     * Check if element can repeat (maxOccurs > 1 or unbounded)
     */
    private boolean isElementRepeatable(XsdExtendedElement element) {
        Node node = element.getOccurrenceNode();
        if (node == null) {
            return false;
        }

        if (element.getElementName().startsWith("@")) {
            return false; // Attributes cannot repeat
        }

        String maxOccurs = getAttributeValue(node, "maxOccurs", "1");
        if ("unbounded".equals(maxOccurs)) {
            return true;
        }

        try {
            int max = Integer.parseInt(maxOccurs);
            return max > 1;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private String getCardinality(XsdExtendedElement element) {
        Node node = element.getOccurrenceNode();
        if (node == null) {
            return "";
        }

        String minOccurs = getAttributeValue(node, "minOccurs", "1");
        String maxOccurs = getAttributeValue(node, "maxOccurs", "1");

        if (element.getElementName().startsWith("@")) {
            String use = getAttributeValue(node, "use", "optional");
            return "required".equals(use) ? "1" : "0..1";
        }

        if ("1".equals(minOccurs) && "1".equals(maxOccurs)) {
            return "1";
        } else if ("0".equals(minOccurs) && "1".equals(maxOccurs)) {
            return "0..1";
        } else if ("unbounded".equals(maxOccurs)) {
            return minOccurs + "..*";
        } else {
            return minOccurs + ".." + maxOccurs;
        }
    }


    private String getAttributeValue(Node node, String attrName, String defaultValue) {
        if (node == null || node.getAttributes() == null) {
            return defaultValue;
        }
        Node attrNode = node.getAttributes().getNamedItem(attrName);
        return (attrNode != null) ? attrNode.getNodeValue() : defaultValue;
    }

    private String escapeXml(String text) {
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
