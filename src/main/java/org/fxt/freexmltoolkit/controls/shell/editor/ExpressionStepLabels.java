package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Calculate;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Call;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Field;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.FirstOf;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.FormatDate;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.FormatNumber;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Formula;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Given;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Join;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.LookUp;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Pick;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.ReplaceEmpty;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Text;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Variable;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Where;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.StepCatalog;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.StepCatalog.Offer;

/** What the steps of the expression builder are called, in the words of a person who does not know XPath. */
final class ExpressionStepLabels {

    /** Signs for the operators of {@link Calculate}. */
    static final Map<String, String> OPERATORS = Map.of("*", "×", "div", "÷", "+", "+", "-", "−", "idiv", "÷ (…,0)", "mod", "mod");

    private static final Map<Offer, String> ICONS = Map.ofEntries(Map.entry(Offer.COUNT, "bi-123"),
            Map.entry(Offer.SUM, "bi-collection"), Map.entry(Offer.AVERAGE, "bi-collection"),
            Map.entry(Offer.SMALLEST, "bi-collection"), Map.entry(Offer.LARGEST, "bi-collection"),
            Map.entry(Offer.FIRST, "bi-list-ol"), Map.entry(Offer.FORMAT_NUMBER, "bi-hash"), Map.entry(Offer.JOIN, "bi-type"),
            Map.entry(Offer.REPLACE_EMPTY, "bi-circle-half"), Map.entry(Offer.CALCULATE, "bi-calculator"),
            Map.entry(Offer.FORMAT_DATE, "bi-calendar3"), Map.entry(Offer.LOOK_UP, "bi-key"),
            Map.entry(Offer.FIRST_OF, "bi-layers"), Map.entry(Offer.UPPER_CASE, "bi-fonts"),
            Map.entry(Offer.LOWER_CASE, "bi-fonts"), Map.entry(Offer.TRIM, "bi-fonts"),
            Map.entry(Offer.PART_OF_TEXT, "bi-scissors"), Map.entry(Offer.REPLACE, "bi-fonts"), Map.entry(Offer.WHERE, "bi-funnel"));

    private ExpressionStepLabels() {
    }

    static String key(Offer offer) {
        return offer.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
    }

    static String title(Offer offer) {
        return I18n.t("ExpressionBuilder.step." + key(offer));
    }

    static String icon(Offer offer) {
        return ICONS.get(offer);
    }

    static String title(ExpressionStep step) {
        return switch (step) {
            case Field _ -> I18n.t("ExpressionBuilder.step.field");
            case Variable _ -> I18n.t("ExpressionBuilder.step.variable");
            case Text _ -> I18n.t("ExpressionBuilder.step.text");
            case ExpressionStep.Number _ -> I18n.t("ExpressionBuilder.step.number");
            case Given _ -> I18n.t("ExpressionBuilder.step.given");
            case Formula _ -> I18n.t("ExpressionBuilder.step.formula");
            case Where _ -> I18n.t("ExpressionBuilder.step.where");
            case Call call -> Offer.ofCall(call.function()).map(ExpressionStepLabels::title).orElse(call.function());
            default -> title(offer(step));
        };
    }

    static String icon(ExpressionStep step) {
        return switch (step) {
            case Field _ -> "bi-code-slash";
            case Variable _ -> "bi-currency-dollar";
            case Text _ -> "bi-quote";
            case ExpressionStep.Number _ -> "bi-123";
            case Given _ -> "bi-lightning";
            case Formula _ -> "bi-braces";
            case Where _ -> "bi-funnel";
            case Call call -> Offer.ofCall(call.function()).map(ExpressionStepLabels::icon).orElse("bi-magic");
            default -> icon(offer(step));
        };
    }

    private static Offer offer(ExpressionStep step) {
        return switch (step) {
            case FormatNumber _ -> Offer.FORMAT_NUMBER;
            case FormatDate _ -> Offer.FORMAT_DATE;
            case Calculate _ -> Offer.CALCULATE;
            case Join _ -> Offer.JOIN;
            case LookUp _ -> Offer.LOOK_UP;
            case FirstOf _ -> Offer.FIRST_OF;
            case ReplaceEmpty _ -> Offer.REPLACE_EMPTY;
            case Pick _ -> Offer.FIRST;
            default -> throw new IllegalArgumentException(step.getClass().getSimpleName());
        };
    }

    /** @return what the step says, in short; may be empty */
    static String detail(ExpressionStep step) {
        return switch (step) {
            case Field field -> field.path();
            case Variable variable -> "$" + variable.name();
            case Text text -> quoted(text.value());
            case ExpressionStep.Number number -> number.value();
            case Given given -> given(given.function());
            case Formula formula -> formula.text();
            case Where where -> where.condition();
            case Call call -> {
                List<String> arguments = new ArrayList<>(call.before());
                arguments.addAll(call.after());
                yield arguments(arguments);
            }
            case FormatNumber format -> plain(format.picture())
                    + (format.format() == null ? "" : " (" + plain(format.format()) + ")");
            case FormatDate format -> example(plain(format.arguments().getFirst()));
            case Calculate calculate -> OPERATORS.getOrDefault(calculate.operator(), calculate.operator()) + " "
                    + calculate.operand();
            case Join join -> arguments(join.before()) + (join.before().isEmpty() ? "" : " ") + "…"
                    + (join.after().isEmpty() ? "" : " ") + arguments(join.after());
            case LookUp lookUp -> plain(lookUp.key()) + (lookUp.then().isEmpty() ? "" : " → "
                    + lookUp.then().replaceFirst("^/", ""));
            case FirstOf first -> arguments(first.others());
            case ReplaceEmpty replace -> arguments(List.of(replace.value()));
            case Pick pick -> place(pick.place());
        };
    }

    static String place(String place) {
        return switch (place) {
            case "1" -> I18n.t("ExpressionBuilder.place.first");
            case "last()" -> I18n.t("ExpressionBuilder.place.last");
            default -> I18n.t("ExpressionBuilder.place.number", place);
        };
    }

    /** What a function without arguments gives. */
    static String given(String function) {
        String name = function.startsWith("fn:") ? function.substring(3) : function;
        return I18n.or("ExpressionBuilder.given." + name, function + "()");
    }

    private static String arguments(List<String> arguments) {
        return String.join(", ", arguments.stream()
                .map(a -> StepCatalog.unquoted(a).map(ExpressionStepLabels::quoted).orElse(a)).toList());
    }

    private static String plain(String argument) {
        return StepCatalog.unquoted(argument).orElse(argument);
    }

    /** @return the last day of 2026 written with the picture of a date, or the picture when it says more than usual */
    static String example(String picture) {
        String text = picture;
        for (Map.Entry<String, String> part : Map.ofEntries(Map.entry("[D01]", "31"), Map.entry("[D]", "31"),
                Map.entry("[M01]", "12"), Map.entry("[M]", "12"), Map.entry("[Y0001]", "2026"), Map.entry("[Y]", "2026"),
                Map.entry("[H01]", "14"), Map.entry("[m01]", "30"), Map.entry("[s01]", "05")).entrySet()) {
            text = text.replace(part.getKey(), part.getValue());
        }
        return text.contains("[") ? picture : text;
    }

    /** @return a fixed text with the quotation marks of the interface language */
    private static String quoted(String text) {
        return I18n.t("ExpressionBuilder.quoted", text);
    }
}
