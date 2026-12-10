package org.fxt.freexmltoolkit.service.schematron.conformance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.fxt.freexmltoolkit.debugger.DebugSession;
import org.fxt.freexmltoolkit.service.SchematronDebugCompiler;
import org.fxt.freexmltoolkit.service.SchematronServiceImpl;
import org.fxt.freexmltoolkit.service.XsltTransformationEngine;
import org.fxt.freexmltoolkit.service.XsltTransformationResult;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * The debugger runs the stylesheet the validator runs: every conformance case that loads is compiled by
 * {@link SchematronDebugCompiler} (with the case's phase), run through the debug engine with a {@link DebugSession}
 * (parameters as the debugger passes them) and its SVRL gives the validator's findings.
 */
class SchematronDebuggerParityTest {

    @TestFactory
    Stream<DynamicTest> debuggerFindsWhatTheValidatorFinds() throws Exception {
        List<DynamicTest> tests = new ArrayList<>();
        for (ConformanceCase c : ConformanceCase.all()) {
            if (!c.layers().contains("debugger") || c.expectedLoadError() != null) {
                continue;
            }
            for (Path instance : c.instances()) {
                tests.add(DynamicTest.dynamicTest(c.name() + "/" + instance.getFileName(), instance.toUri(), () -> {
                    assumeTrue(c.knownDeviation() == null, c.knownDeviation());
                    String xml = Files.readString(instance, StandardCharsets.UTF_8);
                    String validatorSvrl = new SchematronServiceImpl()
                            .validateXmlWithSvrl(xml, c.schema().toFile(), c.options()).svrl();

                    SchematronDebugCompiler.Compiled compiled = SchematronDebugCompiler.compile(c.schema().toFile(),
                            c.options());
                    Map<String, Object> parameters = new HashMap<>(c.options().params());
                    XsltTransformationResult result = XsltTransformationEngine.getInstance().transformWithDebugSession(
                            xml, instance.toUri().toString(), compiled.xslt(), compiled.systemId(), parameters,
                            XsltTransformationEngine.OutputFormat.XML, new DebugSession(), m -> { });
                    assertTrue(result.isSuccess(), result.getErrorMessage());

                    assertEquals(rows(validatorSvrl), rows(result.getOutputContent()), c.name());
                }));
            }
        }
        return tests.stream();
    }

    private static List<String> rows(String svrl) {
        return SchematronDebugCompiler.findings(svrl, null).stream()
                .map(m -> m.getLevel() + " " + m.getMessage().replace("Q{}", ""))
                .sorted().toList();
    }
}
