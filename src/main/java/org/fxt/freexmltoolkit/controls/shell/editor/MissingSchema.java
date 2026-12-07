package org.fxt.freexmltoolkit.controls.shell.editor;

import java.nio.file.Path;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.ErrorExplanations;
import org.fxt.freexmltoolkit.service.XmlService.SchemaLoadReason;

/**
 * A schema the document refers to that could not be found: what the document says, where it was looked for and
 * why it failed. Before, only the status bar chip said "XSD error" - the location was dropped and validation
 * reported "no schema bound" as if there were no reference (telemetry: {@code schema_bind unresolved}).
 *
 * @param location    the location as written in the document ({@code xsi:schemaLocation}, DOCTYPE system id, …)
 * @param refKind     {@code http}, {@code file}, {@code relative}, {@code urn} or {@code other}
 * @param triedPath   the local file that was looked for, or {@code null} (remote location)
 * @param reason      why it was not loaded
 * @param cause       the failure of a download, or {@code null}
 * @param line        the 1-based line of the reference in the text, or -1
 * @param namespace   the document element's namespace ("" for none), for a Schema Library mapping
 * @param rootElement the document element's local name, for a mapping without a namespace
 */
public record MissingSchema(String location, String refKind, Path triedPath, SchemaLoadReason reason,
                            Throwable cause, int line, String namespace, String rootElement) {

    /** @return whether the location is a URL (offer a download) */
    public boolean remote() {
        return "http".equals(refKind);
    }

    /** @return the file name of the location (the last path segment), for short texts */
    public String fileName() {
        String l = location == null ? "" : location.strip();
        int q = l.indexOf('?');
        if (q >= 0) {
            l = l.substring(0, q);
        }
        while (l.length() > 1 && (l.endsWith("/") || l.endsWith("\\"))) {
            l = l.substring(0, l.length() - 1);
        }
        int slash = Math.max(l.lastIndexOf('/'), l.lastIndexOf('\\'));
        return l.substring(slash + 1);
    }

    /** @return why the schema was not loaded, as one sentence */
    public String why() {
        return switch (reason == null ? SchemaLoadReason.NOT_FOUND : reason) {
            case DOWNLOAD_FAILED -> cause != null ? ErrorExplanations.explain(cause).what()
                    : I18n.t("MissingSchema.why.download");
            case NOT_A_SCHEMA -> I18n.t("MissingSchema.why.not-a-schema");
            case INVALID_SCHEMA -> I18n.t("MissingSchema.why.invalid");
            case BLOCKED -> I18n.t("MissingSchema.why.blocked");
            case SKIPPED -> I18n.t("MissingSchema.why.skipped");
            case UNSUPPORTED -> I18n.t("MissingSchema.why.unsupported");
            default -> triedPath != null ? I18n.t("MissingSchema.why.no-file", triedPath.toString())
                    : I18n.t("MissingSchema.why.not-found");
        };
    }

    /** The rule id of the {@link #toProblem() PROBLEMS row}. */
    public static final String RULE = "SCHEMA-NOT-FOUND";

    /** @return the warning in PROBLEMS, at the line of the reference (its row menu offers to load the schema) */
    public ValidationProblem toProblem() {
        return new ValidationProblem("XSD", "warning", Math.max(0, line),
                I18n.t("MissingSchema.problem", fileName(), why()), RULE, location, java.util.List.of(), 0, null,
                ProblemCategory.SCHEMA_NOT_FOUND, null);
    }

    /** @return the validation summary of a well-formed document whose schema was not found */
    public String summary() {
        return I18n.t("MissingSchema.summary", fileName());
    }

    /** @return the 1-based line of {@code location} in {@code text}, or -1 */
    static int lineOf(String text, String location) {
        if (text == null || location == null || location.isBlank()) {
            return -1;
        }
        int at = text.indexOf(location.strip());
        if (at < 0) {
            return -1;
        }
        int line = 1;
        for (int i = 0; i < at; i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }
}
