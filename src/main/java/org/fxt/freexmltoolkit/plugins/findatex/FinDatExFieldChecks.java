package org.fxt.freexmltoolkit.plugins.findatex;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding.Kind;
import org.fxt.freexmltoolkit.service.finance.FinancialIdentifiers;

/**
 * The checks of a single value against its field's codification: dates, closed lists, numbers, ISO 4217
 * currencies, ISO 3166 countries, CIC and NACE codes, text lengths, and the check digits of LEIs and of
 * ISINs / LEIs where the identification type says so. Letter case is not held against a value.
 */
final class FinDatExFieldChecks {

    /** Why a value does not fit its field. */
    record Failure(String rule, Kind kind, String message) {
    }

    private static final Pattern NUMBER = Pattern.compile("[-+]?(\\d+([.,]\\d*)?|[.,]\\d+)([eE][-+]?\\d+)?");
    /** CIC: country of listing (or XL not listed, XT not tradable), category 0-9/A-F, subcategory. */
    private static final Pattern CIC = Pattern.compile("[A-Z]{2}[0-9A-F][0-9A-Z]");
    /** NACE: a section letter A..U, then up to four digits (no dots). */
    private static final Pattern NACE = Pattern.compile("[A-U]\\d{0,4}");
    private static final Pattern LIST_SEPARATOR = Pattern.compile("\\s*[;/]\\s*");
    /**
     * ISO 3166 alpha-2 and the codes the templates name beside it, as the reference validator accepts them: XA
     * supranational issuers and EU European Union institutions (TPT 52 closed list), XL / XT / XV (off-shore,
     * supranational, other) and XK Kosovo.
     */
    private static final Set<String> COUNTRIES = countries();
    /** ISO 4217 plus the codes the templates name beside it (offshore renminbi, Channel Islands pounds …). */
    private static final Set<String> CURRENCIES;
    private static final List<DateTimeFormatter> DATE_TIMES = List.of(
            strict("uuuu-MM-dd HH:mm:ss"), strict("uuuu-MM-dd'T'HH:mm:ss"), strict("uuuu-MM-dd HH:mm"),
            strict("uuuu-MM-dd'T'HH:mm"));
    private static final DateTimeFormatter DATE = strict("uuuu-MM-dd");

    static {
        Set<String> codes = Currency.getAvailableCurrencies().stream().map(Currency::getCurrencyCode)
                .collect(Collectors.toSet());
        codes.addAll(List.of("CNH", "CNT", "GGP", "IMP", "JEP", "KID", "NIS", "PRB", "TVD"));
        CURRENCIES = Set.copyOf(codes);
    }

    private FinDatExFieldChecks() {
    }

    private static DateTimeFormatter strict(String pattern) {
        return DateTimeFormatter.ofPattern(pattern).withResolverStyle(ResolverStyle.STRICT);
    }

    /** @return the CIC code's category and sub-category ({@code "31"} of {@code DE31}), or {@code ""} */
    static String cicClass(String cic) {
        String value = cic == null ? "" : cic.strip().toUpperCase(Locale.ROOT);
        return CIC.matcher(value).matches() ? value.substring(2) : "";
    }

    private static Set<String> countries() {
        Set<String> codes = new java.util.HashSet<>(Set.of(Locale.getISOCountries()));
        codes.addAll(List.of("XA", "EU", "XL", "XT", "XV", "XK"));
        return Set.copyOf(codes);
    }

    /** @return the ISO date a value holds, or {@code null} */
    static LocalDate date(String value) {
        try {
            return LocalDate.parse(value.strip(), DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** @return the number a value holds (decimal point or comma), or {@code null} */
    static Double number(String value) {
        String text = value == null ? "" : value.strip();
        if (!NUMBER.matcher(text).matches()) {
            return null;
        }
        try {
            return Double.valueOf(text.replace(',', '.'));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * @param value the stripped, non-empty value
     * @return why the value does not fit the field, or {@code null}
     */
    static Failure check(FinDatExTemplates.Field field, String value, FinDatExFile file, FinDatExFile.Record record) {
        String rule = "FORMAT/" + field.num;
        return switch (field.type == null ? "text" : field.type) {
            case "version" -> null; // the version rule reports it
            case "datetime" -> dateTime(value) ? null
                    : format(rule, "FinDatEx.format.datetime");
            case "date" -> date(value) != null || field.lists(value) ? null : field.values == null
                    ? format(rule, "FinDatEx.format.date")
                    : format(rule, "FinDatEx.format.date-or-list", String.join(", ", field.values));
            case "dateList" -> LIST_SEPARATOR.splitAsStream(value).filter(p -> !p.isEmpty()).allMatch(p -> date(p) != null)
                    ? null : format(rule, "FinDatEx.format.date-list");
            case "enum", "identifierType" -> field.values == null || field.lists(value) ? null
                    : new Failure(rule, Kind.CODE_LIST, I18n.t("FinDatEx.format.enum", String.join(", ", field.values)));
            case "currency" -> currency(rule, value);
            case "lei" -> FinancialIdentifiers.checkLei(value.toUpperCase(Locale.ROOT)) == null ? null
                    : new Failure("LEI/" + field.num, Kind.IDENTIFIER, I18n.t("FinDatEx.identifier.lei"));
            case "identifier" -> identifier(field, value, file, record);
            case "cic" -> cic(rule, value.toUpperCase(Locale.ROOT));
            case "country" -> COUNTRIES.contains(value.toUpperCase(Locale.ROOT)) ? null
                    : format(rule, "FinDatEx.format.country");
            case "nace" -> NACE.matcher(value.toUpperCase(Locale.ROOT)).matches() ? null
                    : format(rule, "FinDatEx.format.nace");
            case "integer" -> integer(rule, field, value);
            case "number" -> NUMBER.matcher(value).matches() || field.lists(value) ? null : field.values == null
                    ? format(rule, "FinDatEx.format.number")
                    : format(rule, "FinDatEx.format.number-or-list", String.join(", ", field.values));
            default -> field.max != null && value.length() > field.max
                    ? format(rule, "FinDatEx.format.length", field.max) : null;
        };
    }

    private static Failure format(String rule, String key, Object... args) {
        return new Failure(rule, Kind.FORMAT, I18n.t(key, args));
    }

    private static boolean dateTime(String value) {
        String text = value.replaceAll("\\s+", " ");
        for (DateTimeFormatter formatter : DATE_TIMES) {
            try {
                LocalDateTime.parse(text, formatter);
                return true;
            } catch (DateTimeParseException e) {
                // the next form
            }
        }
        return date(text) != null; // a date without a time is let through
    }

    private static Failure currency(String rule, String value) {
        String code = value.toUpperCase(Locale.ROOT);
        if (code.length() != 3) {
            return format(rule, "FinDatEx.format.currency");
        }
        return CURRENCIES.contains(code) ? null : format(rule, "FinDatEx.format.currency-unknown", code);
    }

    /** Type 1 of the identification type field: an ISIN (instruments, funds) or an LEI (issuers). */
    private static Failure identifier(FinDatExTemplates.Field field, String value, FinDatExFile file,
                                      FinDatExFile.Record record) {
        FinDatExTemplates.Field type = field.typeField == null ? null
                : file.template().field(field.typeField).orElse(null);
        if (type == null || !file.cell(record, type.code).value().strip().equals("1")) {
            return field.max != null && value.length() > field.max
                    ? format("FORMAT/" + field.num, "FinDatEx.format.length", field.max) : null;
        }
        String code = value.toUpperCase(Locale.ROOT);
        if ("lei".equals(field.type1)) {
            return FinancialIdentifiers.checkLei(code) == null ? null : new Failure("LEI/" + field.num + "/" + type.num,
                    Kind.IDENTIFIER, I18n.t("FinDatEx.identifier.lei-type1"));
        }
        return FinancialIdentifiers.checkIsin(code) == null ? null : new Failure("ISIN/" + field.num + "/" + type.num,
                Kind.IDENTIFIER, I18n.t("FinDatEx.identifier.isin-type1"));
    }

    /** A CIC code: two letters (ISO country, XL, XT …), the category 0-9/A-F and the subcategory. */
    private static Failure cic(String rule, String value) {
        if (!CIC.matcher(value).matches()) {
            return format(rule, "FinDatEx.format.cic");
        }
        String country = value.substring(0, 2);
        return COUNTRIES.contains(country) ? null : format(rule, "FinDatEx.format.cic-country", country);
    }

    private static Failure integer(String rule, FinDatExTemplates.Field field, String value) {
        try {
            BigDecimal number = new BigDecimal(value);
            if (number.stripTrailingZeros().scale() > 0) {
                return format(rule, "FinDatEx.format.integer");
            }
            if ((field.min != null && number.intValue() < field.min) || (field.max != null && number.intValue() > field.max)) {
                return new Failure(rule, Kind.CODE_LIST, I18n.t("FinDatEx.format.integer-range", field.min, field.max));
            }
            return null;
        } catch (NumberFormatException e) {
            return format(rule, "FinDatEx.format.integer");
        }
    }
}
