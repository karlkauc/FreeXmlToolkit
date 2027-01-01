package org.fxt.freexmltoolkit.service.xslt.blocks.expression;

import java.util.Map;

/** How strongly the parts of an expression hold together; a part needs brackets where something stronger is expected. */
final class Precedence {

    static final int SEQUENCE = 0;
    /** {@code if}, {@code for}, {@code let}, {@code some}, {@code every}, and all an argument may be without brackets. */
    static final int SINGLE = 1;
    static final int COMPARISON = 4;
    static final int JOIN = 5;
    static final int SUM = 7;
    static final int PRODUCT = 8;
    static final int OTHER = 9;
    static final int PATH = 20;
    /** A call, a literal, a variable or something in brackets. */
    static final int PRIMARY = 21;

    private static final Map<String, Integer> OPERATORS = Map.ofEntries(Map.entry("or", 2), Map.entry("and", 3),
            Map.entry("=", COMPARISON), Map.entry("!=", COMPARISON), Map.entry("<", COMPARISON), Map.entry(">", COMPARISON),
            Map.entry("<=", COMPARISON), Map.entry(">=", COMPARISON), Map.entry("eq", COMPARISON), Map.entry("ne", COMPARISON),
            Map.entry("lt", COMPARISON), Map.entry("gt", COMPARISON), Map.entry("le", COMPARISON), Map.entry("ge", COMPARISON),
            Map.entry("is", COMPARISON), Map.entry("<<", COMPARISON), Map.entry(">>", COMPARISON), Map.entry("||", JOIN),
            Map.entry("to", 6), Map.entry("+", SUM), Map.entry("-", SUM), Map.entry("*", PRODUCT), Map.entry("div", PRODUCT),
            Map.entry("idiv", PRODUCT), Map.entry("mod", PRODUCT));

    private Precedence() {
    }

    /** @return the strength of an operator; those without a step of their own count as {@link #OTHER} */
    static int of(String operator) {
        return OPERATORS.getOrDefault(operator, OTHER);
    }
}
