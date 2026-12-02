package org.fxt.freexmltoolkit.service;

/**
 * The file given as Schematron is no ISO Schematron: its root is not {@code sch:schema} in the ISO
 * namespace (a Schematron 1.5 file, a schema without namespace, an XSD …). The SchXslt compiler does
 * not recognise such a root and fails with a meaningless DOM error ({@code HIERARCHY_REQUEST_ERR}),
 * so the root is checked before compiling. The user's file, not an application error.
 */
public final class NotIsoSchematronException extends SchematronLoadException
        implements org.fxt.freexmltoolkit.service.telemetry.UserInputFailure {

    private static final long serialVersionUID = 1L;

    NotIsoSchematronException(String message) {
        super(message);
    }
}
