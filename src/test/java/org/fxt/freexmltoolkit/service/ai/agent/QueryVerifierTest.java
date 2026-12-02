package org.fxt.freexmltoolkit.service.ai.agent;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.fxt.freexmltoolkit.service.ai.provider.CancelToken;
import org.fxt.freexmltoolkit.service.ai.tool.ToolLimits;
import org.fxt.freexmltoolkit.service.SandboxedQuery;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * {@link QueryVerifier} on a real FundsXML document. A local model asked "which ISINs occur most often" answered
 * with invented names; that expression ran, found nothing and was offered as verified.
 */
class QueryVerifierTest {

    private static String fundsXml;

    @BeforeAll
    static void load() throws Exception {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        fundsXml = Files.readString(Path.of("src/test/resources/FundsXML_428.xml"));
    }

    private static QueryVerifier verifier(SandboxedQuery.Language language, String xml) {
        return new QueryVerifier(language, xml, null,
                InAppToolContext.forFiles(List.of(), List.of(), ToolLimits.DEFAULTS));
    }

    @Test
    void inventedNamesWithAnEmptyResultAreSentBackForRepair() {
        Verification v = verifier(SandboxedQuery.Language.XPATH, fundsXml).verify(
                "//fund-share-class[@name='OFFICIAL']/@nav | //total-asset-values/@amount | //asset-master-data/@id",
                CancelToken.none());
        assertEquals(Verification.Status.FAILED, v.status());
        assertTrue(v.feedbackForModel().contains("total-asset-values (similar: TotalAssetValues)"), v.feedbackForModel());
        assertTrue(v.feedbackForModel().contains("fund-share-class"), v.feedbackForModel());
        assertTrue(v.feedbackForModel().contains("asset-master-data (similar: AssetMasterData"), v.feedbackForModel());
        assertTrue(v.feedbackForModel().contains("@nav"), v.feedbackForModel());
    }

    @Test
    void aCorrectAnswerStaysVerified() {
        Verification v = verifier(SandboxedQuery.Language.XQUERY, fundsXml).verify(
                "for $i in distinct-values(//*:ISIN) let $n := count(//*:ISIN[. = $i]) "
                        + "order by $n descending return $i || ' ' || $n", CancelToken.none());
        assertEquals(Verification.Status.VERIFIED, v.status(), v.checks().toString());
        assertTrue(v.checks().stream().noneMatch(c -> c.label().startsWith("Names")), v.checks().toString());
    }

    @Test
    void anEmptyResultWithRealNamesIsStillAnAnswer() {
        // "none" can be the right answer
        Verification v = verifier(SandboxedQuery.Language.XPATH, fundsXml).verify(
                "//*:ISIN[. = 'XX0000000000']", CancelToken.none());
        assertEquals(Verification.Status.VERIFIED, v.status());
    }

    @Test
    void unknownNamesBesideResultsAreOnlyReported() {
        Verification v = verifier(SandboxedQuery.Language.XPATH, "<a><b>1</b></a>").verify("//b | //c",
                CancelToken.none());
        assertEquals(Verification.Status.VERIFIED, v.status());
        assertTrue(v.checks().stream().anyMatch(c -> c.label().equals("Names not in the document")
                && c.detail().contains("c")), v.checks().toString());
    }
}
