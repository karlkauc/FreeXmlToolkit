package org.fxt.freexmltoolkit.plugins.findatex;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding.Kind;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding.Severity;

/**
 * The TPT rules that look at a whole portfolio or need more than "field filled": the sum of the position
 * weights (XF-04), the cash ratio (XF-05), net assets against share price × shares (XF-06), maturity and
 * reporting dates (XF-11, XF-12), PIK only for bonds and loans (XF-13) and the CIC of the underlying asset
 * (XF-14). A file may hold several portfolios; consecutive instruments with the same portfolio id (field 1)
 * form one.
 */
final class FinDatExCrossChecks {

    /** The position weights of a portfolio add up to 1 within this. */
    static final double WEIGHT_TOLERANCE = 0.02;
    /** The declared cash ratio matches the cash positions within this. */
    static final double CASH_TOLERANCE = 0.05;
    /** Net assets match share price × shares within this share of the net assets. */
    static final double NAV_TOLERANCE = 0.01;

    /** The instruments of one portfolio, in file order. */
    record Fund(String id, List<FinDatExFile.Record> records) {
    }

    private FinDatExCrossChecks() {
    }

    /** @return the portfolios of a file: consecutive instruments with the same value in the field {@code idNum} */
    static List<Fund> funds(FinDatExFile file, String idNum) {
        List<Fund> funds = new ArrayList<>();
        String current = null;
        List<FinDatExFile.Record> records = new ArrayList<>();
        for (FinDatExFile.Record record : file.records()) {
            String id = idNum == null ? "" : file.value(record, idNum);
            boolean next = records.isEmpty() || (!id.isEmpty() && !id.equals(current));
            if (next && !records.isEmpty()) {
                funds.add(new Fund(current == null ? "" : current, records));
                records = new ArrayList<>();
            }
            if (next) {
                current = id;
            }
            records.add(record);
        }
        if (!records.isEmpty()) {
            funds.add(new Fund(current == null ? "" : current, records));
        }
        return funds;
    }

    static void check(FinDatExFile file, List<Fund> funds, List<FinDatExFinding> out) {
        for (Fund fund : funds) {
            weights(file, fund, out);
            cash(file, fund, out);
            netAssets(file, fund, out);
            reportingDate(file, fund, out);
        }
        LocalDate reporting = file.records().stream().map(r -> FinDatExFieldChecks.date(file.value(r, "7")))
                .filter(d -> d != null).findFirst().orElse(null);
        FinDatExTemplates.Field maturity = file.template().byNum("39").orElse(null);
        FinDatExTemplates.Field underlying = file.template().byNum("67").orElse(null);
        for (FinDatExFile.Record record : file.records()) {
            String cic = FinDatExFieldChecks.cicClass(file.value(record, "12"));
            if (cic.isEmpty()) {
                continue;
            }
            char category = cic.charAt(0);
            char sub = cic.charAt(1);
            LocalDate matures = FinDatExFieldChecks.date(file.value(record, "39"));
            if (reporting != null && matures != null && maturity != null && maturity.appliesTo(category, sub)
                    && matures.isBefore(reporting)) {
                out.add(finding(Severity.WARNING, "XF-11/MATURITY_AFTER_REPORTING", file, record, "39",
                        I18n.t("FinDatEx.cross.maturity", matures, reporting)));
            }
            if (!file.value(record, "146").isEmpty() && category != '2' && category != '8') {
                out.add(finding(Severity.WARNING, "XF-13/PIK", file, record, "146", I18n.t("FinDatEx.cross.pik")));
            }
            if (underlying != null && !underlying.appliesAlways() && underlying.appliesTo(category, sub)
                    && file.value(record, "67").isEmpty()) {
                out.add(finding(Severity.ERROR, "XF-14/UNDERLYING_CIC", file, record, "67",
                        I18n.t("FinDatEx.cross.underlying-cic", cic)));
            }
        }
    }

    /** XF-04: the position weights (field 26) of a portfolio add up to 1. */
    private static void weights(FinDatExFile file, Fund fund, List<FinDatExFinding> out) {
        double sum = 0;
        int counted = 0;
        for (FinDatExFile.Record record : fund.records()) {
            Double weight = FinDatExFieldChecks.number(file.value(record, "26"));
            if (weight != null) {
                sum += weight;
                counted++;
            }
        }
        if (counted > 0 && Math.abs(sum - 1.0) > WEIGHT_TOLERANCE) {
            out.add(finding(Severity.WARNING, "XF-04/POSITION_WEIGHT_SUM", file, fund.records().getFirst(), "26",
                    I18n.t("FinDatEx.cross.weights", decimal(sum), String.valueOf(WEIGHT_TOLERANCE))));
        }
    }

    /** XF-05: the cash ratio (field 9) is the market value of the cash positions (CIC category 7) by the net assets. */
    private static void cash(FinDatExFile file, Fund fund, List<FinDatExFinding> out) {
        Double declared = first(file, fund, "9");
        Double netAssets = first(file, fund, "5");
        if (declared == null || netAssets == null || netAssets == 0) {
            return;
        }
        double cash = 0;
        for (FinDatExFile.Record record : fund.records()) {
            Double value = FinDatExFieldChecks.number(file.value(record, "24"));
            if (value != null && FinDatExFieldChecks.cicClass(file.value(record, "12")).startsWith("7")) {
                cash += value;
            }
        }
        double computed = cash / netAssets;
        if (Math.abs(computed - declared) > CASH_TOLERANCE) {
            out.add(finding(Severity.WARNING, "XF-05/CASH_PERCENTAGE", file, fund.records().getFirst(), "9",
                    I18n.t("FinDatEx.cross.cash", decimal(declared), decimal(computed), String.valueOf(CASH_TOLERANCE))));
        }
    }

    /** XF-06: the net assets (field 5) are the share price (8) times the number of shares (8b). */
    private static void netAssets(FinDatExFile file, Fund fund, List<FinDatExFinding> out) {
        Double netAssets = first(file, fund, "5");
        Double price = first(file, fund, "8");
        Double shares = first(file, fund, "8b");
        if (netAssets == null || price == null || shares == null || netAssets == 0) {
            return;
        }
        double computed = price * shares;
        if (Math.abs(computed - netAssets) / Math.abs(netAssets) > NAV_TOLERANCE) {
            out.add(finding(Severity.WARNING, "XF-06/NAV_PRICE_SHARES", file, fund.records().getFirst(), "5",
                    I18n.t("FinDatEx.cross.net-assets", decimal(netAssets), decimal(computed))));
        }
    }

    /** XF-12: the reporting date (field 7) is not before the valuation date (field 6). */
    private static void reportingDate(FinDatExFile file, Fund fund, List<FinDatExFinding> out) {
        for (FinDatExFile.Record record : fund.records()) {
            LocalDate valuation = FinDatExFieldChecks.date(file.value(record, "6"));
            LocalDate reporting = FinDatExFieldChecks.date(file.value(record, "7"));
            if (valuation == null || reporting == null) {
                continue;
            }
            if (reporting.isBefore(valuation)) {
                out.add(finding(Severity.ERROR, "XF-12/DATE_ORDER", file, record, "7",
                        I18n.t("FinDatEx.cross.date-order", reporting, valuation)));
            }
            return; // the dates are the portfolio's: its first instrument with both is enough
        }
    }

    private static Double first(FinDatExFile file, Fund fund, String num) {
        for (FinDatExFile.Record record : fund.records()) {
            String value = file.value(record, num);
            if (!value.isEmpty()) {
                return FinDatExFieldChecks.number(value);
            }
        }
        return null;
    }

    private static String decimal(double value) {
        return String.format(Locale.ROOT, "%.4f", value);
    }

    private static FinDatExFinding finding(Severity severity, String rule, FinDatExFile file, FinDatExFile.Record record,
                                           String num, String message) {
        FinDatExFile.Cell cell = file.cellOfNum(record, num);
        return new FinDatExFinding(severity, rule, Kind.CROSS_FIELD, List.of(), file.template().byNum(num).orElse(null),
                record.number(), cell.line(), cell.value().strip(), message, "", "", 1);
    }
}
