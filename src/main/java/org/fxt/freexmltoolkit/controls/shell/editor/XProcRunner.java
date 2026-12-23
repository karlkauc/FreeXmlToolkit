package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import javax.xml.transform.stream.StreamSource;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.XsltTransformationEngine;

import com.xmlcalabash.XmlCalabash;
import com.xmlcalabash.datamodel.DeclareStepInstruction;
import com.xmlcalabash.documents.XProcDocument;
import com.xmlcalabash.exceptions.XProcException;
import com.xmlcalabash.io.DocumentWriter;
import com.xmlcalabash.runtime.XProcPipeline;
import com.xmlcalabash.runtime.api.RuntimePort;
import com.xmlcalabash.util.BufferingReceiver;

import net.sf.saxon.s9api.XdmNode;

/**
 * UI-free XProc 3.0 pipeline execution via XML Calabash: runs a pipeline (the
 * active {@code .xpl} document's text) against an optional primary-input XML
 * document and returns the serialized result. Errors are returned as
 * {@code "ERROR: …"} text rather than thrown, so the OUTPUT panel can show them
 * directly — mirroring {@link TransformRunner}.
 *
 * <p>All XML Calabash API usage is confined to this class (plus the smoke test
 * pinning the call sequence, {@code XmlCalabashSmokeTest}) because upstream
 * declares the Calabash API unstable. A fresh {@link XmlCalabash} instance is
 * created per run — thread-safety of a shared instance is undocumented, and the
 * instantiation cost is acceptable for an explicit user action.</p>
 */
public final class XProcRunner {

    private XProcRunner() {
    }

    /**
     * Serialized primary-output text (or {@code "ERROR: …"}) plus the detected output format.
     *
     * @param failure telemetry classification of a failed run, {@code null} when it succeeded
     */
    public record Result(String text, XsltTransformationEngine.OutputFormat format,
                         org.fxt.freexmltoolkit.service.telemetry.QueryFailure failure) {
        public Result(String text, XsltTransformationEngine.OutputFormat format) {
            this(text, format, null);
        }

        public boolean isError() {
            return text.startsWith("ERROR:");
        }
    }

    /**
     * Runs an XProc 3.0 pipeline.
     *
     * <p>The pipeline's static base URI is the backing file's URI when available, so
     * relative {@code href}s ({@code p:document}, {@code p:xslt} stylesheets, Schematron
     * files) resolve against the pipeline's directory. Untitled pipelines resolve
     * relative hrefs against the working directory.</p>
     *
     * @param pipelineText the {@code .xpl} source (live editor text, possibly unsaved)
     * @param pipelineFile the backing file, or {@code null} for untitled documents
     * @param inputXmlText in-memory primary-input XML (open-document target), or {@code null}
     * @param inputXmlFile file-system primary-input target, or {@code null}; at most one
     *                     of the two is non-null — both {@code null} runs the pipeline
     *                     unbound (fine for self-contained pipelines)
     * @return the serialized primary output, or an {@code "ERROR: …"} result
     */
    /**
     * A Calabash instance whose {@code p:http-request} (its own HTTP client) uses the proxy from the
     * settings; document loading goes through the JVM-wide proxy settings of the HTTP service.
     */
    static XmlCalabash newCalabash() {
        return newCalabash(true, false);
    }

    /**
     * @param unrestricted {@code false} blocks network loads (see {@link XProcSecurity})
     * @param checkOnly    the pipeline is parsed but not run ({@link #check}): always restricted
     */
    static XmlCalabash newCalabash(boolean unrestricted, boolean checkOnly) {
        com.xmlcalabash.XmlCalabashBuilder builder = new com.xmlcalabash.XmlCalabashBuilder();

        try {
            var connection = org.fxt.freexmltoolkit.di.ServiceRegistry.get(
                    org.fxt.freexmltoolkit.service.ConnectionService.class);
            if (connection != null) {
                connection.xprocProxies().forEach(builder.getProxies()::put);
            }
        } catch (RuntimeException e) {
            org.apache.logging.log4j.LogManager.getLogger(XProcRunner.class)
                    .debug("No proxy for XProc: {}", e.toString());
        }
        if (!unrestricted || checkOnly) {
            XProcSecurity.restrict(builder, checkOnly);      // after the user's proxy: replaces it
        }
        return builder.build();
    }

    public static Result runPipeline(String pipelineText, File pipelineFile,
                                     String inputXmlText, File inputXmlFile) {
        try {
            boolean unrestricted = XProcSecurity.unrestricted();
            if (!unrestricted) {
                List<String> refused = XProcSecurity.restrictedSteps(pipelineText, pipelineFile);
                if (!refused.isEmpty()) {
                    return error(XProcSecurity.refusal(refused),
                            org.fxt.freexmltoolkit.service.telemetry.QueryFailure.invalidInput("xproc.restricted_step"));
                }
            }
            XmlCalabash calabash = newCalabash(unrestricted, false);

            StreamSource pipelineSource = new StreamSource(new StringReader(pipelineText));
            pipelineSource.setSystemId(baseUriFor(pipelineFile));
            DeclareStepInstruction decl = calabash.newXProcParser().parse(pipelineSource);
            XProcPipeline exec = decl.getExecutable();
            if (!unrestricted) {
                XProcSecurity.guardSteps(exec);
            }

            RuntimePort inputPort = primaryInputPort(exec);
            if (inputPort != null) {
                if (inputXmlText != null || inputXmlFile != null) {
                    exec.input(inputPort.getName(), buildInputDocument(calabash, exec,
                            inputXmlText, inputXmlFile, pipelineFile));
                } else if (inputPort.getDefaultBindings().isEmpty()) {
                    return error(I18n.t("XProcRunner.the-pipeline-declares-an-input", inputPort.getName()),
                            org.fxt.freexmltoolkit.service.telemetry.QueryFailure.invalidInput("xproc.no_input"));
                }
            }

            BufferingReceiver receiver = new BufferingReceiver();
            exec.setReceiver(receiver);
            exec.run();

            List<XProcDocument> outputs = primaryOutputDocuments(exec, receiver);
            if (outputs.isEmpty()) {
                return new Result("(the pipeline produced no output documents)",
                        XsltTransformationEngine.OutputFormat.TEXT);
            }
            return new Result(serialize(outputs), detectFormat(outputs.getFirst()));
        } catch (XProcException e) {
            // p:http-request & co. behind a proxy: why the connection failed and what to do, not Java's bare message
            String message = org.fxt.freexmltoolkit.service.NetworkErrors.isNetworkFailure(e)
                    ? "[" + e.getError().getCode() + "] " + org.fxt.freexmltoolkit.service.NetworkErrors.describe(e)
                    : xprocMessage(e);
            return error(XProcSecurity.unrestricted() ? message : XProcSecurity.explain(message),
                    org.fxt.freexmltoolkit.service.telemetry.QueryFailure.ofCode(e.getError().getCode().toString()));
        } catch (Throwable t) {
            String message = org.fxt.freexmltoolkit.service.NetworkErrors.isNetworkFailure(t)
                    ? org.fxt.freexmltoolkit.service.NetworkErrors.describe(t)
                    : t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
            return error(XProcSecurity.unrestricted() ? message : XProcSecurity.explain(message),
                    org.fxt.freexmltoolkit.service.telemetry.QueryFailure.of(t));
        }
    }

    /**
     * A finding of {@link #check}: a line of the pipeline (0 = not in this text), a message, and
     * whether it is only a warning.
     */
    public record Finding(int line, int column, String message, boolean warning) {
    }

    /**
     * Checks a pipeline without running it: XML Calabash parses and compiles it (static errors -
     * unknown steps, ports and options, wrong connections, bad expressions - with their line;
     * Calabash stops at the first), and steps the restrictions refuse or the bundled engine does
     * not have are named. Nothing is read from the network and no step runs.
     *
     * @param pipelineText the {@code .xpl} source
     * @param pipelineFile the backing file (relative imports), or {@code null}
     */
    public static List<Finding> check(String pipelineText, File pipelineFile) {
        List<Finding> findings = new java.util.ArrayList<>();
        boolean unrestricted = XProcSecurity.unrestricted();
        if (!unrestricted) {
            for (String step : XProcSecurity.restrictedSteps(pipelineText, pipelineFile)) {
                findings.add(new Finding(stepLine(pipelineText, step), 0, XProcSecurity.refusal(List.of(step)), true));
            }
        }
        for (String step : org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.XProcCatalog.UNAVAILABLE_STEPS) {
            int line = stepLine(pipelineText, step);
            if (line > 0) {
                findings.add(new Finding(line, 0, I18n.t("XProcRunner.step-not-available", "p:" + step), true));
            }
        }
        try {
            XmlCalabash calabash = newCalabash(unrestricted, true);
            StreamSource pipelineSource = new StreamSource(new StringReader(pipelineText));
            String systemId = baseUriFor(pipelineFile);
            pipelineSource.setSystemId(systemId);
            calabash.newXProcParser().parse(pipelineSource).getExecutable();
        } catch (XProcException e) {
            if (causedByUnreadFile(e)) {
                return findings; // a static expression needs a file: only a run can tell
            }
            var location = e.getError().getErrorLocation();
            boolean here = location != null && location.getBaseUri() != null
                    && location.getBaseUri().toString().equals(baseUriFor(pipelineFile));
            int line = here ? Math.max(0, location.getLineNumber()) : 0;
            String message = xprocMessage(e);
            if (location != null && !here && location.getBaseUri() != null) {
                message = message + " (" + location.getBaseUri() + ":" + location.getLineNumber() + ")";
            }
            findings.add(new Finding(line, here ? Math.max(0, location.getColumnNumber()) : 0, message, false));
        } catch (Throwable t) {
            findings.add(new Finding(0, 0, t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName(), false));
        }
        return findings;
    }

    private static boolean causedByUnreadFile(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (org.fxt.freexmltoolkit.service.SaxonResourceAccess.isNotRead(t.getMessage())) {
                return true;
            }
        }
        return false;
    }

    /** @return the line of the first {@code <prefix:step} element in the text, or 0 */
    private static int stepLine(String text, String step) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("<(?:[\\w.-]+:)?" + java.util.regex.Pattern.quote(step)
                + "[\\s/>]").matcher(text);
        if (!m.find()) {
            return 0;
        }
        int line = 1;
        for (int i = 0; i < m.start(); i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }

    private static Result error(String message, org.fxt.freexmltoolkit.service.telemetry.QueryFailure failure) {
        return new Result("ERROR: " + message, XsltTransformationEngine.OutputFormat.TEXT, failure);
    }

    /** Formats an {@link XProcException} as {@code "[err:XC0050] message"}. */
    private static String xprocMessage(XProcException e) {
        String code = e.getError().getCode().toString();
        String message = e.getMessage() != null ? e.getMessage() : "XProc error";
        return message.contains(code) ? message : "[" + code + "] " + message;
    }

    private static String baseUriFor(File pipelineFile) {
        File base = pipelineFile != null
                ? pipelineFile.getAbsoluteFile()
                : new File(System.getProperty("user.dir"), "untitled.xpl").getAbsoluteFile();
        return base.toURI().toString();
    }

    /**
     * @return the pipeline's primary input port (explicit {@code primary="true"} or the
     *         single declared input), or {@code null} when the pipeline declares no inputs
     */
    private static RuntimePort primaryInputPort(XProcPipeline exec) {
        Map<String, RuntimePort> inputs = exec.getInputManifold();
        return inputs.values().stream().filter(RuntimePort::getPrimary).findFirst()
                .orElseGet(() -> inputs.size() == 1 ? inputs.values().iterator().next() : null);
    }

    private static XProcDocument buildInputDocument(XmlCalabash calabash, XProcPipeline exec,
                                                    String inputXmlText, File inputXmlFile,
                                                    File pipelineFile) throws Exception {
        StreamSource source;
        if (inputXmlFile != null) {
            source = new StreamSource(inputXmlFile);
        } else {
            source = new StreamSource(new StringReader(inputXmlText));
            File dir = pipelineFile != null ? pipelineFile.getAbsoluteFile().getParentFile()
                    : new File(System.getProperty("user.dir"));
            source.setSystemId(new File(dir, "input.xml").toURI().toString());
        }
        XdmNode node = calabash.getSaxonConfiguration().getProcessor()
                .newDocumentBuilder().build(source);
        return XProcDocument.Companion.ofXml(node, exec.getConfig());
    }

    /** @return the documents on the primary output port, or the first non-empty port. */
    private static List<XProcDocument> primaryOutputDocuments(XProcPipeline exec,
                                                              BufferingReceiver receiver) {
        Map<String, List<XProcDocument>> outputs = Map.copyOf(receiver.getOutputs());
        return exec.getOutputManifold().values().stream()
                .filter(RuntimePort::getPrimary)
                .map(port -> outputs.get(port.getName()))
                .filter(docs -> docs != null && !docs.isEmpty())
                .findFirst()
                .orElseGet(() -> outputs.values().stream()
                        .filter(docs -> !docs.isEmpty())
                        .findFirst().orElse(List.of()));
    }

    /** Serializes all documents honoring their declared serialization properties. */
    private static String serialize(List<XProcDocument> documents) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        boolean first = true;
        for (XProcDocument doc : documents) {
            if (!first) {
                bos.writeBytes("\n".getBytes(StandardCharsets.UTF_8));
            }
            new DocumentWriter(doc, bos, Map.of()).write();
            first = false;
        }
        return bos.toString(StandardCharsets.UTF_8);
    }

    /** Maps the output document's media type onto the OUTPUT panel's format toggle. */
    private static XsltTransformationEngine.OutputFormat detectFormat(XProcDocument doc) {
        if (doc.getContentType() == null) {
            return XsltTransformationEngine.OutputFormat.XML;
        }
        return switch (doc.getContentType().classification()) {
            case HTML -> XsltTransformationEngine.OutputFormat.HTML;
            case XHTML -> XsltTransformationEngine.OutputFormat.XHTML;
            case JSON -> XsltTransformationEngine.OutputFormat.JSON;
            case TEXT, YAML, TOML, BINARY -> XsltTransformationEngine.OutputFormat.TEXT;
            case XML -> XsltTransformationEngine.OutputFormat.XML;
        };
    }
}
