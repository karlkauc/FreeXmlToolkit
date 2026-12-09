package org.fxt.freexmltoolkit.service.finance;

import java.util.List;

/** Test access to package-private parts of {@link IdentifierCheck}. */
public final class IdentifierCheckAccess {

    private IdentifierCheckAccess() {
    }

    /** @see IdentifierCheck#invalidDeclaredIsins(CharSequence) */
    public static List<IdentifierCheck.Finding> invalidDeclaredIsins(CharSequence text) {
        return IdentifierCheck.invalidDeclaredIsins(text);
    }
}
