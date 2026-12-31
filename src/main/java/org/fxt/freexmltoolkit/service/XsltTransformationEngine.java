package org.fxt.freexmltoolkit.service;

import java.io.StringReader;
import java.io.StringWriter;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.transform.stream.StreamSource;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.debugger.DebugSession;
import org.fxt.freexmltoolkit.di.ServiceRegistry;

import net.sf.saxon.Configuration;
import net.sf.saxon.lib.Feature;
import net.sf.saxon.s9api.Destination;
import net.sf.saxon.s9api.DocumentBuilder;
import net.sf.saxon.s9api.Processor;
import net.sf.saxon.s9api.QName;
import net.sf.saxon.s9api.SaxonApiException;
import net.sf.saxon.s9api.Serializer;
import net.sf.saxon.s9api.XQueryCompiler;
import net.sf.saxon.s9api.XQueryEvaluator;
import net.sf.saxon.s9api.XQueryExecutable;
import net.sf.saxon.s9api.XdmAtomicValue;
import net.sf.saxon.s9api.XdmEmptySequence;
import net.sf.saxon.s9api.XdmNode;
import net.sf.saxon.s9api.XdmValue;
import net.sf.saxon.s9api.XmlProcessingError;
import net.sf.saxon.s9api.XsltCompiler;
import net.sf.saxon.s9api.XsltExecutable;
import net.sf.saxon.s9api.XsltTransformer;

/**
 * Advanced XSLT 3.0 and XQuery 3.1 Transformation Engine with Saxon integration.
 * Provides professional transformation development capabilities including:
 * - XSLT 3.0 support
 * - XQuery 3.1 support for data querying and transformation
 * - Interactive debugging and profiling
 * - Multiple output formats (HTML, XML, JSON, Text)
 * - Template matching visualization
 * - Performance optimization tools
 */
public class XsltTransformationEngine {

    private static final Logger logger = LogManager.getLogger(XsltTransformationEngine.class);

    // Singleton instance
    private static XsltTransformationEngine instance;

    // Saxon processor for XSLT 3.0 support
    private final Processor saxonProcessor;
    private final XsltCompiler xsltCompiler;
    /**
     * Separate processor for interactive debug runs: line numbering is permanently on and
     * stylesheets are compiled with tracing, per run and uncached. Keeping it apart from
     * {@link #saxonProcessor} means a paused debug session never changes how a concurrent
     * normal transformation compiles or runs.
     */
    private volatile Processor debugProcessor;
    // Transformation settings
    private boolean enableProfiling = true;
    private boolean enableDebugging = false;

    // Caching and performance
    private final Map<String, XsltExecutable> compiledStylesheets = new ConcurrentHashMap<>();
    private final Map<String, XQueryExecutable> compiledXQueries = new ConcurrentHashMap<>();
    private final Map<String, TransformationProfile> profileCache = new ConcurrentHashMap<>();

    // Background execution
    private final ExecutorService executorService;

    // Output format support
    public enum OutputFormat {
        XML("xml", "application/xml", "xml"),
        HTML("html", "text/html", "html"),
        XHTML("xhtml", "application/xhtml+xml", "xhtml"),
        TEXT("text", "text/plain", "txt"),
        JSON("json", "application/json", "json");

        private final String saxonMethod;
        private final String mimeType;
        private final String fileExtension;

        OutputFormat(String saxonMethod, String mimeType, String fileExtension) {
            this.saxonMethod = saxonMethod;
            this.mimeType = mimeType;
            this.fileExtension = fileExtension;
        }

        public String getSaxonMethod() {
            return saxonMethod;
        }

        public String getMimeType() {
            return mimeType;
        }

        public String getFileExtension() {
            return fileExtension;
        }
    }

    public XsltTransformationEngine() {
        // Initialize Saxon processor with XSLT 3.0 support
        saxonProcessor = new Processor(true); // Enable Saxon-EE features if available

        // Apply security configuration to Saxon processor
        configureSecuritySettings(saxonProcessor.getUnderlyingConfiguration());

        xsltCompiler = saxonProcessor.newXsltCompiler();

        // Configure Saxon for optimal performance
        configureXsltCompiler();

        // Initialize background executor
        executorService = org.fxt.freexmltoolkit.service.telemetry.ErrorReportingThreadPoolExecutor.cached(r -> {
            Thread t = new Thread(r, "XSLTTransformation");
            t.setDaemon(true);
            return t;
        }, "worker.xslttransformationengine");

        logger.info("XSLT Transformation Engine initialized with Saxon {} (XSLT 3.0 support: {})",
                saxonProcessor.getSaxonProductVersion(),
                saxonProcessor.getSaxonEdition());
    }

    /**
     * Configures security settings for the Saxon processor.
     *
     * <p>By default, Java/JavaScript extensions are disabled to prevent arbitrary code execution.
     * This can be overridden via the application settings if the user explicitly allows extensions.
     *
     * <p><b>Security Warning:</b> Enabling extensions allows XSLT stylesheets to execute
     * arbitrary Java code, which is a significant security risk.
     */
    private void configureSecuritySettings(Configuration config) {
        // Check if extensions are allowed via application settings
        boolean allowExtensions = false;
        try {
            PropertiesService propertiesService = ServiceRegistry.get(PropertiesService.class);
            if (propertiesService != null) {
                allowExtensions = propertiesService.isXsltExtensionsAllowed();
            }
        } catch (Exception e) {
            logger.debug("Could not read XSLT extension settings, using secure defaults: {}", e.getMessage());
        }

        if (allowExtensions) {
            logger.warn("SECURITY WARNING: XSLT Java extensions are ENABLED. " +
                       "This allows XSLT stylesheets to execute arbitrary Java code. " +
                       "Only process trusted stylesheets!");
        } else {
            // Disable extension functions for security
            // This prevents java: and other extension namespaces from executing code
            try {
                // Disable reflexive extension functions (java: namespace)
                config.setConfigurationProperty(Feature.ALLOW_EXTERNAL_FUNCTIONS, false);

                logger.info("SECURITY: XSLT Java extensions are disabled (secure default)");
            } catch (Exception e) {
                logger.warn("Could not disable XSLT extensions: {}", e.getMessage());
            }
        }

        // Restrict resource access regardless of the extension setting: a malicious stylesheet
        // must not be able to reach internal/remote URLs via doc()/document()/unparsed-text()
        // (SSRF and remote data exfiltration). Local file resolution is preserved so that
        // legitimate transforms referencing sibling data files keep working.
        SaxonResourceAccess.restrict(config);
    }

    public static synchronized XsltTransformationEngine getInstance() {
        if (instance == null) {
            instance = new XsltTransformationEngine();
        }
        return instance;
    }

    /**
     * Get access to the Saxon processor for advanced operations.
     *
     * @return the Saxon processor instance
     */
    public Processor getSaxonProcessor() {
        return saxonProcessor;
    }

    /**
     * The processor used for interactive debug runs (see {@link #debugProcessor}). Watch
     * expressions must be compiled with this processor: Saxon rejects a context node that was
     * built by another {@code Configuration}.
     */
    public Processor getDebugProcessor() {
        Processor p = debugProcessor;
        if (p == null) {
            synchronized (this) {
                p = debugProcessor;
                if (p == null) {
                    p = new Processor(false);
                    configureSecuritySettings(p.getUnderlyingConfiguration());
                    // Saxon HE does not retain source line numbers unless line numbering is
                    // explicitly enabled on the Configuration. Without this, every
                    // traceable.getLocation().getLineNumber() returns -1 and breakpoints
                    // can never match.
                    p.getUnderlyingConfiguration().setLineNumbering(true);
                    debugProcessor = p;
                }
            }
        }
        return p;
    }

    private void configureXsltCompiler() {
        try {
            // Enable XSLT 3.0 features
            xsltCompiler.setXsltLanguageVersion("3.0");

            // Performance optimizations (simplified without advanced Saxon features)
            // These would require Saxon-EE, so we'll skip for now

            logger.debug("XSLT Compiler configured with XSLT 3.0 features");

        } catch (Exception e) {
            logger.warn("Failed to configure advanced XSLT features, falling back to basic configuration", e);
        }
    }

    // ========== Main Transformation Methods ==========

    /**
     * Transform XML using XSLT stylesheet with full profiling
     */
    public XsltTransformationResult transform(String xmlContent, String xsltContent,
                                              Map<String, Object> parameters, OutputFormat outputFormat) {
        return transform(xmlContent, xsltContent, null, null, parameters, outputFormat);
    }

    /**
     * Like {@link #transform(String, String, Map, OutputFormat)} for content that came from
     * files: {@code xsltSystemId} (the stylesheet's {@code file:} URI) lets relative
     * {@code xsl:include}/{@code xsl:import}/{@code document()} hrefs resolve and gives error
     * locations a file name; {@code xmlBaseUri} does the same for the source document.
     * Either may be {@code null}.
     */
    public XsltTransformationResult transform(String xmlContent, String xsltContent,
                                              String xsltSystemId, String xmlBaseUri,
                                              Map<String, Object> parameters, OutputFormat outputFormat) {
        return transform(xmlContent, xsltContent, xsltSystemId, xmlBaseUri, parameters, outputFormat,
                StartPoint.DEFAULT);
    }

    /**
     * Where an XSLT 3.0 run starts: the input's document node in the default mode (as before), in a chosen mode,
     * a named template (the stylesheet's {@code xsl:initial-template} when no name is given), or a function with
     * arguments. A template or function start needs no input; with one, it is the global context item.
     *
     * @param kind      what starts the run
     * @param name      the mode, template or function name ({@code local}, {@code prefix:local} declared in the
     *                  stylesheet, or {@code Q{uri}local}); for {@link Kind#TEMPLATE} {@code null} means
     *                  {@code xsl:initial-template}
     * @param arguments the function's arguments as text (converted to the declared types), else empty
     */
    public record StartPoint(Kind kind, String name, List<String> arguments) {
        /** Templates matching the input's document node in the default mode. */
        public static final StartPoint DEFAULT = new StartPoint(Kind.APPLY, null, List.of());

        public StartPoint {
            kind = kind == null ? Kind.APPLY : kind;
            name = name == null || name.isBlank() ? null : name.strip();
            arguments = arguments == null ? List.of() : List.copyOf(arguments);
        }

        /** @return whether this is {@link #DEFAULT} (apply templates, default mode) */
        public boolean isDefault() {
            return kind == Kind.APPLY && name == null;
        }

        /** @return whether the run needs an input document */
        public boolean needsInput() {
            return kind == Kind.APPLY;
        }

        /** What starts the run. */
        public enum Kind {
            /** Apply templates to the input (in the mode {@link #name}, or the default mode). */
            APPLY,
            /** Call a named template. */
            TEMPLATE,
            /** Call a stylesheet function. */
            FUNCTION;

            /** @return the fixed value for telemetry: apply, mode, template or function */
            public String telemetryValue(String name) {
                return this == APPLY ? (name == null ? "apply" : "mode") : name().toLowerCase(java.util.Locale.ROOT);
            }
        }
    }

    /** As {@link #transform(String, String, String, String, Map, OutputFormat)}, from {@code start}. */
    public XsltTransformationResult transform(String xmlContent, String xsltContent,
                                              String xsltSystemId, String xmlBaseUri,
                                              Map<String, Object> parameters, OutputFormat outputFormat,
                                              StartPoint start) {
        if (start != null && !start.isDefault()) {
            return transformFrom(start, xmlContent, xsltContent, xsltSystemId, xmlBaseUri, parameters, outputFormat);
        }
        long startTime = System.currentTimeMillis();

        // Debug listeners (created only when debugging is enabled)
        XsltDebugTraceListener traceListener = null;
        XsltDebugMessageListener messageListener = null;

        try {
            logger.debug("Starting XSLT transformation with {} output format (debug={})", outputFormat, enableDebugging);

            // Create transformation context
            TransformationContext context = new TransformationContext(xmlContent, xsltContent,
                    parameters, outputFormat, xsltSystemId, xmlBaseUri);

            // Start profiling before compilation so the compile phase and the memory
            // baseline are captured (a stylesheet-cache hit reports 0 ms compilation).
            TransformationProfile profile = new TransformationProfile();
            profile.startTransformation();
            profile.setInputSize(xmlContent.length());

            // Compile XSLT if needed
            profile.startCompilation();
            XsltExecutable executable;
            List<org.fxt.freexmltoolkit.service.xslt.XsltDiagnostic> compileWarnings = new ArrayList<>();
            try {
                executable = compileStylesheet(xsltContent, context, compileWarnings);
            } catch (StylesheetCompileException e) {
                return e.toResult();
            }
            profile.endCompilation();

            XsltTransformationResult mismatch = parameterMismatch(executable, parameters);
            if (mismatch != null) {
                return mismatch;
            }

            // Create transformer
            XsltTransformer transformer = executable.load();
            configureTransformer(transformer, parameters, outputFormat);

            // xsl:message output is always collected into the result (callers such as the
            // PDF/FOP panel show it); the trace listener only when debugging is enabled.
            messageListener = new XsltDebugMessageListener();
            transformer.setMessageHandler(messageListener);
            transformer.setTraceFunctionDestination(messageListener.traceLogger());
            if (enableDebugging) {
                traceListener = new XsltDebugTraceListener();
                transformer.setTraceListener(traceListener);
                logger.debug("Debug listeners attached to transformer");
            }

            // Set up input source
            XdmNode sourceDoc;
            try {
                sourceDoc = parseXmlDocument(saxonProcessor, xmlContent, xmlBaseUri);
            } catch (SaxonApiException e) {
                return inputFailure(e);
            }
            transformer.setInitialContextNode(sourceDoc);

            // Execute transformation
            StringWriter outputWriter = new StringWriter();
            transformer.setDestination(saxonProcessor.newSerializer(outputWriter));

            // Configure output serialization (the stylesheet's xsl:output wins for its own method)
            configureSerializer(transformer.getDestination(), outputFormat, declaredOutput(executable));

            // Transform with profiling. Saxon serializes while transforming (the
            // destination is a serializer), so the transformation phase includes
            // serialization and the separate serialization phase stays 0.
            profile.startTransformationPhase();
            transformer.transform();
            profile.endTransformationPhase();

            profile.endTransformation();
            profile.setOutputSize(outputWriter.toString().length());

            // Create successful result
            XsltTransformationResult result = XsltTransformationResult.success(
                    outputWriter.toString(), outputFormat, profile);

            result.setExecutionTime(System.currentTimeMillis() - startTime);
            result.setDiagnostics(compileWarnings);
            result.setTransformationContext(context);
            result.setCompilationTime(profile.getCompilationTime());
            result.setTransformationTime(profile.getTransformationTime());
            result.setSerializationTime(profile.getSerializationTime());
            result.setInputSize(xmlContent.length());
            result.setMemoryUsage((int) Math.max(Integer.MIN_VALUE,
                    Math.min(Integer.MAX_VALUE, profile.getMemoryDelta())));

            // Collect debug data from listeners
            if (enableDebugging && traceListener != null) {
                result.setTemplateMatches(traceListener.getTemplateMatches());
                result.setTemplateProfile(traceListener.getTemplateProfile());
                result.setVariableValues(traceListener.getVariableValues());
                result.setCallStack(traceListener.getCallStack());

                // Update profile with template execution data
                if (profile != null) {
                    profile.putAllTemplateExecutionTimes(traceListener.getTemplateExecutionTimes());
                    profile.putAllTemplateExecutionCounts(traceListener.getTemplateExecutionCounts());
                }

                logger.debug("Debug data collected: {} templates, {} variables, {} call stack entries",
                        result.getTemplateMatches().size(),
                        result.getVariableValues().size(),
                        result.getCallStack().size());
            }

            // Collect messages from message listener
            if (messageListener != null) {
                result.setMessages(messageListener.getMessages());
                if (!messageListener.getWarnings().isEmpty()) {
                    result.addAllWarnings(messageListener.getWarnings());
                }
            }

            // Cache profile for analysis
            if (enableProfiling) {
                profileCache.put(context.getCacheKey(), profile);
            }

            logger.debug("XSLT transformation completed in {}ms, output size: {} characters",
                    result.getExecutionTime(), result.getOutputContent().length());

            return result;

        } catch (SaxonApiException e) {
            logger.warn("XSLT transformation failed: {}", e.getMessage());
            return runtimeFailure(e);

        } catch (Exception e) {
            logger.error("Unexpected error during XSLT transformation", e);
            return XsltTransformationResult.error("Unexpected error: " + e.getMessage(), e);
        }
    }

    /** A run from a chosen mode, named template or function ({@link StartPoint}) on the XSLT 3.0 API. */
    private XsltTransformationResult transformFrom(StartPoint start, String xmlContent, String xsltContent,
                                                   String xsltSystemId, String xmlBaseUri,
                                                   Map<String, Object> parameters, OutputFormat outputFormat) {
        long startTime = System.currentTimeMillis();
        boolean hasInput = xmlContent != null && !xmlContent.isBlank();
        if (start.needsInput() && !hasInput) {
            return XsltTransformationResult.error("Applying templates in a mode needs an input document",
                    null, XsltTransformationResult.PHASE_INPUT);
        }
        XsltDebugMessageListener messages = new XsltDebugMessageListener();
        try {
            TransformationContext context = new TransformationContext(hasInput ? xmlContent : "", xsltContent,
                    parameters, outputFormat, xsltSystemId, xmlBaseUri);
            List<org.fxt.freexmltoolkit.service.xslt.XsltDiagnostic> compileWarnings = new ArrayList<>();
            XsltExecutable executable;
            try {
                executable = compileStylesheet(xsltContent, context, compileWarnings);
            } catch (StylesheetCompileException e) {
                return e.toResult();
            }
            XsltTransformationResult mismatch = parameterMismatch(executable, parameters);
            if (mismatch != null) {
                return mismatch;
            }
            net.sf.saxon.s9api.Xslt30Transformer transformer = executable.load30();
            Map<QName, XdmValue> values = new java.util.HashMap<>();
            if (parameters != null) {
                parameters.forEach((k, v) -> values.put(new QName(k), convertToXdmValue(v)));
            }
            values.put(new QName("method"), new XdmAtomicValue(outputFormat.getSaxonMethod()));
            transformer.setStylesheetParameters(values);
            transformer.setMessageHandler(messages);
            transformer.setTraceFunctionDestination(messages.traceLogger());
            XdmNode sourceDoc = null;
            if (hasInput) {
                try {
                    sourceDoc = parseXmlDocument(saxonProcessor, xmlContent, xmlBaseUri);
                } catch (SaxonApiException e) {
                    return inputFailure(e);
                }
                transformer.setGlobalContextItem(sourceDoc);
            }
            StringWriter writer = new StringWriter();
            Serializer serializer = transformer.newSerializer(writer);
            configureSerializer(serializer, outputFormat, declaredOutput(executable));
            switch (start.kind()) {
                case APPLY -> {
                    transformer.setInitialMode(qname(start.name(), xsltContent));
                    transformer.applyTemplates(sourceDoc, serializer);
                }
                case TEMPLATE -> transformer.callTemplate(start.name() == null ? null
                        : qname(start.name(), xsltContent), serializer);
                case FUNCTION -> {
                    XdmValue[] arguments = start.arguments().stream().map(this::convertToXdmValue)
                            .toArray(XdmValue[]::new);
                    transformer.callFunction(qname(start.name(), xsltContent), arguments, serializer);
                }
            }
            XsltTransformationResult result = XsltTransformationResult.success(writer.toString(), outputFormat,
                    new TransformationProfile());
            result.setExecutionTime(System.currentTimeMillis() - startTime);
            result.setDiagnostics(compileWarnings);
            result.setInputSize(hasInput ? xmlContent.length() : 0);
            result.setMessages(messages.getMessages());
            return result;
        } catch (SaxonApiException e) {
            XsltTransformationResult failed = runtimeFailure(e);
            failed.setMessages(messages.getMessages());
            return failed;
        } catch (RuntimeException e) {
            logger.error("Unexpected error during XSLT transformation", e);
            return XsltTransformationResult.error("Unexpected error: " + e.getMessage(), e);
        }
    }

    /**
     * A name as the user writes it: {@code Q{uri}local}, {@code prefix:local} with the prefix declared in the
     * stylesheet, or a local name in no namespace.
     */
    static QName qname(String name, String xslt) {
        if (name.startsWith("Q{")) {
            return QName.fromEQName(name);
        }
        int colon = name.indexOf(':');
        if (colon > 0 && xslt != null) {
            String prefix = name.substring(0, colon);
            Matcher m = Pattern.compile("xmlns:" + Pattern.quote(prefix) + "\\s*=\\s*([\"'])(.*?)\\1").matcher(xslt);
            if (m.find()) {
                return new QName(prefix, m.group(2), name.substring(colon + 1));
            }
        }
        return new QName(name);
    }

    /**
     * Quick transformation with default settings
     */
    public XsltTransformationResult quickTransform(String xmlContent, String xsltContent) {
        return transform(xmlContent, xsltContent, new HashMap<>(), OutputFormat.XML);
    }

    /**
     * Transform with an interactive {@link DebugSession} attached. The session
     * receives a callback at every traceable instruction so the user can hit
     * breakpoints, step, or stop.
     *
     * <p>Streaming-mode XSLTs ({@code xsl:stream}, {@code saxon:stream}) are
     * incompatible with TraceListener and rejected up front.</p>
     */
    public XsltTransformationResult transformWithDebugSession(
            String xmlContent, String xsltContent,
            Map<String, Object> parameters, OutputFormat outputFormat,
            DebugSession session) {
        return transformWithDebugSession(xmlContent, xsltContent, null, parameters, outputFormat,
                session, null);
    }

    /**
     * Runs a transformation under an interactive {@link DebugSession} on the dedicated
     * {@linkplain #getDebugProcessor() debug processor}: the stylesheet is compiled with
     * tracing and line numbers (uncached), the session's trace listener can pause the run
     * at breakpoints, and {@code xsl:message} output is both collected into the result and
     * streamed to {@code liveMessages} as it happens (on the Saxon thread).
     *
     * @param xsltSystemId the stylesheet's location (a {@code file:} URI), or {@code null} for
     *                     an in-memory stylesheet. With a systemId Saxon resolves relative
     *                     {@code xsl:include}/{@code xsl:import} hrefs and reports a per-module
     *                     systemId for every traced instruction, so breakpoints can be matched
     *                     per file.
     * @param liveMessages optional sink for {@code xsl:message} output as it is produced
     */
    public XsltTransformationResult transformWithDebugSession(
            String xmlContent, String xsltContent, String xsltSystemId,
            Map<String, Object> parameters, OutputFormat outputFormat,
            DebugSession session,
            java.util.function.Consumer<XsltTransformationResult.TransformationMessage> liveMessages) {
        return transformWithDebugSession(xmlContent, null, xsltContent, xsltSystemId, parameters, outputFormat,
                session, liveMessages);
    }

    /**
     * Like {@link #transformWithDebugSession(String, String, String, Map, OutputFormat, DebugSession,
     * java.util.function.Consumer)}, with the input's {@code inputSystemId} (its {@code file:} URI,
     * or {@code null} for in-memory text): input nodes then report that document, so the debugger
     * can show the paused context node in the input file; relative {@code doc()} URIs resolve
     * against it.
     */
    public XsltTransformationResult transformWithDebugSession(
            String xmlContent, String inputSystemId, String xsltContent, String xsltSystemId,
            Map<String, Object> parameters, OutputFormat outputFormat,
            DebugSession session,
            java.util.function.Consumer<XsltTransformationResult.TransformationMessage> liveMessages) {
        return transformWithDebugSession(xmlContent, inputSystemId, xsltContent, xsltSystemId, parameters,
                outputFormat, session, liveMessages, null);
    }

    /**
     * Like {@link #transformWithDebugSession(String, String, String, String, Map, OutputFormat,
     * DebugSession, java.util.function.Consumer)}; {@code moduleTexts} supplies the text of an
     * included / imported module by its normalised file path ({@code null} = read the file), so
     * the debugger can run the editor's unsaved text of open modules.
     */
    public XsltTransformationResult transformWithDebugSession(
            String xmlContent, String inputSystemId, String xsltContent, String xsltSystemId,
            Map<String, Object> parameters, OutputFormat outputFormat,
            DebugSession session,
            java.util.function.Consumer<XsltTransformationResult.TransformationMessage> liveMessages,
            java.util.function.Function<String, String> moduleTexts) {

        if (session == null) {
            return transform(xmlContent, xsltContent, parameters, outputFormat);
        }

        // Streaming-mode guard
        if (xsltContent != null
                && (xsltContent.contains("xsl:stream") || xsltContent.contains("saxon:stream"))) {
            session.close();
            return XsltTransformationResult.error(
                    "Streaming mode (xsl:stream / saxon:stream) is incompatible with the debugger. "
                            + "Disable streaming or run without debug.");
        }

        long startTime = System.currentTimeMillis();
        XsltDebugTraceListener traceListener = new XsltDebugTraceListener(session);
        XsltDebugMessageListener messageListener = new XsltDebugMessageListener();
        messageListener.setSink(liveMessages);
        Processor processor = getDebugProcessor();

        try {
            TransformationContext context = new TransformationContext(xmlContent, xsltContent,
                    parameters, outputFormat);

            XsltExecutable executable;
            try {
                executable = compileForDebug(processor, xsltContent, xsltSystemId, messageListener, moduleTexts);
            } catch (StylesheetCompileException e) {
                return e.toResult();
            }

            XsltTransformer transformer = executable.load();
            configureTransformer(transformer, parameters, outputFormat, true);
            transformer.setTraceListener(traceListener);
            traceListener.setTraceSink(liveMessages);
            transformer.setMessageHandler(messageListener);
            transformer.setErrorReporter(error -> {
                messageListener.reportError(error);
                traceListener.onError(error); // "break on errors": pause with the failing state
            });
            recordDebugArtifacts(processor, transformer, session, xsltSystemId, inputSystemId);

            XdmNode sourceDoc;
            try {
                sourceDoc = parseXmlDocument(processor, xmlContent, inputSystemId);
            } catch (SaxonApiException e) {
                return inputFailure(e);
            }
            transformer.setInitialContextNode(sourceDoc);

            StringWriter outputWriter = new StringWriter();
            transformer.setDestination(processor.newSerializer(outputWriter));
            configureSerializer(transformer.getDestination(), outputFormat);
            // While paused the debugger can show what has been written so far.
            session.setOutputProbe(outputWriter::toString);
            session.setOutputLength(() -> outputWriter.getBuffer().length());

            TransformationProfile profile = new TransformationProfile();
            profile.startTransformation();
            try {
                transformer.transform();
            } catch (XsltDebugStopException stop) {
                logger.debug("Debug session stopped by user");
                profile.endTransformation();
                XsltTransformationResult stopped = XsltTransformationResult.error(
                        "Debug session stopped");
                stopped.setExecutionTime(System.currentTimeMillis() - startTime);
                stopped.setTransformationContext(context);
                return stopped;
            } catch (SaxonApiException | RuntimeException e) {
                // Saxon may hand the stop back wrapped (also in a plain RuntimeException)
                if (isDebugStop(e)) {
                    logger.debug("Debug session stopped by user (wrapped)");
                    XsltTransformationResult stopped = XsltTransformationResult.error(
                            "Debug session stopped");
                    stopped.setExecutionTime(System.currentTimeMillis() - startTime);
                    stopped.setTransformationContext(context);
                    return stopped;
                }
                throw e;
            }
            profile.endTransformation();
            profile.setOutputSize(outputWriter.toString().length());

            XsltTransformationResult result = XsltTransformationResult.success(
                    outputWriter.toString(), outputFormat, profile);
            result.setExecutionTime(System.currentTimeMillis() - startTime);
            result.setTransformationContext(context);
            result.setTemplateMatches(traceListener.getTemplateMatches());
            result.setTemplateProfile(traceListener.getTemplateProfile());
            result.setVariableValues(traceListener.getVariableValues());
            result.setCallStack(traceListener.getCallStack());
            result.setMessages(messageListener.getMessages());
            if (!messageListener.getWarnings().isEmpty()) {
                result.addAllWarnings(messageListener.getWarnings());
            }
            return result;

        } catch (SaxonApiException e) {
            logger.warn("XSLT transformation (debug) failed: {}", e.getMessage());
            return runtimeFailure(e);
        } catch (Exception e) {
            logger.error("Unexpected error during debug XSLT transformation", e);
            return XsltTransformationResult.error("Unexpected error: " + e.getMessage(), e);
        } finally {
            session.setOutputProbe(null);
            session.setOutputLength(null);
            // Mark session done so the UI re-enables Run-Debug
            if (session.getState() != DebugSession.State.STOPPED) {
                session.close();
            }
        }
    }

    /**
     * @return whether {@code e} is the debugger's Stop - itself or anywhere in its cause chain (Saxon
     *         wraps exceptions thrown from a trace listener, also in a plain {@code RuntimeException})
     */
    static boolean isDebugStop(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof XsltDebugStopException) {
                return true;
            }
        }
        return false;
    }

    /**
     * The result of {@link #transformSandboxed}.
     *
     * @param result          output, messages, or the failure with code, phase and line
     * @param resultDocuments every {@code xsl:result-document} by resolved URI, in the order they were opened —
     *                        none of them was written to disk
     * @param timedOut        the run was stopped at its deadline
     */
    public record SandboxedTransformation(XsltTransformationResult result, Map<String, String> resultDocuments,
                                          boolean timedOut) {
    }

    /**
     * Runs a stylesheet that may come from a model or an external agent, so that it cannot change anything:
     * see {@link XsltSandbox} for what is restricted. The stylesheet is compiled with tracing on every call
     * (no cache — an agent changes it between calls) so the deadline can be checked per instruction; when
     * it passes, the transformation unwinds on the calling thread and {@code timedOut} is set. Static and
     * dynamic errors are results with code, phase and line, as for {@link #transform}.
     *
     * @param readableRoots the folders {@code doc()}, {@code unparsed-text()}, {@code collection()},
     *                      {@code xsl:include} and {@code xsl:import} may read from
     */
    public SandboxedTransformation transformSandboxed(String xmlContent, String xmlBaseUri, String xsltContent,
                                                      String xsltSystemId, Map<String, Object> parameters,
                                                      OutputFormat outputFormat, java.time.Duration timeout,
                                                      List<java.nio.file.Path> readableRoots) {
        return transformSandboxed(xmlContent, xmlBaseUri, xsltContent, xsltSystemId, parameters, outputFormat, timeout,
                readableRoots, message -> false, null);
    }

    /**
     * As {@link #transformSandboxed(String, String, String, String, Map, OutputFormat, java.time.Duration, List)}, for a
     * stylesheet with messages that are no messages of its author (the probes of the example values). Such a message
     * is neither kept nor logged.
     *
     * @param probes gets every {@code xsl:message} first, on the calling thread; {@code true} when it was a probe
     * @param stop   asked for every instruction; {@code true} ends the run, which then is an error; nullable
     */
    public SandboxedTransformation transformSandboxed(String xmlContent, String xmlBaseUri, String xsltContent,
                                                      String xsltSystemId, Map<String, Object> parameters,
                                                      OutputFormat outputFormat, java.time.Duration timeout,
                                                      List<java.nio.file.Path> readableRoots,
                                                      java.util.function.Predicate<net.sf.saxon.s9api.Message> probes,
                                                      java.util.function.BooleanSupplier stop) {
        long start = System.nanoTime();
        long deadline = start + timeout.toNanos();
        Map<String, java.util.function.Supplier<String>> documents =
                java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<>());
        XsltDebugMessageListener messageListener = new XsltDebugMessageListener();
        XsltTransformationResult result;
        boolean timedOut = false;
        try {
            List<java.nio.file.Path> roots = XsltSandbox.realRoots(readableRoots);
            Processor processor = XsltSandbox.newProcessor();
            // before compiling: static expressions (static="yes", use-when) already read files while it compiles
            XsltSandbox.readOnlyWithin(processor, roots);
            XsltCompiler compiler = processor.newXsltCompiler();
            compiler.setXsltLanguageVersion("3.0");
            compiler.setCompileWithTracing(true);
            compiler.setResourceResolver(XsltSandbox.guard(compiler.getResourceResolver(), roots));
            List<XmlProcessingError> staticErrors = new ArrayList<>();
            compiler.setErrorReporter(collectStaticErrors(staticErrors, messageListener));
            StreamSource source = new StreamSource(new StringReader(xsltContent));
            if (xsltSystemId != null && !xsltSystemId.isBlank()) {
                source.setSystemId(xsltSystemId);
            }
            XsltExecutable executable;
            try {
                executable = compiler.compile(source);
            } catch (SaxonApiException e) {
                // only the stylesheet's own text places the errors: the sandbox reads no other file for them
                String main = xsltSystemId;
                return new SandboxedTransformation(compileFailure(staticErrors, e)
                        .withDiagnostics(org.fxt.freexmltoolkit.service.xslt.XsltErrors.diagnose(staticErrors, main,
                                uri -> uri == null || uri.equals(main) ? xsltContent : null))
                        .toResult(), Map.of(), false);
            }
            XsltSandbox.lockDown(processor);

            XsltTransformer transformer = executable.load();
            configureTransformer(transformer, parameters, outputFormat, false);
            transformer.setTraceListener(new XsltSandbox.DeadlineListener(deadline, stop, messageListener.traceSink()));
            transformer.setMessageHandler(message -> {
                if (!probes.test(message)) {
                    messageListener.accept(message);
                }
            });
            transformer.setTraceFunctionDestination(messageListener.traceLogger());
            transformer.setErrorReporter(messageListener::reportError);
            long[] budget = {XsltSandbox.MAX_OUTPUT_CHARS};
            transformer.setBaseOutputURI(xmlBaseUri != null && !xmlBaseUri.isBlank() ? xmlBaseUri
                    : xsltSystemId != null && !xsltSystemId.isBlank() ? xsltSystemId : "file:///sandbox/");
            XsltSandbox.resultDocumentsInMemory(processor, transformer, documents::put,
                    () -> new XsltSandbox.LimitedWriter(budget));
            XsltSandbox.readOnlyWithin(transformer, processor, roots);

            XdmNode sourceDoc;
            try {
                sourceDoc = parseXmlDocument(processor, xmlContent, xmlBaseUri);
            } catch (SaxonApiException e) {
                return new SandboxedTransformation(inputFailure(e), Map.of(), false);
            }
            transformer.setInitialContextNode(sourceDoc);
            XsltSandbox.LimitedWriter output = new XsltSandbox.LimitedWriter(budget); // NOPMD - in-memory writer, nothing to close
            transformer.setDestination(processor.newSerializer(output));
            configureSerializer(transformer.getDestination(), outputFormat, declaredOutput(executable));
            try {
                transformer.transform();
                result = XsltTransformationResult.success(output.toString(), outputFormat, new TransformationProfile());
            } catch (RuntimeException | SaxonApiException e) {
                if (XsltSandbox.causedBy(e, XsltSandbox.DeadlineExceeded.class)) {
                    timedOut = true;
                    result = XsltTransformationResult.timeout(timeout.toMillis());
                } else if (XsltSandbox.causedBy(e, XsltSandbox.Stopped.class)) {
                    result = XsltTransformationResult.error("The transformation was stopped", "cancelled",
                            XsltTransformationResult.PHASE_RUNTIME);
                } else if (XsltSandbox.causedBy(e, XsltSandbox.OutputLimitExceeded.class)) {
                    result = XsltTransformationResult.error("The transformation produced more than "
                            + XsltSandbox.MAX_OUTPUT_CHARS + " characters of output and was stopped",
                            null, XsltTransformationResult.PHASE_RUNTIME);
                } else if (e instanceof SaxonApiException saxon) {
                    result = runtimeFailure(saxon);
                } else {
                    throw e;
                }
            } catch (StackOverflowError e) {
                result = XsltTransformationResult.error("The transformation ran out of stack (endless recursion?)",
                        null, XsltTransformationResult.PHASE_RUNTIME);
            }
        } catch (java.io.IOException e) {
            result = XsltTransformationResult.error("A readable folder does not exist: " + e.getMessage());
        } catch (Exception e) {
            logger.warn("Unexpected failure in a sandboxed transformation: {}", e.getClass().getName());
            logger.debug("Sandboxed transformation failure", e);
            result = XsltTransformationResult.error("Unexpected error: " + e.getMessage(), e);
        }
        result.setExecutionTime((System.nanoTime() - start) / 1_000_000);
        result.setMessages(messageListener.getMessages());
        if (!messageListener.getWarnings().isEmpty()) {
            result.addAllWarnings(messageListener.getWarnings());
        }
        Map<String, String> texts = new java.util.LinkedHashMap<>();
        synchronized (documents) {
            documents.forEach((uri, text) -> texts.put(uri, text.get()));
        }
        return new SandboxedTransformation(result, java.util.Collections.unmodifiableMap(texts), timedOut);
    }

    /**
     * The result of {@link #profileTransformation}: the transformation result of the measured run and
     * its profile ({@code null} when the run failed).
     */
    public record ProfiledTransformation(XsltTransformationResult result, XsltProfile profile) {
    }

    /**
     * Runs an XSLT transformation with the profiler ({@link XsltProfilingTraceListener}): the
     * stylesheet is compiled once with tracing on the debug processor, run {@code warmupRuns}
     * times so the Java JIT compiler has warmed up, then once more measured.
     *
     * @param warmupRuns  runs before the measured one (0 to 10)
     * @param moduleTexts unsaved texts of included modules by normalized URI, or {@code null}
     */
    public ProfiledTransformation profileTransformation(String xmlContent, String inputSystemId, String xsltContent,
                                                        String xsltSystemId, Map<String, Object> parameters,
                                                        OutputFormat outputFormat, int warmupRuns,
                                                        java.util.function.Function<String, String> moduleTexts) {
        int warmups = Math.max(0, Math.min(warmupRuns, 10));
        long startTime = System.currentTimeMillis();
        Processor processor = getDebugProcessor();
        XsltDebugMessageListener messageListener = new XsltDebugMessageListener();
        try {
            XsltExecutable executable;
            try {
                executable = compileForDebug(processor, xsltContent, xsltSystemId, messageListener, moduleTexts);
            } catch (StylesheetCompileException e) {
                return new ProfiledTransformation(e.toResult(), null);
            }
            XdmNode sourceDoc;
            try {
                sourceDoc = parseXmlDocument(processor, xmlContent, inputSystemId);
            } catch (SaxonApiException e) {
                return new ProfiledTransformation(inputFailure(e), null);
            }
            String output = null;
            XsltProfilingTraceListener listener = null;
            long measured = 0;
            for (int run = 0; run <= warmups; run++) {
                XsltTransformer transformer = executable.load();
                configureTransformer(transformer, parameters, outputFormat, false);
                listener = new XsltProfilingTraceListener();
                transformer.setTraceListener(listener);
                XsltDebugMessageListener messages = run == warmups ? messageListener : new XsltDebugMessageListener();
                transformer.setMessageHandler(messages);
                transformer.setInitialContextNode(sourceDoc);
                StringWriter outputWriter = new StringWriter();
                transformer.setDestination(processor.newSerializer(outputWriter));
                configureSerializer(transformer.getDestination(), outputFormat);
                long t0 = System.nanoTime();
                transformer.transform();
                measured = System.nanoTime() - t0;
                output = outputWriter.toString();
            }
            XsltProfile profile = listener.profile(measured, warmups);
            TransformationProfile timing = new TransformationProfile();
            XsltTransformationResult result = XsltTransformationResult.success(output, outputFormat, timing);
            result.setExecutionTime(System.currentTimeMillis() - startTime);
            result.setTransformationTime(measured / 1_000_000);
            result.setInputSize(xmlContent.length());
            result.setMessages(messageListener.getMessages());
            if (!messageListener.getWarnings().isEmpty()) {
                result.addAllWarnings(messageListener.getWarnings());
            }
            return new ProfiledTransformation(result, profile);
        } catch (SaxonApiException e) {
            logger.warn("XSLT transformation (profile) failed: {}", e.getMessage());
            return new ProfiledTransformation(runtimeFailure(e), null);
        } catch (Exception e) {
            logger.error("Unexpected error during profiled XSLT transformation", e);
            return new ProfiledTransformation(XsltTransformationResult.error("Unexpected error: " + e.getMessage(), e), null);
        }
    }

    /**
     * Compiles an XQuery with tracing on {@code processor} (line numbers on), under the query file's
     * URI so relative module imports resolve; static errors go to {@code messages} as well.
     *
     * @throws StylesheetCompileException with "XQuery compilation failed", line and error code
     */
    private static XQueryExecutable compileXQueryForTracing(Processor processor, String xqueryContent,
                                                            String querySystemId, XsltDebugMessageListener messages)
            throws StylesheetCompileException {
        XQueryCompiler compiler = processor.newXQueryCompiler();
        compiler.setCompileWithTracing(true);
        if (querySystemId != null && !querySystemId.isBlank()) {
            compiler.setBaseURI(java.net.URI.create(querySystemId));
        }
        List<XmlProcessingError> staticErrors = new ArrayList<>();
        compiler.setErrorReporter(error -> {
            if (!error.isWarning()) {
                staticErrors.add(error);
            }
            messages.reportError(error);
        });
        try {
            return compiler.compile(xqueryContent == null ? "" : xqueryContent);
        } catch (SaxonApiException e) {
            XmlProcessingError first = staticErrors.isEmpty() ? null : staticErrors.get(0);
            String where = first == null ? at(e.getLineNumber(), -1) : at(first);
            String code = first != null && first.getErrorCode() != null
                    ? first.getErrorCode().getLocalName() : localCode(e.getErrorCode());
            throw new StylesheetCompileException("XQuery compilation failed" + where + bracket(code) + ": "
                    + (first != null ? first.getMessage() : e.getMessage()), code,
                    first != null ? lineOf(first) : e.getLineNumber(), e);
        }
    }

    /**
     * Runs an XQuery with the profiler ({@link XsltProfilingTraceListener}): the query is compiled
     * once with tracing on the debug processor, run {@code warmupRuns} times so the Java JIT compiler
     * has warmed up, then once more measured. User functions are the profile's components; the time
     * outside them is the root's, "(query body)".
     *
     * @param xmlContent        the context document, or {@code null} / blank for a query without one
     * @param inputSystemId     the context document's {@code file:} URI, or {@code null}
     * @param querySystemId     the query file's {@code file:} URI, or {@code null}
     * @param externalVariables external variables by name, or {@code null}
     * @param warmupRuns        runs before the measured one (0 to 10)
     */
    public ProfiledTransformation profileXQuery(String xmlContent, String inputSystemId, String xqueryContent,
                                                String querySystemId, Map<String, Object> externalVariables,
                                                OutputFormat outputFormat, int warmupRuns) {
        int warmups = Math.max(0, Math.min(warmupRuns, 10));
        long startTime = System.currentTimeMillis();
        Processor processor = getDebugProcessor();
        XsltDebugMessageListener messageListener = new XsltDebugMessageListener();
        try {
            XQueryExecutable executable;
            try {
                executable = compileXQueryForTracing(processor, xqueryContent, querySystemId, messageListener);
            } catch (StylesheetCompileException e) {
                XsltTransformationResult failure = e.toResult();
                failure.setMessages(messageListener.getMessages());
                return new ProfiledTransformation(failure, null);
            }
            XdmNode context = null;
            if (xmlContent != null && !xmlContent.isBlank()) {
                try {
                    context = parseXmlDocument(processor, xmlContent, inputSystemId);
                } catch (SaxonApiException e) {
                    return new ProfiledTransformation(inputFailure(e), null);
                }
            }
            OutputFormat format = detectXQueryOutputFormat(xqueryContent, outputFormat);
            String output = null;
            XsltProfilingTraceListener listener = null;
            long measured = 0;
            for (int run = 0; run <= warmups; run++) {
                XQueryEvaluator evaluator = executable.load();
                if (externalVariables != null) {
                    for (Map.Entry<String, Object> entry : externalVariables.entrySet()) {
                        evaluator.setExternalVariable(new QName(entry.getKey()), convertToXdmValue(entry.getValue()));
                    }
                }
                if (context != null) {
                    evaluator.setContextItem(context);
                }
                listener = new XsltProfilingTraceListener("(query body)");
                evaluator.setTraceListener(listener);
                if (run == warmups) {
                    evaluator.setErrorReporter(messageListener::reportError);
                }
                evaluator.setTraceFunctionDestination(new net.sf.saxon.lib.StandardLogger(new java.io.PrintStream(java.io.OutputStream.nullOutputStream())));
                StringWriter outputWriter = new StringWriter();
                Serializer serializer = processor.newSerializer(outputWriter);
                configureSerializer(serializer, format);
                long t0 = System.nanoTime();
                evaluator.run(serializer);
                measured = System.nanoTime() - t0;
                output = outputWriter.toString();
            }
            XsltProfile profile = listener.profile(measured, warmups);
            TransformationProfile timing = new TransformationProfile();
            timing.setOutputSize(output.length());
            XsltTransformationResult result = XsltTransformationResult.success(output, format, timing);
            result.setExecutionTime(System.currentTimeMillis() - startTime);
            result.setTransformationTime(measured / 1_000_000);
            result.setInputSize(xmlContent == null ? 0 : xmlContent.length());
            result.setMessages(messageListener.getMessages());
            return new ProfiledTransformation(result, profile);
        } catch (SaxonApiException e) {
            logger.warn("XQuery (profile) failed: {}", e.getMessage());
            XsltTransformationResult failure = runtimeFailure(e);
            failure.setMessages(messageListener.getMessages());
            return new ProfiledTransformation(failure, null);
        } catch (Exception e) {
            logger.error("Unexpected error during profiled XQuery run", e);
            return new ProfiledTransformation(XsltTransformationResult.error("Unexpected error: " + e.getMessage(), e), null);
        }
    }

    /**
     * Runs an XQuery under the interactive debugger: the query is compiled with tracing on the
     * debug processor (line numbers on), {@code session} gets every traced expression (FLWOR
     * {@code let} clauses, constructors, function calls) through an
     * {@link XsltDebugTraceListener}, so breakpoints, steps, variables, watches and "break on
     * errors" work as for XSLT. {@code fn:trace()} output goes to the messages.
     *
     * @param xmlContent    the context document, or {@code null} / blank for a query without one
     * @param inputSystemId the context document's {@code file:} URI, or {@code null}
     * @param querySystemId the query file's {@code file:} URI (breakpoints match it), or {@code null}
     */
    public XsltTransformationResult transformXQueryWithDebugSession(
            String xmlContent, String inputSystemId, String xqueryContent, String querySystemId,
            Map<String, Object> externalVariables, OutputFormat outputFormat, DebugSession session,
            java.util.function.Consumer<XsltTransformationResult.TransformationMessage> liveMessages) {
        long startTime = System.currentTimeMillis();
        XsltDebugTraceListener traceListener = new XsltDebugTraceListener(session);
        XsltDebugMessageListener messageListener = new XsltDebugMessageListener();
        messageListener.setSink(liveMessages);
        Processor processor = getDebugProcessor();
        try {
            XQueryExecutable executable;
            try {
                executable = compileXQueryForTracing(processor, xqueryContent, querySystemId, messageListener);
            } catch (StylesheetCompileException e) {
                XsltTransformationResult failure = XsltTransformationResult.error(e.getMessage(), e.code(), null);
                failure.setMessages(messageListener.getMessages());
                return failure;
            }
            XQueryEvaluator evaluator = executable.load();
            if (externalVariables != null) {
                for (Map.Entry<String, Object> entry : externalVariables.entrySet()) {
                    evaluator.setExternalVariable(new QName(entry.getKey()), convertToXdmValue(entry.getValue()));
                }
            }
            if (xmlContent != null && !xmlContent.isBlank()) {
                try {
                    evaluator.setContextItem(parseXmlDocument(processor, xmlContent, inputSystemId));
                } catch (SaxonApiException e) {
                    return inputFailure(e);
                }
            }
            evaluator.setTraceListener(traceListener);
            traceListener.setTraceSink(liveMessages);
            evaluator.setErrorReporter(error -> {
                messageListener.reportError(error);
                traceListener.onError(error); // "break on errors": pause with the failing state
            });
            evaluator.setTraceFunctionDestination(new net.sf.saxon.lib.Logger() {
                @Override
                public void println(String message, int severity) {
                    if (liveMessages != null) {
                        liveMessages.accept(new XsltTransformationResult.TransformationMessage("INFO", message, -1, "trace()"));
                    }
                }
            });

            OutputFormat format = detectXQueryOutputFormat(xqueryContent, outputFormat);
            StringWriter outputWriter = new StringWriter();
            Serializer serializer = processor.newSerializer(outputWriter);
            configureSerializer(serializer, format);
            session.setOutputProbe(outputWriter::toString);
            session.setOutputLength(() -> outputWriter.getBuffer().length());

            TransformationProfile profile = new TransformationProfile();
            profile.startTransformation();
            try {
                evaluator.run(serializer);
            } catch (XsltDebugStopException stop) {
                return XsltTransformationResult.error("Debug session stopped");
            } catch (SaxonApiException e) {
                if (isDebugStop(e)) {
                    return XsltTransformationResult.error("Debug session stopped");
                }
                XsltTransformationResult failure = runtimeFailure(e);
                failure.setMessages(messageListener.getMessages());
                return failure;
            }
            profile.endTransformation();
            profile.setOutputSize(outputWriter.toString().length());
            XsltTransformationResult result = XsltTransformationResult.success(outputWriter.toString(), format, profile);
            result.setExecutionTime(System.currentTimeMillis() - startTime);
            result.setCallStack(traceListener.getCallStack());
            result.setMessages(messageListener.getMessages());
            return result;
        } catch (RuntimeException e) {
            if (isDebugStop(e)) {
                return XsltTransformationResult.error("Debug session stopped");
            }
            logger.error("Unexpected error during debug XQuery run", e);
            return XsltTransformationResult.error("Unexpected error: " + e.getMessage());
        } finally {
            session.setOutputProbe(null);
            session.setOutputLength(null);
            if (session.getState() != DebugSession.State.STOPPED) {
                session.close();
            }
        }
    }

    /**
     * Lets the debugger show a run's secondary results and loaded documents: every
     * {@code xsl:result-document} is written to its own buffer (nothing goes to disk during a
     * debug run) and registered with the session; every document loaded through
     * {@code doc()} / {@code document()} and every {@code collection()} is recorded.
     */
    private static void recordDebugArtifacts(Processor processor, XsltTransformer transformer, DebugSession session,
                                             String xsltSystemId, String inputSystemId) {
        String currentBase = transformer.getUnderlyingController().getBaseOutputURI();
        if (currentBase == null || currentBase.isEmpty()) {
            // Relative result-document hrefs resolve against the input (or the stylesheet).
            transformer.setBaseOutputURI(inputSystemId != null && !inputSystemId.isBlank() ? inputSystemId
                    : xsltSystemId != null && !xsltSystemId.isBlank() ? xsltSystemId : "file:///debug-output/");
        }
        XsltSandbox.resultDocumentsInMemory(processor, transformer, session::addResultDocument, StringWriter::new);
        // Delegate to the secured resolver (remote references stay blocked, see SaxonResourceAccess).
        net.sf.saxon.lib.ResourceResolver controllerResolver = transformer.getUnderlyingController().getResourceResolver();
        net.sf.saxon.lib.ResourceResolver resolver = controllerResolver != null ? controllerResolver
                : processor.getUnderlyingConfiguration().getResourceResolver();
        String stylesheet = org.fxt.freexmltoolkit.debugger.SourceLocations.normalize(xsltSystemId);
        transformer.setResourceResolver(request -> {
            if (request.uri != null && !org.fxt.freexmltoolkit.debugger.SourceLocations.normalize(request.uri).equals(stylesheet)) {
                session.recordLoadedDocument(request.uri);
            }
            return resolver == null ? null : resolver.resolve(request);
        });
        var controller = transformer.getUnderlyingController();
        net.sf.saxon.lib.CollectionFinder finder = controller.getCollectionFinder();
        if (finder != null) {
            controller.setCollectionFinder((context, uri) -> {
                session.recordLoadedDocument("collection(" + (uri == null ? "" : uri) + ")");
                return finder.findCollection(context, uri);
            });
        }
    }

    /**
     * Compiles a stylesheet for an interactive debug run: tracing on, line numbers on (the
     * debug processor's configuration), systemId set so includes resolve and every module
     * reports its own location. Never cached — each debug run reflects the file as it is now.
     */
    private XsltExecutable compileForDebug(Processor processor, String xsltContent, String xsltSystemId,
                                           XsltDebugMessageListener messageListener,
                                           java.util.function.Function<String, String> moduleTexts)
            throws StylesheetCompileException {
        XsltCompiler compiler = processor.newXsltCompiler();
        compiler.setXsltLanguageVersion("3.0");
        if (moduleTexts != null) {
            // xsl:include / xsl:import of a module that is open in the editor: its (unsaved) text.
            net.sf.saxon.lib.ResourceResolver fallback = compiler.getResourceResolver();
            compiler.setResourceResolver(request -> {
                String text = request.uri == null ? null
                        : moduleTexts.apply(org.fxt.freexmltoolkit.debugger.SourceLocations.normalize(request.uri));
                if (text != null) {
                    StreamSource module = new StreamSource(new StringReader(text));
                    module.setSystemId(request.uri);
                    return module;
                }
                return fallback == null ? null : fallback.resolve(request);
            });
        }
        List<XmlProcessingError> staticErrors = new ArrayList<>();
        compiler.setErrorReporter(collectStaticErrors(staticErrors, messageListener));
        compiler.setCompileWithTracing(true);

        StreamSource source = new StreamSource(new StringReader(xsltContent));
        if (xsltSystemId != null && !xsltSystemId.isBlank()) {
            source.setSystemId(xsltSystemId);
        }
        try {
            return compiler.compile(source);
        } catch (SaxonApiException e) {
            StylesheetCompileException failure = compileFailure(staticErrors, e);
            logger.warn("Failed to compile XSLT stylesheet for debugging: {}", failure.getMessage());
            throw failure;
        }
    }

    /**
     * An error reporter that collects the static errors (de-duplicated by location, code and
     * message — Saxon may report the same error more than once) and optionally forwards
     * compile-time warnings to a message listener.
     */
    private static net.sf.saxon.lib.ErrorReporter collectStaticErrors(List<XmlProcessingError> staticErrors,
                                                                      XsltDebugMessageListener warnings) {
        return collectStaticErrors(staticErrors, warnings == null ? null
                : (java.util.function.Consumer<XmlProcessingError>) warnings::reportError);
    }

    private static net.sf.saxon.lib.ErrorReporter collectStaticErrors(List<XmlProcessingError> staticErrors,
            java.util.function.Consumer<XmlProcessingError> warnings) {
        java.util.Set<String> seenErrors = new java.util.HashSet<>();
        return error -> {
            if (error.isWarning()) {
                if (warnings != null) {
                    warnings.accept(error);
                }
            } else if (seenErrors.add(at(error) + bracket(localCode(error.getErrorCode()))
                    + error.getMessage())) {
                staticErrors.add(error);
            }
        };
    }

    /**
     * Compiles a stylesheet without running it (the live check of an XSLT editor): its static errors and warnings,
     * placed in its modules. Includes and imports resolve against {@code systemId}; a module whose text
     * {@code moduleTexts} knows (an open editor tab, by normalized path) is compiled with that text.
     *
     * @param systemId    the stylesheet's URI; nullable
     * @param moduleTexts text of an included / imported module by its normalized path, or {@code null}; nullable
     * @return the diagnostics, empty for a stylesheet without errors and warnings
     */
    public List<org.fxt.freexmltoolkit.service.xslt.XsltDiagnostic> checkStylesheet(String xslt, String systemId,
            java.util.function.Function<String, String> moduleTexts) {
        return checkStylesheetResult(xslt, systemId, moduleTexts).diagnostics();
    }

    /**
     * What {@link #checkStylesheetResult} found.
     *
     * @param diagnostics  the errors and warnings
     * @param notRunReason why the stylesheet could not be checked, or {@code null}: no diagnostics then means nothing
     */
    public record StylesheetCheck(List<org.fxt.freexmltoolkit.service.xslt.XsltDiagnostic> diagnostics,
                                  String notRunReason) {
        public boolean ran() {
            return notRunReason == null;
        }
    }

    /** As {@link #checkStylesheet}, additionally telling "no errors" from "could not be checked". */
    public StylesheetCheck checkStylesheetResult(String xslt, String systemId,
            java.util.function.Function<String, String> moduleTexts) {
        // nobody started this: static expressions of a stylesheet that is only open must not read other files
        XsltCompiler compiler = CheckProcessor.INSTANCE.newXsltCompiler();
        compiler.setXsltLanguageVersion("3.0");
        if (moduleTexts != null) {
            net.sf.saxon.lib.ResourceResolver fallback = compiler.getResourceResolver();
            compiler.setResourceResolver(request -> {
                String text = request.uri == null ? null
                        : moduleTexts.apply(org.fxt.freexmltoolkit.debugger.SourceLocations.normalize(request.uri));
                if (text != null) {
                    StreamSource module = new StreamSource(new StringReader(text));
                    module.setSystemId(request.uri);
                    return module;
                }
                return fallback == null ? null : fallback.resolve(request);
            });
        }
        List<XmlProcessingError> reported = new ArrayList<>();
        compiler.setErrorReporter(reported::add);
        StreamSource source = new StreamSource(new StringReader(xslt));
        if (systemId != null && !systemId.isBlank()) {
            source.setSystemId(systemId);
        }
        try {
            compiler.compile(source);
        } catch (SaxonApiException e) {
            if (reported.stream().noneMatch(r -> !r.isWarning())) {
                // nothing was reported (should not happen): the exception is the error
                return new StylesheetCheck(List.of(new org.fxt.freexmltoolkit.service.xslt.XsltDiagnostic(
                        localCode(e.getErrorCode()), false, e.getMessage(), systemId, null, e.getLineNumber(), -1, -1,
                        0, null, List.of())), null);
            }
        } catch (RuntimeException e) {
            logger.debug("Stylesheet check failed: {}", e.getMessage());
            return new StylesheetCheck(List.of(), "the stylesheet check failed (" + e.getClass().getSimpleName() + ")");
        }
        if (reported.stream().anyMatch(r -> SaxonResourceAccess.isNotRead(r.getMessage()))) {
            // only a run can tell
            return new StylesheetCheck(List.of(), "the stylesheet reads a file while it is compiled, which the check does "
                    + "not do");
        }
        return new StylesheetCheck(diagnose(reported, systemId, xslt, moduleTexts), null);
    }

    /** The processor of {@link #checkStylesheet}, created with the first check. */
    private static final class CheckProcessor {
        private static final Processor INSTANCE = create();

        private static Processor create() {
            Processor processor = SaxonResourceAccess.selfContainedProcessor();
            Configuration config = processor.getUnderlyingConfiguration();
            config.setLineNumbering(true);
            config.setConfigurationProperty(Feature.ALLOW_EXTERNAL_FUNCTIONS, getInstance().saxonProcessor
                    .getUnderlyingConfiguration().getBooleanProperty(Feature.ALLOW_EXTERNAL_FUNCTIONS));
            return processor;
        }
    }

    /** Places reported errors in the module texts: the main stylesheet's, open ones, else read from file. */
    private static List<org.fxt.freexmltoolkit.service.xslt.XsltDiagnostic> diagnose(List<XmlProcessingError> errors,
            String systemId, String xslt, java.util.function.Function<String, String> moduleTexts) {
        Map<String, String> read = new HashMap<>();
        return org.fxt.freexmltoolkit.service.xslt.XsltErrors.diagnose(errors, systemId, uri -> {
            if (uri == null || systemId != null && uri.equals(systemId)) {
                return xslt;
            }
            if (moduleTexts != null) {
                String open = moduleTexts.apply(org.fxt.freexmltoolkit.debugger.SourceLocations.normalize(uri));
                if (open != null) {
                    return open;
                }
            }
            return read.computeIfAbsent(uri, u -> {
                try {
                    // in the module's own encoding (BOM, XML declaration, single-byte fallback), like the editor
                    return u.startsWith("file:") ? org.fxt.freexmltoolkit.controls.shell.editor.TextEncoding.read(
                            java.nio.file.Path.of(java.net.URI.create(u))).text() : null;
                } catch (java.io.IOException | RuntimeException e) {
                    return null;
                }
            });
        });
    }

    /**
     * Transform with live preview capabilities (for interactive development)
     */
    public XsltTransformationResult liveTransform(String xmlContent, String xsltContent,
                                                  Map<String, Object> parameters, OutputFormat outputFormat,
                                                  boolean enableLiveDebugging) {

        // Enable debugging for live transformation
        boolean originalDebugging = this.enableDebugging;
        this.enableDebugging = enableLiveDebugging;

        try {
            XsltTransformationResult result = transform(xmlContent, xsltContent, parameters, outputFormat);

            // Add live debugging information if enabled
            if (enableLiveDebugging && result.isSuccess()) {
                enhanceResultWithDebuggingInfo(result);
            }

            return result;

        } finally {
            this.enableDebugging = originalDebugging;
        }
    }

    // ========== XQuery Transformation Methods ==========

    /**
     * Execute XQuery against XML content with full profiling.
     * Supports XQuery 3.1 features via Saxon.
     *
     * @param xmlContent   The XML source document (can be null for XQuery that doesn't require input)
     * @param xqueryContent The XQuery script to execute
     * @param externalVariables External variables to pass to the XQuery
     * @param outputFormat The desired output format
     * @return The transformation result with output and profiling data
     */
    public XsltTransformationResult transformXQuery(String xmlContent, String xqueryContent,
                                                     Map<String, Object> externalVariables, OutputFormat outputFormat) {
        return transformXQuery(xmlContent, null, xqueryContent, null, externalVariables, outputFormat);
    }

    /**
     * Like {@link #transformXQuery(String, String, Map, OutputFormat)} for a query and an input
     * that come from files: {@code querySystemId} (the query's {@code file:} URI) becomes the
     * static base URI, so relative {@code import module … at "…"} locations and
     * {@code doc()}/{@code resolve-uri()} calls resolve against the query's folder;
     * {@code inputSystemId} gives the context document its base URI. Either may be {@code null}.
     */
    public XsltTransformationResult transformXQuery(String xmlContent, String inputSystemId,
                                                     String xqueryContent, String querySystemId,
                                                     Map<String, Object> externalVariables, OutputFormat outputFormat) {
        return evaluateXQuery(xmlContent, inputSystemId, xqueryContent, querySystemId, externalVariables,
                outputFormat, XQueryOptions.DEFAULT).result();
    }

    /**
     * How {@link #evaluateXQuery} runs a query beyond {@link #transformXQuery}.
     *
     * @param namespaces              prefixes declared in the static context before the query's own prolog
     *                                (which wins); nullable
     * @param defaultElementNamespace the default namespace for element names, or {@code null}
     * @param keepResult              evaluate once into a value kept in the outcome (with a line-numbered document)
     *                                instead of streaming to the serializer
     * @param stop                    asked while the query runs; {@code true} stops it (the query is then compiled
     *                                with tracing); nullable
     * @param deadlineNanos           {@link System#nanoTime()} after which the run stops, or 0 for none
     */
    public record XQueryOptions(Map<String, String> namespaces, String defaultElementNamespace, boolean keepResult,
                                java.util.function.BooleanSupplier stop, long deadlineNanos) {
        /** As {@link #transformXQuery}: nothing declared, streamed, no time limit. */
        public static final XQueryOptions DEFAULT = new XQueryOptions(null, null, false, null, 0);

        boolean stoppable() {
            return stop != null || deadlineNanos != 0;
        }
    }

    /**
     * A run of {@link #evaluateXQuery}: the result as {@link #transformXQuery} returns it, plus the context
     * document and the result value when {@link XQueryOptions#keepResult()} was set (else {@code null}).
     *
     * @param cancelled the run was stopped by {@link XQueryOptions#stop()}
     * @param timedOut  the run was stopped at {@link XQueryOptions#deadlineNanos()}
     */
    public record XQueryOutcome(XsltTransformationResult result, XdmNode document, XdmValue value, boolean cancelled,
                                boolean timedOut) {
    }

    /**
     * Runs an XQuery like {@link #transformXQuery(String, String, String, String, Map, OutputFormat)}, optionally
     * keeping the result value (so a caller builds a table or locates hits without running the query again),
     * with declared namespaces and a way to stop it.
     */
    public XQueryOutcome evaluateXQuery(String xmlContent, String inputSystemId, String xqueryContent,
                                        String querySystemId, Map<String, Object> externalVariables,
                                        OutputFormat outputFormat, XQueryOptions options) {
        long startTime = System.currentTimeMillis();
        boolean located = querySystemId != null && !querySystemId.isBlank();
        XQueryOptions opts = options == null ? XQueryOptions.DEFAULT : options;
        XdmNode sourceDoc = null;
        // fn:trace() lines, returned with the result (success or failure)
        XsltDebugMessageListener traces = new XsltDebugMessageListener();

        try {
            logger.debug("Starting XQuery transformation with {} output format", outputFormat);

            // Compile XQuery
            XQueryCompiler xqueryCompiler = saxonProcessor.newXQueryCompiler();
            if (located) {
                xqueryCompiler.setBaseURI(java.net.URI.create(querySystemId));
            }
            if (opts.namespaces() != null) {
                opts.namespaces().forEach(xqueryCompiler::declareNamespace);
            }
            if (opts.defaultElementNamespace() != null) {
                xqueryCompiler.declareNamespace("", opts.defaultElementNamespace());
            }
            if (opts.stoppable()) {
                xqueryCompiler.setCompileWithTracing(true); // the stop check runs as a trace listener
            }

            // Detect output method from XQuery declare option statements
            OutputFormat effectiveFormat = detectXQueryOutputFormat(xqueryContent, outputFormat);

            // the same text at another location resolves its imports differently; declared namespaces and
            // tracing change the compiled query as well
            String cacheKey = "xquery_" + xqueryContent.hashCode() + (located ? "_" + querySystemId : "")
                    + (opts.namespaces() == null ? "" : "_ns" + opts.namespaces().hashCode())
                    + (opts.defaultElementNamespace() == null ? "" : "_dns" + opts.defaultElementNamespace())
                    + (opts.stoppable() ? "_traced" : "");
            XQueryExecutable executable = compiledXQueries.get(cacheKey);

            if (executable == null) {
                logger.debug("Compiling XQuery script");
                executable = xqueryCompiler.compile(xqueryContent);
                compiledXQueries.put(cacheKey, executable);
                cleanupXQueryCache();
            } else {
                logger.debug("Using cached XQuery executable");
            }

            // Create evaluator
            XQueryEvaluator evaluator = executable.load();
            if (opts.stoppable()) {
                evaluator.setTraceListener(new XsltSandbox.DeadlineListener(opts.deadlineNanos(), opts.stop(),
                        traces.traceSink()));
            }
            evaluator.setTraceFunctionDestination(traces.traceLogger());

            // Set external variables
            if (externalVariables != null && !externalVariables.isEmpty()) {
                for (Map.Entry<String, Object> entry : externalVariables.entrySet()) {
                    QName varName = new QName(entry.getKey());
                    XdmValue varValue = convertToXdmValue(entry.getValue());
                    evaluator.setExternalVariable(varName, varValue);
                }
            }

            // Set context item (input XML) if provided. A non-well-formed context
            // document must not abort a query that doesn't depend on it (e.g. a
            // collection()/doc()-based query): degrade gracefully and run without a
            // context item, logging a warning instead.
            SaxonApiException contextFailure = null;
            if (xmlContent != null && !xmlContent.trim().isEmpty()) {
                try {
                    sourceDoc = opts.keepResult()
                            ? parseXmlDocument(saxonProcessor, xmlContent, inputSystemId, true)
                            : parseXmlDocument(saxonProcessor, xmlContent, inputSystemId);
                    evaluator.setContextItem(sourceDoc);
                } catch (SaxonApiException contextEx) {
                    contextFailure = contextEx;
                    logger.warn("XQuery context document is not well-formed; running the query without a "
                            + "context item. Queries that rely on collection()/doc() are unaffected. Cause: {}",
                            contextEx.getMessage());
                }
            }

            // Execute XQuery and serialize result
            StringWriter outputWriter = new StringWriter();
            Serializer serializer = saxonProcessor.newSerializer(outputWriter);
            java.util.Properties declared = declaredOutput(executable);
            configureSerializer(serializer, effectiveFormat, declared);

            // Transform with profiling
            TransformationProfile profile = new TransformationProfile();
            profile.startTransformation();

            XdmValue value = null;
            try {
                if (opts.keepResult()) {
                    value = evaluator.evaluate();
                    serializer.serializeXdmValue(value);
                } else {
                    evaluator.run(serializer);
                }
            } catch (SaxonApiException e) {
                if (contextFailure != null && "XPDY0002".equals(localCode(e.getErrorCode()))) {
                    // the query needed the document, which is not well-formed: that is the error to show,
                    // not "the context item is absent"
                    contextFailure.addSuppressed(e);
                    throw contextFailure;
                }
                if (!isUnserializableItemError(e)) {
                    throw e;
                }
                // A top-level attribute, namespace node, map, array or function item has no XML
                // serialization (SENR0001); show it the way the adaptive method writes it.
                outputWriter = new StringWriter();
                serializer = saxonProcessor.newSerializer(outputWriter);
                configureSerializer(serializer, effectiveFormat, declared);
                serializer.setOutputProperty(Serializer.Property.METHOD, "adaptive");
                serializer.setOutputProperty(Serializer.Property.ITEM_SEPARATOR, "\n");
                if (value == null) {
                    value = evaluator.evaluate();
                }
                serializer.serializeXdmValue(value);
            }

            profile.endTransformation();
            profile.setOutputSize(outputWriter.toString().length());

            // Create successful result
            XsltTransformationResult result = XsltTransformationResult.success(
                    outputWriter.toString(), effectiveFormat, profile);

            result.setExecutionTime(System.currentTimeMillis() - startTime);
            result.setMessages(traces.getMessages());

            logger.debug("XQuery transformation completed in {}ms, output size: {} characters",
                    result.getExecutionTime(), result.getOutputContent().length());

            return new XQueryOutcome(result, sourceDoc, opts.keepResult() ? value : null, false, false);

        } catch (SaxonApiException | RuntimeException e) {
            if (XsltSandbox.causedBy(e, XsltSandbox.Stopped.class)) {
                return new XQueryOutcome(XsltTransformationResult.error("XQuery cancelled", "cancelled", null),
                        sourceDoc, null, true, false);
            }
            if (XsltSandbox.causedBy(e, XsltSandbox.DeadlineExceeded.class)) {
                return new XQueryOutcome(XsltTransformationResult.error("XQuery stopped at the time limit",
                        "timeout", null), sourceDoc, null, false, true);
            }
            if (e instanceof SaxonApiException sae) {
                // A Saxon error is the query's or the data's (its code reaches the action event through
                // the result); logged without the throwable so the log bridge does not count it again.
                logger.warn("XQuery transformation failed: {}", sae.getMessage());
                XsltTransformationResult failed = XsltTransformationResult.error(
                        "XQuery execution failed: " + sae.getMessage(), localCode(sae.getErrorCode()), null);
                failed.setCause(sae); // its locator gives the query line and column for display
                failed.setMessages(traces.getMessages()); // trace() lines up to the failure help find it
                return new XQueryOutcome(failed, sourceDoc, null, false, false);
            }
            logger.error("Unexpected error during XQuery transformation", e);
            return new XQueryOutcome(XsltTransformationResult.error("Unexpected error: " + e.getMessage(), e),
                    sourceDoc, null, false, false);
        } catch (Exception e) {
            logger.error("Unexpected error during XQuery transformation", e);
            return new XQueryOutcome(XsltTransformationResult.error("Unexpected error: " + e.getMessage(), e),
                    sourceDoc, null, false, false);
        }
    }

    /**
     * A parameter a stylesheet declares ({@code xsl:param} at the top level) or an external variable of a query.
     *
     * @param name     the name; {@code {uri}local} when it is in a namespace
     * @param type     the declared type, e.g. {@code xs:integer} or {@code xs:string*}; {@code item()*} without one
     * @param required whether a value must be supplied (no default)
     */
    public record DeclaredParameter(String name, String type, boolean required) {
    }

    /**
     * The parameters a stylesheet declares, from its compiled form (the compile cache is used).
     *
     * @return the parameters in name order; empty when the stylesheet does not compile
     */
    public List<DeclaredParameter> stylesheetParameters(String xslt, String systemId) {
        try {
            TransformationContext context = new TransformationContext("", xslt, Map.of(), OutputFormat.XML,
                    systemId, null);
            XsltExecutable executable = compileStylesheet(xslt, context);
            List<DeclaredParameter> out = new ArrayList<>();
            executable.getGlobalParameters().forEach((name, details) -> {
                var type = details.getUnderlyingDeclaredType();
                out.add(new DeclaredParameter(name.getClarkName(), type == null ? "item()*" : type.toString(),
                        details.isRequired()));
            });
            out.sort(java.util.Comparator.comparing(DeclaredParameter::name));
            return out;
        } catch (StylesheetCompileException | RuntimeException e) {
            return List.of();
        }
    }

    /**
     * The external variables a query declares ({@code declare variable $x external}), with their types and whether
     * they have a default.
     *
     * @return the variables in declaration order; empty when the query does not compile
     */
    public List<DeclaredParameter> queryVariables(String query, String querySystemId) {
        try {
            XQueryCompiler compiler = saxonProcessor.newXQueryCompiler();
            if (querySystemId != null && !querySystemId.isBlank()) {
                compiler.setBaseURI(java.net.URI.create(querySystemId));
            }
            XQueryExecutable executable = compiler.compile(query);
            List<DeclaredParameter> out = new ArrayList<>();
            var variables = executable.getUnderlyingCompiledQuery().getMainModule().getModuleVariables();
            while (variables.hasNext()) {
                var variable = variables.next();
                if (variable instanceof net.sf.saxon.expr.instruct.GlobalParam param) {
                    var type = param.getRequiredType();
                    out.add(new DeclaredParameter(param.getVariableQName().getClarkName(),
                            type == null ? "item()*" : type.toString(), param.isRequiredParam()));
                }
            }
            out.sort(java.util.Comparator.comparing(DeclaredParameter::name));
            return out;
        } catch (SaxonApiException | RuntimeException e) {
            return List.of();
        }
    }

    /**
     * A text value that does not fit the atomic type its parameter declares, named: "Parameter $count: "many" is not
     * a valid xs:integer" (Saxon's own message names only the type).
     *
     * @return the failure, or {@code null} when every value fits
     */
    static XsltTransformationResult parameterMismatch(XsltExecutable executable, Map<String, Object> parameters) {
        if (parameters == null || parameters.isEmpty()) {
            return null;
        }
        Map<QName, XsltExecutable.ParameterDetails> declared;
        try {
            declared = executable.getGlobalParameters();
        } catch (RuntimeException e) {
            return null;
        }
        for (var entry : parameters.entrySet()) {
            if (!(entry.getValue() instanceof String text)) {
                continue;
            }
            XsltExecutable.ParameterDetails details;
            try {
                details = declared.get(new QName(entry.getKey()));
            } catch (RuntimeException e) {
                continue;
            }
            net.sf.saxon.s9api.ItemType type = details == null ? null : details.getDeclaredItemType();
            if (type == null || !(type.getUnderlyingItemType() instanceof net.sf.saxon.type.AtomicType)
                    || type.equals(net.sf.saxon.s9api.ItemType.ANY_ATOMIC_VALUE)
                    || type.equals(net.sf.saxon.s9api.ItemType.STRING)
                    || type.equals(net.sf.saxon.s9api.ItemType.UNTYPED_ATOMIC)) {
                continue;
            }
            try {
                new XdmAtomicValue(text, type);
            } catch (SaxonApiException | RuntimeException e) {
                return XsltTransformationResult.error("Parameter $" + entry.getKey() + ": \"" + text
                        + "\" is not a valid " + type + " [XTTE0590]", "XTTE0590", XsltTransformationResult.PHASE_RUNTIME);
            }
        }
        return null;
    }

    /**
     * Saxon's execution plan of a query ({@code XQueryExecutable.explain}): the expression tree after
     * optimization, as indented XML.
     *
     * @param querySystemId the query's location (resolves {@code import module}); nullable
     * @param namespaces    prefixes to declare (the document's, as a run declares them); nullable
     * @throws SaxonApiException when the query does not compile
     */
    public String explainXQuery(String query, String querySystemId, Map<String, String> namespaces,
                                String defaultElementNamespace) throws SaxonApiException {
        XQueryCompiler compiler = saxonProcessor.newXQueryCompiler();
        if (querySystemId != null && !querySystemId.isBlank()) {
            compiler.setBaseURI(java.net.URI.create(querySystemId));
        }
        if (namespaces != null) {
            namespaces.forEach(compiler::declareNamespace);
        }
        if (defaultElementNamespace != null) {
            compiler.declareNamespace("", defaultElementNamespace);
        }
        return plan(compiler.compile(query)::explain);
    }

    /**
     * Saxon's execution plan of a stylesheet ({@code XsltExecutable.explain}): every template and function after
     * optimization, as indented XML.
     *
     * @param systemId the stylesheet's location (resolves includes and imports); nullable
     * @throws SaxonApiException when the stylesheet does not compile
     */
    public String explainXslt(String xslt, String systemId) throws SaxonApiException {
        XsltCompiler compiler = saxonProcessor.newXsltCompiler();
        compiler.setXsltLanguageVersion("3.0");
        StreamSource source = new StreamSource(new StringReader(xslt));
        if (systemId != null && !systemId.isBlank()) {
            source.setSystemId(systemId);
        }
        return plan(compiler.compile(source)::explain);
    }

    private interface Explainer {
        void explain(Destination destination) throws SaxonApiException;
    }

    private String plan(Explainer explainer) throws SaxonApiException {
        StringWriter writer = new StringWriter();
        Serializer serializer = saxonProcessor.newSerializer(writer);
        serializer.setOutputProperty(Serializer.Property.METHOD, "xml");
        serializer.setOutputProperty(Serializer.Property.INDENT, "yes");
        serializer.setOutputProperty(Serializer.Property.OMIT_XML_DECLARATION, "yes");
        explainer.explain(serializer);
        return writer.toString();
    }

    /**
     * Quick XQuery transformation with default settings
     */
    public XsltTransformationResult quickXQueryTransform(String xmlContent, String xqueryContent) {
        return transformXQuery(xmlContent, xqueryContent, new HashMap<>(), OutputFormat.XML);
    }

    /**
     * Validate XQuery syntax without executing it.
     *
     * @param xqueryContent The XQuery script to validate
     * @return Validation result message
     */
    public String validateXQuery(String xqueryContent) {
        try {
            XQueryCompiler xqueryCompiler = saxonProcessor.newXQueryCompiler();
            xqueryCompiler.compile(xqueryContent);
            return "XQuery is valid and compiles successfully.";
        } catch (SaxonApiException e) {
            return "XQuery validation failed: " + e.getMessage();
        }
    }

    /**
     * Detect output format from XQuery declare option statements.
     * Looks for patterns like: declare option output:method "html";
     */
    private OutputFormat detectXQueryOutputFormat(String xqueryContent, OutputFormat defaultFormat) {
        if (xqueryContent == null) {
            return defaultFormat;
        }

        // Pattern to match: declare option output:method "html/xml/text/json";
        Pattern methodPattern = Pattern.compile(
                "declare\\s+option\\s+output:method\\s+[\"']([^\"']+)[\"']",
                Pattern.CASE_INSENSITIVE);

        Matcher matcher = methodPattern.matcher(xqueryContent);
        if (matcher.find()) {
            String method = matcher.group(1).toLowerCase();
            return switch (method) {
                case "html" -> OutputFormat.HTML;
                case "xhtml" -> OutputFormat.XHTML;
                case "text" -> OutputFormat.TEXT;
                case "json" -> OutputFormat.JSON;
                default -> OutputFormat.XML;
            };
        }

        return defaultFormat;
    }

    /**
     * Cleanup XQuery cache when it exceeds the limit
     */
    private void cleanupXQueryCache() {
        if (compiledXQueries.size() > 100) {
            Iterator<String> iterator = compiledXQueries.keySet().iterator();
            for (int i = 0; i < 20 && iterator.hasNext(); i++) {
                iterator.next();
                iterator.remove();
            }
            logger.debug("XQuery cache cleanup performed");
        }
    }

    // ========== Batch XQuery Transformation ==========

    /**
     * Execute XQuery against multiple XML files using Saxon's collection() function.
     * The XQuery can use collection() to access all provided files.
     *
     * @param xmlFiles          List of XML files to process
     * @param xqueryContent     The XQuery script (can use collection() to access files)
     * @param externalVariables External variables to pass to XQuery
     * @param outputFormat      Desired output format
     * @return BatchTransformationResult with combined and per-file results
     */
    public BatchTransformationResult transformXQueryBatch(
            List<java.io.File> xmlFiles,
            String xqueryContent,
            Map<String, Object> externalVariables,
            OutputFormat outputFormat) {

        long startTime = System.currentTimeMillis();
        BatchTransformationResult result = new BatchTransformationResult();
        result.setTotalFiles(xmlFiles.size());
        result.setOutputFormat(outputFormat);

        if (xmlFiles == null || xmlFiles.isEmpty()) {
            result.setSuccess(false);
            result.setErrorMessage("No XML files provided for batch processing");
            return result;
        }

        if (xqueryContent == null || xqueryContent.isBlank()) {
            result.setSuccess(false);
            result.setErrorMessage("XQuery content is empty");
            return result;
        }

        try {
            // Detect output format from XQuery declarations
            OutputFormat effectiveFormat = detectXQueryOutputFormat(xqueryContent, outputFormat);

            // Configure the collection finder to provide our files
            XmlFileCollectionResolver collectionResolver = new XmlFileCollectionResolver(xmlFiles);

            // Set the collection finder on the processor's configuration
            // This is required for collection() to work in XQuery
            saxonProcessor.getUnderlyingConfiguration().setCollectionFinder(collectionResolver);

            // Also set the default collection URI
            saxonProcessor.getUnderlyingConfiguration().setDefaultCollection(
                    XmlFileCollectionResolver.DEFAULT_COLLECTION_URI);

            // Create XQuery compiler
            XQueryCompiler xqueryCompiler = saxonProcessor.newXQueryCompiler();

            // Set base URI for resolving relative paths
            if (!xmlFiles.isEmpty()) {
                java.io.File firstFile = xmlFiles.get(0);
                xqueryCompiler.setBaseURI(firstFile.getParentFile().toURI());
            }

            // Compile the XQuery
            XQueryExecutable executable = xqueryCompiler.compile(xqueryContent);
            XQueryEvaluator evaluator = executable.load();

            // Set external variables
            if (externalVariables != null) {
                for (Map.Entry<String, Object> entry : externalVariables.entrySet()) {
                    evaluator.setExternalVariable(
                            new net.sf.saxon.s9api.QName(entry.getKey()),
                            new XdmAtomicValue(entry.getValue().toString()));
                }
            }

            // Execute the XQuery and get the result
            XdmValue xdmResult = evaluator.evaluate();

            // Serialize the result
            java.io.StringWriter output = new java.io.StringWriter();
            Serializer serializer = saxonProcessor.newSerializer(output);
            serializer.setOutputProperty(Serializer.Property.METHOD, effectiveFormat.getSaxonMethod());
            serializer.setOutputProperty(Serializer.Property.INDENT, "yes");
            serializer.setOutputProperty(Serializer.Property.OMIT_XML_DECLARATION,
                    effectiveFormat == OutputFormat.XML ? "no" : "yes");

            if (effectiveFormat == OutputFormat.HTML || effectiveFormat == OutputFormat.XHTML) {
                serializer.setOutputProperty(Serializer.Property.HTML_VERSION, "5");
            }

            // Serialize each item in the result
            serializer.serializeXdmValue(xdmResult);

            String combinedOutput = output.toString();
            result.setCombinedOutput(combinedOutput);
            result.setSuccess(true);
            result.setSuccessCount(xmlFiles.size());

            logger.info("Batch XQuery transformation completed: {} files processed", xmlFiles.size());

        } catch (SaxonApiException e) {
            // A Saxon error is the query's or the data's (its code reaches the action event through
            // the result); logged without the throwable so the log bridge does not count it again.
            logger.warn("Batch XQuery transformation failed: {}", e.getMessage());
            result.setSuccess(false);
            result.setErrorMessage("XQuery execution failed: " + e.getMessage());

        } catch (Exception e) {
            logger.error("Unexpected error during batch XQuery transformation", e);
            result.setSuccess(false);
            result.setErrorMessage("Unexpected error: " + e.getMessage());
        }

        result.setTotalExecutionTime(System.currentTimeMillis() - startTime);
        return result;
    }

    // ========== Stylesheet Compilation and Caching ==========

    private XsltExecutable compileStylesheet(String xsltContent, TransformationContext context)
            throws StylesheetCompileException {
        return compileStylesheet(xsltContent, context, null);
    }

    /**
     * @param warningsOut receives the compiler's warnings as diagnostics (only when the stylesheet is compiled now,
     *                    not taken from the cache); nullable
     */
    private XsltExecutable compileStylesheet(String xsltContent, TransformationContext context,
                                             List<org.fxt.freexmltoolkit.service.xslt.XsltDiagnostic> warningsOut)
            throws StylesheetCompileException {
        String cacheKey = context.getStylesheetCacheKey();

        // Use separate cache key for debug compilations (tracing enabled)
        if (enableDebugging) {
            cacheKey = cacheKey + "_debug";
        }

        // Check cache first
        XsltExecutable cached = compiledStylesheets.get(cacheKey);
        if (cached != null) {
            logger.debug("Using cached XSLT executable for stylesheet (debug={})", enableDebugging);
            return cached;
        }

        logger.debug("Compiling XSLT stylesheet (debug={})", enableDebugging);

        // Create a new compiler instance for this compilation
        XsltCompiler compiler = saxonProcessor.newXsltCompiler();
        compiler.setXsltLanguageVersion("3.0");
        // Collect the static errors: the SaxonApiException thrown by compile() only says
        // "Errors were reported during stylesheet compilation" — the reasons and locations
        // are delivered to the error reporter.
        List<XmlProcessingError> staticErrors = new ArrayList<>();
        List<XmlProcessingError> warnings = new ArrayList<>();
        compiler.setErrorReporter(collectStaticErrors(staticErrors, warnings::add));

        // CRITICAL: Enable tracing when debugging is enabled
        // This is required for TraceListener to receive events
        if (enableDebugging) {
            compiler.setCompileWithTracing(true);
            logger.debug("Tracing enabled for XSLT compilation");
        }

        StreamSource source = new StreamSource(new StringReader(xsltContent));
        if (context.getXsltSystemId() != null && !context.getXsltSystemId().isBlank()) {
            source.setSystemId(context.getXsltSystemId());
        }
        XsltExecutable executable;
        try {
            executable = compiler.compile(source);
        } catch (SaxonApiException e) {
            List<XmlProcessingError> all = new ArrayList<>(staticErrors);
            all.addAll(warnings);
            StylesheetCompileException failure = compileFailure(staticErrors, e)
                    .withDiagnostics(diagnose(all, context.getXsltSystemId(), xsltContent, null));
            logger.warn("Failed to compile XSLT stylesheet: {}", failure.getMessage());
            throw failure;
        }
        if (warningsOut != null && !warnings.isEmpty()) {
            warningsOut.addAll(diagnose(warnings, context.getXsltSystemId(), xsltContent, null));
        }

        // Cache compiled stylesheet
        compiledStylesheets.put(cacheKey, executable);

        // Cleanup old cache entries
        cleanupCache();

        logger.debug("XSLT stylesheet compiled and cached successfully");
        return executable;

    }

    // ========== Failure reporting ==========

    /** Maximum number of static errors listed in a compile-failure message. */
    static final int MAX_REPORTED_COMPILE_ERRORS = 5;

    /** A stylesheet had static errors; carries the formatted, user-facing failure. */
    static final class StylesheetCompileException extends Exception {
        private final String code;
        private final int line;

        StylesheetCompileException(String message, String code) {
            this(message, code, -1);
        }

        StylesheetCompileException(String message, String code, int line) {
            this(message, code, line, null);
        }

        StylesheetCompileException(String message, String code, int line, Throwable cause) {
            super(message, cause);
            this.code = code;
            this.line = line;
        }

        /** The errors (and warnings) placed in the stylesheet's modules. */
        private transient List<org.fxt.freexmltoolkit.service.xslt.XsltDiagnostic> diagnostics = List.of();

        StylesheetCompileException withDiagnostics(List<org.fxt.freexmltoolkit.service.xslt.XsltDiagnostic> found) {
            this.diagnostics = found == null ? List.of() : found;
            return this;
        }

        XsltTransformationResult toResult() {
            XsltTransformationResult result = XsltTransformationResult.error(getMessage(), code,
                    XsltTransformationResult.PHASE_COMPILE, line);
            result.setDiagnostics(diagnostics);
            return result;
        }

        String code() {
            return code;
        }
    }

    /**
     * Builds the compile failure from the reported static errors (reason, line/column and
     * error code of each), falling back to the exception when nothing was reported.
     */
    static StylesheetCompileException compileFailure(List<XmlProcessingError> errors, SaxonApiException e) {
        if (errors.isEmpty()) {
            String code = localCode(e.getErrorCode());
            return new StylesheetCompileException("XSLT compile error" + at(e.getLineNumber(), -1)
                    + bracket(code) + ": " + e.getMessage(), code, e.getLineNumber());
        }
        XmlProcessingError first = errors.getFirst();
        String code = localCode(first.getErrorCode());
        if (errors.size() == 1) {
            return new StylesheetCompileException("XSLT compile error" + at(first) + bracket(code)
                    + ": " + first.getMessage(), code, lineOf(first));
        }
        StringBuilder sb = new StringBuilder("XSLT stylesheet has ").append(errors.size())
                .append(" compile errors:");
        errors.stream().limit(MAX_REPORTED_COMPILE_ERRORS).forEach(error -> sb.append("\n  -")
                .append(at(error)).append(bracket(localCode(error.getErrorCode())))
                .append(": ").append(error.getMessage()));
        if (errors.size() > MAX_REPORTED_COMPILE_ERRORS) {
            sb.append("\n  … and ").append(errors.size() - MAX_REPORTED_COMPILE_ERRORS).append(" more");
        }
        return new StylesheetCompileException(sb.toString(), code, lineOf(first));
    }

    private static int lineOf(XmlProcessingError error) {
        return error.getLocation() == null ? -1 : error.getLocation().getLineNumber();
    }

    /** The input document is not well-formed. */
    private static XsltTransformationResult inputFailure(SaxonApiException e) {
        String code = localCode(e.getErrorCode());
        return XsltTransformationResult.error("Input XML is not well-formed" + bracket(code) + ": "
                + e.getMessage(), code, XsltTransformationResult.PHASE_INPUT, e.getLineNumber());
    }

    /** The transformation raised a dynamic error. */
    static XsltTransformationResult runtimeFailure(SaxonApiException e) {
        String code = localCode(e.getErrorCode());
        XsltTransformationResult result = XsltTransformationResult.error("Transformation failed"
                + at(e.getLineNumber(), -1) + bracket(code) + ": " + e.getMessage(), code,
                XsltTransformationResult.PHASE_RUNTIME, e.getLineNumber());
        if (code == null) {
            // no processor code: keep the exception so TransformRunner.failureOf can find a code
            // deeper in the chain or report its stack signature (telemetry saw only "error")
            result.setCause(e);
        }
        return result;
    }

    private static String at(XmlProcessingError error) {
        var location = error.getLocation();
        return location == null ? "" : at(location.getLineNumber(), location.getColumnNumber());
    }

    private static String at(int line, int column) {
        if (line <= 0) {
            return "";
        }
        return column > 0 ? " at line " + line + ", column " + column : " at line " + line;
    }

    private static String bracket(String code) {
        return code == null ? "" : " [" + code + "]";
    }

    static String localCode(QName code) {
        return code == null ? null : code.getLocalName();
    }

    static XdmNode parseXmlDocument(Processor processor, String xmlContent, String baseUri)
            throws SaxonApiException {
        return parseXmlDocument(processor, xmlContent, baseUri, false);
    }

    /** As {@link #parseXmlDocument(Processor, String, String)}, optionally with line numbers on the nodes. */
    static XdmNode parseXmlDocument(Processor processor, String xmlContent, String baseUri, boolean lineNumbers)
            throws SaxonApiException {
        DocumentBuilder builder = processor.newDocumentBuilder();
        builder.setLineNumbering(lineNumbers);
        StreamSource source = new StreamSource(new StringReader(sanitizeXmlPrologue(xmlContent)));
        if (baseUri != null && !baseUri.isBlank()) {
            source.setSystemId(baseUri);
        }
        return builder.build(source);
    }

    /**
     * Removes a leading UTF-8 BOM and any whitespace that precedes an XML
     * declaration, so that a document whose {@code <?xml ?>} declaration is not at
     * the very first byte still parses. A blank line or BOM in front of the
     * declaration is a common copy/paste or editor artifact and would otherwise
     * trigger {@code SXXP0003 — processing instruction target "xml" is not allowed}.
     * <p>
     * Whitespace before a root element that has <em>no</em> declaration is legal
     * prolog content and is deliberately left untouched.
     *
     * @param xmlContent the raw XML text (may be {@code null})
     * @return the sanitized text, or the original value for {@code null}/empty input
     */
    static String sanitizeXmlPrologue(String xmlContent) {
        if (xmlContent == null || xmlContent.isEmpty()) {
            return xmlContent;
        }
        String result = xmlContent;
        // Strip a leading UTF-8 BOM (U+FEFF).
        if (result.charAt(0) == '﻿') {
            result = result.substring(1);
        }
        // If an XML declaration follows leading whitespace, move it to the front.
        int i = 0;
        while (i < result.length() && Character.isWhitespace(result.charAt(i))) {
            i++;
        }
        if (i > 0 && result.regionMatches(true, i, "<?xml", 0, 5)) {
            result = result.substring(i);
        }
        return result;
    }

    private void configureTransformer(XsltTransformer transformer, Map<String, Object> parameters,
                                      OutputFormat outputFormat) throws SaxonApiException {
        configureTransformer(transformer, parameters, outputFormat, enableDebugging);
    }

    private void configureTransformer(XsltTransformer transformer, Map<String, Object> parameters,
                                      OutputFormat outputFormat, boolean debug) throws SaxonApiException {

        // Set parameters
        if (parameters != null && !parameters.isEmpty()) {
            for (Map.Entry<String, Object> entry : parameters.entrySet()) {
                QName paramName = new QName(entry.getKey());
                XdmValue paramValue = convertToXdmValue(entry.getValue());
                transformer.setParameter(paramName, paramValue);
            }
        }

        // Set output method
        transformer.setParameter(new QName("method"), new XdmAtomicValue(outputFormat.getSaxonMethod()));

        // Configure for debugging if enabled
        if (debug) {
            // Add debugging configuration
            transformer.setParameter(new QName("debug-mode"), new XdmAtomicValue(true));
        }
    }

    /** @return whether the failure is SENR0001: an item the chosen output method cannot serialize */
    static boolean isUnserializableItemError(SaxonApiException e) {
        return e.getErrorCode() != null && "SENR0001".equals(e.getErrorCode().getLocalName());
    }

    /**
     * How results are serialized where the stylesheet or query does not say ({@code xsl:output},
     * {@code declare option output:…}): indented, with or without an XML declaration. The shell sets it from the
     * Transform panel; the command line keeps {@link OutputOptions#DEFAULT}.
     */
    public record OutputOptions(boolean indent, boolean omitXmlDeclaration) {
        /** Indented, with an XML declaration (the behaviour before the options existed). */
        public static final OutputOptions DEFAULT = new OutputOptions(true, false);
    }

    private volatile OutputOptions outputOptions = OutputOptions.DEFAULT;

    /** Sets {@link OutputOptions} for later runs ({@code null} = {@link OutputOptions#DEFAULT}). */
    public void setOutputOptions(OutputOptions options) {
        this.outputOptions = options == null ? OutputOptions.DEFAULT : options;
    }

    /** @return the current {@link OutputOptions} */
    public OutputOptions getOutputOptions() {
        return outputOptions;
    }

    private void configureSerializer(Destination destination, OutputFormat outputFormat) {
        configureSerializer(destination, outputFormat, null);
    }

    /**
     * Sets the output properties of a run. The method is always {@code outputFormat}'s. When the stylesheet or query
     * declares that same method, the properties it declares win (its {@code indent}, {@code doctype-…},
     * {@code html-version}, {@code encoding}, {@code omit-xml-declaration}), since explicit serializer properties
     * would override them; otherwise the defaults and {@link #outputOptions} apply.
     *
     * @param declared the serialization properties the stylesheet / query declares, or {@code null}
     */
    private void configureSerializer(Destination destination, OutputFormat outputFormat, java.util.Properties declared) {
        if (!(destination instanceof Serializer serializer)) {
            return;
        }
        java.util.Properties own = declaresMethod(declared, outputFormat) ? declared : new java.util.Properties();
        OutputOptions options = outputOptions;
        serializer.setOutputProperty(Serializer.Property.METHOD, outputFormat.getSaxonMethod());
        if (own.getProperty("indent") == null) {
            serializer.setOutputProperty(Serializer.Property.INDENT, options.indent() ? "yes" : "no");
        }
        if (own.getProperty("encoding") == null) {
            serializer.setOutputProperty(Serializer.Property.ENCODING, "UTF-8");
        }
        switch (outputFormat) {
            case HTML, XHTML -> {
                if (own.getProperty("doctype-public") == null && own.getProperty("doctype-system") == null
                        && own.getProperty("html-version") == null) {
                    serializer.setOutputProperty(Serializer.Property.DOCTYPE_PUBLIC,
                            "-//W3C//DTD XHTML 1.0 Transitional//EN");
                    serializer.setOutputProperty(Serializer.Property.DOCTYPE_SYSTEM,
                            "http://www.w3.org/TR/xhtml1/DTD/xhtml1-transitional.dtd");
                }
            }
            case JSON -> serializer.setOutputProperty(Serializer.Property.MEDIA_TYPE, "application/json");
            case TEXT -> serializer.setOutputProperty(Serializer.Property.OMIT_XML_DECLARATION, "yes");
            default -> {
                if (options.omitXmlDeclaration() && own.getProperty("omit-xml-declaration") == null) {
                    serializer.setOutputProperty(Serializer.Property.OMIT_XML_DECLARATION, "yes");
                }
            }
        }
    }

    /** @return whether {@code declared} (nullable) names {@code format}'s method; no method declared means XML */
    static boolean declaresMethod(java.util.Properties declared, OutputFormat format) {
        if (declared == null) {
            return false;
        }
        String method = declared.getProperty("method");
        return method == null ? format == OutputFormat.XML : method.equals(format.getSaxonMethod());
    }

    /** The serialization properties a compiled stylesheet declares (its unnamed {@code xsl:output}); nullable. */
    private static java.util.Properties declaredOutput(XsltExecutable executable) {
        try {
            return executable.getUnderlyingCompiledStylesheet().getDeclaredSerializationProperties().getProperties();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The serialization properties a compiled query declares ({@code declare option output:…}); nullable. */
    private static java.util.Properties declaredOutput(XQueryExecutable executable) {
        try {
            return executable.getUnderlyingCompiledQuery().getExecutable().getPrimarySerializationProperties()
                    .getProperties();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private XdmValue convertToXdmValue(Object value) {
        if (value == null) {
            return XdmEmptySequence.getInstance();
        } else if (value instanceof String text) {
            // as the Saxon command line binds name=value: untyped, so a parameter declared as="xs:integer" (or
            // xs:date, xs:boolean, …) receives the value converted to its type; an undeclared type stays text-like
            try {
                return new XdmAtomicValue(text, net.sf.saxon.s9api.ItemType.UNTYPED_ATOMIC);
            } catch (SaxonApiException e) {
                return new XdmAtomicValue(text);
            }
        } else if (value instanceof Number) {
            return new XdmAtomicValue(value.toString());
        } else if (value instanceof Boolean) {
            return new XdmAtomicValue((Boolean) value);
        } else {
            return new XdmAtomicValue(value.toString());
        }
    }

    // ========== Debugging and Profiling ==========

    private void enhanceResultWithDebuggingInfo(XsltTransformationResult result) {
        try {
            // Add template matching information
            List<TemplateMatchInfo> templateMatches = extractTemplateMatchingInfo(result);
            result.setTemplateMatches(templateMatches);

            // Add variable information
            Map<String, Object> variableValues = extractVariableValues(result);
            result.setVariableValues(variableValues);

            // Add call stack information
            List<String> callStack = extractCallStack(result);
            result.setCallStack(callStack);

        } catch (Exception e) {
            logger.warn("Failed to enhance result with debugging info", e);
        }
    }

    /**
     * Extracts template matching information from the transformation result.
     * Returns the template matches that were collected during transformation
     * via the {@link XsltDebugTraceListener}.
     *
     * @param result the transformation result containing collected debug data
     * @return list of template match information, or empty list if no data available
     */
    private List<TemplateMatchInfo> extractTemplateMatchingInfo(XsltTransformationResult result) {
        List<TemplateMatchInfo> matches = result.getTemplateMatches();
        return matches != null ? matches : new ArrayList<>();
    }

    /**
     * Extracts variable values from the transformation result.
     * Returns the variable values that were collected during transformation
     * via the {@link XsltDebugTraceListener}.
     *
     * @param result the transformation result containing collected debug data
     * @return map of variable names to values, or empty map if no data available
     */
    private Map<String, Object> extractVariableValues(XsltTransformationResult result) {
        Map<String, Object> variables = result.getVariableValues();
        return variables != null ? variables : new HashMap<>();
    }

    /**
     * Extracts the call stack from the transformation result.
     * Returns the call stack history that was collected during transformation
     * via the {@link XsltDebugTraceListener}.
     *
     * @param result the transformation result containing collected debug data
     * @return list of call stack entries, or empty list if no data available
     */
    private List<String> extractCallStack(XsltTransformationResult result) {
        List<String> callStack = result.getCallStack();
        return callStack != null ? callStack : new ArrayList<>();
    }

    // ========== Cache Management ==========

    private void cleanupCache() {
        if (compiledStylesheets.size() > 100) { // Limit cache size
            // Remove oldest entries (simplified LRU)
            Iterator<String> iterator = compiledStylesheets.keySet().iterator();
            for (int i = 0; i < 20 && iterator.hasNext(); i++) {
                iterator.next();
                iterator.remove();
            }
            logger.debug("XSLT cache cleanup performed");
        }
    }

    /**
     * Clear all cached stylesheets and XQueries
     */
    public void clearCache() {
        compiledStylesheets.clear();
        compiledXQueries.clear();
        profileCache.clear();
        logger.info("XSLT and XQuery cache cleared");
    }

    /**
     * Get transformation statistics
     */
    public TransformationStatistics getStatistics() {
        TransformationStatistics stats = new TransformationStatistics();
        stats.setCachedStylesheets(compiledStylesheets.size());
        stats.setCachedXQueries(compiledXQueries.size());
        stats.setProfiledTransformations(profileCache.size());
        stats.setXsltVersion("3.0");
        stats.setXqueryVersion("3.1");
        stats.setSaxonVersion(saxonProcessor.getSaxonProductVersion());
        return stats;
    }

    // ========== Configuration Methods ==========

    public void setProfilingEnabled(boolean enabled) {
        this.enableProfiling = enabled;
        logger.debug("XSLT profiling {}", enabled ? "enabled" : "disabled");
    }

    public void setDebuggingEnabled(boolean enabled) {
        this.enableDebugging = enabled;
        logger.debug("XSLT debugging {}", enabled ? "enabled" : "disabled");
    }

    public void setTransformationTimeout(long timeoutMs) {
        logger.debug("XSLT transformation timeout set to {}ms", timeoutMs);
    }

    public void shutdown() {
        executorService.shutdown();
        clearCache();
        logger.info("XSLT Transformation Engine shut down");
    }

    // ========== Inner Classes ==========

    /**
     * Transformation context for caching and debugging
     */
    public static class TransformationContext {
        private final String xmlContent;
        private final String xsltContent;
        private final Map<String, Object> parameters;
        private final OutputFormat outputFormat;
        private final LocalDateTime createdAt;
        /** The stylesheet's location (file URI) for include resolution, or {@code null}. */
        private final String xsltSystemId;
        /** The source document's base URI for relative {@code document()} calls, or {@code null}. */
        private final String xmlBaseUri;

        public TransformationContext(String xmlContent, String xsltContent,
                                     Map<String, Object> parameters, OutputFormat outputFormat) {
            this(xmlContent, xsltContent, parameters, outputFormat, null, null);
        }

        public TransformationContext(String xmlContent, String xsltContent,
                                     Map<String, Object> parameters, OutputFormat outputFormat,
                                     String xsltSystemId, String xmlBaseUri) {
            this.xmlContent = xmlContent;
            this.xsltContent = xsltContent;
            this.parameters = parameters != null ? new HashMap<>(parameters) : new HashMap<>();
            this.outputFormat = outputFormat;
            this.createdAt = LocalDateTime.now();
            this.xsltSystemId = xsltSystemId;
            this.xmlBaseUri = xmlBaseUri;
        }

        public String getCacheKey() {
            return "transform_" + xsltContent.hashCode() + "_" +
                    parameters.hashCode() + "_" + outputFormat.name();
        }

        public String getStylesheetCacheKey() {
            // Same text at another location resolves includes differently — keep them apart.
            return "stylesheet_" + xsltContent.hashCode()
                    + (xsltSystemId == null ? "" : "_" + xsltSystemId.hashCode());
        }

        public String getXsltSystemId() {
            return xsltSystemId;
        }

        public String getXmlBaseUri() {
            return xmlBaseUri;
        }

        // Getters
        public String getXmlContent() {
            return xmlContent;
        }

        public String getXsltContent() {
            return xsltContent;
        }

        public Map<String, Object> getParameters() {
        return parameters == null ? java.util.Collections.emptyMap() : java.util.Collections.unmodifiableMap(parameters);
        }

        public OutputFormat getOutputFormat() {
            return outputFormat;
        }

        public LocalDateTime getCreatedAt() {
            return createdAt;
        }
    }

    /**
     * Template matching information for debugging
     * @param pattern The template match pattern
     * @param name The template name (if any)
     * @param lineNumber The line number in the stylesheet
     * @param executionTime The execution time in nanoseconds
     */
    public record TemplateMatchInfo(String pattern, String name, int lineNumber, long executionTime) {
    }

    /**
     * Profile of one template rule, named template or function over a whole run
     * @param name       the match pattern ({@code match="…"}), template name or {@code name#arity}
     * @param kind       "Template rule", "Named template" or "Function"
     * @param lineNumber the declaration's line in the stylesheet
     * @param calls      number of invocations
     * @param totalNanos inclusive time of all invocations (nested calls count in their callers too)
     */
    public record TemplateProfileEntry(String name, String kind, int lineNumber, int calls, long totalNanos) {
    }

    /**
     * Transformation statistics
     */
    public static class TransformationStatistics {
        private int cachedStylesheets;
        private int cachedXQueries;
        private int profiledTransformations;
        private String xsltVersion;
        private String xqueryVersion;
        private String saxonVersion;

        // Getters and Setters
        public int getCachedStylesheets() {
            return cachedStylesheets;
        }

        public void setCachedStylesheets(int cachedStylesheets) {
            this.cachedStylesheets = cachedStylesheets;
        }

        public int getCachedXQueries() {
            return cachedXQueries;
        }

        public void setCachedXQueries(int cachedXQueries) {
            this.cachedXQueries = cachedXQueries;
        }

        public int getProfiledTransformations() {
            return profiledTransformations;
        }

        public void setProfiledTransformations(int profiledTransformations) {
            this.profiledTransformations = profiledTransformations;
        }

        public String getXsltVersion() {
            return xsltVersion;
        }

        public void setXsltVersion(String xsltVersion) {
            this.xsltVersion = xsltVersion;
        }

        public String getXqueryVersion() {
            return xqueryVersion;
        }

        public void setXqueryVersion(String xqueryVersion) {
            this.xqueryVersion = xqueryVersion;
        }

        public String getSaxonVersion() {
            return saxonVersion;
        }

        public void setSaxonVersion(String saxonVersion) {
            this.saxonVersion = saxonVersion;
        }
    }
}
