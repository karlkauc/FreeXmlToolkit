package org.fxt.freexmltoolkit.controls.shell.inspector;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

import org.fxt.freexmltoolkit.controls.shell.inspector.QueryInspection.Link;
import org.fxt.freexmltoolkit.controls.shell.inspector.QueryInspection.Links;
import org.fxt.freexmltoolkit.controls.shell.inspector.QueryInspection.Result;
import org.fxt.freexmltoolkit.controls.shell.inspector.QueryInspection.Row;
import org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.HtmlCatalog;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.html.CssRules;
import org.fxt.freexmltoolkit.service.html.HtmlIndex;
import org.fxt.freexmltoolkit.service.html.HtmlLint;
import org.jsoup.nodes.Element;

/**
 * What the Properties pane shows for the caret of an HTML document, without UI: the element at
 * the caret as the browser reads it (header, catalog description) with its connections - what its
 * URLs and id references point to, who refers to its id, other elements with its classes, the CSS
 * rules that match it - or, on {@code <html>}, {@code <head>} and outside any element, an overview
 * of the page (title, language, character set, style sheets, scripts, heading outline, counts).
 */
final class HtmlInspection {

    /** Most links listed per group. */
    static final int MAX_LINKS = 30;

    private final HtmlIndex index;
    private final Path file;
    private final Function<Path, String> reader;
    private final List<QueryInspection.Item> items = new ArrayList<>();

    private HtmlInspection(HtmlIndex index, Path file, Function<Path, String> reader) {
        this.index = index;
        this.file = file;
        this.reader = reader;
    }

    /**
     * @param element the element at the caret ({@link HtmlIndex#elementAt}), or {@code null}
     * @param file    the document's file (relative URLs, linked style sheets), or {@code null}
     * @param reader  reads a linked style sheet (or returns {@code null})
     */
    static Result inspect(HtmlIndex index, Element element, Path file, Function<Path, String> reader) {
        return new HtmlInspection(index, file, reader).inspect(element);
    }

    private Path baseDir() {
        return file == null ? null : file.toAbsolutePath().getParent();
    }

    private Result inspect(Element e) {
        if (e == null || e.tagName().equals("html") || e.tagName().equals("head")) {
            return overview(e);
        }
        String tag = e.tagName();
        var catalog = HtmlCatalog.element(tag);
        String kind = catalog.map(HtmlCatalog.Element::title)
                .orElse(I18n.t(tag.contains("-") ? "InspectorPanel.html-custom-element" : "InspectorPanel.html-element"));
        String description = catalog.map(HtmlCatalog.Element::description)
                .orElse(I18n.t(tag.contains("-") ? "InspectorPanel.html-desc-custom" : "InspectorPanel.html-desc-unknown"));
        if (HtmlCatalog.OBSOLETE_ELEMENTS.contains(tag)) {
            description += "\n\n" + I18n.t("HtmlLint.obsolete-element", tag);
        }
        urlLinks(e);
        idReferences(e);
        if (e.hasAttr("id") && !e.id().isEmpty()) {
            String id = e.id();
            items.add(new Links(I18n.t("InspectorPanel.html-referenced-by"), elementLinks(index.referencesTo(id)), false));
            List<Element> same = index.withId(id).stream().filter(o -> o != e).toList();
            if (!same.isEmpty()) {
                items.add(new Links(I18n.t("InspectorPanel.html-same-id"), elementLinks(same), true));
            }
        }
        for (String cls : e.classNames().stream().limit(5).toList()) {
            List<Element> others = index.withClass(cls).stream().filter(o -> o != e).toList();
            if (!others.isEmpty()) {
                items.add(new Links(I18n.t("InspectorPanel.html-same-class", cls), elementLinks(others), false));
            }
        }
        items.add(new Links(I18n.t("InspectorPanel.html-css-rules"), cssRules(e), false));
        int first = index.line(e);
        int last = index.startTagEndLine(e);
        String type = selectorHint(e);
        return new Result(tag, kind, type, "bi-code-slash", description, List.copyOf(items), first, last, first, false);
    }

    /** {@code #top .title .big}: what CSS selects the element by. */
    private static String selectorHint(Element e) {
        StringBuilder s = new StringBuilder();
        if (!e.id().isEmpty()) {
            s.append('#').append(e.id());
        }
        for (String cls : e.classNames()) {
            s.append(s.isEmpty() ? "" : " ").append('.').append(cls);
        }
        return s.isEmpty() ? null : s.toString();
    }

    private void urlLinks(Element e) {
        List<Link> links = new ArrayList<>();
        for (String attribute : List.of("href", "src", "action", "poster", "data", "cite", "formaction")) {
            if (e.hasAttr(attribute) && !e.attr(attribute).isBlank()) {
                links.add(urlLink(attribute, e.attr(attribute)));
            }
        }
        if (!links.isEmpty()) {
            items.add(new Links(I18n.t("InspectorPanel.html-links-to"), links, links.stream().anyMatch(Link::missing)));
        }
    }

    /** A URL as a link: #id → the element, a local file → open it, a web address → the browser. */
    private Link urlLink(String attribute, String url) {
        String label = attribute + "=\"" + url + "\"";
        if (url.startsWith("#") && url.length() > 1) {
            List<Element> target = index.withId(url.substring(1));
            if (target.isEmpty()) {
                target = index.document().select("a[name]").stream().filter(a -> a.attr("name").equals(url.substring(1))).toList();
            }
            return target.isEmpty() ? new Link(I18n.t("InspectorPanel.html-no-target", url), 0, null)
                    : new Link(label + " → " + describe(target.get(0)), index.line(target.get(0)), null);
        }
        String lower = url.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return new Link(label, 0, null, url);
        }
        Path base = baseDir();
        Path local = base == null ? null : HtmlLint.localFile(base, url);
        if (local != null) {
            return Files.exists(local) ? new Link(label, 0, local)
                    : new Link(I18n.t("InspectorPanel.xslt-missing-module", url), 0, null);
        }
        if (lower.startsWith("mailto:") || lower.startsWith("tel:")) {
            return new Link(label, 0, null, url);
        }
        return new Link(label.length() > 80 ? label.substring(0, 79) + "…" : label, -1, null, null); // data:, javascript: …
    }

    private void idReferences(Element e) {
        List<Link> links = new ArrayList<>();
        for (var attribute : e.attributes()) {
            if (!HtmlCatalog.ID_REFERENCES.contains(attribute.getKey())) {
                continue;
            }
            for (String id : attribute.getValue().trim().split("\\s+")) {
                if (id.isEmpty()) {
                    continue;
                }
                List<Element> target = index.withId(id);
                links.add(target.isEmpty() ? new Link(I18n.t("InspectorPanel.html-no-target", attribute.getKey() + "=" + id), 0, null)
                        : new Link(attribute.getKey() + " → " + describe(target.get(0)), index.line(target.get(0)), null));
            }
        }
        if (!links.isEmpty()) {
            items.add(new Links(I18n.t("InspectorPanel.html-refers-to"), links, links.stream().anyMatch(Link::missing)));
        }
    }

    /** The CSS rules of the page's {@code <style>} elements and local style sheets that match the element. */
    private List<Link> cssRules(Element e) {
        List<Link> links = new ArrayList<>();
        for (Element style : index.styles()) {
            int start = HtmlIndex.contentStart(style);
            if (start < 0) {
                continue;
            }
            for (CssRules.Rule rule : CssRules.parse(style.data(), index.lineOf(start))) {
                if (links.size() < MAX_LINKS && CssRules.matches(rule, e)) {
                    links.add(new Link(rule.selector(), rule.line(), null));
                }
            }
        }
        Path base = baseDir();
        if (base != null) {
            for (Element link : index.stylesheets()) {
                Path sheet = HtmlLint.localFile(base, link.attr("href"));
                String css = sheet == null ? null : reader.apply(sheet);
                if (css == null) {
                    continue;
                }
                for (CssRules.Rule rule : CssRules.parse(css, 1)) {
                    if (links.size() < MAX_LINKS && CssRules.matches(rule, e)) {
                        links.add(new Link(rule.selector() + " · " + sheet.getFileName() + ":" + rule.line(), rule.line(), sheet));
                    }
                }
            }
        }
        return links;
    }

    private List<Link> elementLinks(List<Element> elements) {
        return elements.stream().filter(HtmlIndex::written).limit(MAX_LINKS)
                .map(o -> new Link(describe(o), index.line(o), null)).toList();
    }

    /** {@code <h1 id="top">}, {@code <a> "jump"}: an element in a link. */
    private static String describe(Element e) {
        String text = e.ownText().trim();
        if (text.length() > 30) {
            text = text.substring(0, 29) + "…";
        }
        return "<" + e.tagName() + (e.id().isEmpty() ? "" : " id=\"" + e.id() + "\"") + ">"
                + (text.isEmpty() ? "" : " \"" + text + "\"");
    }

    // ----- page overview -------------------------------------------------------------------------

    private Result overview(Element at) {
        put(I18n.t("InspectorPanel.html-title"), index.title());
        put(I18n.t("InspectorPanel.html-lang"), index.lang());
        put(I18n.t("InspectorPanel.html-charset"), index.charset());
        put("viewport", index.meta("viewport"));
        put("description", index.meta("description"));
        List<Element> sheets = index.stylesheets();
        if (!sheets.isEmpty()) {
            items.add(new Links(I18n.t("InspectorPanel.html-stylesheets"),
                    sheets.stream().map(l -> urlLink("href", l.attr("href"))).toList(), false));
        }
        List<Element> scripts = index.scripts();
        if (!scripts.isEmpty()) {
            items.add(new Links(I18n.t("InspectorPanel.html-scripts"),
                    scripts.stream().map(l -> urlLink("src", l.attr("src"))).toList(), false));
        }
        List<HtmlIndex.Heading> outline = index.outline();
        items.add(new Links(I18n.t("InspectorPanel.html-outline"), outline.stream().filter(h -> HtmlIndex.written(h.element()))
                .limit(100).map(h -> new Link("  ".repeat(h.level() - 1) + "h" + h.level() + " " + shorten(h.text()),
                        index.line(h.element()), null)).toList(), false));
        long images = index.document().select("img").size();
        long noAlt = index.document().select("img:not([alt])").size();
        items.add(new Row(I18n.t("InspectorPanel.html-images"), images + (noAlt > 0
                ? " · " + I18n.t("InspectorPanel.html-without-alt", noAlt) : "")));
        items.add(new Row(I18n.t("InspectorPanel.html-links"), Integer.toString(index.document().select("a[href]").size())));
        items.add(new Row(I18n.t("InspectorPanel.html-forms"), Integer.toString(index.document().select("form").size())));
        String name = at != null ? at.tagName() : I18n.t("InspectorPanel.html-page");
        String kind = at != null ? HtmlCatalog.element(at.tagName()).map(HtmlCatalog.Element::title).orElse("") : "HTML";
        String description = at != null ? HtmlCatalog.element(at.tagName()).map(HtmlCatalog.Element::description).orElse("")
                : I18n.t("InspectorPanel.html-desc-page");
        int line = at != null ? index.line(at) : 0;
        int last = at != null ? index.startTagEndLine(at) : 0;
        return new Result(name, kind, null, at != null ? "bi-code-slash" : "bi-filetype-html", description,
                List.copyOf(items), line, last, line, at == null);
    }

    private void put(String label, String value) {
        if (value != null && !value.isBlank()) {
            items.add(new Row(label, value));
        }
    }

    private static String shorten(String text) {
        return text.length() > 50 ? text.substring(0, 49) + "…" : text;
    }
}
