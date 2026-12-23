package org.fxt.freexmltoolkit.service.ai.context;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Removes document values from text that leaves the machine at data levels {@code SCHEMA} and {@code STRUCTURE}:
 * quoted values in validator messages (Xerces quotes the offending value), and text/attribute values of XML
 * fragments (replaced by type placeholders).
 */
public final class Redactor {

    private static final Pattern QUOTED = Pattern.compile("'[^']*'|\"[^\"]*\"|«[^»]*»|“[^”]*”");
    private static final Pattern ATTRIBUTE_VALUE = Pattern.compile("(\\s[\\w:.-]+\\s*=\\s*)(\"[^\"]*\"|'[^']*')");
    private static final Pattern TEXT = Pattern.compile(">([^<]+)<");

    private Redactor() {
    }

    /**
     * A validator message without document values: every quoted token becomes {@code «value»} unless the words
     * right before it say that it names a schema component — {@code element 'n'}, {@code type 'IdType'},
     * {@code attribute 'id'}, {@code for 'integer'} — and it looks like a name. So
     * {@code cvc-datatype-valid.1.2.1: 'abc' is not a valid value for 'integer'} becomes
     * {@code «value» is not a valid value for 'integer'}. Values may contain quotes and brackets themselves, so
     * the places where Xerces puts a value are cut greedily first. Text that is neither a rule message of Xerces nor
     * one of its well-formedness messages (Schematron, plugins) is free text and withheld.
     */
    public static String message(String message) {
        if (message == null) {
            return "";
        }
        if (!RULE.matcher(message).find()) {
            return WELL_FORMEDNESS.matcher(message).matches() ? message : WITHHELD;
        }
        String cut = VALUE_BEFORE_VERDICT.matcher(message).replaceFirst("«value»");
        cut = VALUE_OF_COMPONENT.matcher(cut).replaceFirst("«value»");
        cut = BRACKETS.matcher(cut).replaceAll("«value»");
        Matcher m = QUOTED.matcher(cut);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String token = m.group();
            String inner = token.substring(1, token.length() - 1);
            boolean names = namesComponent(cut.substring(Math.max(0, m.start() - 24), m.start()));
            m.appendReplacement(out, Matcher.quoteReplacement(names && looksLikeName(inner) ? token : "«value»"));
        }
        m.appendTail(out);
        return out.toString();
    }

    static final String WITHHELD = "(message withheld: it may contain document values)";

    /** The rule code a Xerces validation message starts with, also after "error: ". */
    private static final Pattern RULE = Pattern.compile("^(?:\\w+: )?(cvc-[A-Za-z-]+(?:\\.\\w+)*)");
    private static final Pattern VALUE_BEFORE_VERDICT =
            Pattern.compile("(?s)'.*'(?= is not (?:a valid value|facet-valid))");
    private static final Pattern VALUE_OF_COMPONENT =
            Pattern.compile("(?s)(?<=[Vv]alue )'.*'(?= of (?:element|attribute) ')");
    /** {@code [value]} of identity constraints; {@code [children]} is Xerces' own wording. */
    private static final Pattern BRACKETS = Pattern.compile("(?s)\\[(?!children\\]).*\\]");
    private static final Pattern WELL_FORMEDNESS = Pattern.compile(
            "The element type \"[\\w:.-]+\" must be terminated by the matching end-tag \"</[\\w:.-]+>\"\\."
                    + "|XML document structures must start and end within the same entity\\."
                    + "|The markup in the document (?:preceding|following) the root element must be well-formed\\."
                    + "|Content is not allowed in (?:prolog|trailing section)\\."
                    + "|The prefix \"[\\w.-]+\" for (?:element|attribute) \"[\\w:.-]+\"[^\"]* is not bound\\.");
    private static final Pattern EXPECTED = Pattern.compile("One of '\\{[^{}]*}' is expected\\.$");
    /** Runtime errors that say what kind of mistake it was; any other code may be one the query made up. */
    private static final java.util.Set<String> RUNTIME_CODES = java.util.Set.of("XPTY0004", "XPDY0002", "XPDY0050",
            "FORG0001", "FORG0003", "FORG0004", "FORG0005", "FORG0006", "FOAR0001", "FOAR0002", "FOCA0002", "FODC0002",
            "FODT0001", "FONS0004", "FORX0002", "XTTE0505", "XTTE0570", "XTTE0780", "XTDE0410", "XTDE0420", "XTDE0540");

    /** {@code " [code]"} for a well-known runtime error, else an empty text: a query can raise any code it likes. */
    public static String runtimeCode(String code) {
        return code != null && RUNTIME_CODES.contains(code) ? " [" + code + "]" : "";
    }

    /**
     * Validation messages about output a provider's code produced, as rule codes and what the schema expects: even
     * element names there may have been computed from document values.
     */
    public static String rules(java.util.List<String> messages) {
        java.util.Set<String> lines = new java.util.LinkedHashSet<>();
        for (String message : messages) {
            Matcher rule = RULE.matcher(message == null ? "" : message);
            if (!rule.find()) {
                lines.add("- a problem without a schema rule");
                continue;
            }
            Matcher expected = EXPECTED.matcher(message);
            lines.add("- " + rule.group(1) + (rule.group(1).startsWith("cvc-complex-type.2.4") && expected.find()
                    ? ": " + expected.group() : ""));
        }
        return String.join("\n", lines);
    }

    private static final Pattern COMPONENT_WORD = Pattern.compile(
            "(?i).*\\b(element|elements|type|attribute|attributes|for|declaration|namespace|prefix|group|of)\\s*$");

    private static boolean namesComponent(String before) {
        return COMPONENT_WORD.matcher(before).matches();
    }

    private static boolean looksLikeName(String token) {
        return !token.isEmpty() && token.length() <= 80 && token.matches("[\\p{L}_{][\\p{L}\\p{N}_.:{}\\-#/]*");
    }

    /** An XML fragment with every text and attribute value replaced by {@code {value}}; names and structure stay. */
    public static String fragment(String xml) {
        if (xml == null) {
            return "";
        }
        String withoutAttributes = ATTRIBUTE_VALUE.matcher(xml).replaceAll("$1\"{value}\"");
        Matcher m = TEXT.matcher(withoutAttributes);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String text = m.group(1);
            m.appendReplacement(out, Matcher.quoteReplacement(text.isBlank() ? m.group() : ">{value}<"));
        }
        m.appendTail(out);
        return out.toString().replaceAll("<!--.*?-->", "<!--{comment}-->");
    }
}
