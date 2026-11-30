package org.fxt.freexmltoolkit.service.xmledit;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** {@link FormatPreservingMerge}: a model change goes into the text without reformatting the rest. */
class FormatPreservingMergeTest {

    /** The user's layout: 2-space indentation, attributes in their own order, single quotes, a comment. */
    private static final String ORIGINAL = """
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
              <!-- the order -->
              <xs:element name="order">
                <xs:complexType>
                  <xs:sequence>
                    <xs:element name='id'   type="xs:string"/>
                    <xs:element name="amount" maxOccurs="unbounded"
                                type="xs:decimal"/>
                  </xs:sequence>
                </xs:complexType>
              </xs:element>
            </xs:schema>
            """;

    /** The serializer's layout of the same schema: declaration, 4 spaces, its attribute order. */
    private static String generated(String idAttrs, String amountAttrs, String extraChild) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">\n"
                + "    <!-- the order -->\n"
                + "    <xs:element name=\"order\">\n"
                + "        <xs:complexType>\n"
                + "            <xs:sequence>\n"
                + "                <xs:element " + idAttrs + "/>\n"
                + "                <xs:element " + amountAttrs + "/>\n"
                + extraChild
                + "            </xs:sequence>\n"
                + "        </xs:complexType>\n"
                + "    </xs:element>\n"
                + "</xs:schema>\n";
    }

    @Test
    void unchangedModelLeavesTheTextAlone() {
        String same = generated("name=\"id\" type=\"xs:string\"", "name=\"amount\" type=\"xs:decimal\" maxOccurs=\"unbounded\"", "");
        assertEquals(ORIGINAL, FormatPreservingMerge.merge(ORIGINAL, same));
    }

    @Test
    void aChangedValueIsReplacedInPlace() {
        String changed = generated("name=\"id\" type=\"xs:token\"", "name=\"amount\" type=\"xs:decimal\" maxOccurs=\"unbounded\"", "");
        String merged = FormatPreservingMerge.merge(ORIGINAL, changed);
        assertEquals(ORIGINAL.replace("type=\"xs:string\"", "type=\"xs:token\""), merged);
    }

    @Test
    void addedAndRemovedAttributesKeepTheOthersAndTheirLineBreaks() {
        String changed = generated("name=\"id\" type=\"xs:string\" minOccurs=\"0\"", "name=\"amount\" type=\"xs:decimal\"", "");
        String merged = FormatPreservingMerge.merge(ORIGINAL, changed);
        assertTrue(merged.contains("<xs:element name='id'   type=\"xs:string\" minOccurs=\"0\"/>"), merged);
        assertTrue(merged.contains("<xs:element name=\"amount\"\n" + " ".repeat(20) + "type=\"xs:decimal\"/>"), merged);
        assertTrue(merged.startsWith("<xs:schema"), "no declaration added: " + merged);
        assertTrue(merged.contains("\n  <!-- the order -->\n"), merged);
    }

    @Test
    void anAddedElementGetsTheDocumentsIndentation() {
        String changed = generated("name=\"id\" type=\"xs:string\"", "name=\"amount\" type=\"xs:decimal\" maxOccurs=\"unbounded\"",
                "                <xs:element name=\"note\">\n"
                        + "                    <xs:annotation>\n"
                        + "                        <xs:documentation>A note</xs:documentation>\n"
                        + "                    </xs:annotation>\n"
                        + "                </xs:element>\n");
        String merged = FormatPreservingMerge.merge(ORIGINAL, changed);
        String i8 = " ".repeat(8);
        assertEquals(ORIGINAL.replace("type=\"xs:decimal\"/>\n", "type=\"xs:decimal\"/>\n"
                + i8 + "<xs:element name=\"note\">\n"
                + i8 + "    <xs:annotation>\n"
                + i8 + "        <xs:documentation>A note</xs:documentation>\n"
                + i8 + "    </xs:annotation>\n"
                + i8 + "</xs:element>\n"), merged);
    }

    @Test
    void aRemovedElementTakesItsLineWithIt() {
        String changed = "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">\n"
                + "    <!-- the order -->\n"
                + "    <xs:element name=\"order\">\n"
                + "        <xs:complexType>\n"
                + "            <xs:sequence>\n"
                + "                <xs:element name=\"amount\" type=\"xs:decimal\" maxOccurs=\"unbounded\"/>\n"
                + "            </xs:sequence>\n"
                + "        </xs:complexType>\n"
                + "    </xs:element>\n"
                + "</xs:schema>\n";
        String merged = FormatPreservingMerge.merge(ORIGINAL, changed);
        assertEquals(ORIGINAL.replace("        <xs:element name='id'   type=\"xs:string\"/>\n", ""), merged);
    }

    @Test
    void aChildIsAddedToAnElementWithoutChildren() {
        String original = "<a>\n  <b></b>\n</a>\n";
        String merged = FormatPreservingMerge.merge(original, "<a>\n    <b>\n        <c x=\"1\"/>\n    </b>\n</a>\n");
        assertEquals("<a>\n  <b>\n    <c x=\"1\"/>\n  </b>\n</a>\n", merged);
    }

    @Test
    void anElementThatLostItsContentBecomesAnEmptyElement() {
        String original = "<r>\n  <e name='a'>\n    <t/>\n  </e>\n</r>";
        assertEquals("<r>\n  <e name='a' type=\"x\"/>\n</r>",
                FormatPreservingMerge.merge(original, "<r>\n    <e name=\"a\" type=\"x\"/>\n</r>"));
    }

    @Test
    void entitiesAndQuotesCompareByValue() {
        String original = "<a v='x &amp; y'/>";
        assertEquals(original, FormatPreservingMerge.merge(original, "<a v=\"x &amp; y\"/>"));
        assertEquals("<a v='x &amp; z'/>", FormatPreservingMerge.merge(original, "<a v=\"x &amp; z\"/>"));
    }

    @Test
    void changedTextReplacesOnlyItsElement() {
        String original = "<r>\n  <doc>Old text</doc>\n  <keep  a='1'/>\n</r>";
        assertEquals("<r>\n  <doc>New text</doc>\n  <keep  a='1'/>\n</r>",
                FormatPreservingMerge.merge(original, "<r>\n    <doc>New text</doc>\n    <keep a=\"1\"/>\n</r>"));
    }

    @Test
    void whatCannotBeMergedIsLeftToTheCaller() {
        assertNull(FormatPreservingMerge.merge("<a>", "<a/>"), "malformed original");
        assertNull(FormatPreservingMerge.merge("<!-- x --><a/>", "<!-- y --><a/>"), "changed prolog comment");
    }

    @Test
    void theIndentUnitIsTheMostFrequentStep() {
        assertEquals("  ", FormatPreservingMerge.indentUnit(ORIGINAL));
        assertEquals("\t", FormatPreservingMerge.indentUnit("<a>\n\t<b>\n\t\t<c/>\n\t</b>\n</a>"));
        assertNull(FormatPreservingMerge.indentUnit("<a><b/></a>"));
    }
}
