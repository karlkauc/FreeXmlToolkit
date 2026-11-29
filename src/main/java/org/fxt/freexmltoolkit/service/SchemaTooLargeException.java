package org.fxt.freexmltoolkit.service;

/**
 * A schema's element tree did not fit into the memory the application has: the expansion stopped before the heap ran
 * out ({@link MemoryGuard}). Large RELAX NG grammars (DocBook, TEI) translated to XSD grow to millions of paths.
 */
public final class SchemaTooLargeException extends RuntimeException {

    public SchemaTooLargeException(String message) {
        super(message, null, false, false);
    }
}
