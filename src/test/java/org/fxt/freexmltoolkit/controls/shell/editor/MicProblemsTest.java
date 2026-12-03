package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.fxt.freexmltoolkit.service.finance.IdentifierCheck;
import org.fxt.freexmltoolkit.service.finance.OnlineFakes;
import org.fxt.freexmltoolkit.service.progress.Progress;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** MIC findings as problems: category, subject, link, summary and the validation stage. */
class MicProblemsTest {

    private static final String XML = "<FundsXML4>\n<StockMarket>XLUX</StockMarket>\n<StockMarket>XXXY</StockMarket>\n"
            + "<StockMarket>NORX</StockMarket>\n</FundsXML4>";

    @BeforeEach
    void fakes() {
        OnlineFakes.install();
    }

    @AfterEach
    void reset() {
        OnlineFakes.reset();
        org.fxt.freexmltoolkit.service.finance.mic.Mic.setValidationOverride(null);
    }

    private static IdentifierCheck.Result check() {
        return IdentifierCheck.check(XML, null, null, OnlineFakes.micList(), Progress.NONE);
    }

    @Test
    void findingsBecomeProblemsWithCategorySubjectAndLink() {
        List<ValidationProblem> problems = ValidationRunner.toProblems(check());
        assertEquals(2, problems.size());
        ValidationProblem unknown = problems.getFirst();
        assertEquals(ValidationProblem.Level.ERROR, unknown.level());
        assertEquals(ProblemCategory.MIC_UNKNOWN, unknown.effectiveCategory());
        assertEquals(ProblemSubject.Kind.MIC, unknown.subject().kind());
        assertEquals("MIC XXXY", unknown.subject().display());
        assertEquals("ISO 10383", ProblemsPanel.linkService(unknown.link()));
        ValidationProblem expired = problems.get(1);
        assertEquals(ProblemCategory.MIC_EXPIRED, expired.effectiveCategory());
        assertTrue(expired.subject().display().startsWith("MIC NORX · "), expired.subject().display());
    }

    @Test
    void theSummaryCountsTheMics() {
        var outcome = IdentifierDocumentCheck.outcomeOf(check());
        assertEquals(IdentifierDocumentCheck.Kind.FINDINGS, outcome.kind());
        assertTrue(outcome.message().contains("3 MICs"), outcome.message());
    }

    @Test
    void aMergeKeepsTheMicFindings() {
        var merged = IdentifierDocumentCheck.merge(List.of(), check());
        assertEquals(2, merged.size());
        assertEquals(ProblemSubject.Kind.MIC, merged.getFirst().subject().kind());
    }

    @Test
    void theValidationStageChecksMicsWhenSwitchedOn() {
        org.fxt.freexmltoolkit.service.finance.mic.Mic.setValidationOverride(true);
        assertTrue(ValidationRunner.onlineStageOn());
        List<ValidationProblem> problems = ValidationRunner.identifierProblems(XML, false, false, true);
        assertEquals(2, problems.size());
        assertEquals(IdentifierCheck.MIC_SOURCE, problems.getFirst().source());
    }
}
