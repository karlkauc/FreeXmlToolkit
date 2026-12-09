package org.fxt.freexmltoolkit.plugins.pkmeldewesen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import org.fxt.freexmltoolkit.service.html.HtmlIndex;
import org.fxt.freexmltoolkit.service.html.HtmlLint;
import org.junit.jupiter.api.Test;

/**
 * The rule report passes the application's own HTML check: no heading level is skipped (it had an h4 and an h5
 * right after an h2 - the VRG between them is a summary, no heading). The findings are one table whose rows carry the
 * anchors the overview's heatmap links to.
 */
class PkReportHtmlLintTest {

    @Test
    void theReportSkipsNoHeadingLevel() throws Exception {
        String xml;
        try (InputStream in = PkReportHtmlLintTest.class.getResourceAsStream("/pkmeldewesen/rules-pfq.xml")) {
            xml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String example;
        try (InputStream in = PkReportHtmlLintTest.class
                .getResourceAsStream("/plugins/pkmeldewesen/examples/01.pfq.20260331.00001.test.xml")) {
            example = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        // with findings (h3 per rule group) and with a look-through (the funds table)
        for (String report : List.of(xml, example.replace("AT000FXT1015", "AT000FXT1016"))) {
            String html = PkRuleCheck.htmlReport(report, "report.xml", PkRuleCheck.Options.defaults());
            assertTrue(html.contains("class=\"tbl filterable issues\""), "a report with findings");
            assertTrue(html.contains("id=\"i-"), "the overview's links have their targets");
            List<HtmlLint.Finding> headings = HtmlLint.check(HtmlIndex.of(html), Path.of(".")).stream()
                    .filter(f -> "heading".equals(f.code())).toList();
            assertEquals(List.of(), headings);
        }
    }
}
