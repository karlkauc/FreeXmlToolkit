package org.fxt.freexmltoolkit.controls.shell.editor;

import org.fxt.freexmltoolkit.i18n.I18n;

/**
 * What the user is told when Format, Minify or Sort Keys leaves the text as it is (telemetry 3.9.0: Format pressed
 * twice on an already formatted document, five times on JSON that did not parse - nothing happened either way).
 *
 * @param message  the text of the notice
 * @param warning  whether it is a problem of the document (a warning) rather than a plain information
 */
public record RewriteNotice(String message, boolean warning) {

    /** @return the action's name for the texts ({@code format}, {@code minify}, {@code sort_keys…}) */
    private static String action(String mode) {
        return I18n.t(switch (mode) {
            case "minify" -> "RewriteNotice.action.minify";
            case "sort_keys", "sort_keys_recursive" -> "RewriteNotice.action.sort";
            default -> "RewriteNotice.action.format";
        });
    }

    /** The result is the text itself: already formatted / minified / sorted. */
    static RewriteNotice unchanged(String mode) {
        return new RewriteNotice(I18n.t(switch (mode) {
            case "minify" -> "RewriteNotice.unchanged.minify";
            case "sort_keys", "sort_keys_recursive" -> "RewriteNotice.unchanged.sort";
            default -> "RewriteNotice.unchanged.format";
        }), false);
    }

    /** The text was edited while the rewrite ran: the result was dropped. */
    static RewriteNotice changed(String mode) {
        return new RewriteNotice(I18n.t("RewriteNotice.changed", action(mode)), false);
    }

    /** The rewrite gave nothing: the text was kept. */
    static RewriteNotice empty(String mode) {
        return new RewriteNotice(I18n.t("RewriteNotice.empty", action(mode)), true);
    }

    /** The result would be too large to show (deeply nested data formatted): the text was kept. */
    static RewriteNotice tooLarge(String mode, long resultChars) {
        return new RewriteNotice(I18n.t("RewriteNotice.too-large", action(mode),
                String.valueOf(Math.max(1, resultChars / (1024 * 1024)))), true);
    }

    /** Too little memory is left for the rewrite: the text was kept. */
    static RewriteNotice notEnoughMemory(String mode) {
        return new RewriteNotice(I18n.t("RewriteNotice.not-enough-memory", action(mode)), true);
    }

    /** The text could not be read (not well-formed) or the rewrite failed: what and where. */
    static RewriteNotice failed(String mode, String text, Throwable cause) {
        return new RewriteNotice(I18n.t("RewriteNotice.failed", action(mode),
                org.fxt.freexmltoolkit.service.ParseFailures.describe(text, cause)), true);
    }
}
