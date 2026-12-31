package org.fxt.freexmltoolkit.service.xslt.blocks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Scope, folding and finding blocks again after a change of the text. */
class XsltBlockViewStateTest {

    private static final String TEXT = """
            <xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" version="3.0">
              <xsl:param name="limit" select="3"/>
              <xsl:template match="Fund"><div><p>a</p><ul><li>b</li><li>c</li></ul></div></xsl:template>
              <xsl:template match="/"><h1/><xsl:for-each select="A"><b/><i/></xsl:for-each></xsl:template>
            </xsl:stylesheet>
            """;

    private final XsltBlockViewState state = new XsltBlockViewState();

    @Test
    void opensTheTemplateForTheDocumentNode() {
        show(TEXT);
        assertEquals("/", state.scope().attribute("match").orElseThrow().value());
        assertEquals(3, state.scopes().size());
    }

    @Test
    void theStylesheetItselfShowsItsDeclarationsWithFoldedTemplates() {
        show(TEXT);
        state.setScope(state.tree().root());
        assertEquals(3, state.rows().size());
        assertTrue(state.rows().get(1).folded());
    }

    @Test
    void foldingHidesTheRowsBelow() {
        show(TEXT);
        state.setFolded(row(1), true);
        assertEquals(2, state.rows().size());
        state.setFolded(row(1), false);
        assertEquals(4, state.rows().size());
        state.setFolded(row(0), true); // a row without rows below it
        assertEquals(4, state.rows().size());
    }

    @Test
    void foldedRowsAndTheScopeStayWhenTextIsInsertedBefore() {
        show(TEXT);
        state.setFolded(row(1), true);
        show(TEXT.replace("<h1/>", "<h1/><h2>new</h2>").replace("select=\"3\"", "select=\"3000\""));
        assertEquals("/", state.scope().attribute("match").orElseThrow().value());
        assertEquals(List.of("h1", "h2", "For each"), state.rows().stream().map(BlockRow::label).toList());
        assertTrue(row(2).folded());
    }

    @Test
    void foldedRowsStayWhenTheTextChangesInSeveralPlaces() {
        show(TEXT);
        state.setFolded(row(1), true);
        show("<?xml version='1.0'?>\n" + TEXT.replace("select=\"A\"", "select='B'").strip());
        assertEquals("/", state.scope().attribute("match").orElseThrow().value());
        assertTrue(row(1).folded());
    }

    @Test
    void theScopeFallsBackWhenItsTemplateIsGone() {
        show(TEXT);
        show(TEXT.replaceAll("(?m)^.*match=\"/\".*\\n", ""));
        assertEquals("Fund", state.scope().attribute("match").orElseThrow().value());
    }

    @Test
    void revealChangesTheScopeAndUnfolds() {
        show(TEXT);
        XsltBlock fund = state.scopes().get(1);
        state.setScope(fund);
        state.setFolded(row(0), true);
        state.setScope(state.scopes().get(2));

        XsltBlock second = state.tree().blockAt(TEXT.indexOf("<li>c")).orElseThrow();
        OptionalInt row = state.reveal(second);
        assertEquals(fund, state.scope());
        assertEquals(second, row(row.orElseThrow()).block());
    }

    @Test
    void aBlockInTheRowOfAFoldedElementIsShownWithoutUnfolding() {
        show(TEXT.replace("<h1/>", "<td><xsl:value-of select='V'/><xsl:if test='T'><b/><i/></xsl:if></td>"));
        state.setFolded(row(0), true);
        assertEquals(0, state.reveal(state.tree().blockAt(state.tree().text().indexOf("<xsl:value-of")).orElseThrow())
                .orElseThrow());
        assertTrue(row(0).folded());
    }

    @Test
    void theParentRowIsTheNextOneFurtherLeft() {
        show(TEXT);
        assertEquals(OptionalInt.of(1), state.parentRow(3));
        assertEquals(OptionalInt.empty(), state.parentRow(1));
    }

    @ParameterizedTest
    @MethodSource("org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockParserExamplesTest#stylesheets")
    void everyBlockOfTheExamplesCanBeRevealedAndFoundByItsPath(Path file) throws Exception {
        XsltBlockTree tree = XsltBlockParser.parse(Files.readString(file));
        state.show(tree);
        int seen = 0;
        for (XsltBlock scope : state.scopes()) {
            for (XsltBlock child : scope.children()) {
                if (child.isElement()) {
                    assertEquals(child, tree.element(tree.indexPath(child)).orElseThrow());
                }
                if (scope != tree.root()) {
                    OptionalInt row = state.reveal(child);
                    assertEquals(scope, state.scope());
                    boolean outline = child.kind() == BlockKind.COMMENT; // a heading has no row
                    assertTrue(row.isPresent() || outline || child.kind() == BlockKind.CHOICE
                            || child.kind() == BlockKind.PART, () -> file + " line " + child.line());
                }
                seen++;
            }
        }
        assertFalse(seen == 0);
    }

    private BlockRow row(int index) {
        return state.rows().get(index);
    }

    private void show(String text) {
        XsltBlockTree tree = XsltBlockParser.parse(text);
        assertTrue(tree.root() != null, () -> "" + tree.error());
        state.show(tree);
    }
}
