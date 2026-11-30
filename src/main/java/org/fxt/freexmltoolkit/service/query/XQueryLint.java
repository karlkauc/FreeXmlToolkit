package org.fxt.freexmltoolkit.service.query;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.fxt.freexmltoolkit.i18n.I18n;

/**
 * Hints a compiler does not give, read from an {@link XQueryIndex}: variables and functions that
 * are declared but never used, calls of the query's own functions with a wrong number of
 * arguments or of an undeclared {@code local:} function, module locations that do not exist, and
 * a declared version that differs from the one the query runs as.
 */
public final class XQueryLint {

    /** A finding; {@code severity} is {@code warning} or {@code info} (a hint). */
    public record Finding(int line, int column, String severity, String message, String code) {
    }

    private XQueryLint() {
    }

    /**
     * @param index      the query's index
     * @param runVersion the version it is checked and run as ({@code 3.1}), or {@code null}
     * @param baseDir    the folder relative module locations resolve against, or {@code null}
     */
    public static List<Finding> check(XQueryIndex index, String runVersion, Path baseDir) {
        List<Finding> findings = new ArrayList<>();
        if (index.version() != null && runVersion != null && !index.version().equals(runVersion)) {
            findings.add(new Finding(index.versionLine(), 1, "info",
                    I18n.t("XQueryLint.version", index.version(), runVersion), "version"));
        }
        boolean library = index.library();
        for (XQueryIndex.Variable v : index.variables()) {
            boolean checked = v.global() ? !library : List.of("let", "at", "count").contains(v.binder());
            if (checked && index.usesOf(v).isEmpty()) {
                findings.add(new Finding(v.line(), index.columnOf(v.start()), "info",
                        I18n.t(v.global() ? "XQueryLint.unused-global" : "XQueryLint.unused-local", v.name()), "unused-variable"));
            }
        }
        for (XQueryIndex.Function f : index.functions()) {
            boolean checked = !library || f.annotations().contains("private");
            if (checked && index.callsOf(f).isEmpty()) {
                findings.add(new Finding(f.line(), index.columnOf(f.nameStart()), "info",
                        I18n.t("XQueryLint.unused-function", f.key()), "unused-function"));
            }
        }
        String own = index.module() == null ? null : index.module().prefix();
        for (XQueryIndex.Call call : index.calls()) {
            int colon = call.name().indexOf(':');
            String prefix = colon < 0 ? null : call.name().substring(0, colon);
            if (prefix == null || !(prefix.equals("local") || prefix.equals(own)) || index.declarationOf(call) != null) {
                continue;
            }
            List<XQueryIndex.Function> named = index.functionsNamed(call.name());
            String message = named.isEmpty() ? I18n.t("XQueryLint.undeclared-function", call.key())
                    : I18n.t("XQueryLint.wrong-arity", call.name(), call.arity(),
                            String.join(", ", named.stream().map(f -> Integer.toString(f.arity())).toList()));
            findings.add(new Finding(call.line(), index.columnOf(call.start()), "warning", message, "arity"));
        }
        if (baseDir != null) {
            for (XQueryIndex.Import imp : index.imports()) {
                for (String location : imp.locations()) {
                    if (location.matches("(?i)[a-z][a-z0-9+.-]*:.*")) {
                        continue;
                    }
                    try {
                        if (!Files.isRegularFile(baseDir.resolve(location).normalize())) {
                            findings.add(new Finding(imp.line(), index.columnOf(imp.start()), "warning",
                                    I18n.t("XQueryLint.missing-module", location), "missing-module"));
                        }
                    } catch (RuntimeException e) {
                        // not a path
                    }
                }
            }
        }
        return findings;
    }
}
