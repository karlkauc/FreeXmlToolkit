package org.fxt.freexmltoolkit.service.ai.agent;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.fxt.freexmltoolkit.service.ai.context.ValidationProblemFacts;
import org.fxt.freexmltoolkit.service.ai.provider.CancelToken;
import org.fxt.freexmltoolkit.service.ai.tool.ToolContext;
import org.fxt.freexmltoolkit.service.xmledit.EditPlan;
import org.fxt.freexmltoolkit.service.xmledit.XPathMatchLocator;
import org.fxt.freexmltoolkit.service.xmledit.XPathReplacePlanner;

/**
 * Checks a proposed fix of a validation problem. The model answers with a {@code FixProposal} (JSON: xpath,
 * namespaces, mode, replacement); it is planned with the editor's formatting-preserving machinery
 * ({@link XPathMatchLocator} → {@link XPathReplacePlanner} → {@link EditPlan}), applied to a copy, and the copy is
 * validated the same way as the document: the problem must be gone, no new problem may appear, and no element may
 * disappear unless the mode is {@code DELETE}. "Gone" needs proof: a validation that did not run, or that does not
 * report the problem before the change either (messages of the live checks of XSLT, Schematron and XProc), makes the
 * fix {@link Verification.Status#NOT_CHECKABLE}. The {@link EditPlan} of every applicable candidate is kept for
 * applying (one undo step).
 */
public final class ProblemFixVerifier implements FixVerifier {

    private final String xml;
    private final ValidationProblemFacts problem;
    private final DocumentValidation validation;
    private final Map<String, EditPlan> plans = new ConcurrentHashMap<>();
    private ProblemComparison.Report before;

    public ProblemFixVerifier(String xml, ValidationProblemFacts problem, Path schema, Path schematron,
                              ToolContext context) {
        this.xml = xml;
        this.problem = problem;
        this.validation = new DocumentValidation(schema, schematron, context);
    }

    @Override
    public EditPlan planFor(String candidate) {
        return plans.get(candidate);
    }

    @Override
    public Verification verify(String candidate, CancelToken cancel) {
        FixProposal proposal = FixProposal.of(xml, candidate);
        if (proposal.failure() != null) {
            return proposal.failure();
        }
        List<Check> checks = new ArrayList<>(List.of(proposal.applied()));
        plans.put(candidate, proposal.plan()); // kept also when a later check fails: "Apply unverified" needs it
        int removed = proposal.removedElements();
        if (removed > 0 && !proposal.deletes()) {
            checks.add(new Check("No content removed", false, removed + " element(s) fewer"));
            return new Verification(Verification.Status.FAILED, checks, "The fix removes " + removed
                    + " element(s). Change the value or add what is missing instead of removing content.");
        }
        checks.add(new Check("No content removed", true, ""));
        if (before == null) {
            before = validation.run(xml);
        }
        if (!before.ran()) {
            return notCheckable(checks, before.notRunReason());
        }
        if (before.problems().stream().noneMatch(this::sameProblem)) {
            return notCheckable(checks, "the validation does not report this problem, so it cannot confirm that it is "
                    + "gone");
        }
        ProblemComparison.Report revalidated = validation.run(proposal.changed());
        if (!revalidated.ran()) {
            return notCheckable(checks, revalidated.notRunReason());
        }
        boolean gone = ProblemComparison.isGone(xml, proposal, problem,
                before.problems().stream().filter(this::sameProblem).toList(),
                revalidated.problems().stream().filter(this::sameProblem).toList());
        return ProblemComparison.verdict(checks, gone,
                ProblemComparison.newErrors(before.problems(), revalidated.problems()));
    }

    static Verification notCheckable(List<Check> checks, String reason) {
        checks.add(new Check("The fix could be checked", false, reason));
        return new Verification(Verification.Status.NOT_CHECKABLE, checks, "");
    }

    private boolean sameProblem(ProblemComparison.Found found) {
        return found.message().contains(problem.message());
    }
}
