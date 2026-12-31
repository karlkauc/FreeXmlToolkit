package org.fxt.freexmltoolkit.service.xslt.blocks.input;

import static org.fxt.freexmltoolkit.service.xslt.blocks.input.XsltInputTreeTest.block;
import static org.fxt.freexmltoolkit.service.xslt.blocks.input.XsltInputTreeTest.node;
import static org.fxt.freexmltoolkit.service.xslt.blocks.input.XsltInputTreeTest.sheet;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.fxt.freexmltoolkit.service.XsltTransformationEngine;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits.Place;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockParser;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputDrop.Choice;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** What a dropped node becomes; the code runs and gives the values of the bundled example. */
class InputDropTest {

    private static final String POSITION = "FundsXML4/Funds/Fund/FundDynamicData/Portfolios/Portfolio/Positions/Position";

    private static String xml;
    private static InputStructure input;

    @BeforeAll
    static void read() throws Exception {
        xml = Files.readString(Path.of("release/examples/xml/FundsXML_422_Bond_Fund.xml"));
        input = InputStructure.of(xml);
    }

    @Test
    void theLikeliestChoiceComesFirst() {
        XsltBlockTree tree = sheet("", "<xsl:template match=\"Fund\"><table/></xsl:template>");
        assertEquals(List.of(Choice.LOOP, Choice.TEMPLATE, Choice.GROUP, Choice.COUNT), drop(tree, POSITION, "<table").choices());
        assertEquals(List.of(Choice.VALUE, Choice.LOOP, Choice.TEMPLATE, Choice.COUNT),
                drop(tree, "FundsXML4/Funds/Fund/Names/OfficialName", "<table").choices());
        assertEquals(List.of(Choice.TEMPLATE), new InputDrop(tree, new InputPaths(tree, input), node(input, POSITION),
                tree.root(), Place.INTO).choices(), "beside the templates there is only a template");
    }

    @Test
    void aLoopWithATableRowGivesOneRowPerPosition() {
        XsltBlockTree tree = sheet("", "<xsl:template match=\"/\"><out><xsl:apply-templates select=\"//Fund\"/></out></xsl:template>\n"
                + "<xsl:template match=\"Fund\"><table/></xsl:template>");
        InputDrop drop = drop(tree, POSITION, "<table");
        List<InputNode> columns = drop.columns().stream().filter(c -> c.name().equals("UniqueID") || c.name().equals("Currency")).toList();
        String result = run(drop.edit(Choice.LOOP, columns).plan().applyTo(tree.text()));
        assertEquals(node(input, POSITION).count(), result.split("<tr>", -1).length - 1);
        assertTrue(result.contains("<tr><td>" + node(input, POSITION + "/UniqueID").firstValue() + "</td><td>"), result);
    }

    @Test
    void anOwnTemplateIsCalledAndCreatedInOneStep() {
        XsltBlockTree tree = sheet("", "<xsl:template match=\"/\"><ul/></xsl:template>");
        InputDrop drop = drop(tree, POSITION, "<ul");
        assertFalse(drop.templateExists());
        String after = drop.edit(Choice.TEMPLATE, drop.suggestedColumns()).plan().applyTo(tree.text());
        assertTrue(after.contains("<xsl:template match=\"Position\">"), after);
        assertEquals(node(input, POSITION).count(), run(after).split("<li>", -1).length - 1);

        XsltBlockTree again = XsltBlockParser.parse(after);
        InputDrop second = drop(again, POSITION, "<ul");
        assertTrue(second.templateExists());
        assertEquals(1, second.edit(Choice.TEMPLATE, List.of()).plan().edits().size());
    }

    @Test
    void groupsAndCountsRun() {
        XsltBlockTree tree = sheet("", "<xsl:template match=\"/\"><out/></xsl:template>");
        InputDrop drop = drop(tree, POSITION, "<out");
        String groups = run(drop.edit(Choice.GROUP, List.of()).plan().applyTo(tree.text()));
        assertEquals(drop.groupBy().orElseThrow().differentValues(), groups.split("<p>", -1).length - 1, groups);
        assertTrue(run(drop.edit(Choice.COUNT, List.of()).plan().applyTo(tree.text()))
                .contains("<out>" + node(input, POSITION).count() + "</out>"));
    }

    @Test
    void aValueInsideALoopIsRelative() {
        XsltBlockTree tree = sheet("", "<xsl:template match=\"/\"><xsl:for-each select=\"//Position\"><p/></xsl:for-each></xsl:template>");
        String after = drop(tree, POSITION + "/UniqueID", "<p").edit(Choice.VALUE, List.of()).plan().applyTo(tree.text());
        assertTrue(after.contains("<xsl:value-of select=\"UniqueID\"/>"), after);
    }

    private static InputDrop drop(XsltBlockTree tree, String node, String target) {
        return new InputDrop(tree, new InputPaths(tree, input), node(input, node), block(tree, target), Place.INTO);
    }

    private static String run(String xslt) {
        assertNull(XsltBlockParser.parse(xslt).error(), xslt);
        var run = XsltTransformationEngine.getInstance().transformSandboxed(xml, null, xslt, null, Map.of(),
                XsltTransformationEngine.OutputFormat.XML, Duration.ofSeconds(30), List.of());
        assertTrue(run.result().isSuccess(), () -> run.result().getErrorMessage() + "\n" + xslt);
        return run.result().getOutputContent().replaceAll(">\\s+<", "><");
    }
}
