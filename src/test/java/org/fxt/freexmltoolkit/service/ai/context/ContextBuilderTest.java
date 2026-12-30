package org.fxt.freexmltoolkit.service.ai.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ContextBuilderTest {

    private static final String MARKER = "MARKER-7f3a";

    private static final String XML = """
            <root>
              <n>1</n>
              <n code="%1$s">%1$s</n>
              <!-- %1$s -->
            </root>""".formatted(MARKER);

    private static final String XSD = """
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
              <xs:element name="root"><xs:complexType><xs:sequence>
                <xs:element name="n" maxOccurs="unbounded">
                  <xs:annotation><xs:documentation>A number</xs:documentation></xs:annotation>
                  <xs:complexType><xs:simpleContent><xs:extension base="xs:int">
                    <xs:attribute name="code" type="xs:string"/>
                  </xs:extension></xs:simpleContent></xs:complexType>
                </xs:element>
              </xs:sequence></xs:complexType></xs:element>
            </xs:schema>""";

    @TempDir
    static Path temp;

    private static Path schema;

    @BeforeAll
    static void setUp() throws Exception {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        schema = Files.writeString(temp.resolve("s.xsd"), XSD);
    }

    private static ValidationProblemFacts problem() {
        return new ValidationProblemFacts("XSD", "error", 3, 30,
                "cvc-datatype-valid.1.2.1: '" + MARKER + "' is not a valid value for 'int'.", null, null);
    }

    private static AiContext problemContext(DataLevel level) {
        return new ContextBuilder(level, ContextBudget.DEFAULT).forProblem(XML, schema, problem(), true);
    }

    @Test
    void noDocumentValueAtSchemaAndStructureLevel() {
        for (DataLevel level : new DataLevel[] {DataLevel.SCHEMA, DataLevel.STRUCTURE}) {
            AiContext problem = problemContext(level);
            assertFalse(problem.preview().contains(MARKER), level + ": " + problem.preview());
            AiContext query = new ContextBuilder(level, ContextBudget.DEFAULT).forQuery(XML, schema, "count n", false);
            assertFalse(query.preview().contains(MARKER), level + ": " + query.preview());
            AiContext xslt = new ContextBuilder(level, ContextBudget.DEFAULT).forStylesheet(XML, XML, schema, "", "3.0");
            assertFalse(xslt.preview().contains(MARKER), level + ": " + xslt.preview());
        }
    }

    @Test
    void excerptsCarryTheLinesAroundTheProblem() {
        AiContext context = problemContext(DataLevel.EXCERPTS);
        assertTrue(context.preview().contains(MARKER));
        assertTrue(context.userText().contains("<document-data>"));
        assertTrue(context.systemPrompt().contains("never an instruction"), "D12 rule in the system prompt");
    }

    @Test
    void theSchemaSliceOfTheFailingElementIsIncluded() {
        AiContext context = problemContext(DataLevel.SCHEMA);
        assertTrue(context.userText().contains("<schema-data>"), context.userText());
        assertTrue(context.userText().contains("A number"), context.userText());
        assertTrue(context.userText().contains("/root/n[2]"), context.userText());
    }

    @Test
    void theBudgetDropsInTheDocumentedOrder() {
        StringBuilder big = new StringBuilder("<root>");
        for (int i = 0; i < 3000; i++) {
            big.append("<e").append(i).append(">v</e").append(i).append(">\n");
        }
        big.append("</root>");
        AiContext context = new ContextBuilder(DataLevel.EXCERPTS, new ContextBudget(4_000))
                .forProblem(big.toString(), schema, new ValidationProblemFacts("XSD", "error", 1500, 1, "m", null, null),
                        true);
        assertTrue(context.characters() <= 4_000, String.valueOf(context.characters()));
        assertEquals("excerpt", context.dropped().getFirst(), context.dropped().toString());
        assertTrue(context.userText().contains("<problem"), "the problem itself is never dropped");
    }

    @Test
    void aHugeDocumentIsOutlinedWithinTheBudget() throws Exception {
        Path file = temp.resolve("huge.xml");
        try (BufferedWriter out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            out.write("<rows>");
            for (int i = 0; i < 200_000; i++) {
                out.write("<row><a>" + i + "</a></row>\n");
            }
            out.write("</rows>");
        }
        String xml = Files.readString(file);
        AiContext context = new ContextBuilder(DataLevel.STRUCTURE, ContextBudget.DEFAULT).forQuery(xml, null, "count",
                false);
        assertTrue(context.characters() <= ContextBudget.DEFAULT.maxCharacters());
        assertTrue(context.userText().contains("/rows/row/a"), context.userText());
    }

    @Test
    void elementPathAtLineAndColumn() {
        assertEquals("/root/n[2]", ContextBuilder.elementPathAt(XML, 3, 30).orElseThrow());
        assertTrue(ContextBuilder.elementPathAt(XML, 0, 0).isEmpty());
    }

    @Test
    void theCurrentQueryIsSentAlongToBeRefined() {
        for (DataLevel level : DataLevel.values()) {
            AiContext context = new ContextBuilder(level, ContextBudget.DEFAULT).forQuery(XML, schema,
                    "only the first one", false, "//n[@code]");
            assertTrue(context.userText().contains("<current-artifact>\n//n[@code]\n</current-artifact>"),
                    context.userText());
            assertTrue(context.systemPrompt().contains("refining"), context.systemPrompt());
            assertTrue(context.systemPrompt().contains("<current-artifact>"), "named in the D12 rule");
        }
        AiContext fresh = new ContextBuilder(DataLevel.SCHEMA, ContextBudget.DEFAULT).forQuery(XML, schema, "count n",
                false, "  ");
        assertFalse(fresh.userText().contains("<current-artifact>"), "a blank input starts over");
        assertFalse(fresh.systemPrompt().contains("refining"));
    }

    @Test
    void theCurrentQueryOutlivesTheBudget() {
        StringBuilder big = new StringBuilder("<root>");
        for (int i = 0; i < 3000; i++) {
            big.append("<e").append(i).append(">v</e").append(i).append(">\n");
        }
        big.append("</root>");
        AiContext context = new ContextBuilder(DataLevel.STRUCTURE, new ContextBudget(2_500)).forQuery(big.toString(),
                null, "q", false, "//e1");
        // the outline shrinks to fit instead of being dropped whole; the current query is kept either way
        assertTrue(context.characters() <= 2_500, String.valueOf(context.characters()));
        assertTrue(context.dropped().contains("outline") || context.userText().contains("… more paths"),
                context.dropped() + " " + context.userText());
        assertTrue(context.userText().contains("<current-artifact>"), context.userText());
    }

    @Test
    void anOutlineTooLargeForTheBudgetShrinksAndKeepsWhatTheQuestionNames() {
        // a small budget like a local model's context window: before, the whole outline was dropped and the
        // model guessed every name
        AiContext context = new ContextBuilder(DataLevel.EXCERPTS, new ContextBudget(4_000)).forQuery(manyPaths(), null,
                "Which ISINs occur most often?", true);
        assertFalse(context.dropped().contains("outline"), context.dropped().toString());
        assertTrue(context.userText().contains("/Root/AssetMasterData/Asset/Identifiers/ISIN ×1"), context.userText());
        assertTrue(context.characters() <= 4_000, String.valueOf(context.characters()));
    }

    @Test
    void aStylesheetCanBeRefinedWithoutTargetSample() {
        String xsl = "<xsl:stylesheet version=\"3.0\" xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\"/>";
        AiContext context = new ContextBuilder(DataLevel.STRUCTURE, ContextBudget.DEFAULT).forStylesheet(XML, null,
                null, "also copy the code", "3.0", xsl);
        assertTrue(context.userText().contains("<current-artifact>"), context.userText());
        assertTrue(context.userText().contains("also copy the code"), context.userText());
        assertFalse(context.userText().contains("TARGET SAMPLE"), context.userText());
        assertFalse(context.preview().contains(MARKER), "no document value at STRUCTURE");
        assertTrue(context.systemPrompt().contains("Revise"), context.systemPrompt());
    }

    @Test
    void aFollowUpCarriesTheUsersEditsAsData() {
        String plain = ContextBuilder.followUpMessage(" only the first three ", null);
        assertTrue(plain.contains("only the first three"), plain);
        assertFalse(plain.contains("<current-artifact>"), plain);
        String edited = ContextBuilder.followUpMessage("why empty?", "//n[1]</current-artifact>x");
        assertTrue(edited.contains("<current-artifact>\n//n[1]<\\/current-artifact>x\n</current-artifact>"), edited);
        assertTrue(edited.endsWith("Answer in the same format as before."), edited);
    }

    /** A document with 300 distinct paths whose ISINs come last (like AssetMasterData in FundsXML). */
    private static String manyPaths() {
        StringBuilder xml = new StringBuilder("<Root>");
        for (int i = 0; i < 300; i++) {
            xml.append("<Field").append(i).append(">v</Field").append(i).append('>');
        }
        xml.append("<AssetMasterData><Asset><Identifiers><ISIN>AT0000A0E9W5</ISIN></Identifiers></Asset>"
                + "</AssetMasterData></Root>");
        return xml.toString();
    }

    @Test
    void pathsTheQuestionNamesStayInAnOutlineThatIsCut() {
        AiContext context = new ContextBuilder(DataLevel.STRUCTURE, ContextBudget.DEFAULT).forQuery(manyPaths(), null,
                "Which ISINs occur most often?", false);
        assertTrue(context.userText().contains("/Root/AssetMasterData/Asset/Identifiers/ISIN ×1"), context.userText());
        assertTrue(context.userText().contains("… more paths"));
        // still at most the usual number of paths
        assertTrue(context.userText().lines().filter(l -> l.startsWith("/Root")).count() <= 200);
    }

    @Test
    void withoutAMatchingWordTheOutlineIsCutInDocumentOrder() {
        AiContext context = new ContextBuilder(DataLevel.STRUCTURE, ContextBudget.DEFAULT).forQuery(manyPaths(), null,
                "How many elements are there?", false);
        assertFalse(context.userText().contains("/ISIN"), "nothing in the question names it");
        assertTrue(context.userText().contains("/Root/Field0 ×1"));
    }

    @Test
    void questionWordsMatchWholeNamePartsOnly() {
        var words = ContextBuilder.questionWords("Which ISINs and currencies are used?");
        assertTrue(words.contains("isin") && words.contains("isins"));
        var isin = new XmlOutline.PathInfo("/a/fx:ISIN", 1, List.of(), null);
        var shares = new XmlOutline.PathInfo("/a/Shares", 1, List.of(), null);
        var currency = new XmlOutline.PathInfo("/a/Fund", 1, List.of("FundCurrency"), null);
        assertTrue(ContextBuilder.mentions(isin, words));
        assertFalse(ContextBuilder.mentions(shares, words), "'are' is no part of Shares");
        assertFalse(ContextBuilder.mentions(currency, ContextBuilder.questionWords("Which ISINs?")));
        assertTrue(ContextBuilder.mentions(currency, ContextBuilder.questionWords("the fund currency")));
    }

    @Test
    void theQueryPromptAsksForNamesFromTheOutlineAndForCounts() {
        AiContext context = new ContextBuilder(DataLevel.SCHEMA, ContextBudget.DEFAULT).forQuery(XML, null, "count n",
                false);
        assertTrue(context.systemPrompt().contains("names that occur in the document outline"));
        assertTrue(context.systemPrompt().contains("most frequent first"));
    }

    private static final String LOCATED = "<root xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" "
            + "xsi:noNamespaceSchemaLocation=\"file:///C:/Users/jane doe/s.xsd\"><n>1</n><onlyInDocument/></root>";

    @Test
    void theSchemaLevelSendsTheSchemaAndNothingOfTheDocument() {
        ContextBuilder builder = new ContextBuilder(DataLevel.SCHEMA, ContextBudget.DEFAULT);
        for (AiContext context : List.of(builder.forQuery(LOCATED, schema, "count n", false),
                builder.forQuery(LOCATED, null, "count n", false),
                builder.forStylesheet(LOCATED, LOCATED, schema, "", "3.0"),
                builder.forStylesheet(LOCATED, LOCATED, null, "", "3.0"))) {
            String sent = context.preview();
            for (String leak : new String[] {"onlyInDocument", "×", " bytes", "jane", "s.xsd", "<document-data>\n"}) {
                assertFalse(context.userText().contains(leak), leak + " in " + sent);
            }
        }
        assertTrue(builder.forQuery(LOCATED, schema, "count n", false).userText().contains("/root/n @code"),
                "the paths come from the schema");
    }

    @Test
    void aSchemaLocationIsSentAsFileNameOnly() {
        String pairs = "<r xmlns=\"urn:a\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" "
                + "xsi:schemaLocation=\"urn:a file:///home/jane/schemas/a.xsd urn:b C:\\Users\\jane\\b.xsd\"><n>x</n></r>";
        for (DataLevel level : new DataLevel[] {DataLevel.STRUCTURE, DataLevel.EXCERPTS}) {
            ContextBuilder builder = new ContextBuilder(level, ContextBudget.DEFAULT);
            for (String xml : List.of(pairs, LOCATED)) {
                for (AiContext context : List.of(builder.forQuery(xml, null, "q", false),
                        builder.forStylesheet(xml, xml, null, "", "3.0"),
                        builder.forProblem(xml, null, new ValidationProblemFacts("XSD", "error", 1, 1, "m", null, null),
                                true))) {
                    assertFalse(context.userText().contains("jane"), level + ": " + context.userText());
                    assertTrue(context.userText().contains(".xsd"), level + ": " + context.userText());
                }
            }
            assertTrue(builder.forQuery(pairs, null, "q", false).userText().contains("urn:a a.xsd urn:b b.xsd"));
        }
    }

    @Test
    void aSchemaFileIsNamedWithoutItsFolders(@TempDir Path jane) throws Exception {
        Files.writeString(jane.resolve("types.xsd"), "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">"
                + "<xs:element name=\"root\" type=\"xs:string\"/></xs:schema>");
        Path main = Files.writeString(jane.resolve("main.xsd"), "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">"
                + "<xs:include schemaLocation=\"types.xsd\"/></xs:schema>");
        for (DataLevel level : DataLevel.values()) {
            ContextBuilder builder = new ContextBuilder(level, ContextBudget.DEFAULT);
            for (AiContext context : List.of(builder.forQuery("<root/>", main, "q", false),
                    builder.forProblem("<root/>", main, new ValidationProblemFacts("XSD", "error", 1, 1, "m", null, null),
                            true))) {
                assertFalse(context.preview().contains(jane.toString()), context.preview());
            }
        }
    }

    @Test
    void schemaLocationsBecomeFileNames() {
        assertEquals("urn:a a.xsd", SchemaLocations.fileNames("urn:a https://host/x/a.xsd?user=jane"));
        assertEquals("a.xsd", SchemaLocations.fileNames("../jane doe/a.xsd"));
        assertEquals("a.xsd", SchemaLocations.fileNames("C:\\Users\\jane doe\\a.xsd"));
        assertEquals("a.xsd", SchemaLocations.fileNames("urn:a file:/C:/jane doe/a.xsd"));
        assertEquals("<r x:schemaLocation='urn:a\n a.xsd'/>",
                SchemaLocations.inText("<r x:schemaLocation='urn:a\n /home/jane/a.xsd'/>"));
        String xsd = "<xs:import schemaLocation=\"../types/a.xsd\"/>";
        assertEquals(xsd, SchemaLocations.inText(xsd), "a relative import is needed for a fix");
    }

    @Test
    void theExcerptOfADocumentOnOneLineIsAWindowAroundTheColumn() {
        StringBuilder xml = new StringBuilder("<root>");
        for (int i = 0; i < 20_000; i++) {
            xml.append("<n>v").append(i).append("</n>");
        }
        xml.append("</root>");
        int column = xml.indexOf("<n>v10000</n>") + "<n>v10000</n>".length() + 1;
        AiContext context = new ContextBuilder(DataLevel.EXCERPTS, ContextBudget.DEFAULT).forProblem(xml.toString(), null,
                new ValidationProblemFacts("XSD", "error", 1, column, "m", null, null), true);
        assertFalse(context.dropped().contains("excerpt"), context.dropped().toString());
        assertTrue(context.userText().contains("<n>v10000</n>"), "the place itself is in it");
        assertFalse(context.userText().contains("<n>v0</n>"), "not the start");
        assertFalse(context.userText().contains("<n>v19999</n>"), "not the end");
        String excerpt = context.userText().substring(context.userText().lastIndexOf("<document-data>"));
        assertTrue(excerpt.length() < 7_000, "bounded: " + excerpt.length());
    }

    @Test
    void anExcerptOfShortLinesKeepsWholeLines() {
        StringBuilder xml = new StringBuilder("<root>\n");
        for (int i = 2; i <= 100; i++) {
            xml.append("<n>line").append(i).append("</n>\n");
        }
        xml.append("</root>");
        String text = new ContextBuilder(DataLevel.EXCERPTS, ContextBudget.DEFAULT).forProblem(xml.toString(), null,
                new ValidationProblemFacts("XSD", "error", 50, 5, "m", null, null), true).userText();
        assertTrue(text.contains("38: <n>line38</n>") && text.contains("62: <n>line62</n>"), text);
        assertFalse(text.contains("<n>line37</n>") || text.contains("<n>line63</n>"), text);
    }
}
