package org.fxt.freexmltoolkit.service.csv;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.regex.Pattern;

import org.fxt.freexmltoolkit.service.finance.FinancialIdentifiers;

/**
 * The kinds of values a CSV column holds, recognised by their form: integers, decimals with a
 * point or a comma, dates in four formats, booleans, financial identifiers (ISIN, LEI, IBAN) and
 * text. A value of a recognised kind can be checked ({@link #problem}): a date that does not exist,
 * an identifier with a wrong check digit.
 */
public enum CsvValueType {
    INTEGER, DECIMAL_POINT, DECIMAL_COMMA, DATE_ISO, DATE_DOT, DATE_SLASH_US, DATE_SLASH_EU, BOOLEAN, ISIN, LEI, IBAN, TEXT;

    private static final Pattern INTEGER_FORM = Pattern.compile("[-+]?\\d{1,18}");
    private static final Pattern DECIMAL_POINT_FORM = Pattern.compile("[-+]?(\\d{1,3}(,\\d{3})+|\\d+)?\\.\\d+");
    private static final Pattern DECIMAL_COMMA_FORM = Pattern.compile("[-+]?(\\d{1,3}(\\.\\d{3})+|\\d+)?,\\d+");
    private static final Pattern DATE_ISO_FORM = Pattern.compile("\\d{4}-\\d{1,2}-\\d{1,2}");
    private static final Pattern DATE_DOT_FORM = Pattern.compile("\\d{1,2}\\.\\d{1,2}\\.\\d{4}");
    private static final Pattern DATE_SLASH_FORM = Pattern.compile("\\d{1,2}/\\d{1,2}/\\d{4}");
    private static final Pattern ISIN_FORM = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}\\d");
    private static final Pattern LEI_FORM = Pattern.compile("[A-Z0-9]{18}\\d{2}");
    private static final Pattern IBAN_FORM = Pattern.compile("[A-Z]{2}\\d{2}[A-Z0-9 ]{10,34}");

    /** @return the kind a single value looks like ({@code TEXT} for anything else) */
    public static CsvValueType of(String raw) {
        String v = raw.strip();
        if (v.isEmpty()) {
            return TEXT;
        }
        if (INTEGER_FORM.matcher(v).matches()) {
            return INTEGER;
        }
        if (DECIMAL_POINT_FORM.matcher(v).matches()) {
            return DECIMAL_POINT;
        }
        if (DECIMAL_COMMA_FORM.matcher(v).matches()) {
            return DECIMAL_COMMA;
        }
        if (DATE_ISO_FORM.matcher(v).matches()) {
            return DATE_ISO;
        }
        if (DATE_DOT_FORM.matcher(v).matches()) {
            return DATE_DOT;
        }
        if (DATE_SLASH_FORM.matcher(v).matches()) {
            int first = Integer.parseInt(v.substring(0, v.indexOf('/')));
            return first > 12 ? DATE_SLASH_EU : DATE_SLASH_US;
        }
        String lower = v.toLowerCase(java.util.Locale.ROOT);
        if (lower.equals("true") || lower.equals("false")) {
            return BOOLEAN;
        }
        if (ISIN_FORM.matcher(v).matches()) {
            return ISIN;
        }
        if (LEI_FORM.matcher(v).matches()) {
            return LEI;
        }
        if (IBAN_FORM.matcher(v).matches() && v.replace(" ", "").length() >= 15) {
            return IBAN;
        }
        return TEXT;
    }

    /** @return whether a value of this kind is a number */
    public boolean numeric() {
        return this == INTEGER || this == DECIMAL_POINT || this == DECIMAL_COMMA;
    }

    /** @return whether a value of this kind is a date */
    public boolean date() {
        return this == DATE_ISO || this == DATE_DOT || this == DATE_SLASH_US || this == DATE_SLASH_EU;
    }

    /** @return whether a value of another kind fits a column of this kind (an integer fits a decimal column) */
    public boolean accepts(CsvValueType value) {
        if (value == this) {
            return true;
        }
        return (this == DECIMAL_POINT || this == DECIMAL_COMMA) && value == INTEGER
                || (this == DATE_SLASH_US && value == DATE_SLASH_EU) || (this == DATE_SLASH_EU && value == DATE_SLASH_US);
    }

    /** @return the number a value of a numeric kind stands for, or {@code null} */
    public java.math.BigDecimal number(String raw) {
        String v = raw.strip();
        try {
            return switch (this) {
                case INTEGER -> new java.math.BigDecimal(v);
                case DECIMAL_POINT -> new java.math.BigDecimal(v.replace(",", ""));
                case DECIMAL_COMMA -> new java.math.BigDecimal(v.replace(".", "").replace(',', '.'));
                default -> null;
            };
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** @return the date a value of a date kind stands for, or {@code null} when it does not exist */
    public LocalDate dateOf(String raw) {
        String pattern = switch (this) {
            case DATE_ISO -> "uuuu-M-d";
            case DATE_DOT -> "d.M.uuuu";
            case DATE_SLASH_US -> "M/d/uuuu";
            case DATE_SLASH_EU -> "d/M/uuuu";
            default -> null;
        };
        if (pattern == null) {
            return null;
        }
        try {
            return LocalDate.parse(raw.strip(), DateTimeFormatter.ofPattern(pattern).withResolverStyle(ResolverStyle.STRICT));
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** @return why a value of this kind is not valid (a date that does not exist, a wrong check digit), or {@code null} */
    public String problem(String raw) {
        String v = raw.strip();
        if (date()) {
            return dateOf(v) == null ? org.fxt.freexmltoolkit.i18n.I18n.t("CsvLint.no-date", v) : null;
        }
        return switch (this) {
            case ISIN -> FinancialIdentifiers.checkIsin(v);
            case LEI -> FinancialIdentifiers.checkLei(v);
            case IBAN -> FinancialIdentifiers.checkIban(v);
            default -> null;
        };
    }
}
