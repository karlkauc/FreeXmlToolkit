package org.fxt.freexmltoolkit.controls.v2.editor;

import static org.junit.jupiter.api.Assertions.*;

import org.fxt.freexmltoolkit.controls.v2.model.XsdComplexType;
import org.fxt.freexmltoolkit.controls.v2.model.XsdDocumentation;
import org.fxt.freexmltoolkit.controls.v2.model.XsdElement;
import org.fxt.freexmltoolkit.controls.v2.model.XsdNode;
import org.fxt.freexmltoolkit.controls.v2.model.XsdSchema;
import org.fxt.freexmltoolkit.controls.v2.model.XsdSequence;
import org.junit.jupiter.api.Test;

/**
 * Saving in the type editor (telemetry 3.8.0: UnsupportedOperationException on every Ctrl+S): the virtual schema
 * holds the type itself, so the merge keeps its content and does not pile up documentations.
 */
class VirtualSchemaFactoryTest {

    private static XsdComplexType typeIn(XsdSchema schema) {
        XsdComplexType type = new XsdComplexType("AddressType");
        XsdSequence sequence = new XsdSequence();
        sequence.addChild(new XsdElement("street"));
        type.addChild(sequence);
        type.addDocumentation(new XsdDocumentation("An address", "en"));
        schema.addChild(type);
        return type;
    }

    @Test
    void savingKeepsTheTypesContentAndTheEditorsChanges() {
        XsdSchema main = new XsdSchema();
        XsdComplexType type = typeIn(main);
        XsdSchema virtual = VirtualSchemaFactory.createVirtualSchemaForComplexType(type, main);

        // an edit in the type editor
        XsdNode sequence = type.getChildren().getFirst();
        sequence.addChild(new XsdElement("city"));

        assertDoesNotThrow(() -> VirtualSchemaFactory.mergeChangesBackToMainSchema(virtual, type, main));
        assertEquals(1, type.getChildren().size(), "the sequence is still there");
        assertEquals(2, type.getChildren().getFirst().getChildren().size(), "with the new element");
    }

    @Test
    void savingTwiceDoesNotDuplicateTheDocumentation() {
        XsdSchema main = new XsdSchema();
        XsdComplexType type = typeIn(main);
        XsdSchema virtual = VirtualSchemaFactory.createVirtualSchemaForComplexType(type, main);

        VirtualSchemaFactory.mergeChangesBackToMainSchema(virtual, type, main);
        VirtualSchemaFactory.mergeChangesBackToMainSchema(virtual, type, main);
        assertEquals(1, type.getDocumentations().size(), type.getDocumentations().toString());
    }
}
