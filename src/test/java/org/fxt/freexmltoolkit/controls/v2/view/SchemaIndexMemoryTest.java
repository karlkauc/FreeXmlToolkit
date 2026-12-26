package org.fxt.freexmltoolkit.controls.v2.view;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.ref.WeakReference;

import org.fxt.freexmltoolkit.controls.v2.model.XsdNodeFactory;
import org.fxt.freexmltoolkit.controls.v2.model.XsdSchema;
import org.junit.jupiter.api.Test;

/** The Graphic view's index lives as long as its schema: every text edit parses a new one, the old must go. */
class SchemaIndexMemoryTest {

    private static final String XSD = """
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
              <xs:element name="root" type="T"/>
              <xs:complexType name="T"><xs:sequence><xs:element name="a" type="xs:string"/></xs:sequence></xs:complexType>
            </xs:schema>""";

    @Test
    void aDrawnSchemaIsNotKeptInMemory() throws Exception {
        WeakReference<XsdSchema> drawn = draw();
        for (int i = 0; i < 40 && drawn.get() != null; i++) {
            System.gc();
            Thread.sleep(50);
        }
        assertNull(drawn.get(), "nothing refers to the schema any more, its index must not keep it");
    }

    private static WeakReference<XsdSchema> draw() throws Exception {
        XsdSchema schema = new XsdNodeFactory().fromString(XSD);
        assertNotNull(new XsdVisualTreeBuilder().buildFromSchema(schema));
        return new WeakReference<>(schema);
    }

    @Test
    void derivedDataIsComputedOnceUntilItIsForgotten() throws Exception {
        XsdSchema schema = new XsdNodeFactory().fromString(XSD);
        StringBuilder first = schema.derived(StringBuilder.class, s -> new StringBuilder("1"));
        assertSame(first, schema.derived(StringBuilder.class, s -> new StringBuilder("2")));

        schema.forgetDerived(StringBuilder.class);
        assertEquals("3", schema.derived(StringBuilder.class, s -> new StringBuilder("3")).toString());
        assertEquals("4", ((XsdSchema) schema.deepCopy("")).derived(StringBuilder.class, s -> new StringBuilder("4"))
                .toString(), "a copy has nodes of its own, so it computes its own data");
    }
}
