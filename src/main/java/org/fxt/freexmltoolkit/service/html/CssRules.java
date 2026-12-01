package org.fxt.freexmltoolkit.service.html;

import java.util.ArrayList;
import java.util.List;

import org.jsoup.nodes.Element;

/**
 * The style rules of a style sheet (selector text and line), read without a CSS parser: comments
 * and strings skipped, at-rules with a block ({@code @media}, {@code @supports}, {@code @layer})
 * entered, other at-rules ({@code @font-face}, {@code @keyframes}, {@code @import}) left out. A
 * rule matches an element when one of its selectors does, with pseudo-classes and
 * pseudo-elements removed (jsoup's selector engine).
 */
public final class CssRules {

    /** A style rule: its selector text and the line where it starts. */
    public record Rule(String selector, int line) {
    }

    private CssRules() {
    }

    /**
     * @param css       the style sheet
     * @param firstLine the line of the style sheet's first character (1 for a file)
     */
    public static List<Rule> parse(String css, int firstLine) {
        List<Rule> rules = new ArrayList<>();
        if (css == null) {
            return rules;
        }
        StringBuilder prelude = new StringBuilder();
        int preludeLine = -1;
        int line = firstLine;
        int skipDepth = 0; // inside a block that holds declarations or keyframes
        int n = css.length();
        for (int i = 0; i < n; i++) {
            char c = css.charAt(i);
            if (c == '\n') {
                line++;
            }
            if (c == '/' && i + 1 < n && css.charAt(i + 1) == '*') {
                int end = css.indexOf("*/", i + 2);
                end = end < 0 ? n : end + 2;
                for (int k = i; k < end; k++) {
                    if (css.charAt(k) == '\n') {
                        line++;
                    }
                }
                i = end - 1;
                continue;
            }
            if (skipDepth > 0) {
                if (c == '{') {
                    skipDepth++;
                } else if (c == '}') {
                    skipDepth--;
                } else if (c == '"' || c == '\'') {
                    i = stringEnd(css, i);
                }
                continue;
            }
            if (c == '"' || c == '\'') {
                int end = stringEnd(css, i);
                prelude.append(css, i, end + 1);
                i = end;
            } else if (c == '{') {
                String head = prelude.toString().trim();
                prelude.setLength(0);
                if (head.startsWith("@")) {
                    String at = head.split("[\\s({]", 2)[0].toLowerCase(java.util.Locale.ROOT);
                    if (!(at.equals("@media") || at.equals("@supports") || at.equals("@layer") || at.equals("@container")
                            || at.equals("@document") || at.equals("@scope"))) {
                        skipDepth = 1;
                    }
                } else {
                    if (!head.isEmpty()) {
                        rules.add(new Rule(head.replaceAll("\\s+", " "), preludeLine < 0 ? line : preludeLine));
                    }
                    skipDepth = 1;
                }
                preludeLine = -1;
            } else if (c == '}' || c == ';') {
                prelude.setLength(0);
                preludeLine = -1;
            } else {
                if (preludeLine < 0 && !Character.isWhitespace(c)) {
                    preludeLine = line;
                }
                prelude.append(c);
            }
        }
        return rules;
    }

    private static int stringEnd(String css, int start) {
        char quote = css.charAt(start);
        for (int i = start + 1; i < css.length(); i++) {
            char c = css.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == quote) {
                return i;
            }
        }
        return css.length() - 1;
    }

    /** @return whether one of the rule's selectors matches the element */
    public static boolean matches(Rule rule, Element element) {
        for (String part : rule.selector().split(",")) {
            String selector = part.replaceAll("::?[a-zA-Z-]+(\\([^)]*\\))?", "").trim();
            if (selector.isEmpty() || selector.endsWith(">") || selector.endsWith("+") || selector.endsWith("~")) {
                continue;
            }
            try {
                if (element.is(selector)) {
                    return true;
                }
            } catch (RuntimeException e) {
                // a selector jsoup does not support
            }
        }
        return false;
    }
}
