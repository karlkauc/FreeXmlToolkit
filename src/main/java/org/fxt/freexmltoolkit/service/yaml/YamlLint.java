package org.fxt.freexmltoolkit.service.yaml;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.fxt.freexmltoolkit.i18n.I18n;

/**
 * Hints for values YAML reads differently than they look, or differently in YAML 1.1 tools
 * (PyYAML, older Kubernetes and Ansible versions) than in YAML 1.2: {@code yes}/{@code no}/{@code
 * on}/{@code off} as booleans, {@code 010} as octal, {@code 1.10} as the number 1.1, {@code 1:30}
 * as a base-60 number, {@code 2024-01-01} as a date; and anchors nobody uses. Each finding of a
 * plain scalar can be fixed by quoting it.
 */
public final class YamlLint {

    /** A finding at a value ({@code path}), with the line; {@code quote} when quoting the value fixes it. */
    public record Finding(List<Object> path, int line, String severity, String message, String code, boolean quote) {
    }

    private static final Set<String> YAML11_BOOLEANS = Set.of("y", "yes", "n", "no", "on", "off");

    private YamlLint() {
    }

    /** @return the hints of a YAML text */
    public static List<Finding> check(YamlStructure structure) {
        List<Finding> findings = new ArrayList<>();
        for (YamlStructure.Info info : structure.infos()) {
            if (!"plain".equals(info.style()) || info.scalar() == null) {
                continue;
            }
            String message = hint(info.scalar(), info.readAs());
            if (message != null) {
                findings.add(new Finding(info.path(), info.line(), "info", message, "implicit-type", true));
            }
        }
        for (YamlStructure.Info anchor : structure.anchorList()) {
            if (structure.aliasesOf(anchor.anchor()).isEmpty()) {
                findings.add(new Finding(anchor.path(), anchor.line(), "info",
                        I18n.t("YamlLint.unused-anchor", anchor.anchor()), "unused-anchor", false));
            }
        }
        return findings;
    }

    /** @return why a plain scalar may not be read as meant, or {@code null} */
    public static String hint(String value, String readAs) {
        String v = value.strip();
        if (YAML11_BOOLEANS.contains(v.toLowerCase(Locale.ROOT)) && "string".equals(readAs)) {
            return I18n.t("YamlLint.yaml11-boolean", v);
        }
        if (v.matches("[-+]?0[0-9]+") && "integer".equals(readAs)) {
            return I18n.t("YamlLint.leading-zero", v);
        }
        if (v.matches("[-+]?[0-9]+\\.[0-9]*0") && "float".equals(readAs)) {
            return I18n.t("YamlLint.trailing-zero", v, new java.math.BigDecimal(v).stripTrailingZeros().toPlainString());
        }
        if (v.matches("[0-9]+(:[0-5]?[0-9])+") && "string".equals(readAs)) {
            return I18n.t("YamlLint.sexagesimal", v);
        }
        if (v.matches("[0-9]{4}-[0-9]{1,2}-[0-9]{1,2}([Tt ].*)?") && "string".equals(readAs)) {
            return I18n.t("YamlLint.date", v);
        }
        return null;
    }
}
