package org.fxt.freexmltoolkit.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.fxt.freexmltoolkit.service.SchematronOptions;
import org.fxt.freexmltoolkit.service.SchematronService;
import org.fxt.freexmltoolkit.service.SchematronServiceImpl;
import org.fxt.freexmltoolkit.service.schematron.conformance.ConformanceCase;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * The conformance cases through {@code fxt-cli validate --schematron} with the case's {@code --phase},
 * {@code --param} and {@code --schematron-binding}: exit code (0 valid, 1 an error-level finding, 3 the Schematron
 * does not load) and every finding's message in the output.
 */
class SchematronConformanceCliTest {

    private record Run(int code, String out, String err) {
    }

    private static Run cli(List<String> args) {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        int code = FxtCli.newCommandLine(new PrintWriter(out, true), new PrintWriter(err, true))
                .execute(args.toArray(String[]::new));
        return new Run(code, out.toString(), err.toString());
    }

    private static List<String> args(ConformanceCase c, Path instance) {
        List<String> args = new ArrayList<>(List.of("validate", "--no-schema-lookup", "-s", c.schema().toString()));
        SchematronOptions options = c.options();
        if (options.phase() != null) {
            args.add("--phase");
            args.add(options.phase());
        }
        for (Map.Entry<String, String> param : options.params().entrySet()) {
            args.add("--param");
            args.add(param.getKey() + "=" + param.getValue());
        }
        if (!options.binding().isDefault()) {
            args.add("--schematron-binding");
            args.add(options.binding().cliValue());
        }
        args.add(instance.toString());
        return args;
    }

    @TestFactory
    Stream<DynamicTest> cliMatchesTheService() throws Exception {
        List<DynamicTest> tests = new ArrayList<>();
        for (ConformanceCase c : ConformanceCase.all()) {
            if (!c.layers().contains("cli")) {
                continue;
            }
            if (c.expectedLoadError() != null) {
                if (c.instances().isEmpty()) {
                    continue; // the command line needs a document
                }
                tests.add(DynamicTest.dynamicTest(c.name() + ": does not load", c.schema().toUri(), () -> {
                    assumeTrue(c.knownDeviation() == null, c.knownDeviation());
                    Run run = cli(args(c, c.instances().get(0)));
                    assertEquals(ExitCodes.NOT_RUN, run.code(), run.out() + run.err());
                    assertTrue((run.out() + run.err()).contains(c.expectedLoadError()), run.out() + run.err());
                }));
                continue;
            }
            for (Path instance : c.instances()) {
                tests.add(DynamicTest.dynamicTest(c.name() + "/" + instance.getFileName(), instance.toUri(), () -> {
                    assumeTrue(c.knownDeviation() == null, c.knownDeviation());
                    List<SchematronService.SchematronValidationError> findings = new SchematronServiceImpl()
                            .validateXmlWithSvrl(Files.readString(instance, StandardCharsets.UTF_8),
                                    c.schema().toFile(), c.options()).errors();
                    boolean invalid = findings.stream().anyMatch(f -> !List.of("warning", "info")
                            .contains(f.severity()));
                    Run run = cli(args(c, instance));
                    assertEquals(invalid ? ExitCodes.FAILED : ExitCodes.OK, run.code(), run.out() + run.err());
                    String out = run.out().replaceAll("\\s+", " ");
                    for (var f : findings) {
                        String message = f.message().strip().replaceAll("\\s+", " ");
                        assertTrue(out.contains("[Schematron] " + message), message + " in " + run.out());
                    }
                }));
            }
        }
        return tests.stream();
    }

    @Test
    void aParameterWithoutValueIsAUsageError() throws Exception {
        ConformanceCase c = ConformanceCase.load(ConformanceCase.ROOT.resolve("06-let-param/param-default"));
        Run run = cli(List.of("validate", "-s", c.schema().toString(), "--param", "limit",
                c.instances().get(0).toString()));
        assertEquals(ExitCodes.USAGE, run.code(), run.out() + run.err());
        assertTrue(run.err().contains("--param"), run.err());
    }
}
