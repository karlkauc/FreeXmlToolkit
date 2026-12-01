package org.fxt.freexmltoolkit.service.html;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@link HtmlLint}: what the check while typing reports. */
class HtmlLintTest {

    @Test
    void findsBrokenReferencesMissingFilesAndAccessibilityGaps(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("here.css"), "");
        String page = """
                <!DOCTYPE html>
                <html>
                <head><link rel="stylesheet" href="here.css"><link rel="stylesheet" href="gone.css"></head>
                <body>
                <h1 id="a">A</h1>
                <h3 id="a">B</h3>
                <a href="#nowhere">x</a>
                <img src="here.css">
                <label for="nothing">L</label>
                <center>old</center>
                <table bgcolor="red"><tr><td>1</td></tr></table>
                <a href="https://example.org/missing.png">web</a>
                </body>
                </html>
                """;
        List<String> codes = HtmlLint.check(HtmlIndex.of(page), dir).stream().map(f -> f.code() + "@" + f.line()).toList();
        assertTrue(codes.contains("missing-file@3"), codes.toString());
        assertEquals(1, codes.stream().filter(c -> c.startsWith("missing-file")).count(), "only gone.css: " + codes);
        assertTrue(codes.contains("duplicate-id@5") && codes.contains("duplicate-id@6"), codes.toString());
        assertTrue(codes.contains("heading@6"), codes.toString());
        assertTrue(codes.contains("missing-anchor@7"), codes.toString());
        assertTrue(codes.contains("alt@8"), codes.toString());
        assertTrue(codes.contains("missing-id@9"), codes.toString());
        assertTrue(codes.contains("obsolete@10") && codes.contains("obsolete@11"), codes.toString());
        assertTrue(codes.contains("lang@2") && codes.contains("title@3"), codes.toString());
    }

    @Test
    void parseErrorsAreReportedWithTheirLine() {
        var findings = HtmlLint.check(HtmlIndex.of("<!DOCTYPE html><html lang=en><head><title>t</title></head>\n<body>\n<p>a</div>\n</body></html>"), null);
        assertTrue(findings.stream().anyMatch(f -> f.code().equals("parse") && f.line() == 3), findings.toString());
    }
}
