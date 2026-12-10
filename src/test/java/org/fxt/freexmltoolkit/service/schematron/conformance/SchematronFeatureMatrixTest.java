package org.fxt.freexmltoolkit.service.schematron.conformance;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.fxt.freexmltoolkit.service.SchematronOptions;
import org.fxt.freexmltoolkit.service.SchematronServiceImpl;
import org.fxt.freexmltoolkit.service.standards.SchematronBinding;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Every combination of where a check lives and how it is run, generated:
 * <ul>
 *   <li>container: {@code pattern} · {@code group}</li>
 *   <li>source of the rule: inline · {@code sch:include} · library + {@code extends/@href} · abstract rule +
 *       {@code extends/@rule} · abstract pattern/group + {@code @is-a}</li>
 *   <li>query binding: xslt · xslt2 · xslt3 (the checks are XPath 1.0)</li>
 *   <li>phase: {@code #ALL} · a phase activating the container · a phase without it</li>
 * </ul>
 * Each generated schema holds the 12 checks of check kind (assert · report) × outcome (fires · silent) × severity
 * source (default · {@code @severity} · {@code @role}), so the 90 parameter sets cover all 1,080 combinations; the
 * expected findings are computed from the dimensions.
 */
class SchematronFeatureMatrixTest {

    enum Container { PATTERN, GROUP }

    enum Source { INLINE, INCLUDE, LIBRARY, ABSTRACT_RULE, ABSTRACT_PATTERN }

    enum Phase { ALL, ACTIVE, INACTIVE }

    private static final String NS = "http://purl.oclc.org/dsdl/schematron";
    private static final String XML = "<orders><order id='o1'/></orders>";
    private static final String LOCATION = "/orders[1]/order[1]";

    @TempDir
    Path dir;

    static Stream<Arguments> combinations() {
        List<Arguments> all = new ArrayList<>();
        for (Container container : Container.values()) {
            for (Source source : Source.values()) {
                for (SchematronBinding binding : List.of(SchematronBinding.XSLT, SchematronBinding.XSLT2,
                        SchematronBinding.XSLT3)) {
                    for (Phase phase : Phase.values()) {
                        all.add(Arguments.of(container, source, binding, phase));
                    }
                }
            }
        }
        return all.stream();
    }

    @ParameterizedTest(name = "{0} {1} {2} {3}")
    @MethodSource("combinations")
    void findingsFollowFromTheCombination(Container container, Source source, SchematronBinding binding, Phase phase)
            throws Exception {
        Path sch = write(container, source, binding);
        String phaseName = switch (phase) {
            case ALL -> "#ALL";
            case ACTIVE -> "with";
            case INACTIVE -> "without";
        };
        var report = new SchematronServiceImpl().validateXmlWithSvrl(XML, sch.toFile(),
                new SchematronOptions(phaseName, Map.of(), SchematronBinding.DEFAULT));
        assertEquals(String.join("\n", expected(phase)), String.join("\n", FindingFormat.lines(report.errors())));
    }

    /** The 12 checks: id, test, severity attributes, message. */
    private record Check(String kind, boolean fires, String severitySource) {
        String message() {
            return kind + "-" + (fires ? "fires" : "silent") + "-" + severitySource;
        }

        String element() {
            boolean assertion = kind.equals("assert");
            String test = fires == assertion ? "false()" : "true()";
            String attributes = switch (severitySource) {
                case "severity" -> assertion ? " severity=\"fatal\"" : " severity=\"info\"";
                case "role" -> assertion ? " role=\"warning\"" : " role=\"error\"";
                default -> "";
            };
            return "<" + kind + " test=\"" + test + "\"" + attributes + ">" + message() + "</" + kind + ">";
        }

        String severity() {
            boolean assertion = kind.equals("assert");
            return switch (severitySource) {
                case "severity" -> assertion ? "fatal" : "info";
                case "role" -> assertion ? "warning" : "error";
                default -> assertion ? "error" : "warning";
            };
        }
    }

    private static List<Check> checks() {
        List<Check> checks = new ArrayList<>();
        for (String kind : List.of("assert", "report")) {
            for (boolean fires : List.of(true, false)) {
                for (String severity : List.of("default", "severity", "role")) {
                    checks.add(new Check(kind, fires, severity));
                }
            }
        }
        return checks;
    }

    private static List<String> expected(Phase phase) {
        if (phase == Phase.INACTIVE) {
            return List.of();
        }
        return checks().stream().filter(Check::fires)
                .map(c -> c.severity() + " | " + c.kind() + " | - | - | " + LOCATION + " | " + c.message())
                .sorted().toList();
    }

    private Path write(Container container, Source source, SchematronBinding binding) throws Exception {
        String box = container == Container.PATTERN ? "pattern" : "group";
        StringBuilder checks = new StringBuilder();
        checks().forEach(c -> checks.append("      ").append(c.element()).append('\n'));
        String body = switch (source) {
            case INLINE -> container("<rule context=\"order\">\n" + checks + "    </rule>", box);
            case INCLUDE -> container("<include href=\"inc/checks.sch\"/>", box);
            case LIBRARY -> "  <extends href=\"lib/library.sch\"/>\n"
                    + container("<rule context=\"order\"><extends rule=\"checks\"/></rule>", box);
            case ABSTRACT_RULE -> "  <rules>\n    <rule abstract=\"true\" id=\"checks\">\n" + checks
                    + "    </rule>\n  </rules>\n"
                    + container("<rule context=\"order\"><extends rule=\"checks\"/></rule>", box);
            case ABSTRACT_PATTERN -> "  <" + box + " abstract=\"true\" id=\"template\">\n    <rule context=\"$element\">\n"
                    + checks + "    </rule>\n  </" + box + ">\n"
                    + "  <" + box + " is-a=\"template\" id=\"main\"><param name=\"element\" value=\"order\"/></" + box
                    + ">\n";
        };
        if (source == Source.INCLUDE) {
            Path inc = Files.createDirectories(dir.resolve("inc"));
            Files.writeString(inc.resolve("checks.sch"), "<rule xmlns=\"" + NS + "\" context=\"order\">\n" + checks
                    + "</rule>\n", StandardCharsets.UTF_8);
        }
        if (source == Source.LIBRARY) {
            Path lib = Files.createDirectories(dir.resolve("lib"));
            Files.writeString(lib.resolve("library.sch"), "<library xmlns=\"" + NS + "\">\n  <rules>\n"
                    + "    <rule abstract=\"true\" id=\"checks\">\n" + checks + "    </rule>\n  </rules>\n</library>\n",
                    StandardCharsets.UTF_8);
        }
        String schema = "<schema xmlns=\"" + NS + "\" queryBinding=\"" + binding.queryBinding()
                + "\" schematronEdition=\"2025\">\n"
                + "  <phase id=\"with\"><active pattern=\"main\"/></phase>\n"
                + "  <phase id=\"without\"><active pattern=\"other\"/></phase>\n"
                + body
                + "  <pattern id=\"other\"><rule context=\"nothing\"><report test=\"true()\">other</report></rule></pattern>\n"
                + "</schema>\n";
        Path sch = dir.resolve("schema.sch");
        Files.writeString(sch, schema, StandardCharsets.UTF_8);
        return sch;
    }

    private static String container(String content, String box) {
        return "  <" + box + " id=\"main\">\n    " + content + "\n  </" + box + ">\n";
    }
}
