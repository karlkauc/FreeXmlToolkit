package org.fxt.freexmltoolkit.service.html;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.Test;

/** {@link CssRules}: rules with their lines, at-rules, matching with pseudo-classes removed. */
class CssRulesTest {

    @Test
    void rulesAreReadWithTheirLines() {
        String css = """
                /* header { color: red } */
                h1, .title { margin: 0 }
                @media (max-width: 600px) {
                  a:hover::after { content: "}" }
                }
                @font-face { font-family: X; src: url(x.woff) }
                @import url("other.css");
                #top > span { color: blue }
                """;
        List<CssRules.Rule> rules = CssRules.parse(css, 1);
        assertEquals(List.of("h1, .title@2", "a:hover::after@4", "#top > span@8"),
                rules.stream().map(r -> r.selector() + "@" + r.line()).toList());
        Element a = Jsoup.parse("<a href=x>x</a>").selectFirst("a");
        assertTrue(CssRules.matches(rules.get(1), a), "a:hover::after selects a");
        Element h1 = Jsoup.parse("<h1>x</h1>").selectFirst("h1");
        assertTrue(CssRules.matches(rules.get(0), h1));
        assertFalse(CssRules.matches(rules.get(2), h1));
    }
}
