package org.fxt.freexmltoolkit.service.xslt.blocks.expression;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;

import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockParser;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.DecimalFormats.Format;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The decimal formats of a stylesheet are used, and a missing one is added in the same step. */
class DecimalFormatsTest {

    private static final String BODY = """
              <xsl:template match="/">
                <td><xsl:value-of select="Share"/></td>
              </xsl:template>
            """;

    private static XsltBlockTree tree(String declarations) {
        return XsltBlockParser.parse("<xsl:stylesheet xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\" version=\"3.0\">\n"
                + declarations + BODY + "</xsl:stylesheet>\n");
    }

    private static final String GERMAN = "  <xsl:decimal-format name=\"euro\" decimal-separator=\",\" grouping-separator=\".\"/>\n";

    @Test
    void aDeclaredFormatIsUsedWhateverItsName() {
        DecimalFormats formats = DecimalFormats.of(tree(GERMAN));
        assertEquals(new Format("euro", ',', '.'), formats.with(',', '.'));
        assertEquals(new Format(null, '.', ','), formats.with('.', ','), "the format without a name needs no declaration");
        assertEquals(Optional.of(formats.with(',', '.')), formats.find("'euro'"));
        assertEquals(Optional.empty(), formats.find("'other'"));
        assertEquals(Optional.empty(), formats.find("$format"));
        assertTrue(formats.missing(List.of(formats.with(',', '.'), formats.with('.', ','))).isEmpty());
    }

    @Test
    void theFormatWithoutANameMayBeTheGermanOne() {
        DecimalFormats formats = DecimalFormats.of(tree(GERMAN.replace(" name=\"euro\"", "")));
        assertEquals(new Format(null, ',', '.'), formats.with(',', '.'));
        assertEquals(new Format("en", '.', ','), formats.with('.', ','));
    }

    @Test
    void aTakenNameIsNotUsedAgain() {
        DecimalFormats formats = DecimalFormats.of(tree(
                "<xsl:decimal-format name=\"de\" decimal-separator=\",\" grouping-separator=\" \"/>"
                        + "<xsl:decimal-format name=\"de-2\" zero-digit=\"&#x660;\" decimal-separator=\",\" grouping-separator=\".\"/>"));
        assertEquals("de-3", formats.with(',', '.').name());
        assertEquals(Optional.empty(), formats.find("'de-2'"), "its digits are others");
    }

    @Test
    void theDeclarationStandsBehindTheLastOfItsKind() {
        String two = "  <xsl:output method=\"html\"/>\n" + GERMAN + "  <xsl:variable name=\"a\" select=\"1\"/>\n";
        assertEquals(tree(two.replace(GERMAN, GERMAN
                + "  <xsl:decimal-format name=\"de\" decimal-separator=\",\" grouping-separator=\" \"/>\n")).text(),
                declared(tree(two), new Format("de", ',', ' ')));
        String output = "  <xsl:output method=\"html\"/>\n  <xsl:variable name=\"a\" select=\"1\"/>\n";
        assertEquals(tree(output.replace("/>\n  <xsl:v",
                "/>\n  <xsl:decimal-format name=\"de\" decimal-separator=\",\" grouping-separator=\".\"/>\n  <xsl:v")).text(),
                declared(tree(output), new Format("de", ',', '.')));
        assertTrue(declared(tree(""), new Format("de", ',', '.')).endsWith("""
                  </xsl:template>
                  <xsl:decimal-format name="de" decimal-separator="," grouping-separator="."/>
                </xsl:stylesheet>
                """));
    }

    private static String declared(XsltBlockTree tree, Format format) {
        return DecimalFormats.of(tree).declare(XsltBlockEdits.setAttribute(tree, value(tree), "select", "Share"),
                List.of(format)).plan().applyTo(tree.text());
    }

    private static XsltBlock value(XsltBlockTree tree) {
        return tree.blockAt(tree.text().indexOf("<xsl:value-of")).orElseThrow();
    }

    @Test
    void theValueAndTheDeclarationAreOneEditAndTheValueIsSelected() {
        for (String declarations : List.of("", GERMAN)) {
            XsltBlockTree tree = tree(declarations);
            XsltBlockEdits.Edit edit = DecimalFormats.of(tree).declare(
                    XsltBlockEdits.setAttribute(tree, value(tree), "select", "format-number(Share, '0,0', 'x')"),
                    List.of(new Format("x", ',', '.')));
            String text = edit.plan().applyTo(tree.text());
            assertTrue(text.contains("name=\"x\"") && text.contains("'x')\"/>"), text);
            assertEquals(text.indexOf("<xsl:value-of"), edit.selectOffset());
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            #.##0,00 | 2 | true
            0,00     | 2 | false
            0        | 0 | false
            #.##0    | 0 | true
            ##0,0    | 1 | false
            """)
    void picturesAreReadAsChoices(String picture, int decimals, boolean thousands) {
        Format german = new Format("de", ',', '.');
        assertEquals(Optional.of(new NumberPicture(german, decimals, thousands)), NumberPicture.read(picture, german));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            #,##0.00
            0,##
            0,00 %
            00,00
            #.##0,00;(#)
            """)
    void otherPicturesAreNot(String picture) {
        assertEquals(Optional.empty(), NumberPicture.read(picture, new Format("de", ',', '.')));
    }

    @Test
    void aChosenPictureIsReadAgain() {
        Format english = new Format(null, '.', ',');
        for (int decimals = 0; decimals <= NumberPicture.MAX_DECIMALS; decimals++) {
            for (boolean thousands : new boolean[] {true, false}) {
                NumberPicture picture = new NumberPicture(english, decimals, thousands);
                assertEquals(Optional.of(picture), NumberPicture.read(picture.text(), english));
            }
        }
    }
}
