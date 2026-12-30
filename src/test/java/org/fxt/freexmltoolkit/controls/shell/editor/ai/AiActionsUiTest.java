package org.fxt.freexmltoolkit.controls.shell.editor.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.controls.shell.editor.OpenDocument;
import org.fxt.freexmltoolkit.controls.shell.editor.ValidationProblem;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.PropertiesServiceImpl;
import org.fxt.freexmltoolkit.service.ai.AiSettings;
import org.fxt.freexmltoolkit.service.ai.provider.FakeChatServer;
import org.fxt.freexmltoolkit.service.ai.provider.ProviderConfig;
import org.fxt.freexmltoolkit.service.ai.provider.ProviderKind;
import org.fxt.freexmltoolkit.service.ai.provider.ProviderPreset;
import org.fxt.freexmltoolkit.service.ai.provider.ProviderStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * End to end with a local fake provider (OpenAI-compatible, loopback): a validation problem is fixed by the AI, the
 * fix is verified with the document's schema, shown in the bottom dock and applied as one edit; a proposal for a
 * document that changed is refused.
 */
@ExtendWith(ApplicationExtension.class)
class AiActionsUiTest {

    private static final String XSD = """
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
              <xs:element name="root"><xs:complexType><xs:sequence>
                <xs:element name="n" type="xs:int" maxOccurs="unbounded"/>
              </xs:sequence></xs:complexType></xs:element>
            </xs:schema>""";

    private static final String XML = "<root xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" "
            + "xsi:noNamespaceSchemaLocation=\"s.xsd\">\n  <n>1</n>\n  <n>x</n>\n</root>";

    private static final String FIX = "```json\\n{\\\"xpath\\\": \\\"/root/n[2]\\\", \\\"mode\\\": \\\"SET_VALUE\\\", "
            + "\\\"replacement\\\": \\\"2\\\"}\\n```\\nThe value must be an integer.";

    @TempDir
    Path temp;

    private EditorHost host;
    private Stage stage;
    private FakeChatServer server;
    private final PropertiesService properties = PropertiesServiceImpl.getInstance();
    private final List<String> keys = new java.util.ArrayList<>();

    @Start
    void start(Stage stage) {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        this.stage = stage;
        host = new EditorHost();
        stage.setScene(new Scene(host, 1100, 750));
        stage.show();
    }

    private void configure() throws Exception {
        server = new FakeChatServer();
        ProviderConfig fake = new ProviderConfig("fake-ui", "Fake", ProviderKind.OPENAI_COMPATIBLE, ProviderPreset.CUSTOM,
                server.url("/v1"), "fake-model", null, null, null, 0, 30);
        set(AiSettings.KEY_ENABLED, "true");
        set(AiSettings.KEY_PREVIEW_ALWAYS, "false");
        set(AiConsent.seenKey(fake.id()), "true");
        keys.add(ProviderStore.KEY_PROVIDERS);
        keys.add(ProviderStore.KEY_DEFAULT);
        ProviderStore.settings().save(List.of(fake));
        AiState.refresh();
        WaitForAsyncUtils.waitForFxEvents();
    }

    private void set(String key, String value) {
        keys.add(key);
        properties.set(key, value);
    }

    @AfterEach
    void cleanUp() {
        if (server != null) {
            server.close();
        }
        Properties all = properties.loadProperties();
        keys.forEach(all::remove);
        properties.saveProperties(all);
        AiState.refresh();
    }

    private Path openDocument() throws Exception {
        Files.writeString(temp.resolve("s.xsd"), XSD);
        Path xml = Files.writeString(temp.resolve("doc.xml"), XML);
        WaitForAsyncUtils.waitForAsyncFx(10_000, () -> host.openFile(xml));
        waitFor(() -> host.getActiveText().map(t -> t.contains("<n>x</n>")).orElse(false));
        return xml;
    }

    private static ValidationProblem problem() {
        return new ValidationProblem("XSD", "error", 3, "cvc-datatype-valid.1.2.1: 'x' is not a valid value for 'integer'.");
    }

    @Test
    void aVerifiedFixIsShownAndAppliedAsOneEdit() throws Exception {
        configure();
        assertTrue(AiState.available());
        openDocument();
        server.reply(FakeChatServer.Reply.json("{\"choices\":[{\"message\":{\"content\":\"" + FIX + "\"},"
                + "\"finish_reason\":\"stop\"}]}"));
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> AiActions.fixProblem(host, problem()));
        Button apply = waitForVisible("#ai-proposal-apply");
        assertTrue(lookupText("#ai-proposal-status").contains("Verified"), lookupText("#ai-proposal-status"));
        assertTrue(server.last().body().contains("cvc-datatype-valid"), "the problem was sent");
        assertTrue(server.last().body().contains("Write explanations in English"), "the language of the interface");
        WaitForAsyncUtils.waitForAsyncFx(5000, apply::fire);
        waitFor(() -> host.getActiveText().map(t -> t.contains("<n>2</n>")).orElse(false));
        assertEquals(XML.replace("<n>x</n>", "<n>2</n>"), host.getActiveText().orElseThrow());
    }

    @Test
    void aProposalForAChangedDocumentIsNotApplied() throws Exception {
        configure();
        openDocument();
        server.reply(FakeChatServer.Reply.json("{\"choices\":[{\"message\":{\"content\":\"" + FIX + "\"},"
                + "\"finish_reason\":\"stop\"}]}"));
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> AiActions.fixProblem(host, problem()));
        Button apply = waitForVisible("#ai-proposal-apply");
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> host.replaceActiveTextRegion(0, 0, "<!-- edited -->"));
        WaitForAsyncUtils.waitForAsyncFx(5000, apply::fire);
        WaitForAsyncUtils.waitForFxEvents();
        assertTrue(host.getActiveText().orElseThrow().contains("<n>x</n>"), "not applied");
        assertTrue(lookupText("#ai-proposal-status").contains("changed"), lookupText("#ai-proposal-status"));
    }

    private static FakeChatServer.Reply answer(String content) {
        return FakeChatServer.Reply.json("{\"choices\":[{\"message\":{\"content\":\"" + content + "\"},"
                + "\"finish_reason\":\"stop\"}]}");
    }

    @Test
    void askingWithAFilledConsoleRefinesTheCurrentQuery() throws Exception {
        configure();
        openDocument();
        server.reply(answer("```xpath\\n//n[1]\\n```\\nThe first n."));
        AtomicReference<String> console = new AtomicReference<>("//n");
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> AiActions.askQuery(host, "only the first one", false, "//n",
                console::get, console::set));
        Button insert = waitForVisible("#ai-proposal-apply");
        String body = server.last().body();
        assertTrue(body.contains("The current expression"), body);
        assertTrue(body.contains("only the first one"), body);
        WaitForAsyncUtils.waitForAsyncFx(5000, insert::fire);
        assertEquals("//n[1]", console.get());
    }

    @Test
    void aFollowUpContinuesTheConversationWithTheUsersEdits() throws Exception {
        configure();
        openDocument();
        server.reply(answer("```xpath\\n//n[1]\\n```\\nThe first n."));
        AtomicReference<String> console = new AtomicReference<>("");
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> AiActions.askQuery(host, "all n", false, null, console::get,
                console::set));
        Button insert = waitForVisible("#ai-proposal-apply");
        assertFalse(server.last().body().contains("The current expression"), "an empty console starts over");
        WaitForAsyncUtils.waitForAsyncFx(5000, insert::fire);
        assertEquals("//n[1]", console.get());
        console.set("//n[last()]");                       // the user edits the inserted query
        server.reply(answer("```xpath\\n//n[last()]/text()\\n```\\nIts text."));
        TextField field = (TextField) stage.getScene().lookup("#ai-proposal-followup");
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> {
            assertTrue(field.isVisible(), "the follow-up field is offered after an answer");
            field.setText("only the text");
            ((Button) stage.getScene().lookup("#ai-proposal-followup-send")).fire();
        });
        waitFor(() -> server.requests().size() == 2 && lookupText("#ai-proposal-status").startsWith("Answer 2"));
        String body = server.last().body();
        assertTrue(body.contains("all n"), "the first question is replayed: " + body);
        assertTrue(body.contains("The first n."), "the first answer is replayed: " + body);
        assertTrue(body.contains("only the text"), body);
        assertTrue(body.contains("//n[last()]") && body.contains("edited your last result"),
                "the user's edit goes along: " + body);
        WaitForAsyncUtils.waitForAsyncFx(5000, ((Button) stage.getScene().lookup("#ai-proposal-apply"))::fire);
        assertEquals("//n[last()]/text()", console.get());
    }

    @Test
    void aFixFollowUpIsRefusedOnceTheDocumentChanged() throws Exception {
        configure();
        openDocument();
        server.reply(answer(FIX));
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> AiActions.fixProblem(host, problem()));
        waitForVisible("#ai-proposal-apply");
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> host.replaceActiveTextRegion(0, 0, "<!-- edited -->"));
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> {
            ((TextField) stage.getScene().lookup("#ai-proposal-followup")).setText("use 3 instead");
            ((Button) stage.getScene().lookup("#ai-proposal-followup-send")).fire();
        });
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals(1, server.requests().size(), "nothing sent");
        assertTrue(lookupText("#ai-proposal-status").contains("changed"), lookupText("#ai-proposal-status"));
    }

    @Test
    void aRefinedStylesheetIsAppliedToItsTabAsOneEdit() throws Exception {
        configure();
        Path xml = openDocument();
        String before = "<xsl:stylesheet version=\"3.0\" xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\">\n"
                + "  <xsl:template match=\"/\"><out/></xsl:template>\n</xsl:stylesheet>";
        Path xsl = Files.writeString(temp.resolve("t.xsl"), before);
        WaitForAsyncUtils.waitForAsyncFx(10_000, () -> host.openFile(xsl));
        waitFor(() -> host.getActiveText().map(t -> t.contains("<out/>")).orElse(false));
        OpenDocument tab = WaitForAsyncUtils.waitForAsyncFx(5000, () -> host.getActiveDocument().orElseThrow());
        String after = "<xsl:stylesheet version=\\\"3.0\\\" xmlns:xsl=\\\"http://www.w3.org/1999/XSL/Transform\\\">"
                + "<xsl:template match=\\\"/\\\"><out><xsl:value-of select=\\\"count(//n)\\\"/></out></xsl:template>"
                + "</xsl:stylesheet>";
        server.reply(answer("```xml\\n" + after + "\\n```\\nCounts n."));
        AiActions.StylesheetRequest request = new AiActions.StylesheetRequest(XML, "doc.xml", xml.toFile(), null, null,
                null, "output the count of n", "3.0", before, "t.xsl", tab);
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> AiActions.generateStylesheet(host, request));
        Button apply = waitForVisible("#ai-proposal-apply");
        assertTrue(apply.getText().contains("t.xsl"), apply.getText());
        assertTrue(server.last().body().contains("The current stylesheet"), server.last().body());
        WaitForAsyncUtils.waitForAsyncFx(5000, apply::fire);
        waitFor(() -> host.getDocumentText(tab).map(t -> t.contains("count(//n)")).orElse(false));
        assertEquals(1, host.getOpenDocuments().stream().filter(d -> d.getDisplayName().endsWith(".xsl")).count(),
                "no new document when refining a tab");
    }

    private static final String GROUP_XML = XML.replace("<n>1</n>", "<n>1,0</n>").replace("<n>x</n>", "<n>2,0</n>");

    private List<ValidationProblem> openGroup() throws Exception {
        Files.writeString(temp.resolve("s.xsd"), XSD);
        Path xml = Files.writeString(temp.resolve("group.xml"), GROUP_XML);
        WaitForAsyncUtils.waitForAsyncFx(10_000, () -> host.openFile(xml));
        waitFor(() -> host.getActiveText().map(t -> t.contains("2,0")).orElse(false));
        return List.of(groupProblem(2, "1,0"), groupProblem(3, "2,0"));
    }

    private static ValidationProblem groupProblem(int line, String value) {
        return new ValidationProblem("XSD", "error", line, "cvc-datatype-valid.1.2.1: '" + value
                + "' is not a valid value for 'integer'.").withColumn(13);
    }

    @Test
    void aGroupIsFixedWithOneChangeAndEveryPlaceIsListed() throws Exception {
        configure();
        List<ValidationProblem> group = openGroup();
        server.reply(answer("```json\\n{\\\"xpath\\\": \\\"//n\\\", \\\"mode\\\": \\\"COMPUTE_VALUE\\\", "
                + "\\\"replacement\\\": \\\"substring-before(., ',')\\\"}\\n```\\nWhole numbers."));
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> AiActions.groupItems(host, group).getLast().fire());
        Button apply = waitForVisible("#ai-proposal-apply");
        assertTrue(lookupText("#ai-proposal-status").contains("Verified"), lookupText("#ai-proposal-status"));
        var table = (javafx.scene.control.TableView<?>) stage.getScene().lookup("#ai-changes");
        assertEquals(2, table.getItems().size());
        var checks = stage.getScene().lookup("#ai-proposal-checks");
        assertEquals(0, checks.getParent().getChildrenUnmodifiable().indexOf(checks), "the checks come before the list");
        assertTrue(table.getItems().getLast().toString().contains("before=2,0, after=2"), table.getItems().toString());
        WaitForAsyncUtils.waitForAsyncFx(5000, apply::fire);
        waitFor(() -> host.getActiveText().map(t -> t.contains("<n>2</n>")).orElse(false));
        assertEquals(GROUP_XML.replace("1,0", "1").replace("2,0", "2"), host.getActiveText().orElseThrow());
        WaitForAsyncUtils.waitForAsyncFx(5000, host::undoActive);
        waitFor(() -> host.getActiveText().map(GROUP_XML::equals).orElse(false)); // one undo step for both places
    }

    @Test
    void aGroupFixIsOfferedOnlyForOneKindOfValidationProblems() throws Exception {
        configure();
        List<ValidationProblem> group = openGroup();
        assertEquals(2, AiActions.groupItems(host, group).size());
        assertTrue(AiActions.groupItems(host, group.subList(0, 1)).isEmpty(), "one problem is no group");
        assertTrue(AiActions.groupItems(host, List.of(group.getFirst(), new ValidationProblem("XSD", "error", 3,
                "cvc-complex-type.2.4.a: other"))).isEmpty(), "two kinds");
        assertTrue(AiActions.groupItems(host, List.of(new ValidationProblem("Plugin", "error", 2, "m"),
                new ValidationProblem("Plugin", "error", 3, "m"))).isEmpty(), "the validation cannot confirm it");
        var tooMany = AiActions.groupItems(host, java.util.Collections.nCopies(AiActions.MAX_GROUP + 1,
                group.getFirst()));
        assertTrue(tooMany.getLast().isDisable());
        assertTrue(tooMany.getLast().getText().contains("5000"), tooMany.getLast().getText());
        set(AiSettings.KEY_ENABLED, "false");
        AiState.refresh();
        WaitForAsyncUtils.waitForFxEvents();
        assertTrue(AiActions.groupItems(host, group).isEmpty());
    }

    @Test
    void withoutAiTheProblemMenuHasNoAiItems() throws Exception {
        AiState.refresh();
        WaitForAsyncUtils.waitForFxEvents();
        assertFalse(AiState.available());
        assertTrue(AiActions.problemItems(host, problem()).isEmpty());
    }

    @Test
    void aSchematronInAnotherFolderChecksTheFix(@TempDir Path rules) throws Exception {
        configure();
        openDocument();
        Path schematron = Files.writeString(rules.resolve("rules.sch"), """
                <sch:schema xmlns:sch="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt2">
                  <sch:pattern><sch:rule context="n"><sch:assert test=". castable as xs:integer">n must be a number</sch:assert>
                  </sch:rule></sch:pattern><sch:ns prefix="xs" uri="http://www.w3.org/2001/XMLSchema"/></sch:schema>"""
                .replaceAll("(?s)(<sch:pattern>.*</sch:pattern>)(<sch:ns[^>]*/>)", "$2$1"));
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> host.setActiveSchematron(schematron.toFile()));
        ValidationProblem rule = new ValidationProblem("Schematron", "error", 3, "n must be a number",
                ". castable as xs:integer", "/root/n[2]");
        // a change that leaves the rule broken, four times, then the right one
        for (int i = 0; i < 4; i++) {
            server.reply(answer(FIX.replace("\\\"2\\\"}", "\\\"y\\\"}")));
        }
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> AiActions.fixProblem(host, rule));
        waitForVisible("#ai-proposal-apply-unverified");
        assertTrue(lookupText("#ai-proposal-status").startsWith("Not verified after"), lookupText("#ai-proposal-status"));
        assertTrue(server.last().body().contains("rule context: n"), "the rule was sent: " + server.last().body());
        server.reply(answer(FIX));
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> AiActions.fixProblem(host, rule));
        waitForVisible("#ai-proposal-apply");
        assertTrue(lookupText("#ai-proposal-status").startsWith("Verified"), lookupText("#ai-proposal-status"));
    }

    @Test
    void aFixTheApplicationCannotCheckSaysSoAndIsNotRepaired() throws Exception {
        configure();
        openDocument();
        server.reply(answer(FIX));
        ValidationProblem live = new ValidationProblem("XSLT", "error", 3, "a message only the live check reports");
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> AiActions.fixProblem(host, live));
        waitForVisible("#ai-proposal-apply-unverified");
        assertTrue(lookupText("#ai-proposal-status").startsWith("Not checked"), lookupText("#ai-proposal-status"));
        assertEquals(1, server.requests().size(), "no repair round");
    }

    /** Opens a file and waits for the error its check while typing reports. */
    private ValidationProblem liveProblem(String name, String text, String source) throws Exception {
        Path file = Files.writeString(temp.resolve(name), text);
        WaitForAsyncUtils.waitForAsyncFx(10_000, () -> host.openFile(file));
        waitFor(() -> host.getActiveDocument().map(d -> file.equals(d.getPath())).orElse(false)
                && host.getActiveProblems().stream().anyMatch(p -> source.equals(p.source())));
        return WaitForAsyncUtils.waitForAsyncFx(5000, () -> host.getActiveProblems().stream()
                .filter(p -> source.equals(p.source())).findFirst().orElseThrow());
    }

    private static final String BROKEN_XSLT = "<xsl:stylesheet version=\"3.0\" xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\">\n"
            + "  <xsl:variable name=\"total\" select=\"1\"/>\n"
            + "  <xsl:template match=\"/\"><xsl:value-of select=\"$totl\"/></xsl:template>\n</xsl:stylesheet>";

    private static String codeFix(String xpath, String mode, String value) {
        return "```json\\n{\\\"xpath\\\": \\\"" + xpath + "\\\", \\\"mode\\\": \\\"" + mode
                + "\\\", \\\"replacement\\\": \\\"" + value + "\\\"}\\n```";
    }

    @Test
    void anErrorInAStylesheetIsFixedAndVerifiedByItsOwnCheck() throws Exception {
        configure();
        ValidationProblem error = liveProblem("t.xsl", BROKEN_XSLT, "XSLT");
        server.reply(answer(codeFix("//xsl:value-of/@select", "SET_VALUE", "$total")));
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> AiActions.fixProblem(host, error));
        Button apply = waitForVisible("#ai-proposal-apply");
        assertTrue(lookupText("#ai-proposal-status").startsWith("Verified"), lookupText("#ai-proposal-status"));
        assertTrue(server.last().body().contains("variable name="), "the declared names go along");
        WaitForAsyncUtils.waitForAsyncFx(5000, apply::fire);
        waitFor(() -> host.getActiveText().map(t -> t.equals(BROKEN_XSLT.replace("$totl", "$total"))).orElse(false));
        // the check while typing agrees
        waitFor(() -> host.getActiveProblems().stream().noneMatch(p -> "XSLT".equals(p.source())));
    }

    @Test
    void deletingTheInstructionIsNotVerified() throws Exception {
        configure();
        ValidationProblem error = liveProblem("t.xsl", BROKEN_XSLT, "XSLT");
        for (int i = 0; i < 4; i++) {
            server.reply(answer(codeFix("//xsl:value-of", "DELETE", "")));
        }
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> AiActions.fixProblem(host, error));
        waitForVisible("#ai-proposal-apply-unverified");
        assertTrue(lookupText("#ai-proposal-status").startsWith("Not verified after"), lookupText("#ai-proposal-status"));
    }

    @Test
    void anErrorInASchematronIsFixedAndVerifiedByItsOwnCheck() throws Exception {
        configure();
        ValidationProblem error = liveProblem("r.sch", """
                <sch:schema xmlns:sch="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt2">
                  <sch:pattern><sch:rule context="fund">
                    <sch:assert test="count(share[) = 1">one share</sch:assert>
                  </sch:rule></sch:pattern>
                </sch:schema>""", "Schematron");
        server.reply(answer(codeFix("//sch:assert/@test", "SET_VALUE", "count(share) = 1")));
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> AiActions.fixProblem(host, error));
        waitForVisible("#ai-proposal-apply");
        assertTrue(lookupText("#ai-proposal-status").startsWith("Verified"), lookupText("#ai-proposal-status"));
    }

    @Test
    void codeIsNotSentBelowTheLevelExcerpts() throws Exception {
        configure();
        set(AiSettings.KEY_DATA_LEVEL, "STRUCTURE");
        ValidationProblem error = liveProblem("t.xsl", BROKEN_XSLT, "XSLT");
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> AiActions.fixProblem(host, error));
        waitFor(() -> lookupText("#ai-proposal-status").contains("Excerpts") || !server.requests().isEmpty());
        assertTrue(server.requests().isEmpty(), "nothing may be sent");
    }

    @Test
    void theSchemaLevelWithoutASchemaSendsNothingAndSaysWhy() throws Exception {
        configure();
        set(AiSettings.KEY_DATA_LEVEL, "SCHEMA");
        Path xml = Files.writeString(temp.resolve("plain.xml"), "<plain><n>x</n></plain>");
        WaitForAsyncUtils.waitForAsyncFx(10_000, () -> host.openFile(xml));
        waitFor(() -> host.getActiveText().map(t -> t.contains("<plain>")).orElse(false));
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> AiActions.askQuery(host, "all n", false, text -> { }));
        waitFor(() -> lookupText("#ai-proposal-status").contains("Schema only") || !server.requests().isEmpty());
        assertTrue(server.requests().isEmpty(), "nothing may be sent");
        assertTrue(lookupText("#ai-proposal-status").contains("Settings → AI"), lookupText("#ai-proposal-status"));

        WaitForAsyncUtils.waitForAsyncFx(5000, () -> AiActions.generateStylesheet(host, new AiActions.StylesheetRequest(
                "<plain/>", "plain.xml", xml.toFile(), "<out/>", null, null, "", "3.0")));
        waitFor(() -> lookupText("#ai-proposal-status").contains("stylesheet") || !server.requests().isEmpty());
        assertTrue(server.requests().isEmpty(), "nothing may be sent");
    }

    @Test
    void theSchemaLevelUsesTheSchemaTheSourceDeclares() throws Exception {
        configure();
        set(AiSettings.KEY_DATA_LEVEL, "SCHEMA");
        Path xml = openDocument();
        server.reply(answer("```xml\n<xsl:stylesheet version=\\\"3.0\\\" xmlns:xsl=\\\"http://www.w3.org/1999/XSL/Transform\\\">"
                + "<xsl:template match=\\\"/\\\"><root><n>1</n></root></xsl:template></xsl:stylesheet>\n```"));
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> AiActions.generateStylesheet(host, new AiActions.StylesheetRequest(
                XML, "doc.xml", xml.toFile(), "<root><n>1</n></root>", null, temp.resolve("s.xsd").toFile(), "", "3.0")));
        waitFor(() -> lookupText("#ai-proposal-status").startsWith("Verified"));
        String body = server.last().body();
        assertTrue(body.contains("SOURCE SCHEMA"), body);
        assertFalse(body.contains(" bytes"), body);
    }

    @Test
    void anAnswerCutAtTheLimitNamesTheLimitAndTheSetting() throws Exception {
        configure();
        openDocument();
        FakeChatServer.Reply cut = FakeChatServer.Reply.json("{\"choices\":[{\"message\":{\"content\":"
                + "\"```json\\n{\\\"xpath\\\": \\\"/ro\"},\"finish_reason\":\"length\"}]}");
        for (int i = 0; i < 4; i++) {
            server.reply(cut);
        }
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> AiActions.fixProblem(host, problem()));
        waitFor(() -> lookupText("#ai-proposal-status").contains("Answer length (tokens)")
                || lookupText("#ai-proposal-status").startsWith("Not verified"));
        String status = lookupText("#ai-proposal-status");
        assertTrue(status.contains("8192") && status.contains("Answer length (tokens)"), status);
        assertEquals(1, server.requests().size(), "no repair round");

        WaitForAsyncUtils.waitForAsyncFx(5000, () -> AiActions.explainProblem(host, problem()));
        waitFor(() -> server.requests().size() == 2 && !lookupText("#ai-proposal-status").startsWith("Asking"));
        assertTrue(lookupText("#ai-proposal-status").contains("Answer length (tokens)"),
                "a cut explanation says so too: " + lookupText("#ai-proposal-status"));
    }

    @Test
    void onlyXmlDocumentsOfferAFix() throws Exception {
        configure();
        for (String name : new String[] {"a.json", "a.yaml", "a.csv", "a.html", "a.md", "a.xq", "a.xml", "a.xsl", "a.sch",
            "a.xsd", "a.xpl"}) {
            Path file = Files.writeString(temp.resolve(name), name.matches(".*\\.(json|yaml|csv|md|xq)") ? "1" : "<a/>");
            WaitForAsyncUtils.waitForAsyncFx(10_000, () -> host.openFile(file));
            waitFor(() -> host.getActiveDocument().map(d -> file.equals(d.getPath())).orElse(false));
            List<String> ids = WaitForAsyncUtils.waitForAsyncFx(5000, () -> AiActions.problemItems(host, problem()).stream()
                    .map(javafx.scene.control.MenuItem::getId).filter(java.util.Objects::nonNull).toList());
            boolean xmlFamily = !name.matches(".*\\.(json|yaml|csv|html|md|xq)");
            assertEquals(xmlFamily ? List.of("problems-ctx-ai-explain", "problems-ctx-ai-fix")
                    : List.of("problems-ctx-ai-explain"), ids, name);
        }
    }

    // ---------------------------------------------------------------- helpers

    private Button waitForVisible(String id) throws Exception {
        waitFor(() -> stage.getScene().lookup(id) instanceof Button b && b.isVisible());
        return (Button) stage.getScene().lookup(id);
    }

    private String lookupText(String id) {
        Node node = stage.getScene().lookup(id);
        return node instanceof Label label ? String.valueOf(label.getText()) : "";
    }

    private static void waitFor(java.util.concurrent.Callable<Boolean> condition) throws Exception {
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> {
            java.util.concurrent.atomic.AtomicBoolean ok = new java.util.concurrent.atomic.AtomicBoolean();
            WaitForAsyncUtils.waitForAsyncFx(5000, () -> {
                ok.set(Boolean.TRUE.equals(condition.call()));
                return null;
            });
            return ok.get();
        });
    }

    private static final String TARGET = "<sch:schema xmlns:sch=\"http://purl.oclc.org/dsdl/schematron\" queryBinding=\"xslt2\">\n"
            + "  <sch:pattern><sch:rule context=\"root\"><sch:assert test=\"n\">n</sch:assert></sch:rule></sch:pattern>\n</sch:schema>";
    private static final String RULE = "<!-- wrong-example: /root/n[1] := -1 --><schema xmlns=\"http://purl.oclc.org/dsdl/schematron\" "
            + "queryBinding=\"xslt2\"><pattern><rule context=\"n[. castable as xs:integer]\"><assert test=\"xs:integer(.) &gt; 0\">"
            + "<value-of select=\".\"/> is not positive</assert></rule></pattern></schema>";

    private OpenDocument openTarget() throws Exception {
        Path file = Files.writeString(temp.resolve("rules.sch"), TARGET);
        WaitForAsyncUtils.waitForAsyncFx(10_000, () -> host.openFile(file));
        waitFor(() -> host.getActiveDocument().flatMap(host::getDocumentText).map(TARGET::equals).orElse(false));
        return host.getActiveDocument().orElseThrow();
    }

    private void askForRule(OpenDocument target) {
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> AiActions.schematronRule(host, new AiActions.SchematronRuleRequest(
                "every n is positive", XML, temp.resolve("doc.xml"), null, null, target)));
    }

    @Test
    void aVerifiedRuleIsAddedToTheOpenSchematronOnceAsOneEdit() throws Exception {
        configure();
        OpenDocument target = openTarget();
        server.reply(answer("```xml\n" + RULE.replace("\"", "\\\"") + "\n```"));
        askForRule(target);
        Button apply = waitForVisible("#ai-proposal-apply");
        assertTrue(lookupText("#ai-proposal-status").startsWith("Verified"), lookupText("#ai-proposal-status"));
        assertTrue(apply.getText().contains("rules.sch"), apply.getText());
        assertFalse(server.last().body().contains("test=\\\"n\\\""), "the other rules are not sent");
        WaitForAsyncUtils.waitForAsyncFx(5000, apply::fire);
        waitFor(() -> host.getDocumentText(target).map(t -> t.contains("is not positive")).orElse(false));
        String added = host.getDocumentText(target).orElseThrow();
        assertFalse(added.contains("wrong-example"), added);
        WaitForAsyncUtils.waitForAsyncFx(5000, apply::fire);
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals(added, host.getDocumentText(target).orElseThrow(), "not added twice");
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> host.undoActive());
        waitFor(() -> host.getDocumentText(target).map(TARGET::equals).orElse(false));
    }

    @Test
    void aRuleIsNotAskedForAtTheSchemaLevelWithoutASchema() throws Exception {
        configure();
        set(AiSettings.KEY_DATA_LEVEL, "SCHEMA");
        askForRule(null);
        waitFor(() -> lookupText("#ai-proposal-status").contains("Nothing was sent") || !server.requests().isEmpty());
        assertTrue(server.requests().isEmpty(), "nothing may be sent");
    }

    @Test
    void theDialogNeedsARuleAndACorrectDocument() throws Exception {
        OpenDocument target = openTarget();
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> {
            SchematronRuleDialog dialog = new SchematronRuleDialog(null, List.of(target));
            var pane = dialog.getDialogPane();
            var ok = pane.lookupButton(javafx.scene.control.ButtonType.OK);
            assertTrue(ok.isDisabled());
            ((javafx.scene.control.TextArea) pane.lookup("#ai-sch-rule")).setText("n > 0");
            assertTrue(ok.isDisabled(), "no active XML document: one must be chosen");
            ((javafx.scene.control.TextField) pane.lookup("#ai-sch-correct")).setText("a.xml");
            assertFalse(ok.isDisabled());
            ((javafx.scene.control.ComboBox<?>) pane.lookup("#ai-sch-target")).getSelectionModel().select(1);
            var input = dialog.getResultConverter().call(javafx.scene.control.ButtonType.OK);
            assertEquals(new SchematronRuleDialog.Input("n > 0", new java.io.File("a.xml"), null, target), input);
        });
    }
}
