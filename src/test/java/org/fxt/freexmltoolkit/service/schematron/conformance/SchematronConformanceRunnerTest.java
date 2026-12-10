package org.fxt.freexmltoolkit.service.schematron.conformance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.fxt.freexmltoolkit.controls.shell.editor.ValidationProblem;
import org.fxt.freexmltoolkit.controls.shell.editor.ValidationRunner;
import org.fxt.freexmltoolkit.service.SchematronService;
import org.fxt.freexmltoolkit.service.SchematronServiceImpl;
import org.fxt.freexmltoolkit.service.standards.SchematronBinding;
import org.fxt.freexmltoolkit.service.standards.ValidationStandards;
import org.fxt.freexmltoolkit.service.standards.XmlVersionMode;
import org.fxt.freexmltoolkit.service.standards.XsdVersionMode;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * The conformance cases through {@link ValidationRunner} (Problems panel, F8, command line): the same findings as the
 * service (severity, message with its diagnostics), each at the line of the node it is about, a schema that does not
 * load as one Schematron problem naming the cause, and the binding's XPath version enforced.
 */
class SchematronConformanceRunnerTest {

    private static ValidationStandards standards(ConformanceCase c) {
        return new ValidationStandards(XsdVersionMode.AUTO, XmlVersionMode.AUTO, c.options().binding());
    }

    private static ValidationRunner.RunResult run(ConformanceCase c, Path instance, String xml) {
        return ValidationRunner.runWithReport(xml, null, c.schema().toFile(),
                instance == null ? "doc.xml" : instance.getFileName().toString(), instance, false, standards(c),
                c.options());
    }

    private static List<ValidationProblem> schematronProblems(ValidationRunner.RunResult result) {
        return result.problems().stream().filter(p -> "Schematron".equals(p.source())).toList();
    }

    @TestFactory
    Stream<DynamicTest> runnerMatchesTheService() throws Exception {
        List<DynamicTest> tests = new ArrayList<>();
        for (ConformanceCase c : ConformanceCase.all()) {
            if (!c.layers().contains("runner")) {
                continue;
            }
            if (c.expectedLoadError() != null) {
                tests.add(DynamicTest.dynamicTest(c.name() + ": does not load", c.schema().toUri(), () -> {
                    assumeTrue(c.knownDeviation() == null, c.knownDeviation());
                    Path instance = c.instances().isEmpty() ? null : c.instances().get(0);
                    String xml = instance == null ? "<x/>" : Files.readString(instance, StandardCharsets.UTF_8);
                    List<ValidationProblem> problems = schematronProblems(run(c, instance, xml));
                    assertEquals(1, problems.size(), problems.toString());
                    assertEquals("error", problems.get(0).severity());
                    assertTrue(problems.get(0).message().contains(c.expectedLoadError()), problems.get(0).message());
                }));
                continue;
            }
            for (Path instance : c.instances()) {
                tests.add(DynamicTest.dynamicTest(c.name() + "/" + instance.getFileName(), instance.toUri(), () -> {
                    assumeTrue(c.knownDeviation() == null, c.knownDeviation());
                    String xml = Files.readString(instance, StandardCharsets.UTF_8);
                    List<SchematronService.SchematronValidationError> findings = new SchematronServiceImpl()
                            .validateXmlWithSvrl(xml, c.schema().toFile(), c.options()).errors();
                    List<ValidationProblem> problems = schematronProblems(run(c, instance, xml));

                    assertEquals(expectedProblems(findings), actualProblems(problems), c.name());
                    List<String> lines = xml.lines().toList();
                    for (ValidationProblem p : problems) {
                        checkLine(p, xml, lines);
                    }
                }));
            }
        }
        return tests.stream();
    }

    private static List<String> expectedProblems(List<SchematronService.SchematronValidationError> findings) {
        return findings.stream().map(e -> {
            StringBuilder message = new StringBuilder(e.message());
            for (SchematronService.Diagnostic d : e.diagnostics()) {
                message.append(" – ").append(d.text());
            }
            return e.severity() + " | " + FindingFormat.location(e.context()) + " | "
                    + FindingFormat.normalize(message.toString());
        }).sorted().toList();
    }

    private static List<String> actualProblems(List<ValidationProblem> problems) {
        return problems.stream().map(p -> p.severity() + " | " + FindingFormat.location(p.context()) + " | "
                + FindingFormat.normalize(p.message())).sorted().toList();
    }

    /**
     * A finding about an element, attribute or text of the instance is placed on a line holding the start tag of the
     * last element step of its location.
     */
    private static void checkLine(ValidationProblem p, String xml, List<String> lines) {
        String location = FindingFormat.location(p.context());
        String root = rootName(xml);
        String[] steps = location.split("/");
        if (steps.length < 2 || root == null || !steps[1].replaceAll("\\[\\d+]$", "").endsWith(root)) {
            return; // the document node, or a subordinate document (@documents)
        }
        String element = null;
        for (String step : steps) {
            if (!step.isEmpty() && !step.startsWith("@") && !step.startsWith("text()")) {
                element = step.replaceAll("\\[\\d+]$", "").replaceAll("^Q\\{[^}]*}", "");
            }
        }
        assertTrue(p.line() > 0 && p.line() <= lines.size(), "no line for " + location + ": " + p);
        String text = lines.get(p.line() - 1);
        String local = element.contains(":") ? element.substring(element.indexOf(':') + 1) : element;
        assertTrue(text.matches(".*<([\\w.-]+:)?" + java.util.regex.Pattern.quote(local) + "[\\s/>].*"),
                location + " at line " + p.line() + ": " + text);
    }

    private static String rootName(String xml) {
        var m = java.util.regex.Pattern.compile("<([\\w.:-]+)[\\s/>]").matcher(xml.replaceAll("<\\?[^>]*\\?>", ""));
        if (!m.find()) {
            return null;
        }
        String name = m.group(1);
        return name.contains(":") ? name.substring(name.indexOf(':') + 1) : name;
    }

    @Test
    void theBindingsXPathVersionIsEnforced() throws Exception {
        // the schema has no @queryBinding and uses an XPath 2.0 conditional expression
        ConformanceCase c = ConformanceCase.load(ConformanceCase.ROOT.resolve("01-schema/query-binding-missing"));
        Path instance = c.instances().get(0);
        String xml = Files.readString(instance, StandardCharsets.UTF_8);
        var xslt = ValidationRunner.runWithReport(xml, null, c.schema().toFile(), "fail.xml", instance, false,
                new ValidationStandards(XsdVersionMode.AUTO, XmlVersionMode.AUTO, SchematronBinding.XSLT),
                c.options());
        assertTrue(schematronProblems(xslt).stream().anyMatch(p -> p.message().contains("schema.sch")
                && p.line() == 0), "an XPath 1.0 binding reports the XPath 2.0 expression: " + xslt.problems());
        var xslt2 = ValidationRunner.runWithReport(xml, null, c.schema().toFile(), "fail.xml", instance, false,
                new ValidationStandards(XsdVersionMode.AUTO, XmlVersionMode.AUTO, SchematronBinding.XSLT2),
                c.options());
        assertEquals(1, schematronProblems(xslt2).size(), xslt2.problems().toString());
    }

    @Test
    void phaseAndParametersReachTheRunner() throws Exception {
        ConformanceCase phases = ConformanceCase.load(ConformanceCase.ROOT.resolve("07-phase/selected-phase-with-group"));
        Path instance = phases.instances().get(0);
        String xml = Files.readString(instance, StandardCharsets.UTF_8);
        var result = ValidationRunner.runWithReport(xml, null, phases.schema().toFile(), "orders.xml", instance, false,
                ValidationStandards.DEFAULT, phases.options());
        assertEquals(List.of("Missing id", "No quantity"),
                schematronProblems(result).stream().map(ValidationProblem::message).sorted().toList());

        ConformanceCase params = ConformanceCase.load(ConformanceCase.ROOT.resolve("06-let-param/param-from-outside"));
        var withParams = ValidationRunner.runWithReport(xml, null, params.schema().toFile(), "orders.xml", instance,
                false, ValidationStandards.DEFAULT, params.options());
        assertEquals(List.of("Total of shop orders over 10"),
                schematronProblems(withParams).stream().map(ValidationProblem::message).toList());
    }
}
