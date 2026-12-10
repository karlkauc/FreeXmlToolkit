package org.fxt.freexmltoolkit.service.schematron.conformance;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.fxt.freexmltoolkit.service.SchematronOptions;
import org.fxt.freexmltoolkit.service.standards.SchematronBinding;

/**
 * One folder of the Schematron conformance suite ({@code src/test/resources/schematron/conformance/<area>/<case>/}):
 * {@code schema.sch}, instances {@code *.xml} each with a {@code <name>.expected} file, and an optional
 * {@code case.properties}:
 * <ul>
 *   <li>{@code spec} - the spec clause(s) the case covers (listed in SPEC-COVERAGE.md)</li>
 *   <li>{@code phase}, {@code param.<name>}, {@code binding} - the run's {@link SchematronOptions}</li>
 *   <li>{@code expect=load-error:<text>} - the schema must not load; the message contains the text</li>
 *   <li>{@code layers} - which layers run the case besides the service: {@code runner}, {@code cli},
 *       {@code debugger} (default: all three)</li>
 *   <li>{@code known-deviation} - the engine differs from the spec here: the case is skipped with this reason</li>
 * </ul>
 */
public record ConformanceCase(Path dir, String name, Properties props, List<Path> instances) {

    public static final Path ROOT = Path.of("src/test/resources/schematron/conformance");
    public static final Set<String> ALL_LAYERS = Set.of("runner", "cli", "debugger");

    /** Every case folder (a folder holding a {@code schema.sch}), sorted by path. */
    public static List<ConformanceCase> all() throws IOException {
        try (Stream<Path> walk = Files.walk(ROOT)) {
            List<Path> dirs = walk.filter(p -> p.getFileName().toString().equals("schema.sch"))
                    .map(Path::getParent).sorted().toList();
            List<ConformanceCase> cases = new ArrayList<>();
            for (Path dir : dirs) {
                cases.add(load(dir));
            }
            return cases;
        }
    }

    public static ConformanceCase load(Path dir) throws IOException {
        Properties props = new Properties();
        Path file = dir.resolve("case.properties");
        if (Files.exists(file)) {
            try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                props.load(in);
            }
        }
        List<Path> instances;
        try (Stream<Path> list = Files.list(dir)) {
            instances = list.filter(p -> p.getFileName().toString().endsWith(".xml")).sorted().toList();
        }
        return new ConformanceCase(dir, ROOT.relativize(dir).toString().replace('\\', '/'), props, instances);
    }

    public Path schema() {
        return dir.resolve("schema.sch");
    }

    public SchematronOptions options() {
        Map<String, String> params = new LinkedHashMap<>();
        for (String key : new TreeSet<>(props.stringPropertyNames())) {
            if (key.startsWith("param.")) {
                params.put(key.substring("param.".length()), props.getProperty(key));
            }
        }
        String binding = props.getProperty("binding");
        return new SchematronOptions(props.getProperty("phase"), params,
                binding == null ? SchematronBinding.DEFAULT : SchematronBinding.parse(binding));
    }

    /** The text a load error must contain, or null when the schema must load. */
    public String expectedLoadError() {
        String expect = props.getProperty("expect", "");
        return expect.startsWith("load-error:") ? expect.substring("load-error:".length()).strip() : null;
    }

    public String knownDeviation() {
        return props.getProperty("known-deviation");
    }

    public Set<String> layers() {
        String value = props.getProperty("layers");
        if (value == null) {
            return ALL_LAYERS;
        }
        return Arrays.stream(value.split("[,\\s]+")).filter(s -> !s.isBlank()).collect(Collectors.toSet());
    }

    public List<String> specClauses() {
        return Arrays.stream(props.getProperty("spec", "").split("[,\\s]+")).filter(s -> !s.isBlank()).toList();
    }

    public static Path expectedFile(Path instance) {
        String file = instance.getFileName().toString();
        return instance.resolveSibling(file.substring(0, file.length() - ".xml".length()) + ".expected");
    }

    /** The expected lines of an instance: blank lines and {@code #} comments left out, sorted. */
    public static List<String> expected(Path instance) throws IOException {
        Path file = expectedFile(instance);
        if (!Files.exists(file)) {
            throw new IllegalStateException("Missing " + file);
        }
        return Files.readAllLines(file, StandardCharsets.UTF_8).stream()
                .map(String::strip)
                .filter(l -> !l.isEmpty() && !l.startsWith("#"))
                .sorted()
                .toList();
    }

    @Override
    public String toString() {
        return name;
    }
}
