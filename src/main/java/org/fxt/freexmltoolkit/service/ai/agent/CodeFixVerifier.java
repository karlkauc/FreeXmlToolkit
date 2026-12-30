package org.fxt.freexmltoolkit.service.ai.agent;

import java.io.StringReader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.regex.Pattern;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.fxt.freexmltoolkit.controls.shell.editor.SchematronCheckRunner;
import org.fxt.freexmltoolkit.service.SchematronServiceImpl;
import org.fxt.freexmltoolkit.service.XsltTransformationEngine;
import org.fxt.freexmltoolkit.service.ai.context.ValidationProblemFacts;
import org.fxt.freexmltoolkit.service.ai.provider.CancelToken;
import org.fxt.freexmltoolkit.service.ai.tool.ToolLimits;
import org.fxt.freexmltoolkit.service.xmledit.EditPlan;
import org.fxt.freexmltoolkit.util.SecureXmlFactory;

/**
 * Checks a proposed fix of an error in a stylesheet or a Schematron with the check that reported it (the one that
 * runs while typing). "The message is gone" says little about code: deleting the instruction or writing
 * {@code test="true()"} silences it as well. So a change that removes an element or makes a test constant is never
 * {@link Verification.Status#VERIFIED}, and a Schematron must also compile, because the check of the editor misses
 * undeclared variables and unknown functions. Nothing is run on a document and nothing is written.
 */
public final class CodeFixVerifier implements FixVerifier {

    private static final Pattern CONSTANT = Pattern.compile(
            "(?:not\\s*\\()?\\s*(?:(?:fn:)?(?:true|false)\\s*\\(\\s*\\)|-?[0-9.]+|'[^']*'|\"[^\"]*\")\\s*\\)?");

    private final String code;
    private final ValidationProblemFacts problem;
    private final Function<String, ProblemComparison.Report> check;
    private final Function<String, Optional<String>> compiler;
    private final ToolLimits limits;
    private final Map<String, EditPlan> plans = new ConcurrentHashMap<>();
    private ProblemComparison.Report before;
    private Optional<String> compileErrorBefore;

    private CodeFixVerifier(String code, ValidationProblemFacts problem,
                            Function<String, ProblemComparison.Report> check,
                            Function<String, Optional<String>> compiler, ToolLimits limits) {
        this.code = code;
        this.problem = problem;
        this.check = check;
        this.compiler = compiler;
        this.limits = limits;
    }

    /**
     * @param systemId    the stylesheet's URI, or {@code null}
     * @param moduleTexts texts of open modules by normalized path
     */
    public static CodeFixVerifier xslt(String stylesheet, ValidationProblemFacts problem, String systemId,
                                       Map<String, String> moduleTexts, ToolLimits limits) {
        return new CodeFixVerifier(stylesheet, problem, text -> {
            var result = XsltTransformationEngine.getInstance().checkStylesheetResult(text, systemId, moduleTexts::get);
            return new ProblemComparison.Report(result.diagnostics().stream().map(d -> new ProblemComparison.Found(
                    d.warning() ? "warning" : "error", d.problemText(), d.inMain() ? d.line() : 0,
                    d.inMain() ? Math.max(0, d.column()) : 0)).toList(), result.notRunReason());
        }, null, limits);
    }

    /** @param file where the Schematron is stored, for its includes, or {@code null} */
    public static CodeFixVerifier schematron(String schematron, ValidationProblemFacts problem, Path file,
                                             ToolLimits limits) {
        return new CodeFixVerifier(schematron, problem, text -> {
            SchematronCheckRunner.CheckResult result = SchematronCheckRunner.checkResult(text);
            return new ProblemComparison.Report(result.issues().stream().map(e -> new ProblemComparison.Found(
                    e.severity().name().toLowerCase(java.util.Locale.ROOT), e.message(), Math.max(0, e.line()),
                    Math.max(0, e.column()))).toList(), result.failed() ? "the Schematron check failed" : null);
        }, text -> SchematronServiceImpl.compileError(text, file == null ? null : file.toFile()), limits);
    }

    @Override
    public EditPlan planFor(String candidate) {
        return plans.get(candidate);
    }

    @Override
    public Verification verify(String candidate, CancelToken cancel) {
        FixProposal proposal = FixProposal.of(code, candidate, rootPrefixes(code));
        if (proposal.failure() != null) {
            return proposal.failure();
        }
        List<Check> checks = new ArrayList<>(List.of(proposal.applied()));
        plans.put(candidate, proposal.plan());
        if (before == null) {
            before = check(code);
        }
        if (!before.ran()) {
            return ProblemFixVerifier.notCheckable(checks, before.notRunReason());
        }
        List<ProblemComparison.Found> was = same(before);
        if (was.isEmpty()) {
            return ProblemFixVerifier.notCheckable(checks, "the check does not report this problem, so it cannot "
                    + "confirm that it is gone");
        }
        if (proposal.removedElements() > 0) {
            return rejected(checks, "Nothing removed", proposal.removedElements() + " element(s) fewer",
                    "The fix removes " + proposal.removedElements() + " element(s). Removing code silences the error "
                    + "but does not correct it. Correct the cause and keep the elements.");
        }
        checks.add(new Check("Nothing removed", true, ""));
        if (constantTests(proposal.changed()) > constantTests(code)) {
            return rejected(checks, "No test became constant", "a test is always true or always false",
                    "The fix replaces a test by a constant. That silences the error but the test checks nothing any "
                    + "more. Write the expression that was meant.");
        }
        checks.add(new Check("No test became constant", true, ""));
        ProblemComparison.Report after = check(proposal.changed());
        if (!after.ran()) {
            return ProblemFixVerifier.notCheckable(checks, after.notRunReason());
        }
        List<String> fresh = new ArrayList<>(ProblemComparison.newErrors(before.problems(), after.problems()));
        boolean gone = ProblemComparison.isGone(code, proposal, problem, was, same(after));
        if (compiler != null && gone && fresh.isEmpty()) {
            Optional<String> error;
            try {
                error = limited(() -> compiler.apply(proposal.changed()));
                if (error.isPresent() && compileErrorBefore == null) {
                    compileErrorBefore = limited(() -> compiler.apply(code));
                }
            } catch (NotFinishedException e) {
                return ProblemFixVerifier.notCheckable(checks, e.getMessage());
            }
            if (error.isPresent() && !error.equals(compileErrorBefore)) {
                fresh.add("error: does not compile: " + error.get());
            } else {
                checks.add(new Check("It compiles", true, error.isEmpty() ? "" : "no, for the same reason as before: "
                        + error.get()));
            }
        }
        return ProblemComparison.verdict(checks, gone, fresh);
    }

    private static Verification rejected(List<Check> checks, String label, String detail, String feedback) {
        checks.add(new Check(label, false, detail));
        return new Verification(Verification.Status.FAILED, checks, feedback, feedback);
    }

    private List<ProblemComparison.Found> same(ProblemComparison.Report report) {
        return report.problems().stream().filter(f -> f.message().equals(problem.message())).toList();
    }

    private ProblemComparison.Report check(String text) {
        try {
            return limited(() -> check.apply(text));
        } catch (NotFinishedException e) {
            return new ProblemComparison.Report(List.of(), e.getMessage());
        }
    }

    private static final class NotFinishedException extends Exception {
        private static final long serialVersionUID = 1L;

        NotFinishedException(String message) {
            super(message);
        }
    }

    /** Static expressions run while compiling, so the check of proposed code needs a time limit. */
    private <T> T limited(java.util.function.Supplier<T> work) throws NotFinishedException {
        CompletableFuture<T> future = new CompletableFuture<>();
        Thread worker = Thread.ofVirtual().name("fxt-code-check").start(() -> {
            try {
                future.complete(work.get());
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        try {
            return future.get(limits.timeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            worker.interrupt();
            throw new NotFinishedException("the check did not finish within " + limits.timeout().toSeconds() + " s");
        } catch (InterruptedException e) {
            worker.interrupt();
            Thread.currentThread().interrupt();
            throw new NotFinishedException("the check was cancelled");
        } catch (ExecutionException e) {
            throw new NotFinishedException("the check failed: " + e.getCause().getClass().getSimpleName());
        }
    }

    /** The prefixes the root element declares: a fragment of the same file may use them. */
    private static Map<String, String> rootPrefixes(String text) {
        Map<String, String> prefixes = new java.util.LinkedHashMap<>();
        try {
            XMLStreamReader reader = SecureXmlFactory.createSecureXMLInputFactory()
                    .createXMLStreamReader(new StringReader(text));
            while (reader.hasNext()) {
                if (reader.next() == XMLStreamConstants.START_ELEMENT) {
                    for (int i = 0; i < reader.getNamespaceCount(); i++) {
                        String prefix = reader.getNamespacePrefix(i);
                        if (prefix != null && !prefix.isEmpty()) {
                            prefixes.put(prefix, reader.getNamespaceURI(i));
                        }
                    }
                    return prefixes;
                }
            }
        } catch (XMLStreamException e) {
            return prefixes; // planning the change reports it
        }
        return prefixes;
    }

    /** How many {@code @test} attributes hold a constant. */
    private static int constantTests(String text) {
        int count = 0;
        try {
            XMLStreamReader reader = SecureXmlFactory.createSecureXMLInputFactory()
                    .createXMLStreamReader(new StringReader(text));
            while (reader.hasNext()) {
                if (reader.next() == XMLStreamConstants.START_ELEMENT) {
                    String test = reader.getAttributeValue(null, "test");
                    if (test != null && CONSTANT.matcher(test.strip()).matches()) {
                        count++;
                    }
                }
            }
        } catch (XMLStreamException e) {
            return count; // the check itself reports it
        }
        return count;
    }
}
