package org.fxt.freexmltoolkit.service.html;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.jsoup.nodes.Element;
import org.junit.jupiter.api.Test;

/** {@link HtmlIndex}: the element at an offset as the browser reads the page, paths, references, metadata. */
public class HtmlIndexTest {

    public static final String PAGE = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="utf-8">
              <title>Report</title>
              <link rel="stylesheet" href="style.css">
            </head>
            <body>
              <h1 id="top" class="title">Orders</h1>
              <p>Total:&nbsp;12<br>
              <img src="logo.png">
              <a href="#top">up</a>
              <label for="q">Search</label><input id="q" name="q">
              <table><tr><td>1</td><td>2</td></tr></table>
              <h3>Late</h3>
            </body>
            </html>
            """;

    @Test
    void theElementAtAnOffsetFollowsTheBrowsersTree() {
        HtmlIndex index = HtmlIndex.of(PAGE);
        assertEquals("h1", index.elementAt(PAGE.indexOf("Orders")).tagName());
        assertEquals("img", index.elementAt(PAGE.indexOf("<img") + 2).tagName());
        assertEquals("/html/body/p/img", HtmlIndex.xpath(index.elementAt(PAGE.indexOf("<img") + 2)),
                "br is void: img is not inside it");
        Element td = index.elementAt(PAGE.indexOf("<td>2") + 2);
        assertEquals("/html/body/table/tbody/tr/td[2]", HtmlIndex.xpath(td));
        assertEquals("table", index.elementAt(PAGE.indexOf("<table>") + 2).tagName());
        assertEquals("body", index.elementAt(PAGE.indexOf("<h3>") - 1).tagName(), "between the paragraph's end and h3: the body");
        assertNull(index.elementAt(2), "the doctype is no element");
        assertNull(HtmlIndex.endTag(index.elementAt(PAGE.indexOf("<p>") + 1)), "p ends implicitly");
    }

    @Test
    void bodyPathsReferencesAndMetadata() {
        HtmlIndex index = HtmlIndex.of(PAGE);
        Element td = index.elementAt(PAGE.indexOf("<td>2") + 2);
        assertSame(td, index.byBodyPath(HtmlIndex.bodyPath(td)));
        assertEquals(List.of("a"), index.referencesTo("top").stream().map(Element::tagName).toList());
        assertEquals(List.of("label"), index.referencesTo("q").stream().map(Element::tagName).toList());
        assertEquals("Report", index.title());
        assertEquals("en", index.lang());
        assertEquals("utf-8", index.charset());
        assertEquals(1, index.stylesheets().size());
        assertEquals(List.of(1, 3), index.outline().stream().map(HtmlIndex.Heading::level).toList());
        assertEquals("Orders", index.document().getElementById("top").wholeText());
        assertNotNull(HtmlIndex.textContent(index.document().getElementById("top")));
    }
}
