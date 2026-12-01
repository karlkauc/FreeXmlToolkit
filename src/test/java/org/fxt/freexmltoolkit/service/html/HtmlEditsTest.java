package org.fxt.freexmltoolkit.service.html;

import static org.junit.jupiter.api.Assertions.*;

import org.fxt.freexmltoolkit.service.xmledit.TextEdit;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.Test;

/** {@link HtmlEdits}: attribute and text changes as edits of the text, the rest untouched. */
class HtmlEditsTest {

    private static String apply(String text, TextEdit edit) {
        return text.substring(0, edit.start()) + edit.replacement() + text.substring(edit.end());
    }

    private static Element first(String text, String tag) {
        return HtmlIndex.of(text).document().selectFirst(tag);
    }

    @Test
    void attributesAreChangedInPlace() {
        String t = "<p>a<br>b</p>\n<img src=logo.png class='x'  hidden>\n<input type=\"text\"/>";
        assertEquals("<p>a<br>b</p>\n<img src=\"new.png\" class='x'  hidden>\n<input type=\"text\"/>",
                apply(t, HtmlEdits.setAttribute(t, first(t, "img"), "src", "new.png")), "an unquoted value gets quotes");
        assertEquals("<p>a<br>b</p>\n<img src=logo.png class='y z'  hidden>\n<input type=\"text\"/>",
                apply(t, HtmlEdits.setAttribute(t, first(t, "img"), "class", "y z")), "the quotes are kept");
        assertEquals("<p>a<br>b</p>\n<img src=logo.png class='x'  hidden=\"until-found\">\n<input type=\"text\"/>",
                apply(t, HtmlEdits.setAttribute(t, first(t, "img"), "hidden", "until-found")));
        assertEquals("<p>a<br>b</p>\n<img src=logo.png class='x'  hidden alt=\"Logo\">\n<input type=\"text\"/>",
                apply(t, HtmlEdits.setAttribute(t, first(t, "img"), "alt", "Logo")));
        assertEquals("<p>a<br>b</p>\n<img src=logo.png class='x'  hidden>\n<input type=\"text\" name=\"q\"/>",
                apply(t, HtmlEdits.setAttribute(t, first(t, "input"), "name", "q")), "before />");
        assertEquals("<p>a<br>b</p>\n<img src=logo.png  hidden>\n<input type=\"text\"/>",
                apply(t, HtmlEdits.removeAttribute(t, first(t, "img"), "class")));
        assertEquals("<p>a<br>b</p>\n<img src=logo.png class='x'>\n<input type=\"text\"/>",
                apply(t, HtmlEdits.removeAttribute(t, first(t, "img"), "hidden")));
        assertEquals("<p>a<br>b</p>\n<img data-src=logo.png class='x'  hidden>\n<input type=\"text\"/>",
                apply(t, HtmlEdits.renameAttribute(first(t, "img"), "src", "data-src")));
        assertEquals("<img src=x alt=\"Logo\">",
                apply("<img src=x alt=\"\">", HtmlEdits.setAttribute("<img src=x alt=\"\">", first("<img src=x alt=\"\">", "img"), "alt", "Logo")),
                "an empty value");
        assertEquals("<p title=\"a &quot;b&quot; &amp; c\">x</p>",
                apply("<p>x</p>", HtmlEdits.setAttribute("<p>x</p>", first("<p>x</p>", "p"), "title", "a \"b\" & c")));
    }

    @Test
    void theTextOfATextOnlyElementIsReplaced() {
        String t = "<h1 id=a>Old</h1><p>a<b>b</b></p>";
        assertEquals("<h1 id=a>1 &lt; 2 &amp; 3</h1><p>a<b>b</b></p>", apply(t, HtmlEdits.setText(first(t, "h1"), "1 < 2 & 3")));
        assertNull(HtmlEdits.setText(first(t, "p"), "x"), "mixed content is not replaced");
    }
}
