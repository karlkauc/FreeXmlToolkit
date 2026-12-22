/*
 * FreeXMLToolkit - Universal Toolkit for XML
 * Copyright (c) 2023.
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

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import org.apache.fop.apps.FOUserAgent;
import org.apache.fop.apps.Fop;
import org.apache.fop.apps.FopFactory;
import org.apache.fop.apps.FopFactoryBuilder;
import org.apache.fop.apps.MimeConstants;
import org.apache.fop.apps.io.ResourceResolverFactory;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.xmlgraphics.io.Resource;
import org.apache.xmlgraphics.io.ResourceResolver;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.domain.PDFSettings;

/**
 * Service class for creating PDF files from XML and XSL files using Apache FOP.
 */
public class FOPService {

    /**
     * Creates a new FOPService instance.
     */
    public FOPService() {
        // Default constructor
    }

    private static final Logger logger = LogManager.getLogger(FOPService.class);

    HashMap<String, String> defaultParameter;

    /**
     * Creates a PDF file from the given XML and XSL files.
     *
     * @param xmlFile     the XML file to transform
     * @param xslFile     the XSL file to use for transformation
     * @param pdfOutput   the output PDF file
     * @param pdfSettings the settings for the PDF file
     * @return the created PDF file
     * @throws FOPServiceException if PDF generation fails due to malformed input, transformation errors, or I/O issues
     */
    public File createPdfFile(File xmlFile, File xslFile, File pdfOutput, PDFSettings pdfSettings) throws FOPServiceException {
        return createPdfFile(xmlFile, xslFile, pdfOutput, pdfSettings, null, false);
    }

    /**
     * Like {@link #createPdfFile(File, File, File, PDFSettings)}, with the two options the
     * {@link PDFSettings} record does not carry: the PDF subject metadata and PDF/A-1b
     * conformance (FOP's {@code pdf-a-mode} renderer option).
     *
     * @param subject       the PDF subject metadata, or {@code null}/empty to skip
     * @param pdfACompliant render in PDF/A-1b mode (requires embeddable fonts)
     * @return the created PDF file
     * @throws FOPServiceException if PDF generation fails due to malformed input, transformation errors, or I/O issues
     */
    public File createPdfFile(File xmlFile, File xslFile, File pdfOutput, PDFSettings pdfSettings,
                              String subject, boolean pdfACompliant) throws FOPServiceException {
        XsltTransformationResult fo = transformToFo(xmlFile, xslFile, pdfSettings.customParameter());
        if (!fo.isSuccess()) {
            throw new FOPServiceException("Failed to transform XML using XSL stylesheet: " + fo.getErrorMessage(),
                    new javax.xml.transform.TransformerException(fo.getErrorMessage()));
        }
        renderFo(fo.getOutputContent(), pdfOutput, pdfSettings, subject, pdfACompliant, null);
        return pdfOutput;
    }

    /**
     * Stage 1 of PDF generation: runs the XSL(-FO) stylesheet over the XML with Saxon and
     * returns the intermediate XSL-FO document together with every {@code xsl:message} and
     * warning the run produced. A failed transformation is reported in the result (not
     * thrown), so callers can show the error with its stylesheet location.
     *
     * @param customParameters stylesheet parameters in addition to the defaults
     *                         ({@code currentDate}, {@code author}); may be {@code null}
     * @throws FOPServiceException if either input file does not exist or cannot be read
     */
    public XsltTransformationResult transformToFo(File xmlFile, File xslFile, Map<String, String> customParameters)
            throws FOPServiceException {
        return transformToFo(xmlFile, xslFile, customParameters, null);
    }

    /**
     * As {@link #transformToFo(File, File, Map)} on an external XSLT processor ({@code null} = Saxon HE).
     *
     * @throws FOPServiceException if either input file does not exist or cannot be read
     */
    public XsltTransformationResult transformToFo(File xmlFile, File xslFile, Map<String, String> customParameters,
                                                  org.fxt.freexmltoolkit.service.xsltproc.XsltProcessorConfig xsltProcessor)
            throws FOPServiceException {
        if (!xmlFile.exists()) {
            throw new FOPServiceException("XML file does not exist: " + xmlFile.getAbsolutePath());
        }
        if (!xslFile.exists()) {
            throw new FOPServiceException("XSL file does not exist: " + xslFile.getAbsolutePath());
        }
        setDefaultParameter();
        Map<String, Object> parameters = new HashMap<>(defaultParameter);
        if (customParameters != null) {
            parameters.putAll(customParameters);
        }
        String xml;
        String xsl;
        try {
            // In the encoding the file declares (BOM, XML declaration), not always UTF-8: an ISO-8859-1 input
            // with umlauts failed with a MalformedInputException.
            xml = org.fxt.freexmltoolkit.controls.shell.editor.search.EncodingSniffer.load(xmlFile.toPath()).text();
            xsl = org.fxt.freexmltoolkit.controls.shell.editor.search.EncodingSniffer.load(xslFile.toPath()).text();
        } catch (IOException e) {
            throw new FOPServiceException("I/O error while reading the inputs: " + e.getMessage(), e);
        }
        logger.debug("Transforming {} with {} to XSL-FO", xmlFile, xslFile);
        if (xsltProcessor != null) {
            if (!AdminPolicy.current().externalXsltProcessorsAllowed()) {
                return XsltTransformationResult.error("External XSLT processors are disabled by the administrator ("
                        + AdminPolicy.KEY_XSLT_EXTERNAL_ALLOWED + "=false).");
            }
            try {
                return org.fxt.freexmltoolkit.service.xsltproc.ExternalXsltRunner.transform(xsltProcessor,
                        new org.fxt.freexmltoolkit.service.xsltproc.ExternalXsltRunner.Request(null, xmlFile.toPath(), null,
                                xslFile.toPath(), parameters, XsltTransformationEngine.OutputFormat.XML));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return XsltTransformationResult.error(xsltProcessor.name() + " was stopped.");
            }
        }
        return XsltTransformationEngine.getInstance().transform(xml, xsl,
                xslFile.toURI().toString(), xmlFile.toURI().toString(),
                parameters, XsltTransformationEngine.OutputFormat.XML);
    }

    /**
     * Stage 2 of PDF generation: renders an XSL-FO document to {@code pdfOutput} with Apache
     * FOP. FOP's events (substituted fonts, overflowing content, unknown properties, …) are
     * passed to {@code events} as they occur and returned.
     *
     * @param foXml         the XSL-FO document
     * @param pdfSettings   PDF metadata (producer, author, creator, title, keywords)
     * @param subject       the PDF subject metadata, or {@code null}/empty to skip
     * @param pdfACompliant render in PDF/A-1b mode (requires embeddable fonts)
     * @param events        optional live sink for FOP events, may be {@code null}
     * @return every event FOP raised while rendering
     * @throws FOPServiceException if the FO is malformed, FOP rejects it, or the file cannot be written
     */
    public java.util.List<FopEvent> renderFo(String foXml, File pdfOutput, PDFSettings pdfSettings,
                                             String subject, boolean pdfACompliant,
                                             java.util.function.Consumer<FopEvent> events) throws FOPServiceException {
        return renderFo(foXml, pdfOutput, pdfSettings, subject, pdfACompliant, events, java.util.List.of());
    }

    /**
     * As {@link #renderFo(String, File, PDFSettings, String, boolean, java.util.function.Consumer)}, resolving
     * relative references of the FO ({@code fo:external-graphic}, background images, SVG, fonts) against
     * {@code baseFolders}: the first folder is the base URI; a relative reference that does not exist there is
     * looked up in the following folders in order (an FO from an XSLT run refers to images next to the XML
     * input or next to the stylesheet). Without folders the working directory is the base.
     *
     * @param baseFolders folders to resolve relative references against, most specific first; may be empty
     */
    public java.util.List<FopEvent> renderFo(String foXml, File pdfOutput, PDFSettings pdfSettings,
                                             String subject, boolean pdfACompliant,
                                             java.util.function.Consumer<FopEvent> events,
                                             java.util.List<java.nio.file.Path> baseFolders) throws FOPServiceException {
        java.util.List<FopEvent> collected = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        java.util.List<URI> bases = baseUris(baseFolders);
        boolean opened = false;
        boolean written = false;
        try {
            final FopFactory fopFactory = createSecureFopFactory(bases, pdfACompliant);
            FOUserAgent foUserAgent = fopFactory.newFOUserAgent();
            java.util.function.Consumer<FopEvent> sink = fopEvent -> {
                collected.add(fopEvent);
                if (events != null) {
                    try {
                        events.accept(fopEvent);
                    } catch (RuntimeException e) {
                        logger.debug("FOP event sink failed: {}", e.getMessage());
                    }
                }
            };
            foUserAgent.getEventBroadcaster().addEventListener(event -> sink.accept(new FopEvent(
                    event.getSeverity() == null ? "INFO" : event.getSeverity().getName(),
                    event.getEventID(),
                    org.apache.fop.events.EventFormatter.format(event))));
            if (pdfSettings != null) {
                if (!pdfSettings.producer().isEmpty()) {
                    foUserAgent.setProducer(pdfSettings.producer());
                }
                if (!pdfSettings.author().isEmpty()) {
                    foUserAgent.setAuthor(pdfSettings.author());
                }
                if (!pdfSettings.creator().isEmpty()) {
                    foUserAgent.setCreator(pdfSettings.creator());
                }
                if (!pdfSettings.title().isEmpty()) {
                    foUserAgent.setTitle(pdfSettings.title());
                }
                if (!pdfSettings.keywords().isEmpty()) {
                    foUserAgent.setKeywords(pdfSettings.keywords());
                }
            }
            if (subject != null && !subject.isEmpty()) {
                foUserAgent.setSubject(subject);
            }
            if (pdfACompliant) {
                @SuppressWarnings("unchecked")
                Map<String, Object> rendererOptions = foUserAgent.getRendererOptions();
                rendererOptions.put("pdf-a-mode", "PDF/A-1b");
            }

            Files.createDirectories(pdfOutput.toPath().toAbsolutePath().getParent());

            // Use try-with-resources to ensure OutputStream is always closed
            opened = true;
            try (OutputStream out = new BufferedOutputStream(new FileOutputStream(pdfOutput))) {
                Fop fop = fopFactory.newFop(MimeConstants.MIME_PDF, foUserAgent, out);
                // Feed the FO document straight to FOP's SAX handler. The secure parser skips an external DTD
                // (an FO stylesheet's xsl:output doctype-system): the secure identity transformation refused it
                // ("lookupUri (access denied)", a relative one failed with a NullPointerException), so no PDF.
                // An entity declared only in that DTD is then skipped by the parser (no error): report it, or the
                // text would silently lose it (a&nbsp;b → "ab").
                org.xml.sax.XMLReader reader = new SkippedEntityReporter(
                        org.fxt.freexmltoolkit.util.SecureXmlFactory.createSecureSAXParser().getXMLReader(), sink);
                reader.setContentHandler(fop.getDefaultHandler());
                reader.parse(new org.xml.sax.InputSource(new java.io.StringReader(foXml == null ? "" : foXml)));
            } // OutputStream is automatically closed here, even if exception occurs
            written = true;

            logger.debug("PDF generation completed successfully: {}", pdfOutput);
        } catch (org.apache.fop.apps.FOPException e) {
            logger.error("FOP processing failed", e);
            throw new FOPServiceException("FOP processing error: " + e.getMessage(), e);
        } catch (org.xml.sax.SAXException e) {
            logger.error("FO processing failed", e);
            throw new FOPServiceException("FOP processing error: " + rootMessage(e), e);
        } catch (java.io.IOException e) {
            logger.error("I/O error during PDF generation", e);
            throw new FOPServiceException("I/O error while creating PDF: " + e.getMessage(), e);
        } catch (Exception e) {
            logger.error("Unexpected error during PDF generation", e);
            throw new FOPServiceException("Unexpected error during PDF generation: " + e.getMessage(), e);
        } finally {
            if (opened && !written) {
                // A failed run leaves a truncated PDF behind; do not let it pass for the requested output.
                try {
                    Files.deleteIfExists(pdfOutput.toPath());
                } catch (IOException e) {
                    logger.debug("Could not remove the incomplete PDF {}: {}", pdfOutput, e.getMessage());
                }
            }
        }
        return new java.util.ArrayList<>(collected);
    }

    /** Event id of a general entity the parser skipped because its declaration is in the unread external DTD. */
    public static final String SKIPPED_ENTITY_EVENT_ID = "org.fxt.freexmltoolkit.fo.skippedEntity";

    /**
     * Passes the parse through and reports every general entity the parser skipped (once per name) as a
     * warning: its declaration is in the external DTD, which is not read for security reasons.
     */
    private static final class SkippedEntityReporter extends org.xml.sax.helpers.XMLFilterImpl {
        private final java.util.function.Consumer<FopEvent> sink;
        private final java.util.Set<String> reported = new java.util.HashSet<>();
        private org.xml.sax.Locator locator;

        SkippedEntityReporter(org.xml.sax.XMLReader parent, java.util.function.Consumer<FopEvent> sink) {
            super(parent);
            this.sink = sink;
        }

        @Override
        public void setDocumentLocator(org.xml.sax.Locator locator) {
            this.locator = locator;
            super.setDocumentLocator(locator);
        }

        @Override
        public void skippedEntity(String name) throws org.xml.sax.SAXException {
            if (!name.startsWith("%") && !"[dtd]".equals(name) && reported.add(name)) {
                sink.accept(new FopEvent("WARN", SKIPPED_ENTITY_EVENT_ID, org.fxt.freexmltoolkit.i18n.I18n.t(
                        "FOPService.skipped-entity", name, locator != null ? locator.getLineNumber() : 0)));
            }
            super.skippedEntity(name);
        }
    }

    /** The folders as directory URIs (trailing slash), duplicates removed; the working directory if none. */
    private static java.util.List<URI> baseUris(java.util.List<java.nio.file.Path> folders) {
        java.util.LinkedHashSet<URI> uris = new java.util.LinkedHashSet<>();
        if (folders != null) {
            for (java.nio.file.Path folder : folders) {
                if (folder != null) {
                    uris.add(folder.toAbsolutePath().normalize().toUri());
                }
            }
        }
        if (uris.isEmpty()) {
            uris.add(new File(".").getAbsoluteFile().toPath().normalize().toUri());
        }
        return java.util.List.copyOf(uris);
    }

    /**
     * Where a reference FOP resolved against the first base folder points to in another one: the same path
     * relative to that folder, if the file is missing where FOP looked and exists there.
     */
    static URI relocate(URI resolved, java.util.List<URI> bases) {
        if (resolved == null || bases.size() < 2 || !"file".equalsIgnoreCase(resolved.getScheme())) {
            return resolved;
        }
        try {
            java.nio.file.Path target = java.nio.file.Path.of(resolved);
            if (Files.exists(target)) {
                return resolved;
            }
            // The reference as written, relative to the first folder (may start with "..": a stylesheet's
            // "../img/logo.png" resolved against the XML's folder points outside it).
            java.nio.file.Path relative = java.nio.file.Path.of(bases.getFirst()).relativize(target.normalize());
            for (URI base : bases.subList(1, bases.size())) {
                java.nio.file.Path candidate = java.nio.file.Path.of(base).resolve(relative).normalize();
                if (Files.exists(candidate)) {
                    return candidate.toUri();
                }
            }
        } catch (IllegalArgumentException | java.nio.file.FileSystemNotFoundException e) {
            logger.debug("Cannot relocate {}: {}", resolved, e.getMessage());
        }
        return resolved;
    }

    /** FOP wraps its own exceptions into the SAX/Transformer failure; prefer the innermost text. */
    private static String rootMessage(Throwable t) {
        Throwable cause = t;
        String message = t.getMessage();
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
            if (cause.getMessage() != null && !cause.getMessage().isBlank()) {
                message = cause.getMessage();
            }
        }
        return message;
    }

    /**
     * Creates a {@link FopFactory} whose resource resolver blocks references to network protocols
     * (http/https/ftp).
     *
     * <p>This prevents a malicious FO document (or embedded SVG) from using
     * {@code <fo:external-graphic src="http://...">} or {@code xlink:href} to perform SSRF / reach
     * internal endpoints, or to exfiltrate data by forcing the renderer to fetch attacker-controlled
     * URLs. Local resources (e.g. logos referenced by relative/file paths) continue to resolve via
     * FOP's default resolver. SVG is rendered by FOP's static Batik bridge, which does not execute
     * ECMAScript, and its external references are subject to the same resolver.
     *
     * @param bases the base URI used to resolve relative resource references, then the fallback folders
     * @return a hardened FopFactory
     */
    private FopFactory createSecureFopFactory(java.util.List<URI> bases, boolean autoDetectFonts) {
        URI baseUri = bases.getFirst();
        final ResourceResolver defaultResolver = ResourceResolverFactory.createDefaultResourceResolver();
        ResourceResolver restrictedResolver = new ResourceResolver() {
            @Override
            public Resource getResource(URI uri) throws IOException {
                if (isRemoteUri(uri)) {
                    logger.warn("SECURITY: blocked remote resource reference in FO/SVG: {}", uri);
                    throw new IOException("Blocked remote resource reference: " + uri);
                }
                return defaultResolver.getResource(relocate(uri, bases));
            }

            @Override
            public OutputStream getOutputStream(URI uri) throws IOException {
                if (isRemoteUri(uri)) {
                    logger.warn("SECURITY: blocked remote output URI in FO processing: {}", uri);
                    throw new IOException("Blocked remote output reference: " + uri);
                }
                return defaultResolver.getOutputStream(uri);
            }
        };
        FopFactoryBuilder builder = new FopFactoryBuilder(baseUri, restrictedResolver);
        if (autoDetectFonts) {
            // PDF/A requires every font to be embedded - the base-14 fonts cannot be.
            // Auto-detection registers the system fonts (embeddable), so stylesheets
            // using a system font family can produce conformant PDFs.
            try {
                String fontConfig = """
                        <fop version="1.0">
                          <renderers>
                            <renderer mime="application/pdf">
                              <fonts><auto-detect/></fonts>
                            </renderer>
                          </renderers>
                        </fop>""";
                org.apache.fop.configuration.DefaultConfigurationBuilder configBuilder =
                        new org.apache.fop.configuration.DefaultConfigurationBuilder();
                builder.setConfiguration(configBuilder.build(
                        new java.io.ByteArrayInputStream(fontConfig.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
            } catch (Exception e) {
                logger.warn("Could not enable font auto-detection: {}", e.getMessage());
            }
        }
        return builder.build();
    }

    /**
     * Determines whether a URI uses a network protocol that must be blocked during FO processing.
     *
     * @param uri the URI to test (may be {@code null})
     * @return true for http/https/ftp
     */
    private static boolean isRemoteUri(URI uri) {
        if (uri == null || uri.getScheme() == null) {
            return false;
        }
        String scheme = uri.getScheme().toLowerCase();
        return scheme.equals("http") || scheme.equals("https") || scheme.equals("ftp");
    }

    /**
     * Sets the default parameters for the PDF transformation.
     */
    private void setDefaultParameter() {
        defaultParameter = new HashMap<>();
        defaultParameter.put("currentDate", new Date().toString());
        defaultParameter.put("author", System.getProperty("user.name"));
    }

    /**
     * Creates a PDF file with automatic metadata from ExportMetadataService.
     *
     * @param xmlFile   the XML file to transform
     * @param xslFile   the XSL file to use for transformation
     * @param pdfOutput the output PDF file
     * @param title     the PDF document title
     * @return the created PDF file
     * @throws FOPServiceException if PDF generation fails
     */
    public File createPdfFileWithAutoMetadata(File xmlFile, File xslFile, File pdfOutput, String title) throws FOPServiceException {
        ExportMetadataService metadataService = ServiceRegistry.get(ExportMetadataService.class);

        String author = metadataService.getUserName();
        if (author == null) {
            author = "";
        }

        String company = metadataService.getUserCompany();
        String keywords = company != null ? company : "";

        // PDFSettings(customParameter, producer, author, creator, creationDate, title, keywords)
        PDFSettings settings = new PDFSettings(
                new HashMap<>(),                             // customParameter
                metadataService.getAppNameWithVersion(),    // producer
                author,                                      // author
                metadataService.getAppName(),               // creator
                metadataService.getTimestamp(),             // creationDate
                title != null ? title : "",                 // title
                keywords                                     // keywords
        );

        return createPdfFile(xmlFile, xslFile, pdfOutput, settings);
    }

    /**
     * Applies metadata from ExportMetadataService to FOUserAgent.
     *
     * @param foUserAgent the FOP user agent
     * @param title       the document title
     */
    public static void applyMetadataToFOUserAgent(FOUserAgent foUserAgent, String title) {
        if (foUserAgent == null) {
            return;
        }

        ExportMetadataService metadataService = ServiceRegistry.get(ExportMetadataService.class);
        metadataService.setPdfMetadata(foUserAgent, title);
    }
}
