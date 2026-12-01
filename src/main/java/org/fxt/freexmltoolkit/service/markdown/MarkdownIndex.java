package org.fxt.freexmltoolkit.service.markdown;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.vladsch.flexmark.ast.BlockQuote;
import com.vladsch.flexmark.ast.BulletListItem;
import com.vladsch.flexmark.ast.FencedCodeBlock;
import com.vladsch.flexmark.ast.Heading;
import com.vladsch.flexmark.ast.HtmlBlock;
import com.vladsch.flexmark.ast.HtmlInline;
import com.vladsch.flexmark.ast.Image;
import com.vladsch.flexmark.ast.ImageRef;
import com.vladsch.flexmark.ast.IndentedCodeBlock;
import com.vladsch.flexmark.ast.Link;
import com.vladsch.flexmark.ast.LinkRef;
import com.vladsch.flexmark.ast.OrderedListItem;
import com.vladsch.flexmark.ast.Paragraph;
import com.vladsch.flexmark.ast.Reference;
import com.vladsch.flexmark.ext.attributes.AttributeNode;
import com.vladsch.flexmark.ext.attributes.AttributesExtension;
import com.vladsch.flexmark.ext.gfm.strikethrough.StrikethroughExtension;
import com.vladsch.flexmark.ext.gfm.tasklist.TaskListExtension;
import com.vladsch.flexmark.ext.gfm.tasklist.TaskListItem;
import com.vladsch.flexmark.ext.tables.TableBlock;
import com.vladsch.flexmark.ext.tables.TableCell;
import com.vladsch.flexmark.ext.tables.TableRow;
import com.vladsch.flexmark.ext.tables.TableSeparator;
import com.vladsch.flexmark.ext.tables.TablesExtension;
import com.vladsch.flexmark.ext.yaml.front.matter.AbstractYamlFrontMatterVisitor;
import com.vladsch.flexmark.ext.yaml.front.matter.YamlFrontMatterBlock;
import com.vladsch.flexmark.ext.yaml.front.matter.YamlFrontMatterExtension;
import com.vladsch.flexmark.parser.Parser;
import com.vladsch.flexmark.util.ast.Document;
import com.vladsch.flexmark.util.ast.Node;
import com.vladsch.flexmark.util.data.MutableDataSet;
import com.vladsch.flexmark.util.sequence.BasedSequence;

/**
 * A Markdown text read with flexmark (CommonMark plus tables, task lists, YAML front matter,
 * {@code {#id}} attributes, strikethrough), with the source range of every part: headings with
 * their anchor id (an explicit {@code {#id}} or GitHub's slug of the text), inline and reference
 * links and images with the ranges of text, URL and title, reference definitions, code blocks with
 * their language, tables with their cells, task items, and the front matter. Gives the element at
 * an offset and the outline.
 */
public final class MarkdownIndex {

    /** A range of the text; {@code start < 0} when the part is not written. */
    public record Span(int start, int end) {
        static final Span NONE = new Span(-1, -1);

        static Span of(BasedSequence s) {
            return s == null || s.isNull() || s.getStartOffset() < 0 ? NONE : new Span(s.getStartOffset(), s.getEndOffset());
        }

        public boolean present() {
            return start >= 0;
        }
    }

    /** A heading; {@code atx} for {@code #} headings (the level can be changed), {@code idSpan} of an explicit {@code {#id}}. */
    public record Heading(int level, String text, String id, boolean explicitId, boolean atx, int line, int start, int end,
                          Span textSpan, Span idSpan) {
    }

    /**
     * A link or image; for a reference one {@code reference} names the definition (its URL is the definition's).
     */
    public record LinkInfo(boolean image, String text, String url, String title, String reference, boolean defined,
                           int line, int start, int end, Span textSpan, Span urlSpan, Span titleSpan) {
    }

    /** A reference definition {@code [label]: url "title"}. */
    public record ReferenceInfo(String label, String url, int line, int start, int end, Span urlSpan) {
    }

    /** A code block; {@code infoSpan} of the language after the opening fence, {@code closed} false for a fence never closed. */
    public record CodeBlock(String language, boolean fenced, boolean closed, int line, int start, int end, int fenceEnd,
                            Span infoSpan, Span contentSpan, String content) {
    }

    /** A table cell: its value, range (pipes left out), row (0 = header), column, alignment. */
    public record Cell(String value, int row, int column, String alignment, int start, int end, Span contentSpan) {
    }

    /** A table: its rows of cells (the header row first) and the separator row's cells (alignment). */
    public record Table(int line, int start, int end, int columns, List<List<Cell>> rows, List<Span> separators) {
    }

    /** A task item; {@code markOffset} is the offset of the character inside {@code [ ]}. */
    public record Task(boolean done, String text, int line, int start, int end, int markOffset) {
    }

    /** The front matter: its range, its data, and the raw YAML. */
    public record FrontMatter(int start, int end, Map<String, List<String>> data, String yaml, int yamlLine) {
    }

    /** What lies at an offset: a kind ({@code heading}, {@code link}, {@code image}, {@code reference}, {@code code},
     *  {@code cell}, {@code task}, {@code frontmatter}, {@code html}, {@code quote}, {@code item}, {@code paragraph}) and the item. */
    public record Element(String kind, Object item, int start, int end) {
    }

    private static final Parser PARSER;

    static {
        MutableDataSet options = new MutableDataSet();
        options.set(Parser.EXTENSIONS, List.of(TablesExtension.create(), TaskListExtension.create(),
                YamlFrontMatterExtension.create(), AttributesExtension.create(), StrikethroughExtension.create()));
        PARSER = Parser.builder(options).build();
    }

    private final String text;
    private final int[] lineStarts;
    private final List<Heading> headings = new ArrayList<>();
    private final List<LinkInfo> links = new ArrayList<>();
    private final List<ReferenceInfo> references = new ArrayList<>();
    private final List<CodeBlock> codeBlocks = new ArrayList<>();
    private final List<Table> tables = new ArrayList<>();
    private final List<Task> tasks = new ArrayList<>();
    private final List<Element> elements = new ArrayList<>();
    private FrontMatter frontMatter;
    private int words;

    private MarkdownIndex(String text) {
        this.text = text;
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                starts.add(i + 1);
            }
        }
        lineStarts = starts.stream().mapToInt(Integer::intValue).toArray();
    }

    /** @return whether a file is Markdown by its name ({@code .md}, {@code .markdown}) */
    public static boolean isMarkdown(java.nio.file.Path file) {
        if (file == null || file.getFileName() == null) {
            return false;
        }
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".md") || name.endsWith(".markdown");
    }

    /** @return the index of a Markdown text */
    public static MarkdownIndex of(String text) {
        MarkdownIndex index = new MarkdownIndex(text == null ? "" : text);
        try {
            index.read();
        } catch (RuntimeException e) {
            // keep what was read
        }
        return index;
    }

    private void read() {
        Document document = PARSER.parse(text);
        Map<String, Integer> slugs = new HashMap<>();
        walk(document, slugs);
        String plain = text.replaceAll("(?s)```.*?```", " ").replaceAll("[#>*_`|\\-\\[\\]()!]", " ");
        words = plain.isBlank() ? 0 : plain.trim().split("\\s+").length;
    }

    private void walk(Node node, Map<String, Integer> slugs) {
        for (Node child = node.getFirstChild(); child != null; child = child.getNext()) {
            visit(child, slugs);
            walk(child, slugs);
        }
    }

    private void visit(Node node, Map<String, Integer> slugs) {
        int start = node.getStartOffset();
        int end = node.getEndOffset();
        int line = lineOf(start);
        if (node instanceof com.vladsch.flexmark.ast.Heading h) {
            String explicit = null;
            Span idSpan = Span.NONE;
            for (Node c = h.getFirstChild(); c != null; c = c.getNext()) {
                if (c instanceof com.vladsch.flexmark.ext.attributes.AttributesNode attributes) {
                    for (Node a = attributes.getFirstChild(); a != null; a = a.getNext()) {
                        if (a instanceof AttributeNode attribute && (attribute.isId() || "id".equals(attribute.getName().toString()))) {
                            explicit = attribute.getValue().toString();
                            idSpan = Span.of(attribute.getValue());
                        }
                    }
                }
            }
            String headingText = headingText(h);
            String id = explicit != null ? explicit : uniqueSlug(slug(headingText), slugs);
            Span textSpan = Span.of(h.getText());
            if (explicit != null && textSpan.present()) {
                // the heading's text without the {#id}
                int brace = text.lastIndexOf('{', Math.max(textSpan.start(), idSpan.start()));
                int e = brace > textSpan.start() ? brace : textSpan.end();
                while (e > textSpan.start() && Character.isWhitespace(text.charAt(e - 1))) {
                    e--;
                }
                textSpan = new Span(textSpan.start(), e);
            }
            Heading heading = new Heading(h.getLevel(), headingText, id, explicit != null, h.isAtxHeading(), line, start, end,
                    textSpan, idSpan);
            headings.add(heading);
            elements.add(new Element("heading", heading, start, end));
        } else if (node instanceof Link l) {
            addLink(false, l.getText(), l.getUrl(), l.getTitle(), null, true, start, end);
        } else if (node instanceof Image i) {
            addLink(true, i.getText(), i.getUrl(), i.getTitle(), null, true, start, end);
        } else if (node instanceof LinkRef r) {
            String label = r.getReference().isNull() || r.getReference().isEmpty() ? r.getText().toString() : r.getReference().toString();
            addLink(false, r.getText(), null, null, label, r.isDefined(), start, end);
        } else if (node instanceof ImageRef r) {
            String label = r.getReference().isNull() || r.getReference().isEmpty() ? r.getText().toString() : r.getReference().toString();
            addLink(true, r.getText(), null, null, label, r.isDefined(), start, end);
        } else if (node instanceof Reference r) {
            ReferenceInfo reference = new ReferenceInfo(r.getReference().toString(), r.getUrl().toString(), line, start, end,
                    Span.of(r.getUrl()));
            references.add(reference);
            elements.add(new Element("reference", reference, start, end));
        } else if (node instanceof FencedCodeBlock f) {
            String info = f.getInfo().toString().trim();
            String language = info.isEmpty() ? null : info.split("\\s+")[0];
            Span infoSpan = Span.of(f.getInfo());
            CodeBlock block = new CodeBlock(language, true, !f.getClosingMarker().isEmpty(), line, start, end,
                    f.getOpeningMarker().getEndOffset(), infoSpan, Span.of(f.getContentChars()), f.getContentChars().toString());
            codeBlocks.add(block);
            elements.add(new Element("code", block, start, end));
        } else if (node instanceof IndentedCodeBlock c) {
            CodeBlock block = new CodeBlock(null, false, true, line, start, end, -1, Span.NONE, Span.of(c.getContentChars()),
                    c.getContentChars().toString());
            codeBlocks.add(block);
            elements.add(new Element("code", block, start, end));
        } else if (node instanceof TableBlock t) {
            readTable(t, line, start, end);
        } else if (node instanceof TaskListItem item) {
            BasedSequence marker = item.getMarkerSuffix();
            int mark = marker.isNull() ? -1 : marker.getStartOffset() + 1;
            Task task = new Task(item.isItemDoneMarker(), item.getChildChars().toString().trim(), line, start, end, mark);
            tasks.add(task);
            elements.add(new Element("task", task, start, end));
        } else if (node instanceof BulletListItem || node instanceof OrderedListItem) {
            elements.add(new Element("item", node.getChildChars().toString().trim(), start, end));
        } else if (node instanceof YamlFrontMatterBlock block) {
            AbstractYamlFrontMatterVisitor visitor = new AbstractYamlFrontMatterVisitor();
            visitor.visit(node.getDocument());
            String raw = text.substring(start, end);
            String yaml = raw.replaceFirst("^---\\r?\\n", "").replaceFirst("\\r?\\n?---\\s*$", "");
            frontMatter = new FrontMatter(start, end, new LinkedHashMap<>(visitor.getData()), yaml, line + 1);
            elements.add(new Element("frontmatter", frontMatter, start, end));
        } else if (node instanceof HtmlBlock || node instanceof HtmlInline) {
            elements.add(new Element("html", node.getChars().toString(), start, end));
        } else if (node instanceof BlockQuote) {
            elements.add(new Element("quote", node.getChildChars().toString(), start, end));
        } else if (node instanceof Paragraph) {
            elements.add(new Element("paragraph", node.getChildChars().toString().trim(), start, end));
        }
    }

    private void addLink(boolean image, BasedSequence linkText, BasedSequence url, BasedSequence title, String reference,
                         boolean defined, int start, int end) {
        LinkInfo link = new LinkInfo(image, linkText.toString(), url == null ? null : url.toString(),
                title == null || title.isNull() ? null : title.toString(), reference, defined, lineOf(start), start, end,
                Span.of(linkText), url == null ? Span.NONE : Span.of(url), title == null ? Span.NONE : Span.of(title));
        links.add(link);
        elements.add(new Element(image ? "image" : "link", link, start, end));
    }

    private void readTable(TableBlock table, int line, int start, int end) {
        List<List<Cell>> rows = new ArrayList<>();
        List<Span> separators = new ArrayList<>();
        int columns = 0;
        for (Node section = table.getFirstChild(); section != null; section = section.getNext()) {
            boolean separator = section instanceof TableSeparator;
            for (Node row = section.getFirstChild(); row != null; row = row.getNext()) {
                if (!(row instanceof TableRow)) {
                    continue;
                }
                List<Cell> cells = new ArrayList<>();
                int column = 0;
                for (Node c = row.getFirstChild(); c != null; c = c.getNext()) {
                    if (c instanceof TableCell cell) {
                        if (separator) {
                            separators.add(Span.of(cell.getText()));
                        } else {
                            String align = cell.getAlignment() == null ? "none" : cell.getAlignment().name().toLowerCase(Locale.ROOT);
                            cells.add(new Cell(cell.getText().toString().trim(), rows.size(), column, align, cell.getStartOffset(),
                                    cell.getEndOffset(), trimmed(Span.of(cell.getText()))));
                        }
                        column++;
                    }
                }
                if (!separator) {
                    rows.add(List.copyOf(cells));
                    if (rows.size() == 1) {
                        columns = cells.size();
                    }
                }
            }
        }
        Table t = new Table(line, start, end, columns, List.copyOf(rows), List.copyOf(separators));
        tables.add(t);
        elements.add(new Element("table", t, start, end));
        for (List<Cell> row : rows) {
            for (Cell cell : row) {
                elements.add(new Element("cell", cell, cell.start(), cell.end()));
            }
        }
    }

    private Span trimmed(Span span) {
        if (!span.present()) {
            return span;
        }
        int s = span.start();
        int e = span.end();
        while (s < e && Character.isWhitespace(text.charAt(s))) {
            s++;
        }
        while (e > s && Character.isWhitespace(text.charAt(e - 1))) {
            e--;
        }
        return new Span(s, e);
    }

    private static String headingText(com.vladsch.flexmark.ast.Heading h) {
        StringBuilder out = new StringBuilder();
        for (Node c = h.getFirstChild(); c != null; c = c.getNext()) {
            if (!(c instanceof com.vladsch.flexmark.ext.attributes.AttributesNode)) {
                out.append(c.getChars());
            }
        }
        return out.toString().replaceAll("[*_`]", "").trim();
    }

    /** @return GitHub's anchor of a heading text: lower case, punctuation removed, spaces as hyphens */
    public static String slug(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N} _-]", "").trim().replace(' ', '-');
    }

    private static String uniqueSlug(String slug, Map<String, Integer> seen) {
        int n = seen.merge(slug, 1, Integer::sum);
        return n == 1 ? slug : slug + "-" + (n - 1);
    }

    // ----- results -----------------------------------------------------------------------------

    public String text() {
        return text;
    }

    public List<Heading> headings() {
        return List.copyOf(headings);
    }

    public List<LinkInfo> links() {
        return List.copyOf(links);
    }

    public List<ReferenceInfo> references() {
        return List.copyOf(references);
    }

    public List<CodeBlock> codeBlocks() {
        return List.copyOf(codeBlocks);
    }

    public List<Table> tables() {
        return List.copyOf(tables);
    }

    public List<Task> tasks() {
        return List.copyOf(tasks);
    }

    /** @return the front matter, or {@code null} */
    public FrontMatter frontMatter() {
        return frontMatter;
    }

    /** @return the number of words (code blocks left out) */
    public int words() {
        return words;
    }

    /** @return the heading with that anchor id, or {@code null} */
    public Heading heading(String id) {
        return headings.stream().filter(h -> h.id().equals(id)).findFirst().orElse(null);
    }

    /** @return the definition of a reference label (case-insensitive), or {@code null} */
    public ReferenceInfo reference(String label) {
        String key = normalize(label);
        return references.stream().filter(r -> normalize(r.label()).equals(key)).findFirst().orElse(null);
    }

    /** @return the links that use a reference definition */
    public List<LinkInfo> usesOf(ReferenceInfo reference) {
        String key = normalize(reference.label());
        return links.stream().filter(l -> l.reference() != null && normalize(l.reference()).equals(key)).toList();
    }

    /** @return the URL a link points to (the definition's for a reference link), or {@code null} */
    public String urlOf(LinkInfo link) {
        if (link.url() != null) {
            return link.url();
        }
        ReferenceInfo reference = link.reference() == null ? null : reference(link.reference());
        return reference == null ? null : reference.url();
    }

    private static String normalize(String label) {
        return label == null ? "" : label.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    /** @return the innermost element at an offset, or {@code null} */
    public Element at(int offset) {
        Element best = null;
        for (Element e : elements) {
            if (offset >= e.start() && offset <= e.end() && (best == null || e.end() - e.start() <= best.end() - best.start())) {
                best = e;
            }
        }
        return best;
    }

    /** @return the headings above an offset that contain it (the section path, outermost first) */
    public List<Heading> sectionPath(int offset) {
        List<Heading> path = new ArrayList<>();
        for (Heading h : headings) {
            if (h.start() > offset) {
                break;
            }
            while (!path.isEmpty() && path.get(path.size() - 1).level() >= h.level()) {
                path.remove(path.size() - 1);
            }
            path.add(h);
        }
        return path;
    }

    /** @return the 1-based column of an offset */
    public int columnOf(int offset) {
        return Math.max(0, offset) - lineStarts[lineOf(offset) - 1] + 1;
    }

    /** @return the 1-based line of an offset */
    public int lineOf(int offset) {
        int i = java.util.Arrays.binarySearch(lineStarts, Math.max(0, offset));
        return i >= 0 ? i + 1 : -i - 1;
    }
}
