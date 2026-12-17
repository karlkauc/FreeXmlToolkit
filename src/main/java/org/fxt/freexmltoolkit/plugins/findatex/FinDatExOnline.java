package org.fxt.freexmltoolkit.plugins.findatex;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding.Kind;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding.Severity;
import org.fxt.freexmltoolkit.service.finance.FinancialIdentifiers;
import org.fxt.freexmltoolkit.service.finance.gleif.Gleif;
import org.fxt.freexmltoolkit.service.finance.gleif.GleifClient;
import org.fxt.freexmltoolkit.service.finance.gleif.LeiCache;
import org.fxt.freexmltoolkit.service.finance.gleif.LeiRecord;
import org.fxt.freexmltoolkit.service.finance.isin.Isin;
import org.fxt.freexmltoolkit.service.finance.isin.IsinLookup;
import org.fxt.freexmltoolkit.service.finance.isin.IsinRecord;
import org.fxt.freexmltoolkit.service.progress.CancelledException;
import org.fxt.freexmltoolkit.service.progress.Progress;

/**
 * The online rules of a template file: the LEIs of its LEI columns against GLEIF, the ISINs of its instrument
 * columns against ESMA FIRDS and OpenFIGI. Unlike the document-wide identifier check, a finding names the field,
 * and the register's answer is compared with what the file says next to the identifier (issuer name, issuer
 * country, quotation currency). Only identifiers with a valid check digit are asked; synthetic example
 * identifiers ({@code XMPL}) never leave the computer. UI-free.
 *
 * <p>Rule ids: {@code LEI-LIVE/<field>} (unknown at GLEIF), {@code LEI-LIVE-STATUS/<field>} (lapsed, retired …),
 * {@code LEI-LIVE-NAME/<field>}, {@code LEI-LIVE-COUNTRY/<field>}, {@code ISIN-LIVE/<field>},
 * {@code ISIN-LIVE-CCY/<field>}.
 */
public final class FinDatExOnline {

    /**
     * A column holding an identifier.
     *
     * @param num     the field's number
     * @param typeNum the field saying what kind of code the column holds, or {@code null} for a column of its own
     * @param flag    the value of the type field that makes the code an identifier of the wanted kind
     * @param nameNum the field with the entity's name (LEI) or the instrument's currency (ISIN), or {@code null}
     * @param country the field with the entity's country (LEI), or {@code null}
     */
    record Ref(String num, String typeNum, String flag, String nameNum, String country) {
    }

    private static final Map<String, List<Ref>> LEIS = Map.of(
            "TPT", List.of(new Ref("47", "48", "1", "46", "52"), new Ref("50", "51", "1", "49", null),
                    new Ref("81", "82", "1", "80", "86"), new Ref("84", "85", "1", "83", null),
                    new Ref("115", "116", "1", "117", null), new Ref("119", "120", "1", "121", null),
                    new Ref("140", "141", "1", "133", null)),
            "EMT", List.of(new Ref("9", "10", "10", null, null), new Ref("20", null, null, null, null),
                    new Ref("3", null, null, null, null)),
            "EET", List.of(new Ref("23", "24", "10", null, null), new Ref("13", "12", "L", null, null),
                    new Ref("3", null, null, null, null)),
            "EPT", List.of(new Ref("14", "15", "9", null, null), new Ref("11", null, null, null, null)));

    private static final Map<String, List<Ref>> ISINS = Map.of(
            "TPT", List.of(new Ref("14", "15", "1", "21", null), new Ref("68", "69", "1", null, null)),
            "EMT", List.of(new Ref("9", "10", "1", "12", null)),
            "EET", List.of(new Ref("23", "24", "1", "26", null)),
            "EPT", List.of(new Ref("14", "15", "1", "17", null)));

    /** Legal forms that do not tell two names apart. */
    private static final Set<String> LEGAL_FORMS = Set.of("inc", "incorporated", "corp", "corporation", "ltd", "limited",
            "sa", "ag", "se", "nv", "bv", "plc", "gmbh", "kgaa", "spa", "sas", "ab", "co", "company", "lp", "llc", "llp",
            "kg", "sarl", "oyj", "asa", "as");

    /** An identifier found in a cell. */
    private record Hit(Ref ref, FinDatExFile.Record record, String code) {
    }

    /**
     * What the online rules found.
     *
     * @param findings  the findings (kind {@link Kind#ONLINE}, instrument and portfolio not yet set)
     * @param leis      how many distinct LEIs were asked
     * @param isins     how many distinct ISINs were asked
     * @param examples  how many synthetic example identifiers were left out
     * @param unchecked how many identifiers got no answer (service not reachable, cancelled)
     * @param failures  why a register could not be asked, one text per register
     * @param cancelled whether the user stopped the lookups
     */
    public record Outcome(List<FinDatExFinding> findings, int leis, int isins, int examples, int unchecked,
                          List<String> failures, boolean cancelled) {

        /** @return the registers that could not be asked: {@code GLEIF}, {@code ISIN} */
        public List<String> failedSources() {
            return failures.stream().map(f -> f.substring(0, f.indexOf(':'))).toList();
        }
    }

    private FinDatExOnline() {
    }

    /** @return whether any register may be asked (policy {@code gleif.allowed} / {@code isin.allowed}) */
    public static boolean allowed() {
        return Gleif.allowed() || Isin.allowed();
    }

    /** Asks the registers through the application's caches, each one only when the policy allows it. */
    public static Outcome check(FinDatExFile file, Progress progress) {
        return check(file, Gleif.allowed() ? Gleif.cache() : null, Isin.allowed() ? Isin.cache() : null, progress);
    }

    /**
     * @param leiCache  the GLEIF cache, or {@code null} to leave the LEIs out
     * @param isinCache the ISIN cache, or {@code null} to leave the ISINs out
     */
    public static Outcome check(FinDatExFile file, LeiCache leiCache, Isin.Cache isinCache, Progress progress) {
        String template = file.template().template;
        List<FinDatExFinding> findings = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        int examples = 0;
        int unchecked = 0;
        boolean cancelled = false;

        List<Hit> leiHits = leiCache == null ? List.of() : hits(file, LEIS.getOrDefault(template, List.of()), true);
        Set<String> leis = new LinkedHashSet<>();
        for (Hit hit : leiHits) {
            if (FinancialIdentifiers.isExampleLei(hit.code())) {
                examples++;
            } else {
                leis.add(hit.code());
            }
        }
        if (!leis.isEmpty()) {
            Map<String, LeiRecord> records;
            try {
                records = leiCache.lookup(leis, progress);
            } catch (GleifClient.GleifException e) {
                failures.add("GLEIF: " + e.getMessage());
                records = cachedLeis(leis, leiCache);
            } catch (CancelledException e) {
                cancelled = true;
                records = cachedLeis(leis, leiCache);
            }
            Map<String, LeiRecord> got = records;
            unchecked += (int) leis.stream().filter(l -> !got.containsKey(l)).count();
            for (Hit hit : leiHits) {
                LeiRecord record = records.get(hit.code());
                if (record != null) {
                    lei(file, hit, record, findings);
                }
            }
        }

        List<Hit> isinHits = isinCache == null || cancelled ? List.of()
                : hits(file, ISINS.getOrDefault(template, List.of()), false);
        Set<String> isins = new LinkedHashSet<>();
        for (Hit hit : isinHits) {
            if (FinancialIdentifiers.isExampleIsin(hit.code())) {
                examples++;
            } else {
                isins.add(hit.code());
            }
        }
        if (!isins.isEmpty()) {
            Map<String, IsinRecord> records;
            try {
                records = isinCache.lookup(isins, progress);
            } catch (IsinLookup.LookupException e) {
                failures.add("ISIN: " + e.getMessage());
                records = cachedIsins(isins, isinCache);
            } catch (CancelledException e) {
                cancelled = true;
                records = cachedIsins(isins, isinCache);
            }
            Map<String, IsinRecord> got = records;
            unchecked += (int) isins.stream().filter(i -> !got.containsKey(i)).count();
            for (Hit hit : isinHits) {
                IsinRecord record = records.get(hit.code());
                if (record != null) {
                    isin(file, hit, record, findings);
                }
            }
        }
        findings.sort(java.util.Comparator.comparingInt(FinDatExFinding::record));
        return new Outcome(List.copyOf(findings), leis.size(), isins.size(), examples, unchecked, List.copyOf(failures),
                cancelled);
    }

    private static Map<String, LeiRecord> cachedLeis(Set<String> leis, LeiCache cache) {
        Map<String, LeiRecord> known = new LinkedHashMap<>();
        leis.forEach(lei -> cache.cached(lei).ifPresent(r -> known.put(lei, r)));
        return known;
    }

    private static Map<String, IsinRecord> cachedIsins(Set<String> isins, Isin.Cache cache) {
        Map<String, IsinRecord> known = new LinkedHashMap<>();
        isins.forEach(isin -> cache.cached(isin).ifPresent(r -> known.put(isin, r)));
        return known;
    }

    /** @return the cells of the columns that hold an identifier of the wanted kind with a valid check digit */
    private static List<Hit> hits(FinDatExFile file, List<Ref> refs, boolean lei) {
        FinDatExTemplates.Template template = file.template();
        List<Hit> hits = new ArrayList<>();
        for (Ref ref : refs) {
            FinDatExTemplates.Field field = template.byNum(ref.num()).orElse(null);
            if (field == null || !file.hasColumn(field)) {
                continue;
            }
            // TPT V8 dropped the type fields of some codes: the column then holds LEIs only
            boolean typed = ref.typeNum() != null && !"lei".equals(field.type);
            for (FinDatExFile.Record record : file.records()) {
                String code = file.value(record, ref.num()).strip().toUpperCase(Locale.ROOT);
                if (code.isEmpty() || (typed && !ref.flag().equalsIgnoreCase(file.value(record, ref.typeNum()).strip()))) {
                    continue;
                }
                if ((lei ? FinancialIdentifiers.checkLei(code) : FinancialIdentifiers.checkIsin(code)) == null) {
                    hits.add(new Hit(ref, record, code));
                }
            }
        }
        return hits;
    }

    private static void lei(FinDatExFile file, Hit hit, LeiRecord record, List<FinDatExFinding> out) {
        LeiRecord.Problem problem = record.problem();
        if (problem != null) {
            Severity severity = switch (problem.severity()) {
                case ERROR -> Severity.ERROR;
                case WARNING -> Severity.WARNING;
                case INFO -> Severity.INFO;
            };
            out.add(finding(file, hit, severity, record.found() ? "LEI-LIVE-STATUS/" : "LEI-LIVE/", hit.ref().num(),
                    hit.code(), problem.message()));
        }
        if (!record.found()) {
            return;
        }
        Ref ref = hit.ref();
        String name = ref.nameNum() == null ? "" : file.value(hit.record(), ref.nameNum()).strip();
        if (!name.isEmpty() && record.legalName() != null && !sameName(name, record.legalName())) {
            out.add(finding(file, hit, Severity.WARNING, "LEI-LIVE-NAME/", ref.nameNum(), name,
                    I18n.t("FinDatEx.online.name", hit.code(), record.legalName())));
        }
        String country = ref.country() == null ? "" : file.value(hit.record(), ref.country()).strip();
        // XA (supranational issuers), EU (EU institutions) and the other X codes name no legal address
        boolean special = java.util.Set.of("XA", "EU", "XL", "XT", "XV").contains(country.toUpperCase(java.util.Locale.ROOT));
        if (!country.isEmpty() && !special && record.country() != null && !record.country().isBlank()
                && !record.country().equalsIgnoreCase(country)) {
            out.add(finding(file, hit, Severity.WARNING, "LEI-LIVE-COUNTRY/", ref.country(), country,
                    I18n.t("FinDatEx.online.country", hit.code(), record.country())));
        }
    }

    private static void isin(FinDatExFile file, Hit hit, IsinRecord record, List<FinDatExFinding> out) {
        IsinRecord.Problem problem = record.problem();
        if (problem != null) {
            out.add(finding(file, hit, problem.severity() == IsinRecord.Severity.WARNING ? Severity.WARNING
                    : Severity.INFO, "ISIN-LIVE/", hit.ref().num(), hit.code(), problem.message()));
        }
        String currencyNum = hit.ref().nameNum();
        String currency = currencyNum == null ? "" : file.value(hit.record(), currencyNum).strip();
        if (record.found() && !currency.isEmpty() && record.currency() != null && !record.currency().isBlank()
                && !record.currency().equalsIgnoreCase(currency)) {
            out.add(finding(file, hit, Severity.WARNING, "ISIN-LIVE-CCY/", currencyNum, currency,
                    I18n.t("FinDatEx.online.currency", hit.code(), record.currency())));
        }
    }

    /** A finding on the field {@code num} of the hit's instrument; the rule id names the identifier's field. */
    private static FinDatExFinding finding(FinDatExFile file, Hit hit, Severity severity, String rule, String num,
                                           String value, String message) {
        FinDatExTemplates.Field field = file.template().byNum(num).orElse(null);
        return new FinDatExFinding(severity, rule + hit.ref().num(), Kind.ONLINE, List.of(), field,
                hit.record().number(), file.cellOfNum(hit.record(), num).line(), value, message, "", "", 1);
    }

    /** @return whether two names of an entity are the same but for case, accents, punctuation and the legal form */
    static boolean sameName(String a, String b) {
        return normalise(a).equals(normalise(b));
    }

    private static String normalise(String name) {
        // "S.A." is one word: the dots of an abbreviation go, other punctuation separates words
        String plain = Normalizer.normalize(name, Normalizer.Form.NFKD).replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT).replace(".", "").replaceAll("[^a-z0-9 ]+", " ").strip();
        StringBuilder out = new StringBuilder();
        for (String token : plain.split("\\s+")) {
            if (!LEGAL_FORMS.contains(token)) {
                out.append(out.isEmpty() ? "" : " ").append(token);
            }
        }
        return out.toString();
    }
}
