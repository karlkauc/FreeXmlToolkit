package org.fxt.freexmltoolkit.plugins.findatex;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Builds template files for the tests and the documentation screenshots: one instrument with every field a
 * profile asks for, filled validly.
 */
public final class FinDatExSamples {

    static final String ISIN = "US0378331005";
    static final String LEI = "5493001KJTIIGC8Y1R12";

    private FinDatExSamples() {
    }

    /**
     * @param cic the instrument's CIC code (TPT), or {@code null}
     * @return code → value of the fields that are mandatory for the profile (and, with a CIC, conditional for
     *         that CIC), in template order
     */
    public static Map<String, String> filled(FinDatExTemplates.Template template, String profile, String cic) {
        char category = cic == null ? 0 : cic.charAt(2);
        char sub = cic == null ? 0 : cic.charAt(3);
        Map<String, String> values = new LinkedHashMap<>();
        for (FinDatExTemplates.Field field : template.fields) {
            String flag = field.flagFor(profile);
            boolean asked = "M".equals(flag) || ("C".equals(flag) && cic != null && !field.appliesAlways());
            if (!asked || !field.appliesTo(category, sub)) {
                continue;
            }
            values.put(field.code, value(template, field, cic));
        }
        return values;
    }

    static String value(FinDatExTemplates.Template template, FinDatExTemplates.Field field, String cic) {
        return switch (field.type == null ? "text" : field.type) {
            case "version" -> template.version;
            case "date", "dateList" -> "2026-09-30";
            case "datetime" -> "2026-09-30 10:00:00";
            case "currency" -> "EUR";
            case "country" -> "DE";
            case "cic" -> cic == null ? "DE31" : cic;
            case "nace" -> "K6430";
            case "identifier" -> "lei".equals(field.type1) ? LEI : ISIN;
            case "identifierType" -> "1";
            case "lei" -> LEI;
            case "enum" -> field.values.getFirst();
            case "integer" -> field.min == null ? "1" : String.valueOf(field.min);
            case "number" -> "1";
            default -> "x";
        };
    }

    /** @return the values as a CSV file with a header row and one instrument */
    static String csv(Map<String, String> values) {
        return String.join(";", values.keySet()) + "\n" + values.values().stream()
                .map(v -> v.contains(";") ? "\"" + v + "\"" : v).collect(Collectors.joining(";")) + "\n";
    }

    /** @return the values as a transposed file: one field per row */
    static String transposed(Map<String, String> values) {
        return values.entrySet().stream()
                .map(e -> e.getKey() + ";" + (e.getValue().contains(";") ? "\"" + e.getValue() + "\"" : e.getValue()))
                .collect(Collectors.joining("\n"));
    }

    public static FinDatExTemplates.Template template(String name, String version) {
        return FinDatExTemplates.byName(name, version).orElseThrow();
    }

    /** @return {@code rule@record} of every finding, a profile's rules once per profile */
    static List<String> rules(FinDatExCheck.Result result) {
        return result.findings().stream().flatMap(f -> f.ruleIds().stream().map(id -> id + "@" + f.record())).toList();
    }
}
