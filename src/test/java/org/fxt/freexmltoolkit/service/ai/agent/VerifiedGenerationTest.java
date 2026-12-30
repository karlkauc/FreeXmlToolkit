package org.fxt.freexmltoolkit.service.ai.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.fxt.freexmltoolkit.service.SandboxedQuery;
import org.fxt.freexmltoolkit.service.ai.provider.CancelToken;
import org.fxt.freexmltoolkit.service.ai.provider.ChatMessage;
import org.fxt.freexmltoolkit.service.ai.provider.ChatRequest;
import org.fxt.freexmltoolkit.service.ai.provider.ProviderException;
import org.fxt.freexmltoolkit.service.ai.provider.StopReason;
import org.fxt.freexmltoolkit.service.ai.tool.ToolContext;
import org.fxt.freexmltoolkit.service.ai.tool.ToolLimits;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VerifiedGenerationTest {

    private static final String XML = "<f:funds xmlns:f=\"urn:f\"><f:fund><f:nav>1</f:nav></f:fund><f:fund><f:nav>2</f:nav></f:fund></f:funds>";

    @TempDir
    Path temp;

    private QueryVerifier xpathVerifier() {
        return new QueryVerifier(SandboxedQuery.Language.XPATH, XML, null,
                InAppToolContext.forFiles(List.of(), List.of(temp), ToolLimits.DEFAULTS));
    }

    private static ChatRequest first() {
        return new ChatRequest("system", List.of(ChatMessage.user("count the funds")), List.of(), 0, null);
    }

    /** A request of ~40,000 characters; read whole it costs roughly 10,000 tokens. */
    private static ChatRequest large() {
        return new ChatRequest("system", List.of(ChatMessage.user("count the funds\n" + "<f:fund/>\n".repeat(4_000))),
                List.of(), 0, null);
    }

    @Test
    void aRequestTheProviderCutIsReported() throws Exception {
        // Ollama with its default context window reads only the end of a long request
        ScriptedProvider provider = new ScriptedProvider("```xpath\ncount(//*:fund)\n```")
                .usage(new org.fxt.freexmltoolkit.service.ai.provider.Usage(2_048, 20));
        VerifiedGeneration.Outcome outcome = new VerifiedGeneration().run(provider, large(), CandidateExtractor.xpath(),
                xpathVerifier(), 3, null, CancelToken.none());
        assertTrue(outcome.inputTruncated());
        assertEquals(2_048, outcome.inputTokens());
    }

    @Test
    void aRequestReadWholeOrWithoutFiguresIsNotReported() throws Exception {
        ScriptedProvider whole = new ScriptedProvider("```xpath\ncount(//*:fund)\n```")
                .usage(new org.fxt.freexmltoolkit.service.ai.provider.Usage(11_000, 20));
        assertFalse(new VerifiedGeneration().run(whole, large(), CandidateExtractor.xpath(), xpathVerifier(), 3, null,
                CancelToken.none()).inputTruncated());
        ScriptedProvider unknown = new ScriptedProvider("```xpath\ncount(//*:fund)\n```");
        assertFalse(new VerifiedGeneration().run(unknown, large(), CandidateExtractor.xpath(), xpathVerifier(), 3,
                null, CancelToken.none()).inputTruncated());
    }

    @Test
    void aFailingCandidateIsRepairedWithTheErrorFacts() throws Exception {
        ScriptedProvider provider = new ScriptedProvider("```xpath\ncount(//fund[\n```", "```xpath\ncount(//*:fund)\n```");
        VerifiedGeneration.Outcome outcome = new VerifiedGeneration().run(provider, first(), CandidateExtractor.xpath(),
                xpathVerifier(), 3, null, CancelToken.none());
        assertEquals(VerifiedGeneration.Status.VERIFIED, outcome.status());
        assertEquals("count(//*:fund)", outcome.candidate());
        assertEquals(1, outcome.repairRounds());
        String repair = provider.requests().get(1).messages().getLast().text();
        assertTrue(repair.contains("XPST0003") || repair.contains("compile"), repair);
        assertTrue(repair.contains("<tool-result>"), "feedback is delimited data");
        // append-only: the second request starts with the first request's messages and the first answer
        assertEquals(first().messages().getFirst(), provider.requests().get(1).messages().getFirst());
        assertEquals("```xpath\ncount(//fund[\n```", provider.requests().get(1).messages().get(1).text());
    }

    @Test
    void aPrefixTheDocumentDoesNotDeclareFailsAndItsOwnPrefixVerifies() throws Exception {
        ScriptedProvider provider = new ScriptedProvider("```xpath\ncount(//g:fund)\n```", "```xpath\ncount(//*:fund)\n```");
        VerifiedGeneration.Outcome outcome = new VerifiedGeneration().run(provider, first(), CandidateExtractor.xpath(),
                xpathVerifier(), 3, null, CancelToken.none());
        assertEquals(VerifiedGeneration.Status.VERIFIED, outcome.status());
        assertEquals(1, outcome.repairRounds());

        // the Query Console declares the document's prefixes (f:), so the verifier does too
        ScriptedProvider own = new ScriptedProvider("```xpath\ncount(//f:fund)\n```");
        VerifiedGeneration.Outcome first = new VerifiedGeneration().run(own, first(), CandidateExtractor.xpath(),
                xpathVerifier(), 3, null, CancelToken.none());
        assertEquals(VerifiedGeneration.Status.VERIFIED, first.status());
        assertEquals(0, first.repairRounds());
    }

    @Test
    void neverRightEndsFailedWithTheLastReport() throws Exception {
        ScriptedProvider provider = new ScriptedProvider("```xpath\n((\n```");
        VerifiedGeneration.Outcome outcome = new VerifiedGeneration().run(provider, first(), CandidateExtractor.xpath(),
                xpathVerifier(), 2, null, CancelToken.none());
        assertEquals(VerifiedGeneration.Status.FAILED, outcome.status());
        assertEquals(3, provider.requests().size());
        assertFalse(outcome.verification().verified());
    }

    @Test
    void anAnswerWithoutCodeIsAFailedRound() throws Exception {
        ScriptedProvider provider = new ScriptedProvider("I think count of funds", "```xpath\ncount(//*:fund)\n```");
        VerifiedGeneration.Outcome outcome = new VerifiedGeneration().run(provider, first(), CandidateExtractor.xpath(),
                xpathVerifier(), 3, null, CancelToken.none());
        assertEquals(VerifiedGeneration.Status.VERIFIED, outcome.status());
        assertTrue(provider.requests().get(1).messages().getLast().text().contains("no ```xpath block"));
    }

    @Test
    void aRefusalEndsAtOnce() throws Exception {
        ScriptedProvider provider = new ScriptedProvider("no").stopReason(StopReason.REFUSED);
        VerifiedGeneration.Outcome outcome = new VerifiedGeneration().run(provider, first(), CandidateExtractor.xpath(),
                xpathVerifier(), 3, null, CancelToken.none());
        assertEquals(VerifiedGeneration.Status.REFUSED, outcome.status());
        assertEquals(1, provider.requests().size());
    }

    @Test
    void cancelBetweenRounds() {
        CancelToken cancel = new CancelToken();
        ScriptedProvider provider = new ScriptedProvider("```xpath\n((\n```").beforeAnswer(() -> { });
        VerifiedGeneration.Listener listener = (round, phase) -> {
            if (round == 1) {
                cancel.cancel();
            }
        };
        ProviderException e = assertThrows(ProviderException.class, () -> new VerifiedGeneration().run(provider, first(),
                CandidateExtractor.xpath(), xpathVerifier(), 3, listener, cancel));
        assertEquals(ProviderException.Kind.CANCELLED, e.kind());
    }

    @Test
    void aFollowUpReplaysTheTranscriptUnchangedAndIsVerifiedAgain() throws Exception {
        ScriptedProvider provider = new ScriptedProvider("```xpath\ncount(//fund[\n```", "```xpath\ncount(//*:fund)\n```",
                "```xpath\n//*:fund[position() le 1\n```", "```xpath\n//*:fund[1]\n```");
        VerifiedGeneration.Outcome firstOutcome = new VerifiedGeneration().run(provider, first(),
                CandidateExtractor.xpath(), xpathVerifier(), 3, null, CancelToken.none());
        List<ChatMessage> transcript = firstOutcome.transcript();
        assertEquals(4, transcript.size(), "question, broken answer, repair, verified answer");

        List<ChatMessage> continued = new ArrayList<>(transcript);
        continued.add(ChatMessage.user("Follow-up from the user: only the first fund"));
        ChatRequest followUp = new ChatRequest("system", continued, List.of(), 0, null);
        VerifiedGeneration.Outcome second = new VerifiedGeneration().run(provider, followUp,
                CandidateExtractor.xpath(), xpathVerifier(), 3, null, CancelToken.none());

        assertEquals(VerifiedGeneration.Status.VERIFIED, second.status());
        assertEquals("//*:fund[1]", second.candidate());
        assertEquals(1, second.repairRounds(), "the follow-up's broken answer was repaired");
        // the follow-up request replays every earlier message as the same object (provider state included)
        List<ChatMessage> sent = provider.requests().get(2).messages();
        for (int i = 0; i < transcript.size(); i++) {
            assertSame(transcript.get(i), sent.get(i), "message " + i);
        }
        assertTrue(sent.getLast().text().contains("only the first fund"));
        // and the follow-up's own transcript continues it append-only
        for (int i = 0; i < continued.size(); i++) {
            assertSame(continued.get(i), second.transcript().get(i), "message " + i);
        }
        assertEquals(continued.size() + 3, second.transcript().size());
    }

    @Test
    void extractor() {
        assertEquals("a", CandidateExtractor.xpath().extract("text\n```xpath\na\n```\nmore").candidate());
        assertEquals("b", CandidateExtractor.xpath().extract("```\nb\n```").candidate());
        assertFalse(CandidateExtractor.xpath().extract("```xpath\na\n```\n```xpath\nb\n```").ok());
        assertFalse(CandidateExtractor.xpath().extract("no code").ok());
        assertEquals("<x/>", CandidateExtractor.xslt().extract("```xml\n<x/>\n```").candidate());
    }

    /** The provider writes the candidate, so whatever its run reports back could carry the document out. */
    @Test
    void aRepairRequestCarriesNoDocumentValuesBelowExcerpts() throws Exception {
        String secret = "AT611904300234573201";
        String xml = "<c><iban>" + secret + "</iban></c>";
        java.nio.file.Path neighbour = java.nio.file.Files.writeString(temp.resolve("other.txt"), "NEIGHBOUR");
        ToolContext context = InAppToolContext.forFiles(List.of(), List.of(temp), ToolLimits.DEFAULTS);
        for (String expression : new String[] {"error((), string(/c/iban))",
            "error(QName('urn:x', concat('p:', /c/iban)), 'x')", "xs:integer(/c/iban || 'x')",
            "error((), unparsed-text('" + neighbour.toUri() + "'))"}) {
            for (var level : org.fxt.freexmltoolkit.service.ai.context.DataLevel.values()) {
                Verification v = new QueryVerifier(SandboxedQuery.Language.XPATH, xml, null, context)
                        .verify(expression, CancelToken.none());
                assertFalse(v.verified(), expression);
                String sent = v.feedbackFor(level);
                assertFalse(sent.contains("NEIGHBOUR"), level + ": " + sent);
                if (level != org.fxt.freexmltoolkit.service.ai.context.DataLevel.EXCERPTS) {
                    assertFalse(sent.contains(secret), level + ": " + sent);
                }
            }
        }
        String xslt = """
                <xsl:stylesheet version="3.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform">
                  <xsl:template match="/">%s</xsl:template></xsl:stylesheet>""";
        java.nio.file.Path xsd = java.nio.file.Files.writeString(temp.resolve("t.xsd"), """
                <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema"><xs:element name="r"><xs:complexType><xs:sequence>
                  <xs:element name="n" type="xs:integer"/></xs:sequence></xs:complexType></xs:element></xs:schema>""");
        for (String body : new String[] {"<xsl:message terminate=\"yes\" select=\"string(/c/iban)\"/>",
            "<xsl:sequence select=\"error((), string(/c/iban))\"/>",
            "<r><xsl:element name=\"{/c/iban}\"/></r>", "<r><n><xsl:value-of select=\"/c/iban\"/>x</n></r>"}) {
            Verification v = new XsltVerifier(xml, "<r><n>1</n></r>", xsd, context)
                    .verify(xslt.formatted(body), CancelToken.none());
            assertFalse(v.verified(), body);
            String sent = v.feedbackFor(org.fxt.freexmltoolkit.service.ai.context.DataLevel.STRUCTURE);
            assertFalse(sent.isBlank(), body);
            assertFalse(sent.contains(secret), sent);
        }
    }

    @Test
    void theRepairLoopUsesTheLevel() throws Exception {
        String secret = "AT611904300234573201";
        ScriptedProvider provider = new ScriptedProvider("```xpath\nerror((), string(/c/iban))\n```",
                "```xpath\n/c/iban\n```");
        VerifiedGeneration.Outcome outcome = new VerifiedGeneration().run(provider, first(), CandidateExtractor.xpath(),
                new QueryVerifier(SandboxedQuery.Language.XPATH, "<c><iban>" + secret + "</iban></c>", null,
                        InAppToolContext.forFiles(List.of(), List.of(temp), ToolLimits.DEFAULTS)), 3, null,
                CancelToken.none(), org.fxt.freexmltoolkit.service.ai.context.DataLevel.SCHEMA);
        assertEquals(VerifiedGeneration.Status.VERIFIED, outcome.status());
        assertFalse(outcome.transcript().toString().contains(secret), outcome.transcript().toString());
    }

    private static org.fxt.freexmltoolkit.service.ai.provider.ProviderConfig config(String host) {
        return new org.fxt.freexmltoolkit.service.ai.provider.ProviderConfig("p", "P",
                org.fxt.freexmltoolkit.service.ai.provider.ProviderKind.OPENAI_COMPATIBLE,
                org.fxt.freexmltoolkit.service.ai.provider.ProviderPreset.CUSTOM, "http://" + host + ":1234/v1", "m",
                null, null, null, 0, 0);
    }

    @Test
    void aHostNameThatLooksLikeALoopbackAddressIsRemote() {
        for (String host : new String[] {"127.attacker.example", "127.0.0.1.attacker.example"}) {
            assertFalse(config(host).isLocal(List.of()), host);
        }
        assertTrue(config("127.0.0.1").isLocal(List.of()));
        assertTrue(config("127.8.8.8").isLocal(List.of()));
        assertTrue(config("[::1]").isLocal(List.of()));
    }

    @Test
    void whatCannotBeCheckedEndsWithoutRepair() throws Exception {
        ScriptedProvider provider = new ScriptedProvider("```xpath\n//a\n```");
        VerifiedGeneration.Outcome outcome = new VerifiedGeneration().run(provider, first(), CandidateExtractor.xpath(),
                (candidate, cancel) -> new Verification(Verification.Status.NOT_CHECKABLE,
                        List.of(new Check("The fix could be checked", false, "no validation")), ""), 3, null,
                CancelToken.none());
        assertEquals(VerifiedGeneration.Status.NOT_CHECKABLE, outcome.status());
        assertEquals(1, provider.requests().size());
        assertEquals("//a", outcome.candidate(), "still offered, as not checked");
    }

    @Test
    void anAnswerCutAtTheLengthLimitEndsAtOnce() throws Exception {
        ScriptedProvider provider = new ScriptedProvider("```xpath\ncount(//*:fu").stopReason(StopReason.MAX_TOKENS);
        VerifiedGeneration.Outcome outcome = new VerifiedGeneration().run(provider, first(), CandidateExtractor.xpath(),
                xpathVerifier(), 3, null, CancelToken.none());
        assertEquals(VerifiedGeneration.Status.ANSWER_CUT, outcome.status());
        assertEquals(1, provider.requests().size());
        assertEquals(0, outcome.repairRounds());
    }

    @Test
    void aCompleteBlockBeforeTheCutIsCheckedOnce() throws Exception {
        ScriptedProvider good = new ScriptedProvider("```xpath\ncount(//*:fund)\n```\nThis expression cou")
                .stopReason(StopReason.MAX_TOKENS);
        assertEquals(VerifiedGeneration.Status.VERIFIED, new VerifiedGeneration().run(good, first(),
                CandidateExtractor.xpath(), xpathVerifier(), 3, null, CancelToken.none()).status());
        ScriptedProvider bad = new ScriptedProvider("```xpath\ncount(//*:fund[\n```\nThis expression cou")
                .stopReason(StopReason.MAX_TOKENS);
        assertEquals(VerifiedGeneration.Status.ANSWER_CUT, new VerifiedGeneration().run(bad, first(), CandidateExtractor.xpath(),
                xpathVerifier(), 3, null, CancelToken.none()).status());
        assertEquals(1, bad.requests().size());
    }
}
