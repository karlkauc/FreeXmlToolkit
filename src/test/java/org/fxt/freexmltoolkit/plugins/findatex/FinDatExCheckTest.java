package org.fxt.freexmltoolkit.plugins.findatex;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding.Kind;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding.Severity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayName("FinDatEx check: profiles, conditional fields, cross-field rules")
class FinDatExCheckTest {

    private static Map<String, String> tpt(String version, String cic) {
        return FinDatExSamples.filled(FinDatExSamples.template("TPT", version), "SOLVENCY_II", cic);
    }

    private static FinDatExCheck.Result run(Map<String, String> values, String... profiles) {
        return run(FinDatExSamples.csv(values), profiles);
    }

    private static FinDatExCheck.Result run(String text, String... profiles) {
        return FinDatExCheck.run(FinDatExFile.parse(text).orElseThrow(), profiles.length == 0 ? null : List.of(profiles));
    }

    private static List<String> rules(FinDatExCheck.Result result) {
        return FinDatExSamples.rules(result);
    }

    @Test
    @DisplayName("mandatory fields follow the chosen profiles; one finding names all of them")
    void profiles() {
        Map<String, String> values = tpt("V8.0", "DE31");
        assertEquals(List.of(), rules(run(values)), "the default profile is the template's first: Solvency II");
        assertEquals(List.of("SOLVENCY_II"), run(values).profiles());

        values.put("11_Complete_SCR_delivery", "");
        assertEquals(List.of("PRESENCE/11/SOLVENCY_II@1"), rules(run(values, "SOLVENCY_II")));
        assertEquals(List.of("PRESENCE/133/SST@0"), rules(run(values, "SST")),
                "only Solvency II asks for the SCR delivery flag; SST wants the custodian's name, which has no column");

        values.put("11_Complete_SCR_delivery", "N");
        values.put("133_custodian_name", "Example Custodian Bank");
        values.put("5_Net_asset_valuation_of_the_portfolio_or_the_share_class_in_portfolio_currency", "");
        FinDatExCheck.Result both = run(values, "SST", "SOLVENCY_II", "NO_SUCH_PROFILE");
        assertEquals(List.of("SOLVENCY_II", "SST"), both.profiles(), "in the template's order, unknown codes dropped");
        assertEquals(List.of("PRESENCE/5/SOLVENCY_II@1", "PRESENCE/5/SST@1"), rules(both));
        assertEquals(1, both.findings().size());
        FinDatExFinding finding = both.findings().getFirst();
        assertEquals(Severity.ERROR, finding.severity());
        assertEquals(Kind.PRESENCE, finding.kind());
        assertEquals("the mandatory field is empty (Solvency II, SST (FINMA))", finding.message());
        assertEquals(FinDatExSamples.ISIN, finding.instrument());
        assertEquals(FinDatExSamples.ISIN, finding.fund(), "the portfolio's identification code");

        assertEquals(List.of(), rules(FinDatExCheck.run(FinDatExFile.parse(FinDatExSamples.csv(values)).orElseThrow(), List.of())),
                "no profile: values are still checked, presence is not");
    }

    @Test
    @DisplayName("conditional fields are asked for where the instrument's CIC needs them (warning)")
    void conditional() {
        Map<String, String> bond = tpt("V8.0", "DE21");
        assertEquals(List.of(), rules(run(bond)));
        bond.put("39_Maturity_date", "");
        FinDatExCheck.Result result = run(bond);
        assertEquals(List.of("COND_PRESENCE/39/SOLVENCY_II@1"), rules(result));
        assertEquals(Severity.WARNING, result.findings().getFirst().severity());
        assertEquals("the field is conditional for Solvency II and empty for CIC 21", result.findings().getFirst().message());

        bond.remove("39_Maturity_date");
        FinDatExFinding column = run(bond).findings().getFirst();
        assertEquals(List.of("COND_PRESENCE/39/SOLVENCY_II"), column.ruleIds());
        assertEquals(0, column.record(), "a missing column is one finding");
        assertEquals(1, column.occurrences());

        Map<String, String> equity = tpt("V8.0", "DE31");
        assertFalse(equity.containsKey("39_Maturity_date"), "equity has no maturity");
        assertEquals(List.of(), rules(run(equity)));

        Map<String, String> noCic = tpt("V8.0", "DE21");
        noCic.put("39_Maturity_date", "");
        noCic.put("12_CIC_code_of_the_instrument", "bond");
        assertEquals(List.of("FORMAT/12@1"), rules(run(noCic)), "without a readable CIC no conditional field is asked for");
    }

    @Test
    @DisplayName("TPT V8: fields that are no longer maintained must be empty")
    void notApplicable() {
        Map<String, String> values = tpt("V8.0", "DE21");
        values.put("36_Interest_rate_index_name", "EURIBOR 3M");
        FinDatExCheck.Result result = run(values);
        assertEquals(List.of("NOT_APPLICABLE/36@1"), rules(result));
        assertEquals(Severity.WARNING, result.findings().getFirst().severity());
        assertTrue(rules(run(values, "SST")).stream().noneMatch(r -> r.startsWith("NOT_APPLICABLE")),
                "N/A is a statement of the main profile");

        Map<String, String> v7 = tpt("V7.0", "DE21");
        v7.put("36_Interest_rate_index_name", "EURIBOR 3M");
        assertEquals(List.of(), rules(run(v7)), "V7 still has the field");
    }

    @Test
    @DisplayName("TPT rules over one instrument: interest rate type, PIK, SCR delivery, maturity, underlying CIC")
    void instrumentRules() {
        Map<String, String> bond = tpt("V8.0", "DE21");
        bond.put("32_Interest_rate_type", "Fixed");
        bond.put("33_Coupon_rate", "");
        assertEquals(List.of("XF-10/INTEREST_RATE_TYPE@1"), rules(run(bond)));
        assertEquals("33_Coupon_rate", run(bond).findings().getFirst().field().code);
        assertEquals("the field is required because 32_Interest_rate_type is \"Fixed\"", run(bond).findings().getFirst().message());

        bond.put("32_Interest_rate_type", "Floating");
        bond.put("34_Interest_rate_reference_identification", "");
        bond.put("37_Interest_rate_margin", "");
        assertEquals(List.of("XF-10/INTEREST_RATE_TYPE@1", "XF-10/INTEREST_RATE_TYPE@1"), rules(run(bond)), "V8: 34 and 37");

        Map<String, String> scr = tpt("V8.0", "DE31");
        scr.put("11_Complete_SCR_delivery", "Y");
        assertEquals(11, rules(run(scr)).stream().filter(r -> r.equals("XF-01/COMPLETE_SCR_DELIVERY@1")).count());

        Map<String, String> pik = tpt("V8.0", "DE31");
        pik.put("146_PIK", "4");
        assertEquals(List.of("XF-13/PIK@1"), rules(run(pik)), "PIK on equity");

        Map<String, String> matured = tpt("V8.0", "DE21");
        matured.put("39_Maturity_date", "2020-01-31");
        FinDatExFinding maturity = run(matured).findings().getFirst();
        assertEquals("XF-11/MATURITY_AFTER_REPORTING", maturity.rule());
        assertEquals("the maturity date 2020-01-31 is before the reporting date 2026-09-30", maturity.message());

        // convertible bonds (CIC 22) have an underlying asset, plain bonds (21) do not
        assertTrue(rules(run(tpt("V8.0", "DE22"))).isEmpty(), rules(run(tpt("V8.0", "DE22"))).toString());
        Map<String, String> underlying = tpt("V8.0", "DE22");
        underlying.put("67_CIC_of_the_underlying_asset", "");
        assertTrue(rules(run(underlying)).contains("XF-14/UNDERLYING_CIC@1"), rules(run(underlying)).toString());
        assertTrue(rules(run(underlying)).stream().noneMatch(r -> r.startsWith("COND_PRESENCE/67")), "the rule stands in");
    }

    /** Two portfolios of two instruments each; {@code change} edits the values of an instrument before it is written. */
    private static String portfolios(java.util.function.BiConsumer<Integer, Map<String, String>> change) {
        Map<String, String> first = tpt("V8.0", "DE31");
        StringBuilder text = new StringBuilder(String.join(";", first.keySet())).append(";9_Cash_ratio\n");
        String[] funds = {"LU0274208692", "LU0274208692", "DE0008474008", "DE0008474008"};
        for (int i = 0; i < funds.length; i++) {
            Map<String, String> values = new LinkedHashMap<>(first);
            values.put("1_Portfolio_identifying_data", funds[i]);
            values.put("26_Valuation_weight", "0.5");
            values.put("5_Net_asset_valuation_of_the_portfolio_or_the_share_class_in_portfolio_currency", "1000");
            values.put("8_Share_price", "10");
            values.put("8b_Total_number_of_shares", "100");
            values.put("9_Cash_ratio", "0");
            change.accept(i + 1, values);
            text.append(String.join(";", values.values())).append('\n');
        }
        return text.toString();
    }

    @Test
    @DisplayName("TPT rules per portfolio: weights, cash ratio, net assets, dates")
    void portfolioRules() {
        assertEquals(List.of(), rules(run(portfolios((n, v) -> { }))));

        // weights: 0.5 + 0.47 is inside ± 0.02 of 1, 0.5 + 0.4 is not; only the second portfolio is off
        assertEquals(List.of(), rules(run(portfolios((n, v) -> v.computeIfPresent("26_Valuation_weight", (k, w) -> n == 4 ? "0.481" : w)))));
        FinDatExCheck.Result weights = run(portfolios((n, v) -> v.computeIfPresent("26_Valuation_weight", (k, w) -> n == 4 ? "0.4" : w)));
        assertEquals(List.of("XF-04/POSITION_WEIGHT_SUM@3"), rules(weights));
        assertEquals("DE0008474008", weights.findings().getFirst().fund());
        assertEquals(Severity.WARNING, weights.findings().getFirst().severity());

        // net assets: 1000 against 10 × 100; 1 % is the limit
        assertEquals(List.of(), rules(run(portfolios((n, v) -> v.put("8_Share_price", "10.09")))));
        assertEquals(List.of("XF-06/NAV_PRICE_SHARES@1", "XF-06/NAV_PRICE_SHARES@3"),
                rules(run(portfolios((n, v) -> v.put("8_Share_price", "10.2")))));

        // cash ratio: no cash positions (CIC category 7), a ratio of 0.2 is off by more than 0.05
        assertEquals(List.of(), rules(run(portfolios((n, v) -> v.put("9_Cash_ratio", "0.04")))));
        assertEquals(List.of("XF-05/CASH_PERCENTAGE@1", "XF-05/CASH_PERCENTAGE@3"),
                rules(run(portfolios((n, v) -> v.put("9_Cash_ratio", "0.2")))));

        FinDatExCheck.Result dates = run(portfolios((n, v) -> {
            if (n <= 2) {
                v.put("6_Valuation_date", "2026-09-30");
                v.put("7_Reporting_date", "2026-09-29");
            }
        }));
        assertEquals(List.of("XF-12/DATE_ORDER@1"), rules(dates));
        assertEquals(Severity.ERROR, dates.findings().getFirst().severity());
    }

    @Test
    @DisplayName("EET: a file is checked for the profiles it declares with Y")
    void eetProfiles() {
        FinDatExTemplates.Template eet = FinDatExSamples.template("EET", "V1.1.3");
        assertEquals(List.of("SFDR_PERIODIC", "SFDR_PRECONTRACT", "SFDR_ENTITY", "MIFID_PRODUCTS", "IDD_PRODUCTS",
                "MIFID_DISTRIBUTORS", "IDD_INSURERS"), FinDatExCheck.defaultProfiles(eet));
        Map<String, String> values = new LinkedHashMap<>();
        values.put("00010_EET_Version", "V1.1.3");
        values.put("00070_EET_Data_Reporting_SFDR_Periodic", "N");
        values.put("00080_EET_Data_Reporting_SFDR_Entity_Level", "Y");
        assertEquals(List.of("SFDR_ENTITY"), run(values).profiles());
        assertEquals(List.of(), run(values, "SFDR_PERIODIC").profiles(), "asked for, but the file does not declare it");
        values.put("00070_EET_Data_Reporting_SFDR_Periodic", "y");
        assertEquals(List.of("SFDR_PERIODIC", "SFDR_ENTITY"), run(values).profiles());
        assertEquals(List.of("SFDR_PERIODIC", "LOOK_THROUGH"), run(values, "SFDR_PERIODIC", "LOOK_THROUGH").profiles(),
                "a profile without a data reporting field needs no declaration");
    }

    static Stream<Arguments> jsonRules() {
        List<Arguments> all = new ArrayList<>();
        for (String name : FinDatExTemplates.names()) {
            List<FinDatExRules.Rule> rules = FinDatExRules.of(name).rules;
            for (int i = 0; i < rules.size(); i++) {
                all.add(Arguments.of(name, i, rules.get(i).id));
            }
        }
        return all.stream();
    }

    /** A file with the rule's fields only: the condition holds, the fields in {@code filled} have a value. */
    private static List<String> apply(FinDatExTemplates.Template template, FinDatExRules.Rule rule, boolean condition,
                                      List<String> filled) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put(template.versionField(), template.version);
        String source = rule.when.sources().getFirst();
        String value = rule.when.equalsAny != null ? rule.when.equalsAny.getFirst()
                : rule.when.greaterThan != null ? String.valueOf(rule.when.greaterThan + 1) : "x";
        values.put(template.byNum(source).orElseThrow().code, condition ? value : "");
        List<String> targets = rule.require != null ? rule.require : rule.absent != null ? rule.absent : rule.anyOf;
        for (String num : targets) {
            values.putIfAbsent(template.byNum(num).orElseThrow().code, filled.contains(num) ? "1" : "");
        }
        FinDatExFile file = FinDatExFile.parse(FinDatExSamples.csv(values), template).orElseThrow();
        List<FinDatExFinding> out = new ArrayList<>();
        FinDatExRules.check(List.of(rule), file, file.records().getFirst(), out);
        assertTrue(out.stream().allMatch(f -> f.kind() == Kind.CROSS_FIELD && f.severity() == rule.level()));
        return out.stream().map(f -> f.rule() + " " + f.field().num).toList();
    }

    @ParameterizedTest(name = "{0} {2}")
    @MethodSource("jsonRules")
    @DisplayName("every rule of rules.json fires when its condition holds, and only then")
    void jsonRule(String name, int index, String id) {
        FinDatExRules.Rule rule = FinDatExRules.of(name).rules.get(index);
        FinDatExTemplates.Template template = FinDatExTemplates.versions(name).reversed().stream()
                .filter(rule::appliesTo).findFirst().orElseThrow();
        assertTrue(FinDatExRules.of(name).rulesFor(template).contains(rule));
        if (rule.require != null) {
            assertEquals(rule.require.stream().map(n -> id.replace("{field}", n) + " " + n).toList(),
                    apply(template, rule, true, List.of()), "every required field that is empty");
            assertEquals(List.of(), apply(template, rule, true, rule.require));
            assertEquals(List.of(), apply(template, rule, false, List.of()), "condition not met");
        } else if (rule.absent != null) {
            assertEquals(rule.absent.stream().map(n -> id.replace("{field}", n) + " " + n).toList(),
                    apply(template, rule, true, rule.absent));
            assertEquals(List.of(), apply(template, rule, true, List.of()));
            assertEquals(List.of(), apply(template, rule, false, rule.absent), "condition not met");
        } else {
            assertEquals(List.of(id + " " + rule.anyOf.getFirst()), apply(template, rule, true, List.of()));
            assertEquals(List.of(), apply(template, rule, true, List.of(rule.anyOf.getLast())));
            assertEquals(List.of(), apply(template, rule, false, List.of()), "condition not met");
        }
    }

    @Test
    @DisplayName("rules of one version only: V8 dropped the rules its N/A fields made pointless")
    void versionedRules() {
        List<String> v7 = FinDatExRules.of("TPT").rulesFor(FinDatExSamples.template("TPT", "V7.0")).stream().map(r -> r.id).toList();
        List<String> v8 = FinDatExRules.of("TPT").rulesFor(FinDatExSamples.template("TPT", "V8.0")).stream().map(r -> r.id).toList();
        assertTrue(v7.contains("XF-09/CUSTODIAN_PAIR") && !v8.contains("XF-09/CUSTODIAN_PAIR"));
        assertTrue(v7.contains("XF-20/ISSUER_LEI_PRESENT") && !v8.contains("XF-20/ISSUER_LEI_PRESENT"));
        assertTrue(v8.contains("XF-25/COLLATERAL_VALUE") && v7.contains("XF-25/COLLATERAL_VALUE"));
        assertTrue(FinDatExRules.of("EET").rules.stream().allMatch(r -> r.versions == null), "EET: the same in both versions");
        assertEquals(List.of(), FinDatExRules.of("EMT").rules);
    }

    @Test
    @DisplayName("values: dates, date lists, numbers, NACE, CIC, countries, lengths")
    void formats() {
        FinDatExTemplates.Template tpt = FinDatExSamples.template("TPT", "V8.0");
        Map<String, String> values = tpt("V8.0", "DE21");
        values.put("6_Valuation_date", "2026-02-30");
        values.put("24_Market_valuation_in_portfolio_currency_(B)", "1.250,50");
        values.put("52_Issuer_country", "ZZ");
        values.put("38_Coupon_payment_frequency", "3");
        FinDatExCheck.Result result = run(values);
        assertEquals(List.of("FORMAT/6@1", "FORMAT/24@1", "FORMAT/38@1", "FORMAT/52@1"), rules(result));
        assertEquals(List.of(Kind.FORMAT, Kind.FORMAT, Kind.CODE_LIST, Kind.FORMAT),
                result.findings().stream().map(FinDatExFinding::kind).toList());
        assertEquals("expected one of 0, 1, 2, 4, 12, 52", result.findings().get(2).message());
        assertEquals("3", result.findings().get(2).value());

        FinDatExTemplates.Field nace = tpt.fields.stream().filter(f -> "nace".equals(f.type)).findFirst().orElseThrow();
        FinDatExFile file = FinDatExFile.parse(FinDatExSamples.csv(values)).orElseThrow();
        FinDatExFile.Record record = file.records().getFirst();
        assertEquals(null, FinDatExFieldChecks.check(nace, "K6430", file, record));
        assertEquals(null, FinDatExFieldChecks.check(nace, "k", file, record));
        assertEquals("FORMAT/" + nace.num, FinDatExFieldChecks.check(nace, "K64.30", file, record).rule());
        assertEquals("FORMAT/" + nace.num, FinDatExFieldChecks.check(nace, "Z1", file, record).rule());
        assertEquals("21", FinDatExFieldChecks.cicClass("DE21"));
        assertEquals("", FinDatExFieldChecks.cicClass("D21"));
    }
}
