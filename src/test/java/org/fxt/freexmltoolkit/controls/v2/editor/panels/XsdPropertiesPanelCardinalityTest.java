package org.fxt.freexmltoolkit.controls.v2.editor.panels;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeCardinalityCommand;
import org.fxt.freexmltoolkit.controls.v2.model.XsdElement;
import org.junit.jupiter.api.Test;

/**
 * The Properties panel never builds an invalid {@link ChangeCardinalityCommand}: raising minOccurs above a
 * bounded maxOccurs threw "maxOccurs must be &gt;= minOccurs" from the spinner listener (telemetry 3.10.0).
 */
class XsdPropertiesPanelCardinalityTest {

    private static final int UNBOUNDED = ChangeCardinalityCommand.UNBOUNDED;

    @Test
    void raisingMinOccursAboveMaxOccursRaisesMaxOccurs() {
        assertArrayEquals(new int[] {2, 2}, XsdPropertiesPanel.consistentCardinality(2, 1, true));
    }

    @Test
    void loweringMaxOccursBelowMinOccursLowersMinOccurs() {
        assertArrayEquals(new int[] {1, 1}, XsdPropertiesPanel.consistentCardinality(3, 1, false));
    }

    @Test
    void validAndUnboundedPairsStayAsTheyAre() {
        assertArrayEquals(new int[] {0, 5}, XsdPropertiesPanel.consistentCardinality(0, 5, true));
        assertArrayEquals(new int[] {7, UNBOUNDED}, XsdPropertiesPanel.consistentCardinality(7, UNBOUNDED, true));
        assertArrayEquals(new int[] {2, 2}, XsdPropertiesPanel.consistentCardinality(2, 2, false));
    }

    @Test
    void theAdjustedPairMakesAValidCommand() {
        int[] pair = XsdPropertiesPanel.consistentCardinality(4, 1, true);
        new ChangeCardinalityCommand(new XsdElement("item"), pair[0], pair[1]);
    }
}
