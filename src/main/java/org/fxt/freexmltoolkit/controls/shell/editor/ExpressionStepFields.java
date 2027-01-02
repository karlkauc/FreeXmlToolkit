package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.util.StringConverter;

import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shared.SpinnerInput;
import org.fxt.freexmltoolkit.controls.v2.editor.intellisense.xpath.XPathFunctionLibrary;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.DecimalFormats;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionScope;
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
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Source;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Text;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Variable;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Where;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.NumberPicture;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.StepCatalog;

/** The fields of one step of the expression builder, a label and an input per row. Every change is told at once. */
final class ExpressionStepFields extends GridPane {

    private static final Pattern PARAMETER = Pattern.compile("\\$([\\w.-]+)(?: as ([^,)]+))?");
    private static final List<String> GIVEN = List.of("position", "last", "current-date", "current-dateTime",
            "current-grouping-key");

    /** What the first step can be. */
    private enum SourceKind { FIELD, VARIABLE, GIVEN, TEXT, NUMBER, FORMULA }

    /** How a number looks. */
    private enum NumberStyle { GERMAN, ENGLISH, OWN }

    /** What the fields need to know and whom they tell. */
    interface Context {
        ExpressionScope scope();

        DecimalFormats formats();

        /** @return formats that were chosen and are not declared, by their name */
        java.util.Map<String, DecimalFormats.Format> added();

        /** Shows the input to choose a place. @param chosen told its path */
        Runnable placePicker(Consumer<String> chosen, Node back);

        void changed(ExpressionStep step);

        /** @return the places of the example input */
        ExpressionPlaces places();

        /** @return what the chosen step gets, as far as it is an expression */
        List<String> input();

        /** The step is another kind now, which has other fields. */
        void replaced(ExpressionStep step);
    }

    private final Context context;
    private int rows;
    /** The rows of a filter, or {@code null}. */
    private ConditionRowsPane filter;

    /** Offers the values of the input for a filter, which are known only once the input was read. */
    void offerValues() {
        if (filter != null) {
            filter.showValues(List.of(), List.of());
        }
    }

    ExpressionStepFields(ExpressionStep step, String expression, Context context) {
        this.context = context;
        getStyleClass().add("fxt-expr-fields");
        ColumnConstraints labels = new ColumnConstraints();
        labels.setMinWidth(USE_PREF_SIZE);
        ColumnConstraints inputs = new ColumnConstraints();
        inputs.setHgrow(Priority.ALWAYS);
        getColumnConstraints().setAll(labels, inputs);
        switch (step) {
            case Source source -> source(source, expression);
            case FormatNumber format -> number(format);
            case FormatDate format -> date(format);
            case Calculate calculate -> calculate(calculate);
            case Join join -> join(join);
            case Call call -> call(call);
            case LookUp lookUp -> lookUp(lookUp);
            case Pick pick -> pick(pick);
            case FirstOf first -> firstOf(first);
            case ReplaceEmpty replace -> row("otherwise", new ExpressionArgumentField("xslt-expr-otherwise",
                    label("otherwise"), replace.value(), v -> context.changed(new ReplaceEmpty(numberOrText(v)))));
            case Where where -> {
                filter = new ConditionRowsPane(context.places(), context::input, false,
                        () -> context.changed(new Where(filter.text())));
                filter.show(where.condition());
                add(filter, 0, rows++, 2, 1);
            }
        }
    }

    /** A replacement that is a number can be calculated with and formatted; shown, both look the same. */
    private static String numberOrText(String argument) {
        return StepCatalog.unquoted(argument).filter(t -> t.matches("-?(0|[1-9]\\d{0,8})(\\.\\d{0,8}[1-9])?"))
                .orElse(argument);
    }

    // ----- the first step ---------------------------------------------------------

    private void source(Source source, String expression) {
        SourceKind kind = switch (source) {
            case Field _ -> SourceKind.FIELD;
            case Variable _ -> SourceKind.VARIABLE;
            case Given _ -> SourceKind.GIVEN;
            case Text _ -> SourceKind.TEXT;
            case ExpressionStep.Number _ -> SourceKind.NUMBER;
            case Formula _ -> SourceKind.FORMULA;
        };
        List<SourceKind> kinds = Stream.of(SourceKind.values())
                .filter(k -> k != SourceKind.VARIABLE || k == kind || !context.scope().variables().isEmpty()).toList();
        row("source", choice("xslt-expr-source", "source", kinds, kind,
                k -> I18n.t("ExpressionBuilder.step." + k.name().toLowerCase(java.util.Locale.ROOT)),
                k -> context.replaced(switch (k) {
                    case FIELD -> new Field(".");
                    case VARIABLE -> new Variable(context.scope().variables().getFirst());
                    case GIVEN -> new Given(GIVEN.getFirst());
                    case TEXT -> new Text("");
                    case NUMBER -> new ExpressionStep.Number("0");
                    case FORMULA -> new Formula(expression);
                })));
        switch (source) {
            case Field field -> {
                TextField path = text("xslt-expr-path", "path", field.path(), v -> context.changed(new Field(v.strip())));
                Runnable picker = context.placePicker(path::setText, path);
                IconifyIcon search = new IconifyIcon("bi-search");
                search.setIconSize(13);
                Button choose = new Button(I18n.t("ExpressionBuilder.choose-place"), search);
                choose.setId("xslt-expr-choose-place");
                choose.getStyleClass().add("fxt-block-palette-button");
                choose.setMinWidth(USE_PREF_SIZE);
                choose.setOnAction(e -> picker.run());
                HBox.setHgrow(path, Priority.ALWAYS);
                HBox line = new HBox(6, path, choose);
                line.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
                row("path", line);
            }
            case Variable variable -> row("name", choice("xslt-expr-variable", "name",
                    with(context.scope().variables(), variable.name()), variable.name(), n -> "$" + n,
                    n -> context.changed(new Variable(n))));
            case Given given -> row("name", choice("xslt-expr-given", "name", with(GIVEN, given.function()), given.function(),
                    ExpressionStepLabels::given, n -> context.changed(new Given(n))));
            case Text text -> row("content", text("xslt-expr-text", "content", text.value(),
                    v -> context.changed(new Text(v))));
            case ExpressionStep.Number number -> row("content", text("xslt-expr-number", "content", number.value(),
                    v -> context.changed(new ExpressionStep.Number(StepCatalog.number(v)))));
            case Formula formula -> {
                row("content", text("xslt-expr-formula", "content", formula.text(), v -> context.changed(new Formula(v))));
                hint(I18n.t("ExpressionBuilder.formula.hint"));
            }
        }
    }

    // ----- number and date ----------------------------------------------------------

    private void number(FormatNumber step) {
        NumberPicture picture = StepCatalog.picture(step, context.formats(), context.added()).orElse(null);
        NumberStyle style = picture == null ? NumberStyle.OWN
                : isLike(picture, ',', '.') ? NumberStyle.GERMAN : isLike(picture, '.', ',') ? NumberStyle.ENGLISH
                : NumberStyle.OWN;
        FormatNumber[] now = {step};
        row("looks-like", choice("xslt-expr-number-style", "looks-like", List.of(NumberStyle.values()), style,
                s -> I18n.t("ExpressionBuilder.number." + s.name().toLowerCase(java.util.Locale.ROOT)), s -> {
                    if (s == NumberStyle.OWN) {
                        // shown as the pattern it has, with the same meaning
                        getChildren().removeIf(n -> getRowIndex(n) > 0);
                        rows = 1;
                        ownNumberRows(now[0]);
                    } else {
                        char decimal = s == NumberStyle.GERMAN ? ',' : '.';
                        context.replaced(format(new NumberPicture(context.formats().with(decimal, decimal == ',' ? '.' : ','),
                                picture == null ? 2 : picture.decimals(), picture == null || picture.thousands())));
                    }
                }));
        if (style == NumberStyle.OWN) {
            ownNumberRows(step);
            return;
        }
        Spinner<Integer> decimals = new Spinner<>(0, NumberPicture.MAX_DECIMALS, picture.decimals());
        SpinnerInput.keepValueOnInvalidText(decimals);
        decimals.setId("xslt-expr-decimals");
        decimals.setAccessibleText(label("decimals"));
        decimals.setPrefWidth(90);
        CheckBox thousands = new CheckBox(I18n.t("ExpressionBuilder.number.thousands"));
        thousands.setId("xslt-expr-thousands");
        thousands.setSelected(picture.thousands());
        Runnable change = () -> {
            now[0] = format(new NumberPicture(picture.characters(), decimals.getValue(), thousands.isSelected()));
            context.changed(now[0]);
        };
        decimals.valueProperty().addListener((obs, was, is) -> change.run());
        thousands.selectedProperty().addListener((obs, was, is) -> change.run());
        HBox line = new HBox(16, decimals, thousands);
        line.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        row("decimals", line);
    }

    private static boolean isLike(NumberPicture picture, char decimal, char grouping) {
        return picture.characters().decimal() == decimal && picture.characters().grouping() == grouping;
    }

    private FormatNumber format(NumberPicture picture) {
        DecimalFormats.Format characters = picture.characters();
        if (!context.formats().missing(List.of(characters)).isEmpty()) {
            context.added().put(characters.name(), characters);
        }
        return StepCatalog.format(picture);
    }

    private void ownNumberRows(FormatNumber step) {
        String[] now = {step.picture(), step.format() == null ? "" : step.format()};
        Runnable change = () -> context.changed(new FormatNumber(now[0], now[1].isBlank() || now[1].equals("''") ? null : now[1]));
        row("pattern", new ExpressionArgumentField("xslt-expr-pattern", label("pattern"), step.picture(), v -> {
            now[0] = v;
            change.run();
        }));
        row("decimal-format", new ExpressionArgumentField("xslt-expr-decimal-format", label("decimal-format"), now[1], v -> {
            now[1] = v;
            change.run();
        }));
    }

    private void date(FormatDate step) {
        List<String> kinds = List.of("format-date", "format-dateTime", "format-time");
        row("value-is", choice("xslt-expr-date-kind", "value-is", kinds, step.function(),
                k -> I18n.t("ExpressionBuilder.date." + k), k -> {
                    String type = step.type() == null ? null
                            : step.type().substring(0, step.type().indexOf(':') + 1) + k.substring("format-".length());
                    List<String> arguments = new ArrayList<>(step.arguments());
                    arguments.set(0, StepCatalog.quoted(StepCatalog.pictures(k).getFirst()));
                    context.replaced(new FormatDate(k, type, arguments));
                }));
        String picture = StepCatalog.unquoted(step.arguments().getFirst()).orElse(null);
        List<String> pictures = new ArrayList<>(StepCatalog.pictures(step.function()));
        String own = "";
        boolean known = pictures.contains(picture);
        pictures.add(own);
        ExpressionArgumentField pattern = new ExpressionArgumentField("xslt-expr-pattern", label("pattern"),
                step.arguments().getFirst(), v -> context.changed(picture(step, v)));
        Label patternLabel = new Label(label("pattern"));
        row("looks-like", choice("xslt-expr-date-picture", "looks-like", pictures, known ? picture : own,
                p -> p.isEmpty() ? I18n.t("ExpressionBuilder.number.own") : ExpressionStepLabels.example(p), p -> {
                    if (p.isEmpty()) {
                        addRow(rows++, patternLabel, pattern);
                    } else {
                        getChildren().removeAll(patternLabel, pattern);
                        context.changed(picture(step, StepCatalog.quoted(p)));
                    }
                }));
        if (!known) {
            addRow(rows++, patternLabel, pattern);
        }
    }

    private static FormatDate picture(FormatDate step, String picture) {
        List<String> arguments = new ArrayList<>(step.arguments());
        arguments.set(0, picture);
        return new FormatDate(step.function(), step.type(), arguments);
    }

    // ----- the other steps ------------------------------------------------------------

    private void calculate(Calculate step) {
        List<String> operators = List.of("+", "-", "*", "div", "idiv", "mod");
        ComboBox<String> operator = choice("xslt-expr-operator", "operator", operators, step.operator(),
                o -> I18n.t("ExpressionBuilder.operator." + switch (o) {
                    case "+" -> "plus";
                    case "-" -> "minus";
                    case "*" -> "times";
                    default -> o;
                }), null);
        TextField operand = text("xslt-expr-operand", "operand", step.operand(), null);
        Runnable change = () -> context.changed(new Calculate(operator.getValue(), StepCatalog.number(operand.getText())));
        operator.valueProperty().addListener((obs, before, now) -> change.run());
        operand.textProperty().addListener((obs, before, now) -> change.run());
        row("operator", operator);
        row("operand", operand);
    }

    private void join(Join step) {
        List<String> before = new ArrayList<>(step.before().isEmpty() ? List.of("''") : step.before());
        List<String> after = new ArrayList<>(step.after().isEmpty() ? List.of("''") : step.after());
        Runnable change = () -> context.changed(new Join(filled(before), filled(after), step.concat()));
        arguments("text-before", "xslt-expr-before", before, change);
        arguments("text-after", "xslt-expr-after", after, change);
    }

    private static List<String> filled(List<String> arguments) {
        return arguments.stream().filter(a -> !a.isBlank() && !a.equals("''")).toList();
    }

    private void arguments(String key, String id, List<String> values, Runnable change) {
        for (int i = 0; i < values.size(); i++) {
            int at = i;
            String label = label(key);
            addRow(rows++, new Label(label), new ExpressionArgumentField(id + (i == 0 ? "" : "-" + (i + 1)), label,
                    values.get(i), v -> {
                        values.set(at, v);
                        change.run();
                    }));
        }
    }

    private void firstOf(FirstOf step) {
        List<String> others = new ArrayList<>(step.others());
        arguments("otherwise", "xslt-expr-otherwise", others, () -> {
            List<String> left = filled(others);
            context.changed(new FirstOf(left.isEmpty() ? List.of("''") : left));
        });
    }

    private void lookUp(LookUp step) {
        List<String> keys = with(context.scope().keys().stream().map(StepCatalog::quoted).toList(), step.key());
        String[] now = {step.key(), step.then()};
        row("key", choice("xslt-expr-key", "key", keys, step.key(), k -> StepCatalog.unquoted(k).orElse(k), k -> {
            now[0] = k;
            context.changed(new LookUp(now[0], now[1]));
        }));
        row("then", text("xslt-expr-then", "then", step.then().replaceFirst("^/(?!/)", ""), v -> {
            String then = v.strip();
            now[1] = then.isEmpty() || then.startsWith("/") || then.startsWith("[") ? then : "/" + then;
            context.changed(new LookUp(now[0], now[1]));
        }));
    }

    private void pick(Pick step) {
        TextField number = text("xslt-expr-place-number", "place-number", step.place().equals("last()") ? "1" : step.place(), null);
        CheckBox ofAll = new CheckBox(I18n.t("ExpressionBuilder.place.of-all"));
        ofAll.setId("xslt-expr-of-all");
        ofAll.setSelected(step.ofAll());
        ComboBox<String> place = choice("xslt-expr-place", "place", List.of("1", "last()", "n"),
                step.place().equals("1") || step.place().equals("last()") ? step.place() : "n",
                p -> p.equals("n") ? I18n.t("ExpressionBuilder.place.other") : ExpressionStepLabels.place(p), null);
        Runnable change = () -> {
            number.setDisable(!place.getValue().equals("n"));
            String typed = number.getText().strip();
            if (!place.getValue().equals("n")) {
                context.changed(new Pick(place.getValue(), ofAll.isSelected()));
            } else if (typed.matches("[1-9]\\d{0,8}")) {
                context.changed(new Pick(typed, ofAll.isSelected()));
            }
        };
        number.setDisable(!place.getValue().equals("n"));
        place.valueProperty().addListener((obs, before, now) -> change.run());
        number.textProperty().addListener((obs, before, now) -> change.run());
        ofAll.selectedProperty().addListener((obs, before, now) -> change.run());
        row("place", new HBox(6, place, number));
        addRow(rows++, new Label(), ofAll);
    }

    /** One field per parameter; those that may be missing at the end are left out while they are empty. */
    private void call(Call step) {
        List<String> names = new ArrayList<>();
        List<String> types = new ArrayList<>();
        int fewest = parameters(step.function(), names, types);
        List<String> before = new ArrayList<>(step.before());
        List<String> after = new ArrayList<>(step.after());
        boolean own = names.isEmpty() || fewest < 0;
        int more = own ? after.size() : Math.max(after.size(), names.size() - 1);
        while (after.size() < more) {
            after.add("");
        }
        Runnable change = () -> {
            List<String> given = new ArrayList<>(after);
            while (given.size() > (own ? step.after().size() : Math.max(0, fewest - 1)) && isMissing(given.getLast())) {
                given.removeLast();
            }
            given.replaceAll(a -> a.isBlank() ? "''" : a);
            context.changed(new Call(step.function(), before, given));
        };
        BiFunction<Integer, String, String> name = (i, fallback) -> i < names.size() ? names.get(i) : fallback;
        for (int i = 0; i < before.size(); i++) {
            argument(name.apply(i, ""), i, before, i, change);
        }
        for (int i = 0; i < after.size(); i++) {
            int place = before.size() + 1 + i;
            if (after.get(i).isEmpty() && place < types.size() && isNumeric(types.get(place))) {
                number(name.apply(place, ""), place, after, i, change);
            } else {
                argument(name.apply(place, ""), place, after, i, change);
            }
        }
        if (rows == 0) {
            hint(I18n.t("ExpressionBuilder.call.nothing"));
        }
    }

    private static boolean isMissing(String argument) {
        return argument.isBlank() || argument.equals("''");
    }

    private void argument(String name, int place, List<String> values, int at, Runnable change) {
        String label = parameterLabel(name, place);
        addRow(rows++, new Label(label), new ExpressionArgumentField("xslt-expr-argument-" + (place + 1), label,
                values.get(at), v -> {
                    values.set(at, v);
                    change.run();
                }));
    }

    private void number(String name, int place, List<String> values, int at, Runnable change) {
        String label = parameterLabel(name, place);
        TextField field = text("xslt-expr-argument-" + (place + 1), null, "", v -> {
            values.set(at, StepCatalog.number(v));
            change.run();
        });
        field.setAccessibleText(label);
        addRow(rows++, new Label(label), field);
    }

    private static String parameterLabel(String name, int place) {
        return name.isEmpty() ? I18n.t("ExpressionBuilder.argument", place + 1)
                : I18n.or("ExpressionBuilder.parameter." + name, name);
    }

    private static boolean isNumeric(String type) {
        return type.matches("xs:(integer|double|decimal|numeric|float).*");
    }

    /** Finds the parameters of a function. @return the fewest arguments of a built-in one, or -1 */
    private int parameters(String function, List<String> names, List<String> types) {
        for (ExpressionScope.Function own : context.scope().functions()) {
            if (own.name().equals(function)) {
                names.addAll(own.parameters());
                return -1;
            }
        }
        String plain = function.startsWith("fn:") ? function.substring(3) : function;
        String signature = XPathFunctionLibrary.describe(plain).stream().flatMap(d -> d.signatures().stream())
                .max(java.util.Comparator.comparingInt(String::length)).orElse("");
        Matcher matcher = PARAMETER.matcher(signature);
        int most = StepCatalog.mostArguments(plain);
        while (matcher.find() && names.size() < most) {
            names.add(matcher.group(1));
            types.add(matcher.group(2) == null ? "" : matcher.group(2).strip());
        }
        return StepCatalog.fewestArguments(plain);
    }

    /** @return a call of a built-in function that already has numbers where it needs some */
    static Call newCall(String function) {
        Call call = StepCatalog.call(function);
        String signature = XPathFunctionLibrary.describe(function).stream().flatMap(d -> d.signatures().stream())
                .max(java.util.Comparator.comparingInt(String::length)).orElse("");
        List<String> arguments = new ArrayList<>(call.after());
        Matcher matcher = PARAMETER.matcher(signature);
        for (int i = -1; i < arguments.size() && matcher.find(); i++) {
            if (i >= 0 && matcher.group(2) != null && isNumeric(matcher.group(2).strip())) {
                arguments.set(i, "1");
            }
        }
        return new Call(function, arguments);
    }

    // ----- rows -------------------------------------------------------------------------

    private static String label(String key) {
        return I18n.t("ExpressionBuilder.label." + key);
    }

    private void row(String key, Node field) {
        addRow(rows++, new Label(label(key)), field);
    }

    private void hint(String text) {
        Label hint = new Label(text);
        hint.setWrapText(true);
        hint.setMinHeight(USE_PREF_SIZE);
        hint.getStyleClass().add("fxt-expr-hint");
        add(hint, 0, rows++, 2, 1);
    }

    private static TextField text(String id, String labelKey, String value, Consumer<String> changed) {
        TextField field = new TextField(value);
        field.setId(id);
        field.getStyleClass().add("fxt-expr-input");
        if (labelKey != null) {
            field.setAccessibleText(label(labelKey));
        }
        if (changed != null) {
            field.textProperty().addListener((obs, before, now) -> changed.accept(now));
        }
        return field;
    }

    private static List<String> with(List<String> values, String value) {
        return values.contains(value) ? values : Stream.concat(Stream.of(value), values.stream()).toList();
    }

    private static <T> ComboBox<T> choice(String id, String labelKey, List<T> values, T value, Function<T, String> text,
                                          Consumer<T> changed) {
        ComboBox<T> box = new ComboBox<>();
        box.setId(id);
        box.getStyleClass().add("fxt-neutral-combo");
        box.setAccessibleText(label(labelKey));
        box.getItems().setAll(values);
        box.setConverter(new StringConverter<>() {
            @Override
            public String toString(T item) {
                return item == null ? "" : text.apply(item);
            }

            @Override
            public T fromString(String typed) {
                return null;
            }
        });
        box.setValue(value);
        if (changed != null) {
            box.valueProperty().addListener((obs, before, now) -> {
                if (now != null) {
                    changed.accept(now);
                }
            });
        }
        return box;
    }
}
