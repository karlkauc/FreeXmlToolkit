package org.fxt.freexmltoolkit.service.telemetry;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.List;

import org.fxt.freexmltoolkit.service.UsageTrackingService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class UsageEventsTest {

    private RecordingTelemetryService telemetry;
    private UsageTrackingService local;

    @BeforeEach
    void setUp() {
        telemetry = new RecordingTelemetryService();
        Telemetry.install(telemetry);
        local = mock(UsageTrackingService.class);
        UsageEvents.setLocalSink(() -> local);
        UsageEvents.resetSession();
    }

    @AfterEach
    void tearDown() {
        Telemetry.reset();
        UsageEvents.setLocalSink(null);
        UsageEvents.resetSession();
    }

    private TelemetryEvent single(String eventType) {
        List<TelemetryEvent> events = telemetry.events(eventType);
        assertEquals(1, events.size(), "exactly one " + eventType + " event expected, got " + telemetry.events());
        return events.get(0);
    }

    @Test
    void aiActionsCarryFixedValuesOnly() {
        UsageEvents.aiAction("fix_problem", "local", "verified", 1, System.nanoTime());
        UsageEvents.aiAction("my prompt with SECRET text", "https://secret.host/v1", "SECRET outcome", 99, 0);
        List<TelemetryEvent> events = telemetry.events("ai_action");
        assertEquals(2, events.size());
        assertEquals("fix_problem", events.get(0).meta().get("action"));
        assertEquals("local", events.get(0).meta().get("provider"));
        assertEquals("verified", events.get(0).meta().get("outcome"));
        assertEquals("1", events.get(0).meta().get("repairs"));
        assertEquals("1", events.get(0).meta().get("turn"));
        assertEquals(TelemetryEvent.Status.OK, events.get(0).status());
        TelemetryEvent free = events.get(1);
        assertEquals("other", free.meta().get("action"));
        assertEquals("other", free.meta().get("provider"));
        assertEquals("other", free.meta().get("outcome"));
        assertEquals("9", free.meta().get("repairs"));
        assertFalse(free.toString().contains("SECRET"), free.toString());
    }

    @Test
    void aiFollowUpsReportTheirTurnClamped() {
        UsageEvents.aiAction("ask_xpath", "local", "verified", 0, 3, System.nanoTime());
        UsageEvents.aiAction("ask_xpath", "local", "verified", 0, 42, System.nanoTime());
        List<TelemetryEvent> events = telemetry.events("ai_action");
        assertEquals("3", events.get(0).meta().get("turn"));
        assertEquals("9", events.get(1).meta().get("turn"));
    }

    @Test
    void fileOpenedFeedsBothSinks() {
        UsageEvents.fileOpened(DocKind.XSD, 1234, UsageEvents.SOURCE_FILE);

        TelemetryEvent e = single("file_open");
        assertEquals(TelemetryEvent.Category.ACTION, e.category());
        assertEquals(DocKind.XSD, e.docKind());
        assertEquals(1234L, e.inputBytes());
        assertEquals("file", e.meta().get("source"));
        verify(local).trackFileOpened();
    }

    @Test
    void generatedDocumentsDoNotCountAsLocallyOpenedFiles() {
        UsageEvents.fileOpened(DocKind.XML, -1, UsageEvents.SOURCE_GENERATED);

        TelemetryEvent e = single("file_open");
        assertNull(e.inputBytes(), "unknown size must be omitted");
        assertEquals("generated", e.meta().get("source"));
        verifyNoInteractions(local);
    }

    @Test
    void fileOpenedCarriesOpenDuration() {
        UsageEvents.fileOpened(DocKind.XML, 10, UsageEvents.SOURCE_FILE, System.nanoTime() - 5_000_000L);
        assertTrue(single("file_open").durationMs() >= 5);
    }

    @Test
    void viewModeChangeCarriesRenderTimeAndSize() {
        UsageEvents.viewModeChanged("graphic", DocKind.XSD, 8_000_000, System.nanoTime() - 3_000_000L);
        TelemetryEvent e = single("view_mode");
        assertEquals(8_000_000L, e.inputBytes());
        assertTrue(e.durationMs() >= 3);
        assertEquals("graphic", UsageEvents.uiContext().get("view_mode"));
        assertEquals(DocKind.XSD, UsageEvents.activeDocKind());
    }

    @Test
    void validationCarriesDocumentSize() {
        UsageEvents.validated("xsd", DocKind.XML, 4096, 0, 0, null, false);
        assertEquals(4096L, single("validate").inputBytes());
    }

    @Test
    void fileOpenCarriesElementCountInThePayload() {
        UsageEvents.fileOpened(DocKind.XML, 100, UsageEvents.SOURCE_FILE, 0,
                UsageEvents.elementCount(DocKind.XML, "<?xml version=\"1.0\"?><r><a/><!-- <x/> --><b>t</b></r>"));
        TelemetryEvent e = single("file_open");
        assertEquals(3, e.elementCount());
        assertEquals(3, e.toJson().get("element_count").getAsInt());
    }

    @Test
    void unknownElementCountIsNotSent() {
        UsageEvents.fileOpened(DocKind.XML, 100, UsageEvents.SOURCE_FILE, 0, -1);
        TelemetryEvent e = single("file_open");
        assertNull(e.elementCount());
        assertFalse(e.toJson().has("element_count"));
    }

    @Test
    void elementsAreOnlyCountedForTheXmlFamily() {
        assertEquals(1, UsageEvents.elementCount(DocKind.XSD, "<xs:schema/>"));
        assertEquals(-1, UsageEvents.elementCount(DocKind.JSON, "{\"a\": \"<b/>\"}"));
        assertEquals(-1, UsageEvents.elementCount(DocKind.OTHER, "<b/>"));
        assertEquals(-1, UsageEvents.elementCount(null, "<b/>"));
        assertEquals(-1, UsageEvents.elementCount(DocKind.XML, null));
    }

    @Test
    void elementsAreNotCountedWhileTelemetryIsInactive() {
        Telemetry.reset();
        assertEquals(-1, UsageEvents.elementCount(DocKind.XML, "<b/>"));
    }

    @Test
    void validationOfTextCarriesSizeAndElementCount() {
        String xml = "<root><a/><b/></root>";
        UsageEvents.validated("xsd", DocKind.XML, xml, 0, 0, null, false);
        TelemetryEvent e = single("validate");
        assertEquals((long) xml.length(), e.inputBytes());
        assertEquals(3, e.elementCount());
        assertEquals(3, e.toJson().get("element_count").getAsInt());
    }

    @Test
    void aValidationNamesTheRemoteImportsThatFailed() {
        UsageEvents.validated("xsd", DocKind.XSD, "<a/>", 0, 0, null, false, 2);
        assertEquals(2, single("validate").meta().get("remote_failed"));
    }

    @Test
    void jsonValidationHasNoElementCount() {
        UsageEvents.validated("json", DocKind.JSON, "{\"a\": 1}", 0, 0, null, false);
        TelemetryEvent e = single("validate");
        assertEquals(8L, e.inputBytes());
        assertNull(e.elementCount());
    }

    @Test
    void failedSchemaBindingReportsTriedSourceAndReason() {
        UsageEvents.schemaBound(DocKind.XML, "declared", false, "unresolved", 0);
        TelemetryEvent e = single("schema_bind");
        assertEquals(TelemetryEvent.Status.ERROR, e.status());
        assertEquals("declared", e.meta().get("source"));
        assertEquals("unresolved", e.meta().get("failure"));
    }

    @Test
    void missingRelativeSchemaFileIsInvalidInput() {
        UsageEvents.schemaBound(DocKind.XML, "declared", false, "unresolved", "relative", 0);
        TelemetryEvent e = single("schema_bind");
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, e.status());
        assertEquals("relative", e.meta().get("ref_kind"));
    }

    @Test
    void missingAbsoluteSchemaFileIsInvalidInput() {
        // e.g. C:\Users\colleague\schemas\x.xsd, written on another machine
        UsageEvents.schemaBound(DocKind.XML, "declared", false, "unresolved", "file", 0);
        TelemetryEvent e = single("schema_bind");
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, e.status());
        assertEquals("file", e.meta().get("ref_kind"));
    }

    @Test
    void anUnreachableRemoteSchemaIsTheUsersEnvironmentNotAnAppError() {
        UsageEvents.schemaBound(DocKind.SCHEMATRON, "declared", false, "unresolved", "http", 0);
        TelemetryEvent e = single("schema_bind");
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, e.status());
        assertEquals("http", e.meta().get("ref_kind"), "still told apart from a missing local file");
    }

    @Test
    void aSchemaThatDoesNotLoadStaysAnError() {
        UsageEvents.schemaBound(DocKind.XML, "declared", false, "unloadable", "http", 0);
        assertEquals(TelemetryEvent.Status.ERROR, single("schema_bind").status());
    }

    @Test
    void aChosenSchemaThatFailsForAnInternalReasonStaysAnError() {
        UsageEvents.schemaChosen(DocKind.XML, false, new IllegalStateException("x"), 0);
        TelemetryEvent e = single("schema_bind");
        assertEquals(TelemetryEvent.Status.ERROR, e.status());
        assertEquals("internal", e.meta().get("reason"));
    }

    @Test
    void successfulSchemaBindingHasNoFailureReason() {
        UsageEvents.schemaBound(DocKind.XML, "catalog", true, "unloadable", 0);
        assertFalse(single("schema_bind").meta().containsKey("failure"));
    }

    @Test
    void schemaBindingReportsSource() {
        UsageEvents.schemaBound(DocKind.XML, "library", true, 0);
        TelemetryEvent e = single("schema_bind");
        assertEquals("library", e.meta().get("source"));
        assertEquals(TelemetryEvent.Status.OK, e.status());
    }

    @Test
    void commandsAndPanelActionsCarryTheirEntryPoint() {
        UsageEvents.command("validate", UsageEvents.VIA_TOOLBAR);
        UsageEvents.command("mod+s", UsageEvents.VIA_SHORTCUT);
        UsageEvents.command(" ", UsageEvents.VIA_SHORTCUT); // ignored
        UsageEvents.panelAction("schema-tool-analysis");

        List<TelemetryEvent> commands = telemetry.events("ui_command");
        assertEquals(2, commands.size());
        assertEquals("toolbar", commands.get(0).meta().get("via"));
        assertEquals("mod+s", commands.get(1).meta().get("command"));
        assertEquals("schema-tool-analysis", single("panel_action").meta().get("action"));
    }

    @Test
    void sessionSummaryCountsFilesActionsActivitiesAndTabs() {
        UsageEvents.fileOpened(DocKind.XML, 1, UsageEvents.SOURCE_FILE);
        UsageEvents.formatted(DocKind.XML, true);
        UsageEvents.activityOpened("explorer");
        UsageEvents.activityOpened("schema");
        UsageEvents.openTabsChanged(3);
        UsageEvents.openTabsChanged(1);

        telemetry.trackAppExit(java.time.Duration.ofSeconds(1), UsageEvents.sessionSummary());
        TelemetryEvent e = single("app_exit");
        assertEquals(1, ((Number) e.meta().get("files_opened")).intValue());
        assertEquals(2, ((Number) e.meta().get("actions")).intValue());
        assertEquals(2, ((Number) e.meta().get("activities")).intValue());
        assertEquals(3, ((Number) e.meta().get("max_tabs")).intValue());
        assertTrue(((Number) e.meta().get("heap_max_mb")).longValue() >= 64);
    }

    @Test
    void heapIsRoundedTo64Mb() {
        assertEquals(64, UsageEvents.roundMb(10L * 1024 * 1024));
        assertEquals(1024, UsageEvents.roundMb(1000L * 1024 * 1024));
        assertEquals(-1, UsageEvents.roundMb(0));
    }

    @Test
    void schemaAnalysisIsRecorded() {
        UsageEvents.schemaAnalyzed(500, 0, TelemetryEvent.Status.CANCELLED);
        TelemetryEvent e = single("schema_analysis");
        assertEquals(TelemetryEvent.Status.CANCELLED, e.status());
        assertEquals(500L, e.inputBytes());
    }

    @Test
    void fileSavedIgnoresZeroCount() {
        UsageEvents.fileSaved(null, 0);
        UsageEvents.fileSaved(null, 3);

        assertEquals(3, single("file_save").fileCount());
    }

    @Test
    void validationWithProblemsIsOkWithErrorCountAndUpdatesLocalStatistics() {
        long t0 = System.nanoTime();
        UsageEvents.validated("xsd_schematron", DocKind.XML, 3, t0, null, false);

        TelemetryEvent e = single("validate");
        assertEquals(TelemetryEvent.Status.OK, e.status());
        assertEquals(3, e.errorCount());
        assertEquals("xsd_schematron", e.meta().get("schema"));
        assertNotNull(e.durationMs());
        verify(local).trackFileValidation(3);
        verify(local).trackFeatureUsed("xsd_validation");
        verify(local).trackSchematronValidation();
    }

    @Test
    void failedValidationIsErrorAndSkipsLocalStatistics() {
        UsageEvents.validated("wellformed", DocKind.XML, 0, 0, QueryFailure.UNKNOWN, false);

        TelemetryEvent e = single("validate");
        assertEquals(TelemetryEvent.Status.ERROR, e.status());
        assertNull(e.durationMs(), "startNanos 0 means not measured");
        verifyNoInteractions(local);
    }

    @Test
    void validationThatCouldNotRunCarriesCodeAndIsNeverThrottled() {
        UsageEvents.validated("xsd", DocKind.XML, 0, 0, null, true); // the live slot is used up
        UsageEvents.validated("xsd", DocKind.XML, "<a/>", 1, 0,
                QueryFailure.of(new RuntimeException(new org.xml.sax.SAXParseException("schema broken", null))), true);

        List<TelemetryEvent> events = telemetry.events("validate");
        assertEquals(2, events.size(), "a failed live run is reported even inside the throttle window");
        TelemetryEvent failed = events.get(1);
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, failed.status(), "a schema that does not load is the user's input");
        assertEquals("SAXParseException", failed.errorCode());
        assertEquals("live", failed.meta().get("trigger"));
        verify(local, never()).trackFileValidation(1);
    }

    @Test
    void liveValidationIsThrottledButExplicitRunsAreNot() {
        UsageEvents.validated("xsd", DocKind.XML, 0, 0, null, true);
        UsageEvents.validated("xsd", DocKind.XML, 0, 0, null, true);
        UsageEvents.validated("xsd", DocKind.XML, 0, 0, null, false);
        UsageEvents.validated("xsd", DocKind.XML, 0, 0, null, false);

        List<TelemetryEvent> events = telemetry.events("validate");
        assertEquals(3, events.size());
        assertEquals("live", events.get(0).meta().get("trigger"));
    }

    @Test
    void liveTransformIsThrottledIndependentlyOfValidation() {
        UsageEvents.validated("xsd", DocKind.XML, 0, 0, null, true);
        UsageEvents.xsltTransformed(1, 0, true, true);
        UsageEvents.xsltTransformed(1, 0, true, true);

        assertEquals(1, telemetry.events("validate").size());
        assertEquals(1, telemetry.events("xslt_transform").size());
    }

    @Test
    void schemaKindClassification() {
        assertEquals("json", UsageEvents.schemaKind(true, true, false));
        assertEquals("wellformed", UsageEvents.schemaKind(true, false, true));
        assertEquals("xsd", UsageEvents.schemaKind(false, true, false));
        assertEquals("schematron", UsageEvents.schemaKind(false, false, true));
        assertEquals("xsd_schematron", UsageEvents.schemaKind(false, true, true));
        assertEquals("wellformed", UsageEvents.schemaKind(false, false, false));
    }

    @Test
    void activityOpenedOncePerSession() {
        UsageEvents.activityOpened("validation");
        UsageEvents.activityOpened("validation");
        UsageEvents.activityOpened("favorites");
        UsageEvents.activityOpened(null);

        List<TelemetryEvent> events = telemetry.events("activity_open");
        assertEquals(2, events.size());
        assertEquals(TelemetryEvent.Category.NAVIGATION, events.get(0).category());
        assertEquals("validation", events.get(0).meta().get("activity"));
        verify(local).trackFeatureUsed("favorites_system");
    }

    @Test
    void viewModeOnXsdMarksVisualizationFeature() {
        UsageEvents.viewModeChanged("graphic", DocKind.XSD);

        TelemetryEvent e = single("view_mode");
        assertEquals(TelemetryEvent.Category.NAVIGATION, e.category());
        assertEquals("graphic", e.meta().get("mode"));
        verify(local).trackFeatureUsed("xsd_visualization");
    }

    @Test
    void failedOperationsDoNotCountLocally() {
        UsageEvents.xsltTransformed(1, 0, false);
        UsageEvents.xqueryExecuted(0, false);
        UsageEvents.xpathExecuted(0, false);
        UsageEvents.pdfGenerated(0, "render", QueryFailure.UNKNOWN);
        UsageEvents.signed(0, false);
        UsageEvents.xsdGenerated(1, 0, false);
        UsageEvents.formatted(DocKind.XML, false);

        assertEquals(7, telemetry.events().size());
        assertTrue(telemetry.events().stream().allMatch(e -> e.status() == TelemetryEvent.Status.ERROR));
        verifyNoInteractions(local);
    }

    @Test
    void successfulOperationsReviveLocalCounters() {
        UsageEvents.xsltTransformed(1, 0, true);
        UsageEvents.xqueryExecuted(0, true);
        UsageEvents.xpathExecuted(0, true);
        UsageEvents.pdfGenerated(0, "render", null);
        UsageEvents.signed(0, true);
        UsageEvents.signatureVerified("basic", "invalid", 0);
        UsageEvents.xsdGenerated(2, 0, true);
        UsageEvents.formatted(DocKind.JSON, true);
        UsageEvents.schemaDocGenerated("HTML", 0, null);
        UsageEvents.quickFixApplied();

        verify(local).trackTransformation();
        verify(local).trackXQueryExecution();
        verify(local).trackXPathQuery();
        verify(local).trackPdfGeneration();
        verify(local).trackSignatureOperation(true);
        verify(local).trackSignatureOperation(false);
        verify(local).trackSchemaGeneration();
        verify(local).trackFormatting();
        verify(local).trackFeatureUsed("xsd_documentation");
        verify(local).trackErrorCorrected(1);
        assertEquals("html", single("schema_doc").meta().get("format"));
        assertEquals(1, single("verify_signature").errorCount());
    }

    @Test
    void cancelledDocGenerationIsNotCountedLocally() {
        UsageEvents.schemaDocCancelled("pdf", 0);

        assertEquals(TelemetryEvent.Status.CANCELLED, single("schema_doc").status());
        assertEquals("pdf", single("schema_doc").meta().get("format"));
        verify(local, never()).trackFeatureUsed(anyString());
    }

    @Test
    void failedPdfGenerationCarriesStageAndFailure() {
        UsageEvents.pdfGenerated(0, "transform", QueryFailure.ofCode("XTSE0010"));
        UsageEvents.pdfGenerated(0, "render", QueryFailure.of(new IllegalStateException("boom")));

        List<TelemetryEvent> events = telemetry.events("fop_pdf");
        assertEquals(2, events.size());
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, events.get(0).status(),
                "a stylesheet that does not compile is the user's input");
        assertEquals("XTSE0010", events.get(0).errorCode());
        assertEquals("transform", events.get(0).meta().get("stage"));
        assertEquals(TelemetryEvent.Status.ERROR, events.get(1).status());
        assertEquals("java.lang.IllegalStateException", events.get(1).errorCode());
        assertNotNull(events.get(1).errorHash(), "an app failure keeps its stack signature");
        assertEquals("render", events.get(1).meta().get("stage"));
        verify(local, never()).trackPdfGeneration();
    }

    @Test
    void schemaDocOnAnUnparsableSchemaIsInvalidInput() {
        UsageEvents.schemaDocGenerated("PDF", 0,
                QueryFailure.of(new RuntimeException(new org.xml.sax.SAXParseException("broken", null))));

        TelemetryEvent e = single("schema_doc");
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, e.status());
        assertEquals("SAXParseException", e.errorCode());
        assertEquals("pdf", e.meta().get("format"));
        verify(local, never()).trackFeatureUsed(anyString());
    }

    @Test
    void transformFailureClassifiedByQueryFailureKeepsCodeOrSignature() {
        UsageEvents.xsltTransformed(1, 0, false, "compile", QueryFailure.ofCode("XTSE0010"), 10);
        UsageEvents.xsltTransformed(1, 0, false, null, QueryFailure.of(new IllegalStateException("engine")), 10);
        UsageEvents.xsltTransformed(1, 0, false, null, null, 10);

        List<TelemetryEvent> events = telemetry.events("xslt_transform");
        assertEquals(3, events.size());
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, events.get(0).status());
        assertEquals("XTSE0010", events.get(0).errorCode());
        assertEquals(TelemetryEvent.Status.ERROR, events.get(1).status());
        assertEquals("java.lang.IllegalStateException", events.get(1).errorCode());
        assertNotNull(events.get(1).errorHash(), "an engine failure keeps its stack signature");
        assertEquals(TelemetryEvent.Status.OK, events.get(2).status());
        verify(local).trackTransformation();
    }

    @Test
    void signatureSampleFormatAndQuickFixEventsCarryTheirFailure() {
        UsageEvents.signed(0, QueryFailure.of(new java.io.IOException("keystore")));
        UsageEvents.signatureVerified("trust", "error", 0, QueryFailure.of(new IllegalStateException("x")));
        UsageEvents.signatureVerified("basic", "invalid", 0, null);
        UsageEvents.certificateCreated(QueryFailure.of(new IllegalArgumentException("dn")));
        UsageEvents.sampleGenerated("basic", 1, 0,
                new QueryFailure("limit_exceeded", TelemetryEvent.Status.UNSUPPORTED, null));
        UsageEvents.formatted(DocKind.XML, "minify", QueryFailure.of(
                new RuntimeException(new org.xml.sax.SAXParseException("bad", null))));
        UsageEvents.formatSkipped(DocKind.JSON, "format", "changed");
        UsageEvents.quickFixFailed(QueryFailure.invalidInput("SqfExecutionException"));
        UsageEvents.quickFixSkipped("document_changed");
        UsageEvents.replaced("xpath", "document", 0, QueryFailure.invalidInput("XPathEditException"));
        UsageEvents.schematronChecked(0, 0, QueryFailure.of(new IllegalStateException("detector")));
        UsageEvents.schemaAnalysisCancelled(100, 0);
        UsageEvents.xsdGenerated(1, 0, QueryFailure.invalidInput("not_well_formed"));
        UsageEvents.spreadsheetConverted("to_xml", "xlsx", TelemetryEvent.Status.ERROR, 0, -1,
                new IllegalStateException("poi"));

        assertEquals("java.io.IOException", single("sign").errorCode());
        assertEquals(TelemetryEvent.Status.ERROR, single("sign").status());
        List<TelemetryEvent> verified = telemetry.events("verify_signature");
        assertEquals(TelemetryEvent.Status.ERROR, verified.get(0).status());
        assertNotNull(verified.get(0).errorHash());
        assertEquals(TelemetryEvent.Status.OK, verified.get(1).status(), "an invalid signature is an outcome, not a failure");
        assertEquals(1, verified.get(1).errorCount());
        assertEquals(TelemetryEvent.Status.ERROR, single("create_certificate").status());
        assertEquals(TelemetryEvent.Status.UNSUPPORTED, single("sample_generate").status());
        assertEquals("limit_exceeded", single("sample_generate").errorCode());
        List<TelemetryEvent> formats = telemetry.events("format");
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, formats.get(0).status());
        assertEquals("minify", formats.get(0).meta().get("mode"));
        assertEquals(TelemetryEvent.Status.CANCELLED, formats.get(1).status());
        List<TelemetryEvent> fixes = telemetry.events("quick_fix");
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, fixes.get(0).status());
        assertEquals(TelemetryEvent.Status.CANCELLED, fixes.get(1).status());
        assertEquals("document_changed", fixes.get(1).meta().get("reason"));
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, single("replace").status());
        assertEquals("xpath", single("replace").meta().get("kind"));
        assertEquals(TelemetryEvent.Status.ERROR, single("schematron_check").status());
        assertEquals(TelemetryEvent.Status.CANCELLED, single("schema_analysis").status());
        assertEquals("not_well_formed", single("xsd_generate").errorCode());
        TelemetryEvent spreadsheet = single("spreadsheet_convert");
        assertEquals("java.lang.IllegalStateException", spreadsheet.errorCode(), "the signature's class name wins");
        assertNotNull(spreadsheet.errorHash(), "an app failure of the converter keeps its stack");
        verify(local, never()).trackFormatting();
        verify(local, never()).trackSignatureOperation(true);
    }

    @Test
    void phaseThreeEventsCarryStageStatusAndFailure() {
        UsageEvents.debugRun("xslt", 0, false, QueryFailure.ofCode("XTSE0010"));
        UsageEvents.debugRun("xquery", 0, true, null);
        UsageEvents.debugRun("xslt", 0, false, null);
        UsageEvents.debugStartFailed("schematron", QueryFailure.of(new java.nio.file.NoSuchFileException("x.sch")));
        UsageEvents.schemaFlattened(0, QueryFailure.of(new IllegalStateException("cycle")));
        UsageEvents.typeUsagesSearched(3, 0, null);
        UsageEvents.schemaLibraryAction("materialize", QueryFailure.invalidInput("unavailable"));
        UsageEvents.filesSearched("text", 12, 2, 0, false);
        UsageEvents.templateInserted(QueryFailure.of(new IllegalArgumentException("missing parameter")));

        List<TelemetryEvent> debug = telemetry.events("debug_run");
        assertEquals(4, debug.size());
        assertEquals(TelemetryEvent.Status.OK, debug.get(2).status());
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, debug.get(0).status());
        assertEquals("run", debug.get(0).meta().get("stage"));
        assertEquals(TelemetryEvent.Status.CANCELLED, debug.get(1).status());
        assertEquals("xquery", debug.get(1).meta().get("language"));
        assertEquals("start", debug.get(3).meta().get("stage"));
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, debug.get(3).status(), "a missing file is the environment");
        assertEquals("NoSuchFileException", debug.get(3).errorCode());
        assertEquals(TelemetryEvent.Status.ERROR, single("xsd_flatten").status());
        assertNotNull(single("xsd_flatten").errorHash());
        assertEquals(3, single("type_usages").fileCount());
        assertEquals("materialize", single("schema_library").meta().get("action"));
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, single("schema_library").status());
        assertEquals(12, single("file_search").fileCount());
        assertEquals(2, single("file_search").errorCount());
        assertEquals(TelemetryEvent.Status.ERROR, single("template_insert").status());
        verify(local).trackFeatureUsed("xslt_debugger");
    }

    @Test
    void failedTransformCarriesErrorCodeAndPhase() {
        UsageEvents.xsltTransformed(1, 0, false, false, "XTSE0010", "compile");

        TelemetryEvent event = single("xslt_transform");
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, event.status(),
                "a stylesheet that does not compile is the user's input, not an app failure");
        assertEquals("XTSE0010", event.errorCode());
        assertEquals("compile", event.meta().get("phase"));
    }

    @Test
    void transformFailureStatusFollowsThePhase() {
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, UsageEvents.xsltStatus(false, "input"));
        assertEquals(TelemetryEvent.Status.ERROR, UsageEvents.xsltStatus(false, "runtime"));
        assertEquals(TelemetryEvent.Status.ERROR, UsageEvents.xsltStatus(false, null));
        assertEquals(TelemetryEvent.Status.OK, UsageEvents.xsltStatus(true, "compile"));
    }

    @Test
    void transformCarriesSourceSizeWhenKnown() {
        UsageEvents.xsltTransformed(1, 0, false, false, "XTDE0640", "runtime", 1234);

        TelemetryEvent event = single("xslt_transform");
        assertEquals(TelemetryEvent.Status.ERROR, event.status());
        assertEquals(1234L, event.inputBytes());
    }

    @Test
    void lineLengthBucketsAreCoarse() {
        assertEquals("<1k", UsageEvents.lineLengthBucket(0));
        assertEquals("<10k", UsageEvents.lineLengthBucket(1_000));
        assertEquals("<100k", UsageEvents.lineLengthBucket(99_999));
        assertEquals(">=100k", UsageEvents.lineLengthBucket(5_000_000));
    }

    @Test
    void successfulTransformCarriesNoErrorClassification() {
        UsageEvents.xsltTransformed(1, 0, true, false, "XTSE0010", "compile");

        TelemetryEvent event = single("xslt_transform");
        assertNull(event.errorCode());
        assertFalse(event.meta().containsKey("phase"));
    }

    @Test
    void batchTransformReportsFileAndFailureCounts() {
        UsageEvents.batchTransformed(false, 3, 1, System.nanoTime());
        UsageEvents.batchTransformed(true, 2, 2, 0);

        TelemetryEvent xslt = single("xslt_transform");
        assertEquals(3, xslt.fileCount());
        assertEquals(1, xslt.errorCount());
        assertEquals(TelemetryEvent.Status.OK, xslt.status());
        assertEquals(Boolean.TRUE, xslt.meta().get("batch"));
        TelemetryEvent xquery = single("xquery");
        assertEquals(TelemetryEvent.Status.ERROR, xquery.status());
        verify(local).trackTransformation();
        verify(local, never()).trackXQueryExecution();
    }

    @Test
    void identifierCheckTellsHowItEnded() {
        UsageEvents.identifierCheck("panel", 40_000_000, 95_000, 120, 4_800, 3, 7, 2, 0, false, List.of());
        TelemetryEvent ok = single("identifier_check");
        assertEquals(TelemetryEvent.Status.OK, ok.status());
        assertEquals("findings", ok.meta().get("result"));
        assertEquals("panel", ok.meta().get("trigger"));
        assertEquals(4_800, ((Number) ok.meta().get("isins")).intValue());
        assertEquals(2, ((Number) ok.meta().get("examples")).intValue());
        assertEquals(7, ok.errorCount());
        assertEquals(95_000L, ok.durationMs());
        assertEquals(40_000_000L, ok.inputBytes());
        assertFalse(ok.meta().containsKey("failed"));
    }

    @Test
    void finDatExCheckNamesTemplateProfilesAndScore() {
        UsageEvents.findatexCheck("panel", "TPT", "V8.0", List.of("SST", "SOLVENCY_II"), 1_200, 900_000, 340, 12, 4, 87, true);
        TelemetryEvent e = single("findatex_check");
        assertEquals(TelemetryEvent.Status.OK, e.status());
        assertEquals("panel", e.meta().get("trigger"));
        assertEquals("TPT", e.meta().get("template"));
        assertEquals("V8.0", e.meta().get("version"));
        assertEquals("SOLVENCY_II,SST", e.meta().get("profiles"), "sorted, fixed words");
        assertEquals(1_200, ((Number) e.meta().get("instruments")).intValue());
        assertEquals(87, ((Number) e.meta().get("score")).intValue());
        assertEquals(4, ((Number) e.meta().get("warnings")).intValue());
        assertEquals(true, e.meta().get("online"));
        assertEquals(12, e.errorCount());
        assertEquals(340L, e.durationMs());
        assertEquals(900_000L, e.inputBytes());
    }

    @Test
    void largeViewerJobsCarryFixedWordsOnly() {
        UsageEvents.largeViewerJob("search", TelemetryEvent.Status.OK, 4_200, 130_000_000_000L, null);
        UsageEvents.largeViewerJob("Reading /secret/path", TelemetryEvent.Status.ERROR, 12, 5,
                new java.io.IOException("SECRET message"));
        List<TelemetryEvent> jobs = telemetry.events("large_viewer_job");
        assertEquals("search", jobs.get(0).meta().get("action"));
        assertEquals(4_200L, jobs.get(0).durationMs());
        assertEquals(130_000_000_000L, jobs.get(0).inputBytes());
        assertEquals("other", jobs.get(1).meta().get("action"));
        assertEquals("java.io.IOException", jobs.get(1).errorCode());

        UsageEvents.largeViewerJob("go_to_xpath", TelemetryEvent.Status.INVALID_INPUT, 1, 5,
                new org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.RequestException(
                        org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.RequestException.Reason.NOT_FOUND,
                        "SECRET message"));
        TelemetryEvent refused = telemetry.events("large_viewer_job").get(2);
        assertEquals("not_found", refused.meta().get("reason"));
        assertFalse(refused.toString().contains("SECRET"), "the message stays out");

        UsageEvents.largeViewerSummary(130_000_000_000L, 2_000_000_000L, 3_600_000,
                java.util.Map.of("children", 40, "search", 2, "My SECRET job", 1), List.of("text", "structure", "SECRET tab"),
                "search", 9_000, 1);
        TelemetryEvent summary = single("large_viewer_summary");
        assertEquals("children:40,other:1,search:2", summary.meta().get("jobs"));
        assertEquals("structure,text", summary.meta().get("tabs"));
        assertEquals("search", summary.meta().get("slowest"));
        assertEquals(9_000L, ((Number) summary.meta().get("slowest_ms")).longValue());
        assertEquals(2_000_000_000L, ((Number) summary.meta().get("rows")).longValue());
        assertEquals(3_600_000L, summary.durationMs());
        assertEquals(1, summary.errorCount());
        assertFalse(telemetry.events().toString().contains("SECRET"), telemetry.events().toString());
    }

    @Test
    void identifierCheckResults() {
        UsageEvents.identifierCheck("menu", 10, 5, 2, 3, 0, 0, 0, 3, false, List.of("ISIN", "ISIN"));
        UsageEvents.identifierCheck("menu", 10, 5, 2, 0, 0, 0, 0, 2, false, List.of("GLEIF"));
        UsageEvents.identifierCheck("validation", 10, 5, 2, 3, 0, 0, 0, 4, true, List.of());
        UsageEvents.identifierCheck("panel", 10, 5, 0, 0, 0, 0, 1, 0, false, List.of());
        List<TelemetryEvent> events = telemetry.events().stream()
                .filter(e -> e.eventType().equals("identifier_check")).toList();
        assertEquals(List.of("partial", "failed", "cancelled", "none"),
                events.stream().map(e -> e.meta().get("result")).toList());
        assertEquals("ISIN", events.get(0).meta().get("failed"), "fixed source words, once each");
        assertEquals(TelemetryEvent.Status.CANCELLED, events.get(2).status());
        assertTrue(events.stream().noneMatch(e -> e.status() == TelemetryEvent.Status.ERROR),
                "a service out of reach is no application error");
    }

    @Test
    void anObservedIdentifierCheckMarksTheSessionAndReportsOnce() {
        var result = new org.fxt.freexmltoolkit.service.finance.IdentifierCheck.Result(1, 2, List.of(),
                List.of(new org.fxt.freexmltoolkit.service.finance.IdentifierCheck.Failure("ISIN", "unreachable")),
                java.util.Map.of(), java.util.Map.of(), 0, 2, false);
        assertSame(result, org.fxt.freexmltoolkit.service.finance.IdentifierCheck.observed("menu", "abc", () -> {
            assertEquals(List.of(SessionMarker.ACTIVITY_ONLINE_LOOKUP), telemetry.sessionActivities(),
                    "marked while it runs");
            return result;
        }));
        assertEquals(List.of(SessionMarker.ACTIVITY_ONLINE_LOOKUP, ""), telemetry.sessionActivities());
        TelemetryEvent e = single("identifier_check");
        assertEquals("partial", e.meta().get("result"));
        assertEquals("ISIN", e.meta().get("failed"));
        assertEquals(3L, e.inputBytes());

        assertThrows(IllegalStateException.class, () -> org.fxt.freexmltoolkit.service.finance.IdentifierCheck.observed(
                "panel", "x", () -> { throw new IllegalStateException("boom"); }));
        assertEquals("", telemetry.sessionActivities().getLast(), "a failing check ends the mark too");
    }

    @Test
    void updateCheckErrorHasErrorStatus() {
        UsageEvents.updateCheck("startup", UsageEvents.UPDATE_ERROR);

        TelemetryEvent e = single("update_check");
        assertEquals(TelemetryEvent.Status.ERROR, e.status());
        assertEquals("error", e.meta().get("result"));
        assertEquals("startup", e.meta().get("trigger"));
    }

    @Test
    void updateCheckErrorCarriesItsReason() {
        UsageEvents.updateCheck("startup", UsageEvents.UPDATE_ERROR, "http_403");
        assertEquals("http_403", single("update_check").meta().get("reason"));
    }

    @Test
    void successfulUpdateCheckHasNoReason() {
        UsageEvents.updateCheck("manual", UsageEvents.UPDATE_UP_TO_DATE, "network");
        assertFalse(single("update_check").meta().containsKey("reason"));
    }

    @Test
    void anUpdateCheckThroughTheReleasePageSaysSo() {
        UsageEvents.updateCheck("startup", UsageEvents.UPDATE_UP_TO_DATE, "via_page");
        TelemetryEvent e = single("update_check");
        assertEquals(TelemetryEvent.Status.OK, e.status());
        assertEquals("page", e.meta().get("via"));
        assertFalse(e.meta().containsKey("reason"));
    }

    @Test
    void fileAssociationFailuresCountOnlyWhenTheyAreTheApplications() {
        UsageEvents.fileAssociations("register", false, "policy_blocked");
        TelemetryEvent blocked = single("file_associations");
        assertEquals(TelemetryEvent.Status.UNSUPPORTED, blocked.status());
        assertEquals("policy_blocked", blocked.meta().get("reason"));
        assertEquals("register", blocked.meta().get("op"));
    }

    @Test
    void anOtherFileAssociationFailureIsAnError() {
        UsageEvents.fileAssociations("register", false, "failed");
        assertEquals(TelemetryEvent.Status.ERROR, single("file_associations").status());
    }

    @Test
    void failedXsdGenerationCarriesItsCode() {
        UsageEvents.xsdGenerated(1, 0, "NullPointerException", false);
        TelemetryEvent e = single("xsd_generate");
        assertEquals(TelemetryEvent.Status.ERROR, e.status());
        assertEquals("NullPointerException", e.errorCode());
    }

    @Test
    void xsdGenerationFromMalformedXmlIsInvalidInput() {
        UsageEvents.xsdGenerated(1, 0, "not_well_formed", true);
        TelemetryEvent e = single("xsd_generate");
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, e.status());
        assertEquals("not_well_formed", e.errorCode());
    }

    @Test
    void serializationErrorsOfAStylesheetAreInvalidInput() {
        // Telemetry 2.5.1: SESU0013 in phase runtime (an unsupported xsl:output version)
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, UsageEvents.xsltStatus(false, "runtime", "SESU0013"));
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, UsageEvents.xsltStatus(false, "runtime", "SEPM0009"));
        assertEquals(TelemetryEvent.Status.ERROR, UsageEvents.xsltStatus(false, "runtime", "XTDE0640"));
        assertEquals(TelemetryEvent.Status.ERROR, UsageEvents.xsltStatus(false, "runtime", null));

        UsageEvents.xsltTransformed(1, 0, false, false, "SESU0013", "runtime");
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, single("xslt_transform").status());
    }

    @Test
    void failedSchemaBindingReportsTheKindOfReference() {
        UsageEvents.schemaBound(DocKind.XML, "declared", false, "unresolved", "http", 0);
        assertEquals("http", single("schema_bind").meta().get("ref_kind"));
    }

    @Test
    void referenceKindNeverCarriesTheLocation() {
        assertEquals("http", UsageEvents.referenceKind("https://example.com/a.xsd"));
        assertEquals("file", UsageEvents.referenceKind("file:///C:/x/a.xsd"));
        assertEquals("file", UsageEvents.referenceKind("C:\\data\\a.xsd"));
        assertEquals("file", UsageEvents.referenceKind("/home/user/a.xsd"));
        assertEquals("file", UsageEvents.referenceKind("\\\\server\\share\\a.xsd"));
        assertEquals("urn", UsageEvents.referenceKind("urn:example:schema"));
        assertEquals("relative", UsageEvents.referenceKind("../schemas/a.xsd"));
        assertEquals("relative", UsageEvents.referenceKind("a.xsd"));
        assertEquals("other", UsageEvents.referenceKind("jar:file:/x.jar!/a.xsd"));
        assertNull(UsageEvents.referenceKind(" "));
    }

    @Test
    void declinedLargeFileIsRecorded() {
        UsageEvents.fileOpenDeclined(DocKind.XML, 300_000_000L, false);
        TelemetryEvent e = single("file_open");
        assertEquals(TelemetryEvent.Status.CANCELLED, e.status());
        assertEquals(300_000_000L, e.inputBytes());
        assertEquals("too_large", e.meta().get("reason"));
        verifyNoInteractions(local);

        UsageEvents.fileOpenDeclined(DocKind.XML, 300_000_000L, true);
        assertEquals(TelemetryEvent.Status.UNSUPPORTED, telemetry.events("file_open").get(1).status());
    }

    @Test
    void binaryFileNotOpenedAsTextIsRecorded() {
        UsageEvents.fileOpenBinary(DocKind.OTHER, "xlsx", "spreadsheet", "import");
        TelemetryEvent e = single("file_open");
        assertEquals(TelemetryEvent.Status.CANCELLED, e.status());
        assertEquals("binary", e.meta().get("reason"));
        assertEquals("spreadsheet", e.meta().get("binary"));
        assertEquals("import", e.meta().get("choice"));
        assertEquals("xlsx", e.meta().get("ext"));
    }

    @Test
    void heapPeakNeverExceedsTheMaximum() {
        UsageEvents.sampleHeap();
        telemetry.trackAppExit(java.time.Duration.ofSeconds(1), UsageEvents.sessionSummary());
        TelemetryEvent e = single("app_exit");
        long peak = ((Number) e.meta().get("heap_peak_mb")).longValue();
        long max = ((Number) e.meta().get("heap_max_mb")).longValue();
        assertTrue(peak >= 64 && peak <= max, "peak " + peak + " max " + max);
    }

    @Test
    void unmeasuredLineLengthIsUnknown() {
        assertEquals("unknown", UsageEvents.lineLengthBucket(-1));
    }

    @Test
    void nullLocalSinkIsTolerated() {
        UsageEvents.setLocalSink(() -> null);

        assertDoesNotThrow(() -> UsageEvents.fileOpened(DocKind.XML, 1, UsageEvents.SOURCE_FILE));
        assertEquals(1, telemetry.events().size(), "telemetry still recorded");
    }

    @Test
    void failingSinksNeverPropagate() {
        UsageEvents.setLocalSink(() -> {
            throw new IllegalStateException("no registry");
        });
        Telemetry.install(new RecordingTelemetryService() {
            @Override
            public void track(String eventType, TelemetryEvent.Category category,
                              java.util.function.Consumer<TelemetryEvent.Builder> customizer) {
                throw new IllegalStateException("broken telemetry");
            }
        });

        assertDoesNotThrow(() -> UsageEvents.validated("xsd", DocKind.XML, 1, 0, null, false));
        assertDoesNotThrow(() -> UsageEvents.fileOpened(null, -1, null));
    }

    @Test
    void localSinkFailureDoesNotSuppressTelemetry() {
        doThrow(new IllegalStateException("disk full")).when(local).trackFileValidation(2);

        assertDoesNotThrow(() -> UsageEvents.validated("xsd", DocKind.XML, 2, 0, null, false));
        assertEquals(1, telemetry.events("validate").size());
    }

    // ------------------------------------------------------------------ M6: quick_fix_offered

    @Test
    void quickFixOfferedIsRecordedOncePerDocument() {
        Object docA = new Object();
        Object docB = new Object();
        UsageEvents.quickFixOffered(docA, DocKind.XML, 3, UsageEvents.QUICK_FIX_VIA_GUTTER);
        UsageEvents.quickFixOffered(docA, DocKind.XML, 5, UsageEvents.QUICK_FIX_VIA_MENU);
        UsageEvents.quickFixOffered(docB, DocKind.XML, 1, UsageEvents.QUICK_FIX_VIA_MENU);

        List<TelemetryEvent> events = telemetry.events("quick_fix_offered");
        assertEquals(2, events.size());
        TelemetryEvent first = events.get(0);
        assertEquals(TelemetryEvent.Category.ACTION, first.category());
        assertEquals(DocKind.XML, first.docKind());
        assertEquals(3, ((Number) first.meta().get("count")).intValue());
        assertEquals("gutter", first.meta().get("via"));
        assertEquals("menu", events.get(1).meta().get("via"));
        assertEquals(2, first.meta().size(), "only count and via, never fix ids or titles");
    }

    @Test
    void quickFixOfferedUsesTheActiveDocument() {
        Object doc = new Object();
        UsageEvents.activeDocumentChanged(doc, DocKind.SCHEMATRON, "text", null, null);
        UsageEvents.quickFixOffered(2, UsageEvents.QUICK_FIX_VIA_MENU);
        UsageEvents.quickFixOffered(doc, DocKind.SCHEMATRON, 2, UsageEvents.QUICK_FIX_VIA_GUTTER);
        assertEquals(DocKind.SCHEMATRON, single("quick_fix_offered").docKind());

        UsageEvents.activeDocumentChanged(new Object(), DocKind.XML, "text", null, null);
        UsageEvents.quickFixOffered(1, UsageEvents.QUICK_FIX_VIA_MENU);
        assertEquals(2, telemetry.events("quick_fix_offered").size(), "another document is offered again");
    }

    @Test
    void quickFixOfferedIgnoresEmptyOffersAndIsNoUserAction() {
        UsageEvents.quickFixOffered(new Object(), DocKind.XML, 0, UsageEvents.QUICK_FIX_VIA_GUTTER);
        assertTrue(telemetry.events("quick_fix_offered").isEmpty());

        UsageEvents.quickFixOffered(null, null, 1, UsageEvents.QUICK_FIX_VIA_MENU);
        UsageEvents.quickFixOffered(null, null, 1, UsageEvents.QUICK_FIX_VIA_MENU);
        assertEquals(1, telemetry.events("quick_fix_offered").size(), "unknown documents share one slot");
        java.util.function.Consumer<TelemetryEvent.Builder> summary = UsageEvents.sessionSummary();
        TelemetryEvent.Builder b = TelemetryEvent.builder("app_exit", TelemetryEvent.Category.LIFECYCLE);
        summary.accept(b);
        assertEquals(0, ((Number) b.metaValue("actions")).intValue());
    }

    @Test
    void quickFixOfferedThrottleResetsWithTheSession() {
        Object doc = new Object();
        UsageEvents.quickFixOffered(doc, DocKind.XML, 1, UsageEvents.QUICK_FIX_VIA_GUTTER);
        UsageEvents.resetSession();
        UsageEvents.quickFixOffered(doc, DocKind.XML, 1, UsageEvents.QUICK_FIX_VIA_GUTTER);
        assertEquals(2, telemetry.events("quick_fix_offered").size());
    }

    @Test
    void spreadsheetExportCarriesItsLayout() {
        UsageEvents.spreadsheetConverted("to_spreadsheet", "xlsx", "table", TelemetryEvent.Status.OK, 0, 10, null);
        UsageEvents.spreadsheetConverted("to_xml", "csv", TelemetryEvent.Status.OK, 0, -1, (Throwable) null);
        List<TelemetryEvent> events = telemetry.events("spreadsheet_convert");
        assertEquals("table", events.get(0).meta().get("layout"));
        assertFalse(events.get(1).meta().containsKey("layout"), "an import reads the layout from the file");
    }
}
