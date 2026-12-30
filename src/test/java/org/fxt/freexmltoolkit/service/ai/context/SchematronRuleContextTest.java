package org.fxt.freexmltoolkit.service.ai.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What a request for a Schematron rule holds at each data level. */
class SchematronRuleContextTest {

    private static final String XML = "<fund xmlns=\"urn:f\" id=\"MARKER-A\"><weight>MARKER-B</weight><!-- MARKER-C --></fund>";
    private static final String TARGET = "<sch:schema xmlns:sch=\"http://purl.oclc.org/dsdl/schematron\" queryBinding=\"xslt3\">"
            + "<sch:title>MARKER-T</sch:title><sch:ns prefix=\"f\" uri=\"urn:f\"/><sch:pattern><sch:rule context=\"MARKER-R\">"
            + "<sch:assert test=\"1\">MARKER-M</sch:assert></sch:rule></sch:pattern></sch:schema>";

    @TempDir
    Path temp;

    private AiContext request(DataLevel level, Path schema) {
        return new ContextBuilder(level, ContextBudget.DEFAULT).forSchematronRule(XML, schema, "the weight is positive", TARGET, true);
    }

    @Test
    void belowExcerptsNoValueIsSent() throws IOException {
        Path xsd = Files.writeString(temp.resolve("f.xsd"), "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" "
                + "targetNamespace=\"urn:f\" elementFormDefault=\"qualified\"><xs:element name=\"fund\"><xs:complexType><xs:sequence>"
                + "<xs:element name=\"weight\"/><xs:element name=\"onlyInSchema\"/></xs:sequence></xs:complexType></xs:element></xs:schema>");
        AiContext structure = request(DataLevel.STRUCTURE, null);
        assertTrue(structure.userText().contains("weight") && structure.userText().contains("urn:f"), structure.userText());
        assertFalse(structure.userText().contains("MARKER"), structure.userText());
        AiContext schema = request(DataLevel.SCHEMA, xsd);
        assertTrue(schema.userText().contains("onlyInSchema"), schema.userText());
        assertFalse(schema.userText().contains("MARKER"), schema.userText());
        assertFalse(request(DataLevel.SCHEMA, null).userText().contains("<fund"), "nothing of the document");
        assertTrue(request(DataLevel.EXCERPTS, null).userText().contains("MARKER-B"));
    }

    @Test
    void ofTheTargetOnlyBindingAndNamespacesAreSent() {
        String text = request(DataLevel.EXCERPTS, null).userText();
        assertTrue(text.contains("queryBinding: xslt3") && text.contains("ns prefix=\"f\" uri=\"urn:f\""), text);
        for (String part : new String[] {"MARKER-T", "MARKER-R", "MARKER-M"}) {
            assertFalse(text.contains(part), part);
        }
    }

    @Test
    void theExampleIsAskedForOnlyWhenItIsNeeded() {
        ContextBuilder builder = new ContextBuilder(DataLevel.STRUCTURE, ContextBudget.DEFAULT);
        assertTrue(builder.forSchematronRule(XML, null, "r", null, true).systemPrompt().contains("wrong-example:"));
        AiContext without = builder.forSchematronRule(XML, null, "r", null, false);
        assertFalse(without.systemPrompt().contains("wrong-example"));
        assertEquals(1, without.userText().split("Query binding: xslt2", -1).length - 1);
    }
}
