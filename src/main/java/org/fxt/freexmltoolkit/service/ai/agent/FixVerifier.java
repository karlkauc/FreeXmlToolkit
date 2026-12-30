package org.fxt.freexmltoolkit.service.ai.agent;

import org.fxt.freexmltoolkit.service.xmledit.EditPlan;

/** Checks a proposed change of a document and keeps the plan to apply it. */
public interface FixVerifier extends Verifier {

    /** The plan of a candidate that could be applied (verified or not), or {@code null}. */
    EditPlan planFor(String candidate);
}
