package org.fxt.freexmltoolkit.service.markdown;

import java.nio.file.Path;
import java.util.List;

import com.vladsch.flexmark.ext.attributes.AttributesExtension;
import com.vladsch.flexmark.ext.gfm.strikethrough.StrikethroughExtension;
import com.vladsch.flexmark.ext.gfm.tasklist.TaskListExtension;
import com.vladsch.flexmark.ext.tables.TablesExtension;
import com.vladsch.flexmark.ext.yaml.front.matter.YamlFrontMatterExtension;
import com.vladsch.flexmark.html.HtmlRenderer;
import com.vladsch.flexmark.parser.Parser;
import com.vladsch.flexmark.util.data.MutableDataSet;

/**
 * Renders a Markdown text as an HTML page for the Preview: the same extensions as
 * {@link MarkdownIndex}, headings with their anchor ids, a {@code <base>} so relative images and
 * links resolve next to the file, a readable style, and the source range of each block as an
 * {@code md-pos="start-end"} attribute - a click in the Preview finds the Markdown it came from.
 */
public final class MarkdownPreview {

    /** The attribute that carries a block's source range. */
    public static final String POSITION_ATTRIBUTE = "md-pos";

    private static final Parser PARSER;
    private static final HtmlRenderer RENDERER;

    static {
        MutableDataSet options = new MutableDataSet();
        options.set(Parser.EXTENSIONS, List.of(TablesExtension.create(), TaskListExtension.create(),
                YamlFrontMatterExtension.create(), AttributesExtension.create(), StrikethroughExtension.create()));
        options.set(HtmlRenderer.SOURCE_POSITION_ATTRIBUTE, POSITION_ATTRIBUTE);
        options.set(HtmlRenderer.GENERATE_HEADER_ID, true);
        options.set(HtmlRenderer.RENDER_HEADER_ID, true);
        PARSER = Parser.builder(options).build();
        RENDERER = HtmlRenderer.builder(options).build();
    }

    private static final String STYLE = """
            body { font-family: 'Inter', 'Segoe UI', sans-serif; font-size: 14px; line-height: 1.55; color: #1f2328;
                   max-width: 860px; margin: 24px auto; padding: 0 24px; }
            h1, h2 { border-bottom: 1px solid #d0d7de; padding-bottom: .3em; }
            code, pre { font-family: 'JetBrains Mono', monospace; font-size: 13px; background: #f6f8fa; border-radius: 4px; }
            code { padding: .15em .35em; }
            pre { padding: 12px; overflow: auto; }
            pre code { padding: 0; background: none; }
            table { border-collapse: collapse; }
            th, td { border: 1px solid #d0d7de; padding: 4px 10px; }
            blockquote { margin: 0; padding: 0 1em; color: #59636e; border-left: .25em solid #d0d7de; }
            img { max-width: 100%; }
            a { color: #0969da; }
            [md-pos]:hover { outline: 1px dashed #8c959f; outline-offset: 2px; }
            """;

    private MarkdownPreview() {
    }

    /**
     * @param markdown the Markdown text
     * @param baseDir  the file's folder (relative images and links), or {@code null}
     * @return the HTML page
     */
    public static String render(String markdown, Path baseDir) {
        String body = RENDERER.render(PARSER.parse(markdown == null ? "" : markdown));
        String base = baseDir == null ? "" : "<base href=\"" + baseDir.toUri() + "\">";
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">" + base + "<style>" + STYLE + "</style></head><body>"
                + body + "</body></html>";
    }

    /** @return the start offset in an {@code md-pos} value ({@code "12-40"}), or -1 */
    public static int startOf(String position) {
        if (position == null) {
            return -1;
        }
        int dash = position.indexOf('-');
        try {
            return Integer.parseInt(dash < 0 ? position : position.substring(0, dash));
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
