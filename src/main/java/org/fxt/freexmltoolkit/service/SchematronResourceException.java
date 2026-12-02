package org.fxt.freexmltoolkit.service;

/**
 * A file or URL the Schematron reads with {@code doc()} / {@code document()} (a code list) is missing or is a URL
 * that may not be fetched. The user's files, not an application error; the message names the expected location or
 * how to make a URL available.
 */
public final class SchematronResourceException extends SchematronLoadException
        implements org.fxt.freexmltoolkit.service.telemetry.UserInputFailure {

    private static final long serialVersionUID = 1L;

    SchematronResourceException(String message) {
        super(message);
    }
}
