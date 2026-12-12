package org.fxt.freexmltoolkit.service.largefile;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests {@link LargeSearchScope} and searching with it. */
@DisplayName("LargeSearchScope")
class LargeSearchScopeTest {

    @TempDir
    Path dir;

    /** @return the matches of {@code word} in {@code row} that the scope accepts, as their start index */
    private static List<Integer> matches(LargeSearchScope scope, String row, String word) {
        byte[] classes = LargeSearchScope.classify(row);
        List<Integer> found = new ArrayList<>();
        Matcher matcher = Pattern.compile(Pattern.quote(word)).matcher(row);
        while (matcher.find()) {
            if (scope.accepts(classes, matcher.start(), matcher.end())) {
                found.add(matcher.start());
            }
        }
        return found;
    }

    @Test
    @DisplayName("a row is split into names, attribute values, text and the rest")
    void classify() {
        String row = "<order id=\"order\" order='x'>order <![CDATA[order]]><!-- order --></order>";
        // positions of "order": 1 element name, 11 value, 18 attribute name, 28 text, 43 CDATA, 56 comment, 67 end tag
        assertEquals(List.of(1, 18, 67), matches(LargeSearchScope.NAMES, row, "order"));
        assertEquals(List.of(11), matches(LargeSearchScope.ATTRIBUTE_VALUES, row, "order"));
        assertEquals(List.of(28, 43), matches(LargeSearchScope.TEXT, row, "order"));
        assertEquals(7, matches(LargeSearchScope.ANYWHERE, row, "order").size());
        // a match that crosses from a name into a value is in neither
        assertEquals(List.of(), matches(LargeSearchScope.NAMES, "<a b=\"c\"/>", "b=\"c"));
        // a row that starts inside a tag (attributes on their own line)
        assertEquals(List.of(2), matches(LargeSearchScope.ATTRIBUTE_VALUES, "  name=\"name\">name", "name")
                .stream().map(i -> i - 6).toList());
        assertEquals(List.of(2), matches(LargeSearchScope.NAMES, "  name=\"name\">name", "name"));
        assertEquals(List.of(14), matches(LargeSearchScope.TEXT, "  name=\"name\">name", "name"));
    }

    @Test
    @DisplayName("search, count and F3 keep to the scope on any number of threads")
    void searchInScope() throws Exception {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\"?>\n<shop>\n");
        for (int i = 0; i < 20_000; i++) {
            xml.append(" <open status=\"").append(i % 2 == 0 ? "open" : "closed").append("\">")
                    .append(i % 5 == 0 ? "open" : "x").append("</open>\n");
        }
        xml.append("</shop>\n");
        Path file = dir.resolve("s.xml");
        Files.writeString(file, xml, StandardCharsets.UTF_8);
        Pattern open = Pattern.compile("open");
        try (LargeFileIndex index = LargeFileIndex.build(file, null, null)) {
            for (int threads : new int[] {1, 4}) {
                LargeFileIndex.SearchOptions all = new LargeFileIndex.SearchOptions(0, true, 0, Long.MAX_VALUE, threads);
                assertEquals(20_000 * 2 + 10_000 + 4_000, index.search(open, all, null, null, null).total());
                assertEquals(40_000, index.search(open, all.in(LargeSearchScope.NAMES), null, null, null).total());
                assertEquals(10_000, index.search(open, all.in(LargeSearchScope.ATTRIBUTE_VALUES), null, null, null).total());
                assertEquals(4_000, index.search(open, all.in(LargeSearchScope.TEXT), null, null, null).total());
            }
            LargeFileIndex.Hit text = index.nextHit(open, LargeSearchScope.TEXT, 2, true, null, null);
            assertEquals(8, text.line(), "row 2 is order 0 (line 3); the next text 'open' after it is order 5 on line 8");
            assertEquals(" <open status=\"closed\">open</open>".indexOf(">open<") + 1, text.start());
        }
    }
}
