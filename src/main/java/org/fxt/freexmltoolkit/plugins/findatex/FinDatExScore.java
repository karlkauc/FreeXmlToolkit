package org.fxt.freexmltoolkit.plugins.findatex;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding.Kind;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding.Severity;

/**
 * The quality score of a checked template file, from 0 to 1: how much of what the check looked at is right.
 * Five parts with fixed weights make the overall score - mandatory fields filled (40 %), values in the right
 * form (20 %), values inside their code lists (15 %), cross-field rules kept (15 %) and the completeness per
 * profile (10 %: mandatory 70 %, conditional 30 %). Findings of online lookups do not count: they depend on a
 * service being reachable. The weights are those of the findatex-validator project.
 *
 * @param overall    the weighted score
 * @param mandatory  1 − empty mandatory fields / mandatory fields asked for
 * @param format     1 − values in a wrong form (also ISINs and LEIs) / filled values
 * @param codeList   1 − values outside their code list / filled values of fields with a code list
 * @param crossField 1 − cross-field findings / (cross-field rules × instruments)
 * @param profile    the average completeness of the profiles
 * @param profiles   per profile code its mandatory score and its completeness
 * @param funds      per portfolio of a TPT file its scores; empty for a file with one portfolio
 */
public record FinDatExScore(double overall, double mandatory, double format, double codeList, double crossField,
                            double profile, Map<String, ProfileScore> profiles, List<FundScore> funds) {

    static final double WEIGHT_MANDATORY = 0.40;
    static final double WEIGHT_FORMAT = 0.20;
    static final double WEIGHT_CODE_LIST = 0.15;
    static final double WEIGHT_CROSS_FIELD = 0.15;
    static final double WEIGHT_PROFILE = 0.10;
    /** The least number of cross-field rules a file is measured against, so that a few findings do not weigh too much. */
    private static final int CROSS_FIELD_RULES = 12;

    /** A profile's scores. */
    public record ProfileScore(double mandatory, double completeness) {
    }

    /**
     * A portfolio's scores.
     *
     * @param id          the portfolio's identification code
     * @param first       the number of its first instrument
     * @param instruments how many instruments it has
     */
    public record FundScore(String id, int first, int instruments, double mandatory, double format, double codeList,
                            double crossField, double overall, long errors, long warnings) {
    }

    /**
     * @return a score as the whole percent a user reads: only a perfect score says 100 and only zero says 0, so
     *         that errors diluted across many rows do not round to "nothing wrong"
     */
    public static int percent(double score) {
        double clamped = clamp(score);
        int percent = (int) Math.round(clamped * 100.0);
        if (percent >= 100 && clamped < 1.0) {
            return 99;
        }
        return percent <= 0 && clamped > 0.0 ? 1 : percent;
    }

    /** @return the score of a check's result */
    public static FinDatExScore of(FinDatExCheck.Result result) {
        FinDatExFile file = result.file();
        List<FinDatExFile.Record> all = file.records();
        Counts whole = Counts.of(result, all, null);
        Map<String, ProfileScore> profiles = new LinkedHashMap<>();
        for (String profile : result.profiles()) {
            Counts own = Counts.of(result, all, profile);
            double mandatory = ratio(own.mandatoryMissing, own.mandatorySlots);
            double conditional = ratio(own.conditionalMissing, own.conditionalSlots);
            profiles.put(profile, new ProfileScore(mandatory, clamp(0.7 * mandatory + 0.3 * conditional)));
        }
        double profile = profiles.values().stream().mapToDouble(ProfileScore::completeness).average().orElse(1.0);
        double mandatory = whole.mandatory();
        double overall = weighted(mandatory, whole.format(), whole.codeList(), whole.crossField(), profile);

        List<FundScore> funds = new ArrayList<>();
        List<FinDatExCrossChecks.Fund> portfolios = "TPT".equals(file.template().template)
                ? FinDatExCrossChecks.funds(file, "1") : List.of();
        if (portfolios.size() > 1) {
            for (FinDatExCrossChecks.Fund fund : portfolios) {
                Counts own = Counts.of(result, fund.records(), null);
                funds.add(new FundScore(fund.id(), fund.records().getFirst().number(), fund.records().size(),
                        own.mandatory(), own.format(), own.codeList(), own.crossField(),
                        weighted(own.mandatory(), own.format(), own.codeList(), own.crossField(), own.mandatory()),
                        own.errors, own.warnings));
            }
        }
        return new FinDatExScore(overall, mandatory, whole.format(), whole.codeList(), whole.crossField(), profile,
                profiles, List.copyOf(funds));
    }

    private static double weighted(double mandatory, double format, double codeList, double crossField, double profile) {
        return clamp(WEIGHT_MANDATORY * mandatory + WEIGHT_FORMAT * format + WEIGHT_CODE_LIST * codeList
                + WEIGHT_CROSS_FIELD * crossField + WEIGHT_PROFILE * profile);
    }

    private static double ratio(long wrong, long total) {
        return total == 0 ? 1.0 : clamp(1.0 - (double) wrong / total);
    }

    private static double clamp(double value) {
        return Double.isNaN(value) ? 0 : Math.max(0.0, Math.min(1.0, value));
    }

    /** What the check looked at in a set of instruments, and what it found there. */
    private static final class Counts {
        long mandatorySlots;
        long mandatoryMissing;
        long conditionalSlots;
        long conditionalMissing;
        long filled;
        long formatErrors;
        long listed;
        long listErrors;
        long crossFindings;
        long crossRules;
        long instruments;
        long errors;
        long warnings;

        /**
         * @param records the instruments to count
         * @param profile the one profile to count presence for, or {@code null} for every profile of the check
         */
        static Counts of(FinDatExCheck.Result result, List<FinDatExFile.Record> records, String profile) {
            FinDatExFile file = result.file();
            FinDatExTemplates.Template template = file.template();
            List<String> profiles = profile == null ? result.profiles() : List.of(profile);
            Set<String> unasked = FinDatExRules.of(template.template).withoutPresence(template);
            boolean tpt = "TPT".equals(template.template);
            Counts counts = new Counts();
            counts.instruments = records.size();
            Set<Integer> numbers = new HashSet<>();
            // per field code: the instruments it applies to, and those whose CIC asks for a conditional field
            Map<String, Integer> applicable = new HashMap<>();
            Map<String, Integer> applicableByCic = new HashMap<>();
            for (FinDatExFile.Record record : records) {
                numbers.add(record.number());
                String cic = FinDatExFieldChecks.cicClass(tpt ? file.value(record, "12") : "");
                char category = cic.isEmpty() ? 0 : cic.charAt(0);
                char sub = cic.isEmpty() ? 0 : cic.charAt(1);
                for (FinDatExTemplates.Field field : template.fields) {
                    if (!file.cell(record, field.code).value().isBlank()) {
                        counts.filled++;
                        if ((field.values != null && !field.values.isEmpty()) || field.min != null || field.max != null) {
                            counts.listed++;
                        }
                    }
                    if (unasked.contains(field.num) || !field.appliesTo(category, sub)) {
                        continue;
                    }
                    applicable.merge(field.code, 1, Integer::sum);
                    if (category != 0 && !field.appliesAlways()) {
                        applicableByCic.merge(field.code, 1, Integer::sum);
                    }
                    for (String p : profiles) {
                        String flag = field.flagFor(p);
                        if ("M".equals(flag)) {
                            counts.mandatorySlots++;
                        } else if ("C".equals(flag) && category != 0 && !field.appliesAlways()) {
                            counts.conditionalSlots++;
                        }
                    }
                }
            }
            boolean wholeFile = records.size() == file.records().size();
            Set<String> crossRules = new HashSet<>();
            for (FinDatExFinding finding : result.findings()) {
                if (finding.kind() == Kind.CROSS_FIELD) {
                    crossRules.add(finding.rule());
                }
                // a missing column has no instrument of its own: it counts for every instrument it applies to
                boolean column = finding.record() == 0 && finding.field() != null
                        && (finding.kind() == Kind.PRESENCE || finding.kind() == Kind.CONDITIONAL);
                boolean inside = finding.record() == 0 ? wholeFile || column : numbers.contains(finding.record());
                if (!inside || finding.kind() == Kind.ONLINE || finding.kind() == Kind.STRUCTURE) {
                    continue;
                }
                long weight = !column ? 1 : (finding.kind() == Kind.PRESENCE ? applicable : applicableByCic)
                        .getOrDefault(finding.field().code, 0);
                if (weight == 0) {
                    continue;
                }
                long named = profile == null ? Math.max(1, finding.profiles().size())
                        : finding.profiles().contains(profile) ? 1 : 0;
                switch (finding.kind()) {
                    case PRESENCE -> counts.mandatoryMissing += weight * named;
                    case CONDITIONAL -> counts.conditionalMissing += weight * named;
                    case FORMAT, IDENTIFIER -> counts.formatErrors += finding.severity() == Severity.ERROR ? 1 : 0;
                    case CODE_LIST -> counts.listErrors += finding.severity() == Severity.ERROR ? 1 : 0;
                    case CROSS_FIELD -> counts.crossFindings += finding.severity() == Severity.INFO ? 0 : 1;
                    default -> { }
                }
                if (finding.severity() == Severity.ERROR) {
                    counts.errors++;
                } else if (finding.severity() == Severity.WARNING) {
                    counts.warnings++;
                }
            }
            counts.crossRules = Math.max(crossRules.size(), CROSS_FIELD_RULES);
            return counts;
        }

        double mandatory() {
            return ratio(mandatoryMissing, mandatorySlots);
        }

        double format() {
            return ratio(formatErrors, filled);
        }

        double codeList() {
            return ratio(listErrors, listed);
        }

        double crossField() {
            return ratio(crossFindings, crossRules * Math.max(instruments, 1));
        }
    }
}
