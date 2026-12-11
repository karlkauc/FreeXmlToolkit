package org.fxt.freexmltoolkit.plugins.findatex;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding.Kind;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding.Severity;

/**
 * The FinDatEx check of a template file: the columns, the template version, the form of every value
 * ({@link FinDatExFieldChecks}), the mandatory and conditional fields of the chosen profiles (in TPT those of
 * each instrument's CIC category and sub-category), fields that are no longer maintained, the cross-field
 * rules of {@code rules.json} ({@link FinDatExRules}) and the portfolio rules of TPT
 * ({@link FinDatExCrossChecks}).
 */
public final class FinDatExCheck {

    /**
     * The outcome of a check.
     *
     * @param file     the file checked
     * @param profiles the profiles the check held the file against (of those asked for, the ones the template
     *                 version has and, in EET, the file declares)
     * @param findings everything found, in the order columns, then instrument by instrument, then portfolios
     */
    public record Result(FinDatExFile file, List<String> profiles, List<FinDatExFinding> findings) {

        /** @return the number of findings of a severity, a missing column counted once */
        public long count(Severity severity) {
            return findings.stream().filter(f -> f.severity() == severity).count();
        }
    }

    /** Per template the numbers of the fields naming a portfolio and an instrument in findings. */
    private record Context(String fund, String instrument) {
    }

    private static final Map<String, Context> CONTEXT = Map.of(
            "TPT", new Context("1", "14"),
            "EMT", new Context(null, "9"),
            "EET", new Context(null, "23"),
            "EPT", new Context(null, "14"));

    private FinDatExCheck() {
    }

    /**
     * @param online the findings of the online rules ({@link FinDatExOnline}), without instrument and portfolio
     * @return the result with the online findings added after those about the file's columns, each with the
     *         instrument and portfolio it belongs to
     */
    public static Result withOnline(Result result, List<FinDatExFinding> online) {
        if (online.isEmpty()) {
            return result;
        }
        FinDatExFile file = result.file();
        Context context = CONTEXT.getOrDefault(file.template().template, new Context(null, null));
        Map<Integer, String[]> places = new HashMap<>();
        String fund = "";
        for (FinDatExFile.Record record : file.records()) {
            String fundId = context.fund() == null ? "" : file.value(record, context.fund());
            fund = fundId.isEmpty() ? fund : fundId;
            places.put(record.number(), new String[] {
                    context.instrument() == null ? "" : file.value(record, context.instrument()), fund});
        }
        List<FinDatExFinding> all = new ArrayList<>(result.findings().size() + online.size());
        result.findings().stream().filter(f -> f.kind() == Kind.STRUCTURE).forEach(all::add);
        for (FinDatExFinding finding : online) {
            String[] place = places.get(finding.record());
            all.add(place == null ? finding : finding.in(place[0], place[1]));
        }
        result.findings().stream().filter(f -> f.kind() != Kind.STRUCTURE).forEach(all::add);
        return new Result(file, result.profiles(), List.copyOf(all));
    }

    /**
     * @return the profiles a check uses when none were chosen: the template's main profile; for EET every
     *         profile behind a "data reporting" field, of which the file then declares its own
     */
    public static List<String> defaultProfiles(FinDatExTemplates.Template template) {
        List<String> codes = template.profileCodes();
        Map<String, List<String>> gate = FinDatExRules.of(template.template).gate;
        if (gate != null) {
            Set<String> gated = new HashSet<>();
            gate.values().forEach(gated::addAll);
            return codes.stream().filter(gated::contains).toList();
        }
        return codes.isEmpty() ? List.of() : List.of(codes.getFirst());
    }

    /**
     * @param requested the profile codes to hold the file against; {@code null} for {@link #defaultProfiles}
     */
    public static Result run(FinDatExFile file, java.util.Collection<String> requested) {
        FinDatExTemplates.Template template = file.template();
        FinDatExRules.RuleSet ruleSet = FinDatExRules.of(template.template);
        List<String> wanted = requested == null ? defaultProfiles(template)
                : template.profileCodes().stream().filter(requested::contains).toList();
        List<String> profiles = ruleSet.activeProfiles(file, wanted);
        List<FinDatExFinding> findings = new ArrayList<>();
        columns(file, findings);
        version(file, ruleSet, findings);

        Context context = CONTEXT.getOrDefault(template.template, new Context(null, null));
        Set<String> withoutPresence = ruleSet.withoutPresence(template);
        List<FinDatExRules.Rule> rules = ruleSet.rulesFor(template);
        String main = template.profileCodes().isEmpty() ? null : template.profileCodes().getFirst();
        boolean notApplicable = main != null && profiles.contains(main);
        // fields without a column: one finding per field, counted once per instrument it applies to
        Map<FinDatExTemplates.Field, int[]> missingMandatory = new LinkedHashMap<>();
        Map<FinDatExTemplates.Field, int[]> missingConditional = new LinkedHashMap<>();
        Map<Integer, String[]> places = new HashMap<>();
        String fund = "";
        for (FinDatExFile.Record record : file.records()) {
            int from = findings.size();
            String cic = FinDatExFieldChecks.cicClass(file.value(record, "TPT".equals(template.template) ? "12" : ""));
            char category = cic.isEmpty() ? 0 : cic.charAt(0);
            char sub = cic.isEmpty() ? 0 : cic.charAt(1);
            for (FinDatExTemplates.Field field : template.fields) {
                boolean column = file.hasColumn(field);
                FinDatExFile.Cell cell = file.cell(record, field.code);
                String value = cell.value().strip();
                if (!value.isEmpty()) {
                    FinDatExFieldChecks.Failure failure = FinDatExFieldChecks.check(field, value, file, record);
                    if (failure != null) {
                        findings.add(new FinDatExFinding(Severity.ERROR, failure.rule(), failure.kind(), List.of(), field,
                                record.number(), cell.line(), value, failure.message(), "", "", 1));
                    }
                    if (notApplicable && "N".equals(field.flagFor(main))) {
                        findings.add(new FinDatExFinding(Severity.WARNING, "NOT_APPLICABLE/" + field.num,
                                Kind.NOT_APPLICABLE, List.of(main), field, record.number(), cell.line(), value,
                                I18n.t("FinDatEx.presence.not-applicable"), "", "", 1));
                    }
                    continue;
                }
                if (withoutPresence.contains(field.num) || !field.appliesTo(category, sub)) {
                    continue;
                }
                List<String> mandatory = profiles.stream().filter(p -> "M".equals(field.flagFor(p))).toList();
                // a conditional field is asked for only where the instrument's CIC is known to need it
                List<String> conditional = category == 0 || field.appliesAlways() ? List.of()
                        : profiles.stream().filter(p -> "C".equals(field.flagFor(p))).toList();
                if (!mandatory.isEmpty()) {
                    if (column) {
                        findings.add(new FinDatExFinding(Severity.ERROR, "PRESENCE/" + field.num, Kind.PRESENCE, mandatory,
                                field, record.number(), cell.line(), "",
                                presence(template, "FinDatEx.presence.mandatory", mandatory), "", "", 1));
                    } else {
                        missingMandatory.computeIfAbsent(field, f -> new int[1])[0]++;
                    }
                }
                if (!conditional.isEmpty()) {
                    if (column) {
                        findings.add(new FinDatExFinding(Severity.WARNING, "COND_PRESENCE/" + field.num, Kind.CONDITIONAL,
                                conditional, field, record.number(), cell.line(), "",
                                I18n.t("FinDatEx.presence.conditional", names(template, conditional), cic), "", "", 1));
                    } else {
                        missingConditional.computeIfAbsent(field, f -> new int[1])[0]++;
                    }
                }
            }
            FinDatExRules.check(rules, file, record, findings);
            String fundId = context.fund() == null ? "" : file.value(record, context.fund());
            fund = fundId.isEmpty() ? fund : fundId;
            String instrument = context.instrument() == null ? "" : file.value(record, context.instrument());
            places.put(record.number(), new String[] {instrument, fund});
            for (int i = from; i < findings.size(); i++) {
                findings.set(i, findings.get(i).in(instrument, fund));
            }
        }
        missingColumns(file, profiles, missingMandatory, Severity.ERROR, "PRESENCE/", Kind.PRESENCE, "M", findings);
        missingColumns(file, profiles, missingConditional, Severity.WARNING, "COND_PRESENCE/", Kind.CONDITIONAL, "C",
                findings);
        if ("TPT".equals(template.template)) {
            int from = findings.size();
            FinDatExCrossChecks.check(file, FinDatExCrossChecks.funds(file, context.fund()), findings);
            for (int i = from; i < findings.size(); i++) {
                String[] place = places.get(findings.get(i).record());
                if (place != null) {
                    findings.set(i, findings.get(i).in(place[0], place[1]));
                }
            }
        }
        return new Result(file, profiles, List.copyOf(findings));
    }

    /** Doubled and unknown columns, a file without instruments. */
    private static void columns(FinDatExFile file, List<FinDatExFinding> out) {
        FinDatExTemplates.Template template = file.template();
        Set<String> seen = new HashSet<>();
        for (String code : file.codes()) {
            if (code.isEmpty()) {
                continue;
            }
            FinDatExTemplates.Field field = template.field(code).orElse(null);
            if (!seen.add(code)) {
                out.add(structure(Severity.ERROR, "COLUMN/DUPLICATE", field, file, code,
                        I18n.t("FinDatEx.column.duplicate", code)));
            } else if (field == null) {
                out.add(structure(Severity.WARNING, "COLUMN/UNKNOWN", null, file, code,
                        I18n.t("FinDatEx.column.unknown", code, template.title())));
            }
        }
        if (file.records().isEmpty()) {
            out.add(structure(Severity.WARNING, "FILE/EMPTY", null, file, "", I18n.t("FinDatEx.file.empty")));
        }
    }

    private static FinDatExFinding structure(Severity severity, String rule, FinDatExTemplates.Field field,
                                             FinDatExFile file, String value, String message) {
        return new FinDatExFinding(severity, rule, Kind.STRUCTURE, List.of(), field, 0, file.headerLine(), value, message,
                "", "", 1);
    }

    /** The template version the file names: a version the plugin has no definitions for is checked like the newest. */
    private static void version(FinDatExFile file, FinDatExRules.RuleSet ruleSet, List<FinDatExFinding> out) {
        FinDatExTemplates.Template template = file.template();
        FinDatExTemplates.Field field = template.field(template.versionField()).orElse(null);
        if (field == null || ruleSet.version == null || file.records().isEmpty()) {
            return;
        }
        FinDatExFile.Record first = file.records().getFirst();
        FinDatExFile.Cell cell = file.cell(first, field.code);
        String value = cell.value().strip();
        if (value.isEmpty()) {
            out.add(new FinDatExFinding(Severity.INFO, ruleSet.version.id, Kind.CROSS_FIELD, List.of(), field, 0,
                    cell.line() == 0 ? file.headerLine() : cell.line(), "", I18n.t("FinDatEx.version.missing", field.code),
                    "", "", 1));
        } else if (!template.matchesVersion(value)) {
            out.add(new FinDatExFinding(Severity.WARNING, ruleSet.version.id, Kind.CROSS_FIELD, List.of(), field,
                    first.number(), cell.line(), value,
                    I18n.t("FinDatEx.version.other", String.join(" / ", field.values == null
                            ? List.of(template.version) : field.values)), "", "", 1));
        }
    }

    private static void missingColumns(FinDatExFile file, List<String> profiles, Map<FinDatExTemplates.Field, int[]> missing,
                                       Severity severity, String rulePrefix, Kind kind, String flag,
                                       List<FinDatExFinding> out) {
        missing.forEach((field, count) -> {
            List<String> named = profiles.stream().filter(p -> flag.equals(field.flagFor(p))).toList();
            out.add(new FinDatExFinding(severity, rulePrefix + field.num, kind, named, field, 0, file.headerLine(), "",
                    "M".equals(flag) ? presence(file.template(), "FinDatEx.presence.column-mandatory", named, count[0])
                            : I18n.t("FinDatEx.presence.column-conditional", names(file.template(), named), count[0]),
                    "", "", count[0]));
        });
    }

    /** A mandatory field's text; a template with one profile only (EMT) does not name it. */
    private static String presence(FinDatExTemplates.Template template, String key, List<String> profiles, Object... more) {
        if (template.profileCodes().size() < 2) {
            return I18n.t(key + "-plain", more);
        }
        Object[] args = new Object[more.length + 1];
        args[0] = names(template, profiles);
        System.arraycopy(more, 0, args, 1, more.length);
        return I18n.t(key, args);
    }

    /** @return the display names of profiles: {@code Solvency II, SST (FINMA)} */
    static String names(FinDatExTemplates.Template template, List<String> profiles) {
        return profiles.stream().map(p -> template.profile(p).map(x -> x.display).orElse(p))
                .collect(java.util.stream.Collectors.joining(", "));
    }
}
