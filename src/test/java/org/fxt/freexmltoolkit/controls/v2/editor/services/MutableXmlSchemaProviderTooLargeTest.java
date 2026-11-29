package org.fxt.freexmltoolkit.controls.v2.editor.services;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;

import org.fxt.freexmltoolkit.service.MemoryGuard;
import org.fxt.freexmltoolkit.service.XsdDocumentationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * A schema whose element tree does not fit into memory stops loading instead of running out of heap (DocBook and TEI
 * as RELAX NG did, telemetry 3.6.0), and the provider says why.
 */
class MutableXmlSchemaProviderTooLargeTest {

    private static final File LARGE = new File("src/test/resources/3elements/FundsXML4.xsd"); // ~51,000 paths

    @AfterEach
    void realGuard() {
        XsdDocumentationService.memoryNearlyFull = MemoryGuard::nearlyFull;
    }

    @Test
    void aSchemaThatDoesNotFitIsReportedAsTooLarge() {
        XsdDocumentationService.memoryNearlyFull = () -> true;
        MutableXmlSchemaProvider provider = new MutableXmlSchemaProvider();
        assertFalse(provider.loadSchema(LARGE));
        assertTrue(provider.lastLoadTooLarge());
        assertFalse(provider.hasSchema());
    }

    @Test
    void aSchemaThatFitsLoads() {
        MutableXmlSchemaProvider provider = new MutableXmlSchemaProvider();
        assertTrue(provider.loadSchema(LARGE));
        assertFalse(provider.lastLoadTooLarge());
    }

    @Test
    void theGuardReadsAShareOfTheHeap() {
        double share = MemoryGuard.liveShare();
        assertTrue(share >= 0 && share <= 1, "share " + share);
    }
}
