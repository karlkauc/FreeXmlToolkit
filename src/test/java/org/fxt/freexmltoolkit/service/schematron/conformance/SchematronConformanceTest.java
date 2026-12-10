package org.fxt.freexmltoolkit.service.schematron.conformance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.fxt.freexmltoolkit.service.SchematronLoadException;
import org.fxt.freexmltoolkit.service.SchematronService;
import org.fxt.freexmltoolkit.service.SchematronServiceImpl;
import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * The Schematron conformance suite on the service layer: every case folder under
 * {@code src/test/resources/schematron/conformance} (see {@link ConformanceCase}), each instance compared with its
 * {@code .expected} findings ({@link FindingFormat}).
 * <p>
 * {@code -Dfxt.conformance.update=true} writes the actual findings into missing or differing {@code .expected}
 * files instead of failing - for new cases only; every written file is reviewed against the spec by hand.
 */
class SchematronConformanceTest {

    private static final boolean UPDATE = Boolean.getBoolean("fxt.conformance.update");

    @TestFactory
    Stream<DynamicNode> conformance() throws Exception {
        List<DynamicNode> nodes = new ArrayList<>();
        for (ConformanceCase c : ConformanceCase.all()) {
            nodes.add(DynamicContainer.dynamicContainer(c.name(), c.schema().toUri(), tests(c).stream()));
        }
        return nodes.stream();
    }

    private static List<DynamicTest> tests(ConformanceCase c) {
        List<DynamicTest> tests = new ArrayList<>();
        String loadError = c.expectedLoadError();
        if (loadError != null) {
            tests.add(DynamicTest.dynamicTest(c.name() + ": does not load", c.schema().toUri(), () -> {
                skipDeviation(c);
                Path instance = c.instances().isEmpty() ? null : c.instances().get(0);
                String xml = instance == null ? "<x/>" : Files.readString(instance, StandardCharsets.UTF_8);
                SchematronLoadException e = assertThrows(SchematronLoadException.class,
                        () -> new SchematronServiceImpl().validateXmlWithSvrl(xml, c.schema().toFile(), c.options()));
                assertTrue(String.valueOf(e.getMessage()).contains(loadError),
                        "load error should mention '" + loadError + "': " + e.getMessage());
            }));
            return tests;
        }
        for (Path instance : c.instances()) {
            tests.add(DynamicTest.dynamicTest(c.name() + "/" + instance.getFileName(), instance.toUri(), () -> {
                skipDeviation(c);
                List<String> actual = run(c, instance);
                Path expectedFile = ConformanceCase.expectedFile(instance);
                if (UPDATE && (!Files.exists(expectedFile) || !ConformanceCase.expected(instance).equals(actual))) {
                    Files.writeString(expectedFile, String.join("\n", actual) + (actual.isEmpty() ? "" : "\n"),
                            StandardCharsets.UTF_8);
                    return;
                }
                assertEquals(String.join("\n", ConformanceCase.expected(instance)), String.join("\n", actual),
                        c.name() + "/" + instance.getFileName());
            }));
        }
        return tests;
    }

    static List<String> run(ConformanceCase c, Path instance) throws Exception {
        String xml = Files.readString(instance, StandardCharsets.UTF_8);
        SchematronService.SchematronReport report = new SchematronServiceImpl()
                .validateXmlWithSvrl(xml, c.schema().toFile(), c.options());
        return FindingFormat.lines(report.errors());
    }

    private static void skipDeviation(ConformanceCase c) {
        assumeTrue(c.knownDeviation() == null, () -> "known deviation of the engine: " + c.knownDeviation());
    }

    @Test
    void everyCaseHasInstancesWithExpectedFindings() throws Exception {
        List<ConformanceCase> cases = ConformanceCase.all();
        assertFalse(cases.isEmpty());
        for (ConformanceCase c : cases) {
            assertFalse(c.specClauses().isEmpty(), c.name() + ": case.properties needs a spec=… entry");
            if (c.expectedLoadError() != null) {
                continue;
            }
            assertFalse(c.instances().isEmpty(), c.name() + " has no instance");
            for (Path instance : c.instances()) {
                assertTrue(UPDATE || Files.exists(ConformanceCase.expectedFile(instance)),
                        "missing " + ConformanceCase.expectedFile(instance));
            }
        }
    }
}
