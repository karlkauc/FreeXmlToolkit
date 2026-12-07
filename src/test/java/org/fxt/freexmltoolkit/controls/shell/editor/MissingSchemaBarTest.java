package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.SchemaLibraryService;
import org.fxt.freexmltoolkit.service.SchemaLibraryServiceImpl;
import org.fxt.freexmltoolkit.service.SchemaResourceCache;
import org.fxt.freexmltoolkit.service.XmlService.SchemaLoadReason;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * A schema the document refers to that was not found: a bar above the document says which and why, and loads it
 * with one click - no dialog (before: only "XSD error" in the status bar, "no schema bound" after validating).
 */
@ExtendWith(ApplicationExtension.class)
class MissingSchemaBarTest {

    private static final String XSD = """
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
              <xs:element name="probeRoot" type="xs:string"/>
            </xs:schema>
            """;

    private static final String DOC = """
            <probeRoot xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                       xsi:noNamespaceSchemaLocation="missing.xsd">x</probeRoot>
            """;

    private EditorHost host;
    private SchemaLibraryServiceImpl library;

    @Start
    void start(Stage stage) {
        ServiceRegistry.initialize();
        host = new EditorHost();
        stage.setScene(new Scene(host, 1000, 600));
        stage.show();
    }

    @AfterEach
    void tearDown() {
        EditorMissingSchema.setFileChooser(null);
        ServiceRegistry.reset();
    }

    private void isolatedLibrary(Path dir) {
        library = new SchemaLibraryServiceImpl(dir.resolve("lib.json"), new SchemaResourceCache(dir.resolve("cache")),
                () -> new ByteArrayInputStream("{\"version\":1,\"entries\":[]}".getBytes()));
        ServiceRegistry.register(SchemaLibraryService.class, library);
    }

    private MissingSchemaBar openAndAwaitBar(Path xml) throws Exception {
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xml));
        WaitForAsyncUtils.waitFor(12, TimeUnit.SECONDS, () -> host.lookup("#missing-schema-bar") != null);
        return (MissingSchemaBar) WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.lookup("#missing-schema-bar"));
    }

    @Test
    void theBarNamesTheMissingSchemaAndLocatingItRemembersIt(@TempDir Path tmp) throws Exception {
        isolatedLibrary(tmp);
        Path xml = Files.writeString(tmp.resolve("doc.xml"), DOC);
        MissingSchemaBar bar = openAndAwaitBar(xml);

        assertTrue(bar.messageForTesting().contains("missing.xsd"), bar.messageForTesting());
        MissingSchema missing = WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.activeMissingSchemaProperty().get());
        assertEquals("missing.xsd", missing.location());
        assertEquals(tmp.resolve("missing.xsd").toAbsolutePath(), missing.triedPath());
        assertEquals(SchemaLoadReason.NOT_FOUND, missing.reason());
        assertEquals(2, missing.line(), "the line of the reference");
        assertEquals(EditorHost.SchemaStatus.ERROR, host.activeSchemaStatusProperty().get());

        // "Locate File…": the chooser starts where the file was looked for, with its name
        Path real = Files.writeString(Files.createDirectories(tmp.resolve("schemas")).resolve("real.xsd"), XSD);
        String[] asked = new String[2];
        EditorMissingSchema.setFileChooser((chooser, owner) -> {
            asked[0] = chooser.getInitialFileName();
            asked[1] = String.valueOf(chooser.getInitialDirectory());
            return real.toFile();
        });
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            bar.onLocate();
            return null;
        });
        assertEquals("missing.xsd", asked[0]);
        assertEquals(tmp.toFile().toString(), asked[1]);
        WaitForAsyncUtils.waitFor(12, TimeUnit.SECONDS,
                () -> host.activeSchemaStatusProperty().get() == EditorHost.SchemaStatus.READY);
        WaitForAsyncUtils.waitForFxEvents();
        assertNull(WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.lookup("#missing-schema-bar")), "gone");
        assertNull(host.activeMissingSchemaProperty().get());
        assertTrue(library.getEntries().stream().anyMatch(e -> "probeRoot".equals(e.rootElement())
                && e.location().equals(real.toFile().getAbsolutePath())), "remembered in the Schema Library");

        // the next document with the same reference binds by itself, no bar
        Path other = Files.writeString(Files.createDirectories(tmp.resolve("other")).resolve("doc2.xml"), DOC);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(other));
        WaitForAsyncUtils.waitFor(12, TimeUnit.SECONDS, () -> host.getActiveDocument()
                .map(d -> other.equals(d.getPath())).orElse(false)
                && host.activeSchemaStatusProperty().get() == EditorHost.SchemaStatus.READY);
        assertNull(WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.lookup("#missing-schema-bar")));
    }

    @Test
    void closingTheBarKeepsItClosedForTheSameReferenceAndValidationSaysWhy(@TempDir Path tmp) throws Exception {
        isolatedLibrary(tmp);
        Path xml = Files.writeString(tmp.resolve("doc.xml"), DOC);
        MissingSchemaBar bar = openAndAwaitBar(xml);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            bar.onDismiss();
            return null;
        });
        assertNull(WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.lookup("#missing-schema-bar")));
        assertNotNull(host.activeMissingSchemaProperty().get(), "still missing: the status bar keeps saying it");

        // a validation result names the missing schema and lists it in PROBLEMS
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            host.publishValidation(host.validationTarget(), EditorHost.ValidationState.VALID, 0, "Valid", List.of());
            return null;
        });
        assertTrue(host.validationStatusProperty().get().summary().contains("missing.xsd"),
                host.validationStatusProperty().get().summary());
        var problem = WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.getActiveProblems().getFirst());
        assertEquals(ProblemCategory.SCHEMA_NOT_FOUND, problem.category());
        assertEquals(2, problem.line());

        // the status bar brings the bar back
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.showMissingSchemaBar()));
        assertNotNull(WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.lookup("#missing-schema-bar")));
    }

    @Test
    void aLongLineBarAndTheMissingSchemaBarStandTogether(@TempDir Path tmp) throws Exception {
        isolatedLibrary(tmp);
        String longLine = "<a>" + "x".repeat(LongLines.THRESHOLD + 10) + "</a>";
        Path xml = Files.writeString(tmp.resolve("long.xml"), """
                <probeRoot xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                           xsi:noNamespaceSchemaLocation="missing.xsd">%s</probeRoot>
                """.formatted(longLine));
        openAndAwaitBar(xml);
        WaitForAsyncUtils.waitFor(12, TimeUnit.SECONDS, () -> host.lookup("#long-line-bar") != null);
        Node schemaBar = WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.lookup("#missing-schema-bar"));
        assertNotNull(schemaBar, "both bars are shown");
    }
}
