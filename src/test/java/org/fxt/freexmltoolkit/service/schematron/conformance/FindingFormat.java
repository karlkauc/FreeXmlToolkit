package org.fxt.freexmltoolkit.service.schematron.conformance;

import java.util.List;
import java.util.stream.Collectors;

import org.fxt.freexmltoolkit.service.SchematronService.SchematronValidationError;

/**
 * One finding as a line of an {@code .expected} file:
 * <pre>severity | kind | id | flag | location | message[ | diag=id(role):text; …][ | prop=id(role,scheme):text; …]</pre>
 * {@code -} stands for a missing value; {@code Q{}} (no namespace) is dropped from locations. Each line is one
 * finding, the file is compared sorted.
 */
public final class FindingFormat {

    private FindingFormat() {
    }

    public static String line(SchematronValidationError e) {
        StringBuilder line = new StringBuilder()
                .append(or(e.severity())).append(" | ")
                .append(e.kind() == null ? "-" : e.kind().name().toLowerCase(java.util.Locale.ROOT)).append(" | ")
                .append(or(e.assertionId())).append(" | ")
                .append(or(e.flag())).append(" | ")
                .append(location(e.context())).append(" | ")
                .append(normalize(e.message()));
        if (!e.diagnostics().isEmpty()) {
            line.append(" | diag=").append(e.diagnostics().stream()
                    .map(d -> d.id() + (d.role() == null ? "" : "(" + d.role() + ")") + ":" + normalize(d.text())).collect(Collectors.joining("; ")));
        }
        if (!e.properties().isEmpty()) {
            line.append(" | prop=").append(e.properties().stream()
                    .map(p -> p.id() + "(" + or(p.role()) + "," + or(p.scheme()) + "):" + normalize(p.text()))
                    .collect(Collectors.joining("; ")));
        }
        return line.toString().stripTrailing();
    }

    public static List<String> lines(List<SchematronValidationError> findings) {
        return findings.stream().map(FindingFormat::line).sorted().toList();
    }

    public static String location(String location) {
        return location == null || location.isEmpty() ? "-" : location.replace("Q{}", "");
    }

    public static String normalize(String text) {
        return text == null ? "" : text.strip().replaceAll("\\s+", " ");
    }

    private static String or(String value) {
        return value == null || value.isEmpty() ? "-" : value;
    }
}
