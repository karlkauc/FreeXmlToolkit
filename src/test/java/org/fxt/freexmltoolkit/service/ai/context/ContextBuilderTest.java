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

    // ---------------------------------------------------------------- Schematron rules

    private static final String RULES = """
            <sch:schema xmlns:sch="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt2">
              <!-- a private remark -->
              <sch:include href="parts/shared.sch"/>
              <sch:let name="limit" value="10"/>
              <sch:let name="unused" value="99"/>
              <sch:pattern>
                <sch:rule context="root/n">
                  <sch:let name="max" value="$limit * 2"/>
                  <sch:assert test="number(.) le $max" diagnostics="why">n is <sch:value-of select="."/>, at
                    most <sch:value-of select="$max"/> is allowed</sch:assert>
                </sch:rule>
                <sch:rule context="root/first"><sch:assert test="@code">first needs a code</sch:assert></sch:rule>
                <sch:rule context="root/second"><sch:assert test="@code">second needs a code</sch:assert></sch:rule>
              </sch:pattern>
              <sch:diagnostics><sch:diagnostic id="why">The limit comes from the contract.</sch:diagnostic></sch:diagnostics>
            </sch:schema>""";

    private static AiContext ruleContext(Path rules, String message, String test, DataLevel level) {
        return new ContextBuilder(level, ContextBudget.DEFAULT).forProblem(XML, schema, rules,
                new ValidationProblemFacts("Schematron", "error", 3, 0, message, test, "/root/n[2]"), true);
    }

    @Test
    void theSchematronRuleIsSentAsWrittenWithoutDocumentValues(@TempDir Path folder) throws Exception {
        Path rules = Files.writeString(folder.resolve("r.sch"), RULES);
        for (DataLevel level : DataLevel.values()) {
            String text = ruleContext(rules, "n is " + MARKER + ", at most 20 is allowed", "number(.) le $max", level)
                    .userText();
            assertTrue(text.contains("rule context: root/n\n"), text);
            assertTrue(text.contains("variable $max = $limit * 2") && text.contains("variable $limit = 10"), text);
            assertTrue(text.contains("must be true: number(.) le $max"), text);
            assertTrue(text.contains("message: n is {.}, at most {$max} is allowed"), text);
            assertTrue(text.contains("note: The limit comes from the contract."), text);
            assertFalse(text.contains("unused") || text.contains("private remark"), text);
            assertEquals(level.allows(DataLevel.EXCERPTS), text.contains(MARKER), level + ": " + text);
        }
    }

    @Test
    void theMessageTellsRulesWithTheSameTestApart(@TempDir Path folder) throws Exception {
        Path rules = Files.writeString(folder.resolve("r.sch"), RULES);
        String text = ruleContext(rules, "second needs a code", "@code", DataLevel.SCHEMA).userText();
        assertTrue(text.contains("rule context: root/second"), text);
        assertFalse(text.contains("root/first"), text);
    }

    @Test
    void anIncludedRuleIsFoundOnlyBelowTheFolderOfTheRuleFile(@TempDir Path folder) throws Exception {
        String shared = "<sch:pattern xmlns:sch='http://purl.oclc.org/dsdl/schematron'><sch:rule context='root'>"
                + "<sch:assert test='n'>%s</sch:assert></sch:rule></sch:pattern>";
        Files.createDirectories(folder.resolve("rules/parts"));
        Files.writeString(folder.resolve("rules/parts/shared.sch"), shared.formatted("n is missing"));
        Files.writeString(folder.resolve("outside.sch"), shared.formatted("from outside"));
        Path inside = Files.writeString(folder.resolve("rules/r.sch"), RULES);
        assertTrue(ruleContext(inside, "n is missing", "n", DataLevel.SCHEMA).userText().contains("message: n is missing"));
        Path escaping = Files.writeString(folder.resolve("rules/e.sch"), RULES.replace("parts/shared.sch",
                "../outside.sch"));
        assertFalse(ruleContext(escaping, "from outside", "n", DataLevel.SCHEMA).userText().contains("must be true"));
    }

    @Test
    void aFindingOfAnotherSchematronIsSentAsBefore(@TempDir Path folder) throws Exception {
        Path rules = Files.writeString(folder.resolve("r.sch"), RULES);
        String without = ruleContext(null, "other", "x = 1", DataLevel.EXCERPTS).userText();
        assertEquals(without, ruleContext(rules, "other", "x = 1", DataLevel.EXCERPTS).userText());
        assertEquals(without, ruleContext(folder.resolve("missing.sch"), "other", "x = 1", DataLevel.EXCERPTS).userText());
        Path broken = Files.writeString(folder.resolve("broken.sch"), "<sch:schema");
        assertEquals(without, ruleContext(broken, "other", "x = 1", DataLevel.EXCERPTS).userText());
    }

    @Test
    void theRuleGoesBeforeTheExcerptWhenThereIsNoRoom(@TempDir Path folder) throws Exception {
        Path rules = Files.writeString(folder.resolve("r.sch"), RULES);
        ValidationProblemFacts finding = new ValidationProblemFacts("Schematron", "error", 3, 0, "n is 1, at most 20 is "
                + "allowed", "number(.) le $max", "/root/n[2]");
        String xml = XML.replace("</root>", "  <!-- " + "long ".repeat(400) + "-->\n</root>");
        int full = new ContextBuilder(DataLevel.EXCERPTS, ContextBudget.DEFAULT).forProblem(xml, schema, rules, finding,
                true).characters();
        AiContext context = new ContextBuilder(DataLevel.EXCERPTS, new ContextBudget(full - 50)).forProblem(xml, schema,
                rules, finding, true);
        assertEquals(List.of("Schematron rule"), context.dropped());
    }

    @Test
    void explanationsAreAskedForInTheLanguageOfTheUserInterface() {
        ContextBuilder german = new ContextBuilder(DataLevel.EXCERPTS, ContextBudget.DEFAULT, java.util.Locale.GERMAN);
        for (AiContext context : List.of(german.forProblem(XML, schema, problem(), false),
                german.forProblem(XML, schema, problem(), true), german.forQuery(XML, schema, "count n", false),
                german.forQuery(XML, schema, "count n", true), german.forStylesheet(XML, XML, schema, "", "3.0"))) {
            assertTrue(context.systemPrompt().contains("Write explanations in German"), context.systemPrompt());
            assertTrue(context.systemPrompt().contains("Keep code, element names, JSON keys"), context.systemPrompt());
        }
        assertTrue(new ContextBuilder(DataLevel.EXCERPTS, ContextBudget.DEFAULT, java.util.Locale.ENGLISH)
                .forQuery(XML, schema, "Wie viele n?", false).systemPrompt().contains("Write explanations in English"));
    }

    // ---------------------------------------------------------------- domain knowledge

    /** Knows two elements of the test document and one it does not have. */
    private static final DomainKnowledge KNOWN = new DomainKnowledge() {
        @Override
        public String name() {
            return "Test vocabulary 1";
        }

        @Override
        public List<Hit> find(String question, java.util.Locale language, int limit) {
            return List.of(new Hit(List.of("/root/absent"), List.of(), "not in this document"),
                    new Hit(List.of("/elsewhere/n", "/root/n"), List.of("child"), "(xs:integer) a number"));
        }

        @Override
        public java.util.Optional<String> describe(String path, java.util.Locale language) {
            return "/root/n".equals(path) ? java.util.Optional.of("/root/n: a number") : java.util.Optional.empty();
        }
    };

    private static ContextBuilder knowing(DataLevel level, int budget) {
        return new ContextBuilder(level, new ContextBudget(budget), java.util.Locale.GERMAN,
                xml -> java.util.Optional.of(KNOWN));
    }

    @Test
    void aQuestionIsSentWithTheElementsThatFitItAndThatTheDocumentHas() {
        String text = knowing(DataLevel.STRUCTURE, 48_000).forQuery(XML, schema, "Wie viele Zahlen?", false).userText();
        assertTrue(text.contains("Test vocabulary 1") && text.contains("/root/n (xs:integer) a number"), text);
        assertFalse(text.contains("/root/absent") || text.contains("/elsewhere/n"), text);
        assertFalse(text.contains(MARKER), text);
    }

    @Test
    void atSchemaTheKnowledgeDoesNotDependOnTheDocument() {
        ContextBuilder builder = knowing(DataLevel.SCHEMA, 48_000);
        String text = builder.forQuery(XML, schema, "Wie viele Zahlen?", false).userText();
        assertTrue(text.contains("/root/absent") && text.contains("/elsewhere/n (xs:integer) a number | children: child"),
                text);
        assertEquals(text, builder.forQuery("<root><other/></root>", schema, "Wie viele Zahlen?", false).userText());
    }

    @Test
    void aProblemIsSentWithWhatIsKnownAboutItsElement() {
        String text = knowing(DataLevel.STRUCTURE, 48_000).forProblem(XML, schema, problem(), true).userText();
        assertTrue(text.contains("Test vocabulary 1:\n/root/n: a number"), text);
        assertFalse(text.contains(MARKER), text);
    }

    @Test
    void theKnowledgeIsTheFirstToGoWhenThereIsNoRoom() {
        String xml = XML.replace("</root>", "  <!-- " + "long ".repeat(400) + "-->\n</root>");
        int full = knowing(DataLevel.EXCERPTS, 48_000).forProblem(xml, schema, problem(), true).characters();
        assertEquals(List.of("knowledge"), knowing(DataLevel.EXCERPTS, full - 10).forProblem(xml, schema, problem(), true)
                .dropped());
    }
}
