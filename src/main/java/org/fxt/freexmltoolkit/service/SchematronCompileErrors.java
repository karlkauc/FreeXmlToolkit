package org.fxt.freexmltoolkit.service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import javax.xml.transform.ErrorListener;
import javax.xml.transform.TransformerException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Why a Schematron did not compile. ph-schematron hands the errors of SchXslt2's transpiler (a
 * {@code xsl:message terminate="yes"} such as "no abstract rule named 'x'") and of the XSLT compiler (an XPath
 * syntax error) to an {@link ErrorListener} and then only returns "no result"; this listener keeps them per
 * thread so the load error can say what is wrong.
 */
final class SchematronCompileErrors {

    private static final Logger logger = LogManager.getLogger(SchematronCompileErrors.class);
    private static final int MAX_LENGTH = 600;
    private static final ThreadLocal<List<TransformerException>> ERRORS = ThreadLocal.withInitial(ArrayList::new);

    /** Records errors and fatal errors of the current thread; warnings are only logged. */
    static final ErrorListener LISTENER = new ErrorListener() {
        @Override
        public void warning(TransformerException exception) {
            logger.debug("Schematron compiler warning: {}", exception.getMessageAndLocation());
        }

        @Override
        public void error(TransformerException exception) {
            logger.debug("Schematron compiler error: {}", exception.getMessageAndLocation(), exception);
            ERRORS.get().add(exception);
        }

        @Override
        public void fatalError(TransformerException exception) {
            logger.debug("Schematron compiler fatal error: {}", exception.getMessageAndLocation(), exception);
            ERRORS.get().add(exception);
        }
    };

    private SchematronCompileErrors() {
    }

    /** Forgets the errors of an earlier run on this thread. */
    static void reset() {
        ERRORS.remove();
    }

    /** @return the first recorded error, or null */
    static TransformerException first() {
        List<TransformerException> errors = ERRORS.get();
        return errors.isEmpty() ? null : errors.get(0);
    }

    /** @return the recorded errors as one text (the transpiler's own message where there is one), or null */
    static String describe() {
        Set<String> texts = new LinkedHashSet<>();
        for (TransformerException e : ERRORS.get()) {
            String text = textOf(e);
            if (text != null && !text.isBlank()) {
                texts.add(text.strip().replaceAll("\\s+", " "));
            }
        }
        if (texts.isEmpty()) {
            return null;
        }
        String joined = String.join("; ", texts);
        return joined.length() <= MAX_LENGTH ? joined : joined.substring(0, MAX_LENGTH) + "…";
    }

    /** The message content of a terminating {@code xsl:message}, else the error's own message. */
    static String textOf(Throwable error) {
        for (Throwable t = error; t != null && t != t.getCause(); t = t.getCause()) {
            if (t instanceof net.sf.saxon.trans.XPathException x && x.getErrorObject() != null) {
                try {
                    String content = x.getErrorObject().head() == null ? null
                            : x.getErrorObject().head().getStringValue();
                    if (content != null && !content.isBlank()) {
                        return content;
                    }
                } catch (net.sf.saxon.trans.XPathException | RuntimeException ignored) {
                    // fall back to the message
                }
            }
        }
        Throwable innermost = error;
        while (innermost.getCause() != null && innermost.getCause() != innermost
                && innermost.getCause().getMessage() != null) {
            innermost = innermost.getCause();
        }
        String message = innermost.getMessage();
        return message == null || message.startsWith("Processing terminated by xsl:message") ? null : message;
    }
}
