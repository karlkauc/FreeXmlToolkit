package org.fxt.freexmltoolkit.service.jsonschema;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.fxt.freexmltoolkit.i18n.I18n;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

/**
 * Checks one scalar value against what a JSON Schema says about its place ({@link SchemaView}):
 * type, {@code enum} / {@code const}, numeric limits, {@code multipleOf}, string lengths and
 * {@code pattern}. Editing help while typing - the validator of the whole document stays the
 * authority (a {@link SchemaView} merges alternatives, so this check can be stricter than it).
 */
public final class JsonValueCheck {

    private JsonValueCheck() {
    }

    /**
     * @param view  what the schema says about the place
     * @param value the value (a primitive or JSON null)
     * @return why the value does not fit, or {@code null} when it does (or nothing is known)
     */
    public static String problem(SchemaView view, JsonElement value) {
        if (view == null || !view.known() || value == null) {
            return null;
        }
        String type = JsonSchemaResolver.typeOf(value);
        if (!view.types().isEmpty() && !view.types().contains(type)
                && !("integer".equals(type) && view.types().contains("number"))) {
            return I18n.t("JsonValueCheck.type", view.typeText(), type);
        }
        List<JsonElement> allowed = view.allowedValues();
        if (!allowed.isEmpty() && allowed.stream().noneMatch(a -> sameValue(a, value))) {
            return I18n.t("JsonValueCheck.allowed", String.join(", ", allowed.stream().map(JsonElement::toString).toList()));
        }
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
            return numberProblem(view, new BigDecimal(value.getAsString()));
        }
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
            return stringProblem(view, value.getAsString());
        }
        return null;
    }

    private static String numberProblem(SchemaView view, BigDecimal number) {
        BigDecimal limit = decimal(view, "minimum");
        if (limit != null && number.compareTo(limit) < 0) {
            return I18n.t("JsonValueCheck.minimum", limit.toPlainString());
        }
        limit = decimal(view, "exclusiveMinimum");
        if (limit != null && number.compareTo(limit) <= 0) {
            return I18n.t("JsonValueCheck.exclusiveMinimum", limit.toPlainString());
        }
        limit = decimal(view, "maximum");
        if (limit != null && number.compareTo(limit) > 0) {
            return I18n.t("JsonValueCheck.maximum", limit.toPlainString());
        }
        limit = decimal(view, "exclusiveMaximum");
        if (limit != null && number.compareTo(limit) >= 0) {
            return I18n.t("JsonValueCheck.exclusiveMaximum", limit.toPlainString());
        }
        limit = decimal(view, "multipleOf");
        if (limit != null && limit.signum() > 0 && number.remainder(limit).signum() != 0) {
            return I18n.t("JsonValueCheck.multipleOf", limit.toPlainString());
        }
        return null;
    }

    private static String stringProblem(SchemaView view, String text) {
        int length = text.codePointCount(0, text.length());
        BigDecimal limit = decimal(view, "minLength");
        if (limit != null && length < limit.intValue()) {
            return I18n.t("JsonValueCheck.minLength", limit.intValue());
        }
        limit = decimal(view, "maxLength");
        if (limit != null && length > limit.intValue()) {
            return I18n.t("JsonValueCheck.maxLength", limit.intValue());
        }
        String pattern = view.constraints().get("pattern");
        if (pattern != null) {
            try {
                if (!Pattern.compile(pattern).matcher(text).find()) {
                    return I18n.t("JsonValueCheck.pattern", pattern);
                }
            } catch (PatternSyntaxException e) {
                return null; // an ECMA-only construct Java does not know: no verdict
            }
        }
        return null;
    }

    /** {@code 1} and {@code 1.0} are the same JSON number. */
    private static boolean sameValue(JsonElement a, JsonElement b) {
        if (a.isJsonPrimitive() && b.isJsonPrimitive()) {
            JsonPrimitive pa = a.getAsJsonPrimitive();
            JsonPrimitive pb = b.getAsJsonPrimitive();
            if (pa.isNumber() && pb.isNumber()) {
                return new BigDecimal(pa.getAsString()).compareTo(new BigDecimal(pb.getAsString())) == 0;
            }
        }
        return a.equals(b);
    }

    private static BigDecimal decimal(SchemaView view, String keyword) {
        String text = view.constraints().get(keyword);
        if (text == null) {
            return null;
        }
        try {
            return new BigDecimal(text.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
