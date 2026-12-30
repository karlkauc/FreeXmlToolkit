package org.fxt.freexmltoolkit.service.ai.context;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cuts the schema locations of a document to file names before they leave the machine: a full path can hold a user
 * name, a server or a project name.
 */
final class SchemaLocations {

    /** {@code xsi:schemaLocation="…"} / {@code xsi:noNamespaceSchemaLocation='…'}; xs:import has no prefix there. */
    private static final Pattern ATTRIBUTE = Pattern.compile(
            "(:(?:noNamespaceS|s)chemaLocation\\s*=\\s*)(?:\"([^\"<]*)\"|'([^'<]*)')");
    private static final Pattern TOKEN = Pattern.compile("\\S+");
    private static final Pattern PATH = Pattern.compile("(?i)file:.*|[a-z]:[/\\\\].*|[^:]*");

    private SchemaLocations() {
    }

    /**
     * The value of one of the attributes with file names instead of locations. Pairs keep their namespaces; a value
     * that is no list of pairs (a single location, or a path with blanks) becomes one file name.
     */
    static String fileNames(String value) {
        if (value == null) {
            return null;
        }
        StringBuilder out = new StringBuilder();
        Matcher token = TOKEN.matcher(value);
        int count = 0;
        while (token.find()) {
            boolean location = count % 2 == 1;
            if (!location && PATH.matcher(token.group()).matches()) {
                return fileName(value);
            }
            token.appendReplacement(out, Matcher.quoteReplacement(location ? fileName(token.group()) : token.group()));
            count++;
        }
        token.appendTail(out);
        return count > 0 && count % 2 == 0 ? out.toString() : fileName(value);
    }

    /** The text of a document with every schema location cut to its file name; line breaks stay. */
    static String inText(String xml) {
        if (xml == null || !xml.contains("chemaLocation")) {
            return xml;
        }
        Matcher m = ATTRIBUTE.matcher(xml);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String value = m.group(2) != null ? m.group(2) : m.group(3);
            char quote = m.group(2) != null ? '"' : '\'';
            String cut = fileNames(value);
            String lostBreaks = "\n".repeat((int) (breaks(value) - breaks(cut)));
            m.appendReplacement(out, Matcher.quoteReplacement(m.group(1) + quote + cut + lostBreaks + quote));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static long breaks(String text) {
        return text.chars().filter(c -> c == '\n').count();
    }

    private static String fileName(String location) {
        String path = location.strip().replaceAll("[?#].*", "");
        return path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1);
    }
}
