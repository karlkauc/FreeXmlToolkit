package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * An ISO Schematron 2025 schema through the validation runner: findings of rules in a group carry their
 * line, severity and Quick Fixes (also those of an abstract rule from a library).
 */
class Schematron2025ValidationTest {

    private static final Path DIR = Path.of("src/test/resources/schematron/2025");

    @Test
    void findingsOfAGroupCarryLineSeverityAndQuickFixes() throws Exception {
        String xml = Files.readString(DIR.resolve("orders.xml"));
        List<ValidationProblem> problems = ValidationRunner.run(xml, null, DIR.resolve("fixes.sch").toFile());
        List<String> found = problems.stream()
                .map(p -> p.line() + " " + p.severity() + " " + p.message() + " fixes="
                        + p.fixes().stream().map(f -> f.title()).toList())
                .sorted()
                .toList();
        assertEquals(List.of(
                "4 error Quantity must be positive fixes=[Set the quantity to 1]",
                "7 error An order needs an id fixes=[Add an id]"), found);
    }

    @Test
    void severityReachesTheProblems() throws Exception {
        String xml = Files.readString(DIR.resolve("orders.xml"));
        List<String> levels = ValidationRunner.run(xml, null, DIR.resolve("severity.sch").toFile()).stream()
                .map(p -> p.message() + "=" + p.level())
                .sorted()
                .toList();
        assertEquals(List.of("Expensive item=WARNING", "Price must not be negative=ERROR",
                "Quantity must be positive=ERROR", "Single item=INFO"), levels);
    }
}
