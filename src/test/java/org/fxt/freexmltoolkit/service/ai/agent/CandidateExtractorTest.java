package org.fxt.freexmltoolkit.service.ai.agent;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** {@link CandidateExtractor}: the reasoning of thinking models (qwen3 via Ollama) is no answer. */
class CandidateExtractorTest {

    @Test
    void draftsInsideAThinkBlockAreIgnored() {
        String answer = """
                <think>
                Maybe ```xpath
                //ISIN
                ``` or rather
                ```xpath
                count(//ISIN)
                ```
                </think>
                ```xpath
                //*:ISIN
                ```
                The ISIN elements.""";
        CandidateExtractor.Extraction e = CandidateExtractor.xpath().extract(answer);
        assertTrue(e.ok(), e.problem());
        assertEquals("//*:ISIN", e.candidate());
    }

    @Test
    void anUnfinishedThinkBlockHasNoAnswer() {
        CandidateExtractor.Extraction e = CandidateExtractor.xpath().extract("<think>\n```xpath\n//a\n```\nstill thinking");
        assertFalse(e.ok());
    }

    @Test
    void anAnswerWithoutThinkingIsUnchanged() {
        assertEquals("//a", CandidateExtractor.xpath().extract("```xpath\n//a\n```").candidate());
        assertFalse(CandidateExtractor.xpath().extract("```xpath\n//a\n```\n```xpath\n//b\n```").ok());
    }
}
