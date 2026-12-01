package org.fxt.freexmltoolkit.service.text;

import java.util.ArrayList;
import java.util.List;

import org.fxt.freexmltoolkit.i18n.I18n;

/**
 * The checks of a plain text: characters one cannot see or easily mistakes (no-break and zero-width
 * spaces, control characters, a byte order mark inside the text), mixed line endings, mixed
 * indentation, keys that appear twice in a properties / ini / env file, and financial identifiers
 * or dates that are not valid.
 */
public final class TextLint {

    /** At most this many findings of one kind. */
    public static final int LIMIT = 50;

    /** A finding; {@code fix} names the cleanup that removes it ({@code invisible}, {@code line-endings}, …) or {@code null}. */
    public record Finding(int line, int column, String severity, String message, String code) {
    }

    private TextLint() {
    }

    /**
     * @param index     the text
     * @param keyValues the entries of a key-value file, or {@code null}
     */
    public static List<Finding> check(TextIndex index, KeyValueFile keyValues) {
        List<Finding> findings = new ArrayList<>();
        int n = 0;
        for (TextIndex.Invisible inv : index.invisibles()) {
            if (++n > LIMIT) {
                break;
            }
            String name = TextIndex.nameOf(inv.codePoint());
            findings.add(new Finding(inv.line(), inv.column(), "warning", I18n.t("TextLint.invisible",
                    TextIndex.codeOf(inv.codePoint()), name == null ? "" : name), "invisible"));
        }
        if ("mixed".equals(index.lineEndings())) {
            int[] counts = index.lineEndingCounts();
            findings.add(new Finding(1, 0, "warning", I18n.t("TextLint.mixed-line-endings", counts[0], counts[1], counts[2]),
                    "line-endings"));
        }
        if ("mixed".equals(index.indentation())) {
            findings.add(new Finding(1, 0, "info", I18n.t("TextLint.mixed-indentation", index.tabIndentedLines(),
                    index.spaceIndentedLines()), "indentation"));
        }
        if (keyValues != null) {
            for (KeyValueFile.Entry e : keyValues.duplicates()) {
                KeyValueFile.Entry first = keyValues.sameKey(e).get(0);
                findings.add(new Finding(e.line(), 1, "warning", I18n.t("TextLint.duplicate-key", e.key(), first.line()),
                        "duplicate-key"));
            }
        }
        int values = 0;
        for (TextValues.Value v : TextValues.all(index.text())) {
            if (v.problem() != null && values++ < LIMIT) {
                findings.add(new Finding(index.lineOf(v.start()), index.columnOf(v.start()), "warning", v.problem(), "value"));
            }
        }
        return findings;
    }
}
