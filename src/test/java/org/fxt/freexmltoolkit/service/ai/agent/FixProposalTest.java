package org.fxt.freexmltoolkit.service.ai.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;

/** What a model writes selects and computes only from the document. */
class FixProposalTest {

    private static final String XML = """
            <f:r xmlns:f="urn:f" xmlns="urn:d">
              <n u="a">1,5</n><n u="b">2,5</n><!-- c --><n>3</n>
              <f:m>x<n>7,0</n>y &amp; z</f:m>
            </f:r>""";

    @BeforeAll
    static void services() {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
    }

    private static String fix(String xpath, String mode, String replacement) {
        JsonObject o = new JsonObject();
        o.addProperty("xpath", xpath);
        o.addProperty("mode", mode);
        o.addProperty("replacement", replacement);
        return o.toString();
    }

    private static FixProposal group(String xpath, String mode, String replacement) {
        return FixProposal.ofGroup(XML, fix(xpath, mode, replacement), Map.of());
    }

    @Test
    void valuesAreComputedPerNodeAndUnchangedNodesAreLeftOut() {
        FixProposal p = group("//*:n", "COMPUTE_VALUE", "translate(., ',', '.')");
        assertNull(p.failure(), String.valueOf(p.failure()));
        assertEquals(XML.replace("1,5", "1.5").replace("2,5", "2.5").replace("7,0", "7.0"), p.changed());
        assertEquals(3, p.changes().size(), "3 stays 3");
        assertEquals("1,5", p.changes().getFirst().before());
        assertEquals("1.5", p.changes().getFirst().after());
    }

    @Test
    void attributesTextAndSpecialCharactersSurvive() {
        assertEquals(XML.replace("u=\"a\"", "u=\"a&amp;ä 1%\""),
                FixProposal.of(XML, fix("//*:n[1]/@u", "SET_VALUE", "a&ä 1%")).changed());
        assertEquals(XML.replace("u=\"a\"", "u=\"a &amp; +ä%\"").replace("u=\"b\"", "u=\"b &amp; +ä%\""),
                group("//@u", "COMPUTE_VALUE", ". || ' & +ä%'").changed());
        assertEquals(XML.replace(">x<", ">q<"), FixProposal.of(XML, fix("//*:m/text()[1]", "SET_VALUE", "q")).changed());
    }

    @Test
    void aValueWithLineBreaksKeepsThem() {
        assertTrue(group("//*:n[1]", "COMPUTE_VALUE", "'a' || codepoints-to-string(10) || 'b'").changed()
                .contains("a\nb"));
    }

    @Test
    void filesAndTheEnvironmentAreOutOfReach(@TempDir Path dir) throws IOException {
        String uri = Files.writeString(dir.resolve("other.xml"), "<other>MARKER</other>").toUri().toString();
        for (String expression : new String[] {"string(doc('" + uri + "'))", "unparsed-text('" + uri + "')",
            "string(collection('" + dir.toUri() + "?select=*.xml')[1])"}) {
            FixProposal p = group("//*:n", "COMPUTE_VALUE", expression);
            assertNotNull(p.failure(), expression);
            assertTrue(p.changed() == null, expression);
        }
        FixProposal environment = group("//*:n", "COMPUTE_VALUE", "'v' || environment-variable('PATH')");
        assertTrue(environment.failure() != null || environment.changes().stream().allMatch(c -> c.after().equals("v")));
        // whether a file exists cannot be found out either
        FixProposal exists = FixProposal.of(XML, fix("//*:n[doc-available('" + uri + "')][1]", "SET_VALUE", "1"));
        FixProposal missing = FixProposal.of(XML, fix("//*:n[doc-available('" + uri + "x')][1]", "SET_VALUE", "1"));
        assertEquals(missing.failure().checks().getFirst().label(), exists.failure().checks().getFirst().label());
    }

    @Test
    void whatIsNoElementAttributeOrTextIsRefused() {
        for (String xpath : new String[] {"/", "//comment()", "count(//*)", "", "//*["}) {
            assertNotNull(FixProposal.of(XML, fix(xpath, "SET_VALUE", "1")).failure(), xpath);
        }
    }

    @Test
    void aSingleFixComputesNothing() {
        assertTrue(FixProposal.of(XML, fix("//*:n[1]", "COMPUTE_VALUE", "1")).failure().feedbackForModel()
                .contains("not allowed"));
    }
}
