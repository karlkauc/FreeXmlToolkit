package org.fxt.freexmltoolkit.service.markdown;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@link MarkdownIndex}, {@link MarkdownLint}, {@link MarkdownPreview}. */
public class MarkdownIndexTest {

    public static final String MD = """
            ---
            title: Guide
            ---
            # Guide

            Intro with a [link](other.md#missing), an ![image](img/logo.png) and a [jump](#setup).

            ## Setup {#setup}

            | Name | Value |
            |------|-------|
            | a | 1 |

            ```java
            int x = 1;
            ```

            #### Deep

            - [ ] task
            - item [ref][r1]

            [r1]: https://example.org
            [unused]: https://example.org/u
            """;

    @Test
    void elementsWithTheirParts() {
        MarkdownIndex index = MarkdownIndex.of(MD);
        assertEquals(List.of("guide", "setup", "deep"), index.headings().stream().map(MarkdownIndex.Heading::id).toList());
        MarkdownIndex.Heading setup = index.heading("setup");
        assertTrue(setup.explicitId());
        assertEquals("Setup", MD.substring(setup.textSpan().start(), setup.textSpan().end()));
        assertEquals("setup", MD.substring(setup.idSpan().start(), setup.idSpan().end()));

        MarkdownIndex.LinkInfo link = index.links().get(0);
        assertEquals("other.md#missing", MD.substring(link.urlSpan().start(), link.urlSpan().end()));
        assertTrue(index.links().get(1).image());
        MarkdownIndex.LinkInfo ref = index.links().stream().filter(l -> l.reference() != null).findFirst().orElseThrow();
        assertEquals("https://example.org", index.urlOf(ref));
        assertEquals(1, index.usesOf(index.reference("r1")).size());

        assertEquals("java", index.codeBlocks().get(0).language());
        assertEquals(2, index.tables().get(0).columns());
        assertFalse(index.tasks().get(0).done());
        assertEquals(' ', MD.charAt(index.tasks().get(0).markOffset()));
        assertEquals(List.of("Guide"), index.frontMatter().data().get("title"));

        assertEquals("heading", index.at(MD.indexOf("## Setup") + 3).kind());
        assertEquals("link", index.at(MD.indexOf("[link]") + 2).kind());
        assertEquals("cell", index.at(MD.indexOf("| a |") + 2).kind());
        assertEquals("task", index.at(MD.indexOf("- [ ]") + 4).kind());
        assertEquals(List.of("Guide", "Setup"), index.sectionPath(MD.indexOf("| a |")).stream().map(MarkdownIndex.Heading::text).toList());
        assertEquals("hello-world-2", MarkdownIndex.slug("Hello, World 2!"));
    }

    @Test
    void lintFindsBrokenTargetsAndStructure(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("other.md"), "# Other\n");
        List<String> codes = MarkdownLint.check(MarkdownIndex.of(MD), dir, MarkdownLint::readSmall).stream()
                .map(f -> f.code() + "@" + f.line()).toList();
        assertTrue(codes.contains("target@6"), "#missing in other.md and img/logo.png: " + codes);
        assertEquals(2, codes.stream().filter(c -> c.equals("target@6")).count(), codes.toString());
        assertTrue(codes.contains("heading@18"), codes.toString());
        assertTrue(codes.contains("unused@24"), codes.toString());
        assertFalse(codes.stream().anyMatch(c -> c.startsWith("reference")), codes.toString());
        List<String> broken = MarkdownLint.check(MarkdownIndex.of("""
                ---
                a: [1
                ---
                # A
                # B
                | a | b |
                |---|---|
                | 1 |
                ```
                open
                """), null, null).stream().map(MarkdownLint.Finding::code).toList();
        assertTrue(broken.containsAll(List.of("frontmatter", "h1", "table", "fence")), broken.toString());
    }

    @Test
    void thePreviewCarriesSourcePositions(@TempDir Path dir) {
        String html = MarkdownPreview.render(MD, dir);
        assertTrue(html.contains("md-pos=\""), html);
        assertTrue(html.contains("id=\"setup\""), html);
        assertTrue(html.contains("<base href=\"" + dir.toUri()), html);
        assertEquals(12, MarkdownPreview.startOf("12-40"));
    }
}
