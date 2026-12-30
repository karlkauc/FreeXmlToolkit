package org.fxt.freexmltoolkit.service.ai.agent;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import javax.xml.stream.XMLStreamException;

import org.fxt.freexmltoolkit.controls.shell.editor.SchematronCheckRunner;
import org.fxt.freexmltoolkit.service.SaxonResourceAccess;
import org.fxt.freexmltoolkit.service.SchematronRule;
import org.fxt.freexmltoolkit.service.SchematronService;
import org.fxt.freexmltoolkit.service.SchematronServiceImpl;
import org.fxt.freexmltoolkit.service.ai.provider.CancelToken;
import org.fxt.freexmltoolkit.service.ai.tool.ToolLimits;

import com.google.gson.JsonObject;

/**
 * Checks a Schematron rule a model wrote from a description: it holds rules only, compiles, matches something in a
 * correct document, reports nothing there and does report a wrong document. The wrong document is the user's, or the
 * correct one with the change the model named. The rule runs isolated ({@link SchematronServiceImpl#runIsolated}).
 */
public final class SchematronRuleVerifier implements Verifier {

    private static final int SHOWN = 3;

    private final String correct;
    private final String wrong;
    private final String target;
    private final Path targetFile;
    private final ToolLimits limits;

    /**
     * @param correct    a document without a finding
     * @param wrong      a document the rule must report, or {@code null}: then the candidate names a change
     * @param target     the Schematron the rule is added to, or {@code null} for a new one
     * @param targetFile where that one is stored, or {@code null}
     */
    public SchematronRuleVerifier(String correct, String wrong, String target, Path targetFile, ToolLimits limits) {
        this.correct = correct;
        this.wrong = wrong == null || wrong.isBlank() ? null : wrong;
        this.target = target == null || target.isBlank() ? null : target;
        this.targetFile = targetFile;
        this.limits = limits;
    }

    @Override
    public Verification verify(String candidate, CancelToken cancel) {
        List<Check> checks = new ArrayList<>();
        try {
            return check(candidate, checks);
        } catch (TimeLimit.NotFinishedException e) {
            return ProblemFixVerifier.notCheckable(checks, e.getMessage());
        }
    }

    private Verification check(String candidate, List<Check> checks) throws TimeLimit.NotFinishedException {
        SchematronRule rule;
        try {
            rule = SchematronRule.parse(candidate);
        } catch (XMLStreamException e) {
            return failed(checks, "Well-formed", e.getMessage(), true);
        }
        if (!rule.notAllowed().isEmpty()) {
            return failed(checks, "Only Schematron rules", "not allowed here: " + String.join(", ", rule.notAllowed()), true);
        }
        checks.add(new Check("Only Schematron rules", true, ""));
        Set<String> errors = limited(() -> errors(candidate));
        if (!errors.isEmpty()) {
            return failed(checks, "No error in the schema", String.join("; ", errors), true);
        }
        checks.add(new Check("No error in the schema", true, ""));
        Optional<String> compile = limited(() -> SchematronServiceImpl.compileError(candidate, candidate, null));
        if (compile.isPresent()) {
            return failed(checks, "It compiles", compile.get(), true);
        }
        checks.add(new Check("It compiles", true, ""));

        SchematronServiceImpl.IsolatedRun good = run(correct, candidate);
        if (!good.ran()) {
            return notRun(checks, "Runs on the correct document", good);
        }
        if (good.firedRules() == 0) {
            return failed(checks, "The rule applies to the correct document", "no rule context matches a node there: check "
                    + "names and namespaces", true);
        }
        checks.add(new Check("The rule applies to the correct document", true, ""));
        if (!good.findings().isEmpty()) {
            return failed(checks, "The correct document has no finding", good.findings().size() + " finding(s): "
                    + messages(good), false);
        }
        checks.add(new Check("The correct document has no finding", true, ""));

        String bad = wrong;
        String label = "The wrong document has a finding";
        if (bad == null) {
            if (rule.wrongExample() == null) {
                return failed(checks, "An example of a wrong value", "the comment <!-- wrong-example: XPATH := VALUE --> "
                        + "is missing", true);
            }
            JsonObject change = new JsonObject();
            change.addProperty("xpath", rule.wrongExample().xpath());
            change.addProperty("mode", "SET_VALUE");
            change.addProperty("replacement", rule.wrongExample().value());
            FixProposal proposal = FixProposal.of(correct, change.toString(), rule.namespaces());
            if (proposal.failure() != null) {
                Verification failure = proposal.failure();
                checks.add(new Check("An example of a wrong value", false, "the change cannot be made"));
                return new Verification(Verification.Status.FAILED, checks, "wrong-example: " + failure.feedbackForModel(),
                        "wrong-example: the change cannot be made, check the xpath");
            }
            bad = proposal.changed();
            label = "A wrong value of the AI's own choice has a finding";
        }
        SchematronServiceImpl.IsolatedRun reported = run(bad, candidate);
        if (!reported.ran()) {
            return notRun(checks, "Runs on the wrong document", reported);
        }
        if (reported.findings().isEmpty()) {
            return failed(checks, label, "the rule reports nothing there", true);
        }
        checks.add(new Check(label, true, (wrong != null ? "" : rule.wrongExample().xpath() + " := "
                + rule.wrongExample().value() + " → ") + messages(reported)));
        return target == null ? verified(checks) : inTarget(rule, checks);
    }

    /** The whole schema with the rule must be as good as it was before. */
    private Verification inTarget(SchematronRule rule, List<Check> checks) throws TimeLimit.NotFinishedException {
        String label = "The Schematron with the new rule compiles";
        String merged;
        try {
            merged = rule.addTo(target);
        } catch (SchematronRule.NotMergeableException e) {
            return failed(checks, "It fits into the Schematron", e.getMessage(), true);
        }
        Set<String> fresh = limited(() -> {
            Set<String> after = new HashSet<>(errors(merged));
            after.removeAll(errors(target));
            return after;
        });
        if (!fresh.isEmpty()) {
            return failed(checks, label, String.join("; ", fresh), true);
        }
        java.io.File file = targetFile == null ? null : targetFile.toFile();
        Optional<String> error = limited(() -> SchematronServiceImpl.compileError(merged, target, file));
        if (error.isPresent()) {
            if (SaxonResourceAccess.isNotRead(error.get())
                    || limited(() -> SchematronServiceImpl.compileError(target, target, file)).isPresent()) {
                return ProblemFixVerifier.notCheckable(checks, "the Schematron could not be compiled without the new "
                        + "rule either");
            }
            return failed(checks, label, error.get(), true);
        }
        checks.add(new Check(label, true, ""));
        if (SchematronRule.hasPhases(target)) {
            checks.add(Check.info("Phases", "the new pattern belongs to no phase of the Schematron yet"));
        }
        return verified(checks);
    }

    private static Verification verified(List<Check> checks) {
        return new Verification(Verification.Status.VERIFIED, checks, "");
    }

    private static Set<String> errors(String schematron) {
        SchematronCheckRunner.CheckResult result = SchematronCheckRunner.checkResult(schematron);
        if (result.failed()) {
            throw new IllegalStateException("the Schematron check failed");
        }
        return result.issues().stream().filter(i -> i.severity().name().equals("ERROR")).map(i -> i.message())
                .collect(Collectors.toCollection(java.util.LinkedHashSet::new));
    }

    private SchematronServiceImpl.IsolatedRun run(String xml, String schematron) throws TimeLimit.NotFinishedException {
        return limited(() -> SchematronServiceImpl.runIsolated(xml, schematron));
    }

    /** An error while running may quote the document. */
    private static Verification notRun(List<Check> checks, String label, SchematronServiceImpl.IsolatedRun run) {
        return failed(checks, label, run.notRunReason(), SaxonResourceAccess.isNotRead(run.notRunReason()));
    }

    /** @param valueFree whether {@code detail} holds nothing of the document */
    private static Verification failed(List<Check> checks, String label, String detail, boolean valueFree) {
        checks.add(new Check(label, false, detail));
        String feedback = "Failed: " + label + ": " + detail;
        return new Verification(Verification.Status.FAILED, checks, feedback, valueFree ? feedback : "Failed: " + label);
    }

    private static String messages(SchematronServiceImpl.IsolatedRun run) {
        List<SchematronService.SchematronValidationError> findings = run.findings();
        return findings.stream().limit(SHOWN).map(SchematronService.SchematronValidationError::message)
                .collect(Collectors.joining("; ")) + (findings.size() > SHOWN ? "; …" : "");
    }

    private <T> T limited(java.util.function.Supplier<T> work) throws TimeLimit.NotFinishedException {
        return TimeLimit.run(limits.timeout(), work);
    }
}
