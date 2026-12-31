package org.fxt.freexmltoolkit.service.xslt.blocks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.IntUnaryOperator;
import java.util.function.UnaryOperator;

import org.fxt.freexmltoolkit.service.xmledit.FormatPreservingMerge;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock.Range;

/**
 * Writes blocks the way a stylesheet is written, and moves source to another indentation.
 *
 * @param prefix the prefix of XSLT elements with its colon, or empty
 * @param unit   one level of indentation
 */
record BlockSource(String prefix, String unit, String lineEnd, char quote) {

    static BlockSource styleOf(XsltBlockTree tree) {
        String text = tree.text();
        int lf = text.indexOf('\n');
        String lineEnd = lf > 0 && text.charAt(lf - 1) == '\r' ? "\r\n" : lf < 0 && text.indexOf('\r') >= 0 ? "\r" : "\n";
        int[] quotes = new int[2];
        if (tree.root() != null) {
            countQuotes(tree.root(), quotes);
        }
        return new BlockSource(tree.instruction(""), Objects.requireNonNullElse(FormatPreservingMerge.indentUnit(text), "    "),
                lineEnd, quotes[1] > quotes[0] ? '\'' : '"');
    }

    private static void countQuotes(XsltBlock block, int[] quotes) {
        block.attributes().forEach(a -> quotes[a.quote() == '"' ? 0 : 1]++);
        block.children().forEach(child -> countQuotes(child, quotes));
    }

    // ----- writing ----------------------------------------------------------

    /** @return the source of {@code block}, its first line without indentation, the others for {@code indent} */
    String write(NewBlock block, String indent) {
        if (block.name() == null) {
            return block.text();
        }
        String name = name(block);
        if (block.text() != null) {
            return startTag(block) + ">" + escapeText(block.text()) + "</" + name + ">";
        }
        if (block.children().isEmpty()) {
            return startTag(block) + "/>";
        }
        StringBuilder out = new StringBuilder(startTag(block)).append('>');
        for (NewBlock child : block.children()) {
            out.append(lineEnd).append(indent).append(unit).append(write(child, indent + unit));
        }
        return out.append(lineEnd).append(indent).append("</").append(name).append('>').toString();
    }

    /** What goes around the content of a wrapper, and how many levels deeper the content is. */
    record Around(String before, String after, int levels) {
    }

    /**
     * @param wrapper elements around each other; content goes into the innermost first one
     * @param lines   whether every tag gets a line of its own
     */
    Around around(NewBlock wrapper, String indent, boolean lines) {
        StringBuilder before = new StringBuilder();
        StringBuilder after = new StringBuilder();
        int levels = 0;
        for (NewBlock at = wrapper; at != null; at = at.children().isEmpty() ? null : at.children().getFirst()) {
            if (at.children().size() > 1) {
                throw new IllegalArgumentException("A wrapper has one place for its content: " + at.name());
            }
            String own = indent + unit.repeat(levels);
            before.append(levels > 0 && lines ? own : "").append(startTag(at)).append('>').append(lines ? lineEnd : "");
            after.insert(0, (lines ? lineEnd + own : "") + "</" + name(at) + ">");
            levels++;
        }
        return new Around(before.toString(), after.toString(), levels);
    }

    private String startTag(NewBlock block) {
        StringBuilder out = new StringBuilder("<").append(name(block));
        block.attributes().forEach((name, value) -> out.append(attribute(name, value)));
        return out.toString();
    }

    String attribute(String name, String value) {
        return " " + name + "=" + quote + escapeAttribute(value, quote) + quote;
    }

    private String name(NewBlock block) {
        return block.instruction() ? prefix + block.name() : block.name();
    }

    static String escapeAttribute(String value, char quote) {
        String escaped = value.replace("&", "&amp;").replace("<", "&lt;");
        return quote == '"' ? escaped.replace("\"", "&quot;") : escaped.replace("'", "&apos;");
    }

    static String escapeText(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace("]]>", "]]&gt;");
    }

    // ----- indentation ------------------------------------------------------

    /**
     * @return the source between the offsets with the indentation {@code from} of its lines, the first one excepted, replaced
     *         by {@code to}. White space that is part of a text, of an attribute value or of code stays as it is.
     */
    static String reindent(XsltBlockTree tree, int start, int end, String from, String to) {
        String text = tree.text();
        String source = text.substring(start, end);
        if (from.equals(to) || source.indexOf('\n') < 0 && source.indexOf('\r') < 0) {
            return source;
        }
        List<Range> fixed = new ArrayList<>();
        collectFixed(tree.root(), start, end, fixed);
        fixed.sort(Comparator.comparingInt(Range::start));
        StringBuilder out = new StringBuilder(source.length());
        int copied = start;
        int next = 0;
        for (int i = start; i < end; i++) {
            char c = text.charAt(i);
            boolean lineStart = i > start && (text.charAt(i - 1) == '\n' || text.charAt(i - 1) == '\r' && c != '\n');
            if (!lineStart) {
                continue;
            }
            while (next < fixed.size() && fixed.get(next).end() <= i) {
                next++;
            }
            boolean isFixed = next < fixed.size() && fixed.get(next).contains(i);
            boolean blank = c == '\n' || c == '\r';
            if (!isFixed && !blank && text.startsWith(from, i)) {
                out.append(text, copied, i).append(to);
                copied = i + from.length();
            }
        }
        return out.append(text, Math.min(copied, end), end).toString();
    }

    private static void collectFixed(XsltBlock block, int start, int end, List<Range> fixed) {
        if (block.range().end() <= start || block.range().start() >= end) {
            return;
        }
        block.attributes().forEach(a -> fixed.add(a.valueRange()));
        if (block.kind() == BlockKind.TEXT && !block.isElement()) {
            fixed.add(block.range());
        } else if (block.kind() == BlockKind.TEXT || block.kind() == BlockKind.CODE) {
            fixed.add(block.content());
        } else {
            block.children().forEach(child -> collectFixed(child, start, end, fixed));
        }
    }

    /** @return the least indentation of the lines after the first, which is that of the end tag in a copied block */
    static String commonIndent(String source) {
        return source.lines().skip(1).filter(line -> !line.isBlank())
                .map(line -> line.substring(0, line.length() - line.stripLeading().length()))
                .min(Comparator.comparingInt(String::length)).orElse("");
    }

    // ----- small changes ----------------------------------------------------

    /** A piece of raw text and what replaces it. */
    record Change(int start, int end, String replacement) {
    }

    /**
     * The smallest change that turns the raw text into one that means {@code value}, so that references in the part that stays
     * the same are kept as they are written.
     *
     * @param escape writes characters as raw text
     */
    static Change change(String raw, String value, UnaryOperator<String> escape) {
        StringBuilder old = new StringBuilder();
        List<Integer> rawOffsets = new ArrayList<>(); // of every decoded character; -1 inside a reference
        int i = 0;
        while (i < raw.length()) {
            int semicolon = raw.charAt(i) == '&' ? raw.indexOf(';', i) : -1;
            int next = semicolon < 0 ? i + 1 : semicolon + 1;
            String decoded = XsltBlockParser.decode(raw.substring(i, next));
            for (int c = 0; c < decoded.length(); c++) {
                rawOffsets.add(c == 0 ? i : -1);
            }
            old.append(decoded);
            i = next;
        }
        rawOffsets.add(raw.length());
        if (value.contentEquals(old)) {
            return new Change(0, 0, "");
        }
        int max = Math.min(old.length(), value.length());
        int prefix = 0;
        while (prefix < max && old.charAt(prefix) == value.charAt(prefix)) {
            prefix++;
        }
        int suffix = 0;
        while (suffix < max - prefix && old.charAt(old.length() - 1 - suffix) == value.charAt(value.length() - 1 - suffix)) {
            suffix++;
        }
        while (prefix > 0 && value.charAt(prefix - 1) == ']') {
            prefix--; // the escaping has to see "]]>" as a whole
        }
        IntUnaryOperator offset = rawOffsets::get;
        while (offset.applyAsInt(prefix) < 0) {
            prefix--;
        }
        while (offset.applyAsInt(old.length() - suffix) < 0 || suffix > 0 && value.charAt(value.length() - suffix) == '>') {
            suffix--;
        }
        return new Change(offset.applyAsInt(prefix), offset.applyAsInt(old.length() - suffix),
                escape.apply(value.substring(prefix, value.length() - suffix)));
    }
}
