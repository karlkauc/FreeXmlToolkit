package org.fxt.freexmltoolkit.service.telemetry;

import net.sf.saxon.s9api.SaxonApiException;
import net.sf.saxon.trans.XPathException;

/**
 * Why a query-style action (XPath, XQuery, JSONPath, XProc) failed, reduced to what telemetry
 * may carry: a fixed error code, whether the failure is the user's input or the app's fault,
 * and — for failures without a processor code — the stack signature.
 *
 * <p>Processor error codes are fixed identifiers (e.g. {@code XPST0003}); message texts,
 * expressions and document content never enter this record.</p>
 *
 * @param errorCode processor error code or exception class (nullable)
 * @param status    {@code INVALID_INPUT} for a broken expression or document, else {@code ERROR}
 * @param signature stack signature for failures without a processor code (nullable)
 */
public record QueryFailure(String errorCode, TelemetryEvent.Status status, ErrorSignature signature) {

    /** The codes of the W3C specifications, Saxon and XProc. */
    private static final java.util.regex.Pattern STANDARD_CODE =
            java.util.regex.Pattern.compile("(?:X[A-Z]{1,3}|FO[A-Z]{2}|S[EX][A-Z]{2})\\d{4}");

    /** A failure about which nothing is known. */
    public static final QueryFailure UNKNOWN = new QueryFailure(null, TelemetryEvent.Status.ERROR, null);

    /**
     * Code prefixes of static / parse errors (the expression, stylesheet or document is broken)
     * and of serialization errors (the stylesheet asks for parameters or output the serializer
     * cannot produce).
     */
    private static final String[] INPUT_CODE_PREFIXES = {"XPST", "XQST", "XTSE", "SXXP", "XS", "SESU", "SEPM", "SERE"};

    /**
     * Classifies a thrown failure. A processor error code anywhere in the cause chain wins; an
     * XSL-FO document FOP rejects ({@code org.apache.fop.fo.ValidationException}) and an XML
     * document that does not parse are the user's input; otherwise the failure keeps its full
     * stack signature so it can be diagnosed.
     *
     * @param t the failure (nullable)
     * @return the classification, never null
     */
    public static QueryFailure of(Throwable t) {
        if (t == null) {
            return UNKNOWN;
        }
        // The classification travels with the action event; logging the throwable afterwards
        // (the log bridge) must not count it a second time.
        Telemetry.markReported(t);
        return classify(t);
    }

    /** As {@link #of(Throwable)}, without marking the throwable as reported (a pure lookup). */
    public static QueryFailure classify(Throwable t) {
        if (t == null) {
            return UNKNOWN;
        }
        Throwable last = t;
        for (Throwable c = t; c != null && c != c.getCause(); c = c.getCause()) {
            // Checked first: FOP's SAX handler fails inside an identity transformation, which Saxon
            // reports as SXCH0003 ("failure in ContentHandler") with the real cause further down.
            if (c instanceof org.apache.fop.fo.ValidationException) {
                return new QueryFailure("ValidationException", TelemetryEvent.Status.INVALID_INPUT, null);
            }
        }
        for (Throwable c = t; c != null && c != c.getCause(); c = c.getCause()) {
            last = c;
            String code = processorCode(c);
            if (code != null) {
                return ofCode(code);
            }
        }
        if (last instanceof org.xml.sax.SAXParseException) {
            return new QueryFailure("SAXParseException", TelemetryEvent.Status.INVALID_INPUT, null);
        }
        for (Throwable c = t; c != null && c != c.getCause(); c = c.getCause()) {
            // A StAX parser (Woodstox) reports a malformed document with the position it stopped at;
            // its I/O failures carry no location and stay errors.
            if (c instanceof javax.xml.stream.XMLStreamException x && x.getLocation() != null) {
                return new QueryFailure(c.getClass().getSimpleName(), TelemetryEvent.Status.INVALID_INPUT, null);
            }
            if (c instanceof javax.xml.stream.XMLStreamException && isReaderLimit(c.getMessage())) {
                // a document beyond a limit of the reader (1,000 attributes on one element, 1,000 levels)
                return new QueryFailure("xml_reader_limit", TelemetryEvent.Status.INVALID_INPUT, null);
            }
        }
        if (isEnvironmentFailure(last)) {
            // a file the OS refuses or a text in an unexpected encoding: the user's environment
            return new QueryFailure(last.getClass().getSimpleName(), TelemetryEvent.Status.INVALID_INPUT, null);
        }
        org.fxt.freexmltoolkit.service.NetworkErrors.Kind network = org.fxt.freexmltoolkit.service.NetworkErrors.classify(t);
        if (network != org.fxt.freexmltoolkit.service.NetworkErrors.Kind.OTHER) {
            // proxy sign-in, certificates, DNS, timeouts, HTTP errors: the network, not the application
            return new QueryFailure("network_" + network.name().toLowerCase(java.util.Locale.ROOT),
                    TelemetryEvent.Status.INVALID_INPUT, null);
        }
        ErrorSignature signature = ErrorSignature.of(t);
        return new QueryFailure(signature.errorCode(), TelemetryEvent.Status.ERROR, signature);
    }

    /** @return whether a StAX message names an exceeded limit of the reader (Woodstox: "Attribute limit (1000) exceeded") */
    public static boolean isReaderLimit(String message) {
        return message != null && message.toLowerCase(java.util.Locale.ROOT).matches("(?s).*\\blimit \\(\\d+\\) exceeded.*");
    }

    /**
     * Classifies a failure known only by its processor error code.
     *
     * @param code the error code, optionally prefixed ({@code err:XS0001}, {@code Q{ns}XPST0003}); nullable
     * @return the classification, never null
     */
    public static QueryFailure ofCode(String code) {
        String local = localPart(code);
        if (local == null) {
            return UNKNOWN;
        }
        if (!STANDARD_CODE.matcher(local).matches()) {
            // error(QName(…)) and xsl:message can name any code, also one made of document values
            return new QueryFailure("user_defined", TelemetryEvent.Status.INVALID_INPUT, null);
        }
        for (String prefix : INPUT_CODE_PREFIXES) {
            if (local.startsWith(prefix)) {
                return new QueryFailure(local, TelemetryEvent.Status.INVALID_INPUT, null);
            }
        }
        return new QueryFailure(local, TelemetryEvent.Status.ERROR, null);
    }

    /**
     * A failure that is by definition the user's input, identified by a fixed code.
     *
     * @param code a fixed identifier, never message text
     * @return the classification
     */
    public static QueryFailure invalidInput(String code) {
        return new QueryFailure(code, TelemetryEvent.Status.INVALID_INPUT, null);
    }

    private static boolean isEnvironmentFailure(Throwable t) {
        return t instanceof UserInputFailure
                || t instanceof java.nio.file.FileSystemException
                || t instanceof com.google.gson.JsonParseException
                || t instanceof java.io.FileNotFoundException
                || t instanceof java.nio.charset.CharacterCodingException
                || t instanceof java.net.UnknownHostException
                || t instanceof java.net.ConnectException
                || t instanceof java.net.SocketTimeoutException;
    }

    private static String processorCode(Throwable t) {
        if (t instanceof SaxonApiException e && e.getErrorCode() != null) {
            return e.getErrorCode().getLocalName();
        }
        if (t instanceof XPathException e && e.getErrorCodeQName() != null) {
            return e.getErrorCodeQName().getLocalPart();
        }
        if (t instanceof org.fxt.freexmltoolkit.service.standards.Xpath10Engine.Xpath10Exception e
                && e.code() != null) {
            return e.code(); // the JDK XPath 1.0 engine's message, translated to Saxon's code
        }
        return null;
    }

    private static String localPart(String code) {
        if (code == null) {
            return null;
        }
        String local = code.substring(Math.max(code.lastIndexOf('}'), code.lastIndexOf(':')) + 1).strip();
        return local.isEmpty() ? null : local;
    }
}
