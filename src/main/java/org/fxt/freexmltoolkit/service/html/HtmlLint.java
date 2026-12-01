package org.fxt.freexmltoolkit.service.html;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.HtmlCatalog;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.jsoup.nodes.Element;

/**
 * The checks of an HTML document: the parser's errors, duplicate ids, links to an id that does not
 * exist, local files that are missing, images without {@code alt}, skipped heading levels, a page
 * without {@code lang} or title, and obsolete elements and attributes.
 */
public final class HtmlLint {

    /** A finding; {@code severity} is {@code error}, {@code warning} or {@code info} (a hint). */
    public record Finding(int line, int column, String severity, String message, String code) {
    }

    private HtmlLint() {
    }

    /**
     * @param index   the document
     * @param baseDir the folder relative URLs resolve against, or {@code null} (not checked then)
     */
    public static List<Finding> check(HtmlIndex index, Path baseDir) {
        List<Finding> findings = new ArrayList<>();
        for (HtmlIndex.Problem p : index.errors()) {
            findings.add(new Finding(p.line(), p.column(), "warning", I18n.t("HtmlLint.parse", p.message()), "parse"));
        }
        Map<String, Integer> ids = new HashMap<>();
        for (Element e : index.document().getAllElements()) {
            if (e.hasAttr("id") && HtmlIndex.written(e)) {
                ids.merge(e.attr("id"), 1, Integer::sum);
            }
        }
        boolean page = index.document().selectFirst("html") != null && HtmlIndex.written(index.document().selectFirst("html"));
        int lastLevel = 0;
        for (Element e : index.document().getAllElements()) {
            if (!HtmlIndex.written(e)) {
                continue;
            }
            int line = index.line(e);
            int column = index.columnOf(e.sourceRange().startPos());
            String tag = e.tagName();
            if (e.hasAttr("id") && ids.getOrDefault(e.attr("id"), 0) > 1) {
                findings.add(new Finding(line, column, "warning", I18n.t("HtmlLint.duplicate-id", e.attr("id")), "duplicate-id"));
            }
            String href = e.attr("href");
            if (href.startsWith("#") && href.length() > 1 && !ids.containsKey(href.substring(1))
                    && index.document().select("a[name=" + cssEscape(href.substring(1)) + "]").isEmpty()) {
                findings.add(new Finding(line, column, "warning", I18n.t("HtmlLint.missing-anchor", href), "missing-anchor"));
            }
            for (String attribute : List.of("for", "list", "aria-labelledby", "aria-describedby", "aria-controls")) {
                if (e.hasAttr(attribute)) {
                    for (String id : e.attr(attribute).trim().split("\\s+")) {
                        if (!id.isEmpty() && !ids.containsKey(id)) {
                            findings.add(new Finding(line, column, "warning",
                                    I18n.t("HtmlLint.missing-id", attribute, id), "missing-id"));
                        }
                    }
                }
            }
            if (baseDir != null) {
                for (String attribute : List.of("href", "src", "poster")) {
                    String url = e.attr(attribute);
                    Path file = localFile(baseDir, url);
                    if (file != null && !Files.exists(file) && !(tag.equals("a") && attribute.equals("href") && url.endsWith("/"))) {
                        findings.add(new Finding(line, column, "warning", I18n.t("HtmlLint.missing-file", url), "missing-file"));
                    }
                }
            }
            if ((tag.equals("img") || tag.equals("area")) && !e.hasAttr("alt")) {
                findings.add(new Finding(line, column, "warning", I18n.t("HtmlLint.missing-alt", tag), "alt"));
            }
            if (tag.matches("h[1-6]")) {
                int level = tag.charAt(1) - '0';
                if (lastLevel > 0 && level > lastLevel + 1) {
                    findings.add(new Finding(line, column, "info", I18n.t("HtmlLint.heading-skip", tag, "h" + lastLevel),
                            "heading"));
                }
                lastLevel = level;
            }
            if (HtmlCatalog.OBSOLETE_ELEMENTS.contains(tag)) {
                findings.add(new Finding(line, column, "info", I18n.t("HtmlLint.obsolete-element", tag), "obsolete"));
            }
            for (var attribute : e.attributes()) {
                if (HtmlCatalog.OBSOLETE_ATTRIBUTES.contains(attribute.getKey()) && !obsoleteAllowed(tag, attribute.getKey())) {
                    findings.add(new Finding(line, column, "info",
                            I18n.t("HtmlLint.obsolete-attribute", attribute.getKey(), tag), "obsolete"));
                }
            }
            if (tag.equals("html") && !e.hasAttr("lang")) {
                findings.add(new Finding(line, column, "info", I18n.t("HtmlLint.missing-lang"), "lang"));
            }
        }
        if (page && index.title() == null) {
            Element head = index.document().head();
            int line = HtmlIndex.written(head) ? index.line(head) : index.line(index.document().selectFirst("html"));
            findings.add(new Finding(line, 1, "info", I18n.t("HtmlLint.missing-title"), "title"));
        }
        return findings;
    }

    /** {@code text}, {@code link} and {@code language} are obsolete only where they were presentational. */
    private static boolean obsoleteAllowed(String tag, String attribute) {
        return attribute.equals("text") && !tag.equals("body")
                || attribute.equals("link") && !tag.equals("body")
                || attribute.equals("language") && !tag.equals("script");
    }

    /** @return the local file a relative or {@code file:} URL names, or {@code null} for anything else */
    public static Path localFile(Path baseDir, String url) {
        if (url == null || url.isBlank() || url.startsWith("#") || url.contains("{") || url.startsWith("//")) {
            return null;
        }
        String path = url.trim();
        int cut = indexOfAny(path, '#', '?');
        if (cut >= 0) {
            path = path.substring(0, cut);
        }
        if (path.isEmpty()) {
            return null;
        }
        try {
            if (path.regionMatches(true, 0, "file:", 0, 5)) {
                return Path.of(java.net.URI.create(path));
            }
            if (path.matches("(?i)[a-z][a-z0-9+.-]*:.*")) {
                return null; // http:, mailto:, data:, javascript: …
            }
            String decoded = java.net.URLDecoder.decode(path.replace("+", "%2B"), java.nio.charset.StandardCharsets.UTF_8);
            return baseDir.resolve(decoded).normalize();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static int indexOfAny(String s, char a, char b) {
        int i = s.indexOf(a);
        int j = s.indexOf(b);
        return i < 0 ? j : j < 0 ? i : Math.min(i, j);
    }

    private static String cssEscape(String value) {
        return "\"" + value.replace("\"", "\\\"") + "\"";
    }
}
