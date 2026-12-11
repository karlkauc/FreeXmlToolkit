package org.fxt.freexmltoolkit.plugins.findatex;

import java.util.List;

/**
 * One finding of a FinDatEx check: what is wrong with which field of which instrument.
 *
 * @param severity    how serious it is
 * @param rule        the rule's id: {@code FORMAT/12}, {@code PRESENCE/12}, {@code XF-04/POSITION_WEIGHT_SUM}
 * @param kind        what kind of rule failed (drives the score)
 * @param profiles    the profiles the finding belongs to (a field mandatory for Solvency II and SST), empty for
 *                    rules that hold for every profile
 * @param field       the field, or {@code null} for a finding about the file
 * @param record      the instrument's number (1-based), 0 for a finding about the file or a column
 * @param line        the line in the text, 0 when unknown
 * @param value       the value found, {@code ""} when the field is empty
 * @param message     what is wrong, without the place ("the mandatory field is empty")
 * @param instrument  the instrument's identification (its ISIN, mostly), or {@code ""}
 * @param fund        the portfolio the instrument belongs to (TPT), or {@code ""}
 * @param occurrences how many instruments the finding stands for (a missing column counts once per instrument)
 */
public record FinDatExFinding(Severity severity, String rule, Kind kind, List<String> profiles,
                              FinDatExTemplates.Field field, int record, int line, String value, String message,
                              String instrument, String fund, int occurrences) {

    /** How serious a finding is. */
    public enum Severity {
        ERROR, WARNING, INFO;

        /** @return {@code error}, {@code warning} or {@code info}, as the PROBLEMS panel names it */
        public String key() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** What kind of rule a finding comes from. */
    public enum Kind {
        /** The file's columns: unknown, doubled, no instruments */
        STRUCTURE,
        /** The form of a value: date, number, currency, country, CIC, NACE, length */
        FORMAT,
        /** A value outside the field's closed list */
        CODE_LIST,
        /** An ISIN or LEI with a wrong check digit */
        IDENTIFIER,
        /** A mandatory field is empty */
        PRESENCE,
        /** A conditional field is empty where the instrument's CIC asks for it */
        CONDITIONAL,
        /** A value in a field that is no longer maintained */
        NOT_APPLICABLE,
        /** A rule over several fields or instruments */
        CROSS_FIELD,
        /** An identifier that a register does not know, or knows differently */
        ONLINE
    }

    public FinDatExFinding {
        profiles = profiles == null ? List.of() : List.copyOf(profiles);
        value = value == null ? "" : value;
        instrument = instrument == null ? "" : instrument;
        fund = fund == null ? "" : fund;
    }

    /** @return the finding with the instrument and portfolio it belongs to */
    public FinDatExFinding in(String instrumentId, String fundId) {
        return new FinDatExFinding(severity, rule, kind, profiles, field, record, line, value, message, instrumentId,
                fundId, occurrences);
    }

    /**
     * @return the rule ids with one id per profile where the rule is a profile's
     *         ({@code PRESENCE/12/SOLVENCY_II}), else the rule id itself
     */
    public List<String> ruleIds() {
        return profiles.isEmpty() || (kind != Kind.PRESENCE && kind != Kind.CONDITIONAL) ? List.of(rule)
                : profiles.stream().map(p -> rule + "/" + p).toList();
    }
}
