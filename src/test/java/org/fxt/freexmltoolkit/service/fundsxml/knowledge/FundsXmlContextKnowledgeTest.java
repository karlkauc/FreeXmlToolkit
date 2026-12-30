package org.fxt.freexmltoolkit.service.fundsxml.knowledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import org.fxt.freexmltoolkit.service.ai.context.DomainKnowledge;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The knowledge pack in the requests of the in-app assistant. */
class FundsXmlContextKnowledgeTest {

    private static final String FUNDSXML = "<FundsXML4><ControlData/></FundsXML4>";

    @TempDir
    Path dir;

    private FundsXmlContextKnowledge knowledge() throws Exception {
        return new FundsXmlContextKnowledge(FundsXmlKnowledge.load(KnowledgeTestPacks.write(dir, "4.2.9")));
    }

    @Test
    void aSentenceIsReducedToTheWordsThePackKnows() throws Exception {
        assertEquals(List.of("steuerdaten"), knowledge().keyWords("Wie viele Steuerdaten sind das? Nur die Zahl."));
        assertEquals(List.of("content", "date"), knowledge().keyWords("Which content dates are the first?"));
    }

    @Test
    void aGermanQuestionFindsTheElementByItsDocumentation() throws Exception {
        DomainKnowledge.Hit hit = knowledge().find("Wie viele Steuerdaten?", Locale.GERMAN, 5).getFirst();
        assertEquals("/FundsXML4/ControlData", hit.paths().getFirst());
        assertEquals(List.of("ContentDate"), hit.children());
        assertTrue(hit.meaning().contains("Steuerdaten"), hit.meaning());
        assertEquals(List.of(), knowledge().find("Unbekanntes", Locale.GERMAN, 5));
    }

    @Test
    void anElementIsDescribedAndSomethingSimilarIsNot() throws Exception {
        String text = knowledge().describe("/FundsXML4/ControlData/ContentDate", Locale.ENGLISH).orElseThrow();
        assertTrue(text.contains("(xs:date) Date the content refers to"), text);
        assertTrue(text.contains("regulatory data points: TPT 1 Content date"), text);
        assertTrue(knowledge().describe("/FundsXML4/ControlData/ContentDat", Locale.ENGLISH).isEmpty());
        assertTrue(knowledge().describe("/Other/ContentDate", Locale.ENGLISH).isEmpty());
    }

    @Test
    void onlyFundsXmlDocumentsGetItAndOnlyWhileTheExtensionIsOnAndAPackIsInstalled() throws Exception {
        FundsXmlKnowledgeStore store = new FundsXmlKnowledgeStore(dir.resolve("store"));
        assertTrue(FundsXmlContextKnowledge.source(store, () -> "4.2.9", () -> true).forDocument(FUNDSXML).isEmpty(),
                "nothing installed, and nothing is downloaded");
        assertFalse(Files.exists(dir.resolve("store")));
        KnowledgeTestPacks.write(dir.resolve("store"), "4.2.9");
        DomainKnowledge.Source on = FundsXmlContextKnowledge.source(store, () -> "4.2.9", () -> true);
        assertEquals("FundsXML 4.2.9", on.forDocument(FUNDSXML).orElseThrow().name());
        assertTrue(on.forDocument("<root/>").isEmpty());
        assertTrue(FundsXmlContextKnowledge.source(store, () -> "4.2.9", () -> false).forDocument(FUNDSXML).isEmpty());
    }

    @Test
    void anUnreadablePackLeavesTheRequestWithoutKnowledge() throws Exception {
        Files.writeString(Files.createDirectories(dir.resolve("store")).resolve("fundsxml-knowledge-4.2.9.json.gz"), "x");
        assertTrue(FundsXmlContextKnowledge.source(new FundsXmlKnowledgeStore(dir.resolve("store")), () -> null, () -> true)
                .forDocument(FUNDSXML).isEmpty());
    }
}
