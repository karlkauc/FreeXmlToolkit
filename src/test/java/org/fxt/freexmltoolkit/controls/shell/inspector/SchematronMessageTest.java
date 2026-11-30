package org.fxt.freexmltoolkit.controls.shell.inspector;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.SchematronCatalog;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlComment;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNode;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlText;
import org.junit.jupiter.api.Test;

/** {@link SchematronMessage}: a message's mixed content as text with {xpath}, and back. */
class SchematronMessageTest {

    private static final String NS = SchematronCatalog.ISO_NAMESPACE;

    private static XmlElement assertWith(XmlNode... children) {
        XmlElement a = new XmlElement("assert", "sch", NS);
        for (XmlNode child : children) {
            a.addChild(child);
        }
        return a;
    }

    private static XmlElement valueOf(String select) {
        XmlElement v = new XmlElement("value-of", "sch", NS);
        v.setAttribute("select", select);
        return v;
    }

    @Test
    void valueOfAndNameBecomeBracedExpressions() {
        XmlElement name = new XmlElement("name", "sch", NS);
        XmlElement namePath = new XmlElement("name", "sch", NS);
        namePath.setAttribute("path", "..");
        var text = SchematronMessage.of(assertWith(new XmlText("\n   Total of "), name, new XmlText(" in "), namePath,
                new XmlText(" is {"), valueOf("sum(item)"), new XmlText("}\n  ")));
        assertTrue(text.editable());
        assertEquals("Total of {name()} in {name(..)} is {{{sum(item)}}}", text.text());
    }

    @Test
    void textBackToNodes() {
        List<XmlNode> nodes = SchematronMessage.nodes("Too high: {sum(o:item/@price)} in {name()} {{x}}", "sch", NS);
        assertEquals(5, nodes.size());
        assertEquals("Too high: ", ((XmlText) nodes.get(0)).getText());
        assertEquals("sch:value-of", ((XmlElement) nodes.get(1)).getQualifiedName());
        assertEquals("sum(o:item/@price)", ((XmlElement) nodes.get(1)).getAttributes().get("select"));
        assertEquals(" in ", ((XmlText) nodes.get(2)).getText());
        assertEquals("sch:name", ((XmlElement) nodes.get(3)).getQualifiedName());
        assertNull(((XmlElement) nodes.get(3)).getAttributes().get("path"));
        assertEquals(" {x}", ((XmlText) nodes.get(4)).getText());
        // a brace inside a string literal does not end the expression
        assertEquals("concat('{', .)", ((XmlElement) SchematronMessage.nodes("{concat('{', .)}", "sch", NS).get(0))
                .getAttributes().get("select"));
    }

    @Test
    void unbalancedBracesAndOtherMarkupAreRefusedOrShownReadOnly() {
        assertThrows(IllegalArgumentException.class, () -> SchematronMessage.nodes("open {count(*)", "sch", NS));
        assertThrows(IllegalArgumentException.class, () -> SchematronMessage.nodes("close }", "sch", NS));
        assertThrows(IllegalArgumentException.class, () -> SchematronMessage.nodes("empty {}", "sch", NS));
        var text = SchematronMessage.of(assertWith(new XmlText("Look "), new XmlElement("emph", "sch", NS),
                new XmlComment("note")));
        assertFalse(text.editable());
    }
}
