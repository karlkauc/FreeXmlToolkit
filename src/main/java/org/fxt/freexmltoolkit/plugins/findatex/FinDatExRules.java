package org.fxt.freexmltoolkit.plugins.findatex;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding.Kind;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding.Severity;

/**
 * The cross-field rules of the FinDatEx check from {@code plugins/findatex/rules.json}: when a field of an
 * instrument has a value ({@code when}), other fields must be filled ({@code require}), must be empty
 * ({@code absent}) or at least one of them must be filled ({@code anyOf}). A rule may hold for some versions of
 * its template only, and may stand in for the mandatory / conditional flag of the fields it asks for.
 */
final class FinDatExRules {

    /** The condition of a rule on one field ({@link #field}) or on any of several ({@link #fields}). */
    static final class When {
        String field;
        List<String> fields;
        List<String> equalsAny;
        Boolean notBlank;
        Double greaterThan;

        List<String> sources() {
            return fields != null ? fields : List.of(field);
        }

        boolean test(String value) {
            String text = value == null ? "" : value.strip();
            if (text.isEmpty()) {
                return false;
            }
            if (equalsAny != null) {
                String norm = text.endsWith(".0") ? text.substring(0, text.length() - 2) : text;
                return equalsAny.stream().anyMatch(v -> v.equalsIgnoreCase(norm));
            }
            if (greaterThan != null) {
                Double number = FinDatExFieldChecks.number(text);
                return number != null && number > greaterThan;
            }
            return true; // notBlank
        }

        /** @return the condition in words: {@code is "Y"}, {@code is one of 8, 9}, {@code is filled}, {@code is greater than 0} */
        String describe() {
            if (equalsAny != null) {
                return equalsAny.size() == 1 ? I18n.t("FinDatEx.rule.is", equalsAny.getFirst())
                        : I18n.t("FinDatEx.rule.is-one-of", String.join(", ", equalsAny));
            }
            if (greaterThan != null) {
                return I18n.t("FinDatEx.rule.is-greater", greaterThan == Math.floor(greaterThan)
                        ? String.valueOf(greaterThan.longValue()) : String.valueOf(greaterThan));
            }
            return I18n.t("FinDatEx.rule.is-filled");
        }
    }

    /** A rule. */
    static final class Rule {
        String id;
        String severity;
        List<String> versions;
        When when;
        List<String> require;
        List<String> absent;
        List<String> anyOf;
        boolean replacesPresence;

        boolean appliesTo(FinDatExTemplates.Template template) {
            return versions == null || versions.stream().anyMatch(template::matchesVersion);
        }

        Severity level() {
            return "warning".equals(severity) ? Severity.WARNING : "info".equals(severity) ? Severity.INFO : Severity.ERROR;
        }
    }

    /** The version rule of a template: its id and the number of the version field. */
    static final class Version {
        String id;
        String field;
    }

    /** The rules of one template. */
    static final class RuleSet {
        Version version;
        /** Fields whose mandatory / conditional flag is not checked */
        List<String> noPresence;
        /** EET: the "data reporting" field (Y/N) that switches profiles on */
        Map<String, List<String>> gate;
        List<Rule> rules;

        /** @return the rules that hold for a version of the template */
        List<Rule> rulesFor(FinDatExTemplates.Template template) {
            return rules == null ? List.of() : rules.stream().filter(r -> r.appliesTo(template)).toList();
        }

        /** @return the numbers of the fields whose flag is not checked: a rule asks for them under its condition */
        Set<String> withoutPresence(FinDatExTemplates.Template template) {
            Set<String> fields = new HashSet<>(noPresence == null ? List.of() : noPresence);
            for (Rule rule : rulesFor(template)) {
                if (rule.replacesPresence && rule.require != null) {
                    fields.addAll(rule.require);
                }
            }
            return fields;
        }

        /**
         * @return of the requested profiles those the file itself declares (EET: a profile behind a "data
         *         reporting" field counts only when the first instrument says Y there); the others unchanged
         */
        List<String> activeProfiles(FinDatExFile file, List<String> requested) {
            if (gate == null || file.records().isEmpty()) {
                return requested;
            }
            Set<String> gated = new HashSet<>();
            Set<String> declared = new HashSet<>();
            gate.forEach((field, profiles) -> {
                gated.addAll(profiles);
                if ("Y".equalsIgnoreCase(file.value(file.records().getFirst(), field))) {
                    declared.addAll(profiles);
                }
            });
            return requested.stream().filter(p -> !gated.contains(p) || declared.contains(p)).toList();
        }
    }

    private static volatile Map<String, RuleSet> sets;

    private FinDatExRules() {
    }

    /** @return the rules of a template ({@code TPT}); an empty set for a template without rules */
    static RuleSet of(String template) {
        if (sets == null) {
            try (InputStream in = FinDatExRules.class.getResourceAsStream("/plugins/findatex/rules.json")) {
                if (in == null) {
                    throw new IOException("plugins/findatex/rules.json is missing");
                }
                com.google.gson.JsonObject root = new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8),
                        com.google.gson.JsonObject.class);
                root.remove("about");
                sets = new Gson().fromJson(root, new TypeToken<Map<String, RuleSet>>() { }.getType());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        RuleSet set = sets.get(template);
        return set == null ? new RuleSet() : set;
    }

    /** Checks the rules on one instrument. */
    static void check(List<Rule> rules, FinDatExFile file, FinDatExFile.Record record, List<FinDatExFinding> out) {
        FinDatExTemplates.Template template = file.template();
        for (Rule rule : rules) {
            String source = rule.when.sources().stream().filter(s -> rule.when.test(file.value(record, s)))
                    .findFirst().orElse(null);
            if (source == null) {
                continue;
            }
            String because = template.byNum(source).map(f -> f.code).orElse(source) + " " + rule.when.describe();
            if (rule.require != null) {
                for (String num : rule.require) {
                    if (file.value(record, num).isEmpty()) {
                        out.add(finding(rule, num, file, record, "", I18n.t("FinDatEx.rule.required", because)));
                    }
                }
            }
            if (rule.absent != null) {
                for (String num : rule.absent) {
                    String value = file.value(record, num);
                    if (!value.isEmpty()) {
                        out.add(finding(rule, num, file, record, value, I18n.t("FinDatEx.rule.must-be-empty", because)));
                    }
                }
            }
            if (rule.anyOf != null && rule.anyOf.stream().allMatch(num -> file.value(record, num).isEmpty())) {
                List<String> names = new ArrayList<>();
                rule.anyOf.forEach(num -> names.add(template.byNum(num).map(f -> f.code).orElse(num)));
                out.add(finding(rule, rule.anyOf.getFirst(), file, record, "",
                        I18n.t("FinDatEx.rule.any-of", String.join(", ", names), because)));
            }
        }
    }

    private static FinDatExFinding finding(Rule rule, String num, FinDatExFile file, FinDatExFile.Record record,
                                           String value, String message) {
        FinDatExTemplates.Field field = file.template().byNum(num).orElse(null);
        int line = file.cellOfNum(record, num).line();
        return new FinDatExFinding(rule.level(), rule.id.replace("{field}", num), Kind.CROSS_FIELD,
                List.of(), field, record.number(), line, value, message, "", "", 1);
    }
}
