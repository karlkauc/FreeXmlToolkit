package org.fxt.freexmltoolkit.service.xslt.blocks.expression;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import org.fxt.freexmltoolkit.service.standards.FunctionCatalog;
import org.fxt.freexmltoolkit.service.standards.XPathVersion;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Calculate;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Call;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Change;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.FirstOf;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.FormatDate;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.FormatNumber;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Join;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.LookUp;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Pick;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.ReplaceEmpty;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Where;

/** The steps a person can add to a value: where they fit and what they say at first. */
public final class StepCatalog {

    /** A step as it is offered. Those of a function carry its name. */
    public enum Offer {
        COUNT("count"), SUM("sum"), AVERAGE("avg"), SMALLEST("min"), LARGEST("max"), FIRST(null),
        FORMAT_NUMBER("format-number"), JOIN(null), REPLACE_EMPTY(null), CALCULATE(null), FORMAT_DATE("format-date"),
        LOOK_UP("key"), FIRST_OF(null),
        /** Only those for which a condition holds. */
        WHERE(null),
        UPPER_CASE("upper-case"), LOWER_CASE("lower-case"), TRIM("normalize-space"), PART_OF_TEXT("substring"),
        REPLACE("replace");

        private final String function;

        Offer(String function) {
            this.function = function;
        }

        /** @return the function behind it, or {@code null} */
        public String function() {
            return function;
        }

        /** @return the offer whose function this is */
        public static Optional<Offer> ofCall(String function) {
            String name = function.startsWith("fn:") ? function.substring(3) : function;
            return java.util.Arrays.stream(values()).filter(o -> name.equals(o.function)).findFirst();
        }
    }

    /** What makes one value of several. */
    public static final List<Offer> SUMMARIES = List.of(Offer.COUNT, Offer.SUM, Offer.AVERAGE, Offer.SMALLEST, Offer.LARGEST,
            Offer.FIRST);
    /** What changes a text. */
    public static final List<Offer> TEXTS = List.of(Offer.UPPER_CASE, Offer.LOWER_CASE, Offer.TRIM, Offer.PART_OF_TEXT,
            Offer.REPLACE);

    /** The pictures offered for a date, for a date with its time and for a time, without quotes. */
    public static final List<String> DATE_PICTURES = List.of("[D01].[M01].[Y0001]", "[Y0001]-[M01]-[D01]",
            "[D].[M].[Y0001]", "[D01]/[M01]/[Y0001]", "[M01]/[D01]/[Y0001]", "[M01]/[Y0001]", "[Y0001]");
    public static final List<String> DATE_TIME_PICTURES = List.of("[D01].[M01].[Y0001] [H01]:[m01]",
            "[Y0001]-[M01]-[D01] [H01]:[m01]:[s01]", "[D01].[M01].[Y0001]", "[Y0001]-[M01]-[D01]", "[H01]:[m01]");
    public static final List<String> TIME_PICTURES = List.of("[H01]:[m01]", "[H01]:[m01]:[s01]");

    private static final Pattern DATE_TIME = Pattern.compile("-?\\d{4,}-\\d\\d-\\d\\dT\\d\\d:.*");
    private static final Pattern TIME = Pattern.compile("\\d\\d:\\d\\d:\\d\\d.*");

    private StepCatalog() {
    }

    /**
     * @param items how many items the value has at the place of the new step; 1 when it is not known
     * @return why a step makes no sense there; empty when it does
     */
    public static Optional<String> blocked(Offer offer, ExpressionScope scope, int items) {
        if (offer == Offer.LOOK_UP && scope.keys().isEmpty()) {
            return Optional.of("no-key");
        }
        // the test of "replace when empty" is true as soon as one of several is not empty
        return offer == Offer.REPLACE_EMPTY && items > 1 ? Optional.of("several") : Optional.empty();
    }

    /**
     * @param example the value the step gets in one pass, or empty
     * @param formats the decimal formats of the stylesheet
     * @param comma   whether numbers are written with a decimal comma
     */
    public static Change create(Offer offer, ExpressionScope scope, String example, DecimalFormats formats, boolean comma) {
        return switch (offer) {
            case COUNT, SUM, AVERAGE, SMALLEST, LARGEST, UPPER_CASE, LOWER_CASE, TRIM -> new Call(offer.function(), List.of());
            case PART_OF_TEXT -> new Call(offer.function(), List.of("1", "10"));
            case REPLACE -> new Call(offer.function(), List.of("' '", "''"));
            case FIRST -> new Pick("1", true);
            case FORMAT_NUMBER -> format(new NumberPicture(comma ? formats.with(',', '.') : formats.with('.', ','), 2, true));
            case JOIN -> new Join(List.of(), List.of("' '"), scope.version1());
            case REPLACE_EMPTY -> new ReplaceEmpty("'–'");
            case CALCULATE -> new Calculate("*", "100");
            case FORMAT_DATE -> formatDate(scope, example);
            case LOOK_UP -> new LookUp(ExpressionWriter.literal(scope.keys().getFirst()), "");
            case WHERE -> new Where(ConditionExpression.of(ConditionExpression.Word.ALL, ConditionCatalog.newRow()).text());
            case FIRST_OF -> new FirstOf(List.of("'–'"));
        };
    }

    /** @return whether a value is a path or a variable, of which some can be picked by a condition */
    public static boolean canBeFiltered(String expression) {
        return ExpressionReader.precedence(expression) == Precedence.PATH || expression.strip().startsWith("$");
    }

    public static FormatNumber format(NumberPicture picture) {
        return new FormatNumber(ExpressionWriter.literal(picture.text()), picture.characters().argument());
    }

    private static FormatDate formatDate(ExpressionScope scope, String example) {
        String type = DATE_TIME.matcher(example.strip()).matches() ? "dateTime"
                : TIME.matcher(example.strip()).matches() ? "time" : "date";
        String picture = pictures("format-" + type).getFirst();
        // without a declared prefix the text of an element is still taken for a date, only a calculated text is not
        return new FormatDate("format-" + type, scope.schemaPrefix() == null ? null : scope.schemaPrefix() + ":" + type,
                List.of(ExpressionWriter.literal(picture)));
    }

    /** @return the pictures offered for {@code format-date} and its relatives */
    public static List<String> pictures(String function) {
        return switch (function) {
            case "format-dateTime" -> DATE_TIME_PICTURES;
            case "format-time" -> TIME_PICTURES;
            default -> DATE_PICTURES;
        };
    }

    /** @return the smallest number of arguments a built-in function takes that includes the value, or -1 */
    public static int fewestArguments(String function) {
        return IntStream.rangeClosed(1, 8).filter(n -> FunctionCatalog.exists(XPathVersion.V3_1, function, n)).findFirst()
                .orElse(-1);
    }

    /** @return the largest number of arguments a built-in function takes, not more than 8 */
    public static int mostArguments(String function) {
        return IntStream.rangeClosed(1, 8).filter(n -> FunctionCatalog.exists(XPathVersion.V3_1, function, n)).max()
                .orElse(-1);
    }

    /** @return a call of any function that gets the value first */
    public static Call call(String function) {
        List<String> arguments = new ArrayList<>();
        for (int i = 1; i < fewestArguments(function); i++) {
            arguments.add("''");
        }
        return new Call(function, arguments);
    }

    /** @return a call of a function of the stylesheet that gets the value first */
    public static Call call(ExpressionScope.Function function) {
        return new Call(function.name(), function.parameters().stream().skip(1).map(p -> "''").toList());
    }

    /**
     * The picture of a {@link FormatNumber} step when it is one that can be chosen without knowing pictures.
     *
     * @param added formats that are not declared yet
     */
    public static Optional<NumberPicture> picture(FormatNumber step, DecimalFormats formats,
                                                  Map<String, DecimalFormats.Format> added) {
        Optional<String> picture = ExpressionReader.literalValue(step.picture());
        Optional<DecimalFormats.Format> characters = formats.find(step.format()).or(() -> step.format() == null
                ? Optional.empty() : ExpressionReader.literalValue(step.format()).map(added::get));
        return picture.flatMap(p -> characters.flatMap(c -> NumberPicture.read(p, c)));
    }

    // ----- arguments as a person types them ------------------------------------

    /** @return what a text looks like as an argument */
    public static String quoted(String text) {
        return ExpressionWriter.literal(text);
    }

    /** @return the text, when the argument is a fixed one */
    public static Optional<String> unquoted(String argument) {
        return ExpressionReader.literalValue(argument);
    }

    /** @return a number typed with a decimal comma as XPath writes it; anything else as it is */
    public static String number(String typed) {
        String text = typed.strip();
        return text.matches("[-+]?\\d+,\\d+") ? text.replace(',', '.') : text;
    }
}
