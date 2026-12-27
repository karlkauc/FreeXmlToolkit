package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.service.XsdDocumentationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * TestFX verification of the main-area documentation generator: full HTML
 * generation with live progress messages, option capture from the form, and
 * the language scan.
 */
@ExtendWith(ApplicationExtension.class)
class DocumentationViewTest {

    private static final String XSD = """
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
              <xs:element name="root">
                <xs:annotation>
                  <xs:documentation xml:lang="en">An English doc.</xs:documentation>
                  <xs:documentation xml:lang="de">Eine deutsche Doku.</xs:documentation>
                </xs:annotation>
                <xs:complexType><xs:sequence>
                  <xs:element name="item" type="xs:string"/>
                </xs:sequence></xs:complexType>
              </xs:element>
            </xs:schema>
            """;

    private DocumentationView view;

    @Start
    void start(Stage stage) {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        view = new DocumentationView(new EditorHost());
        stage.setScene(new Scene(view, 1100, 750));
        stage.show();
    }

    @Test
    void generatesHtmlWithProgressMessages(@TempDir Path tmp) throws Exception {
        Path xsd = tmp.resolve("schema.xsd");
        Files.writeString(xsd, XSD);
        Path out = tmp.resolve("docs");
        Files.createDirectories(out);

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.generate(new DocumentationView.DocOptions(xsd.toFile(), out.toFile(), "HTML",
                    XsdDocumentationService.MarkdownMode.ALL, false, false, true, true, false, false, false, false, "SVG", Set.of(), null, false, null, null));
            return null;
        });
        WaitForAsyncUtils.waitFor(60, TimeUnit.SECONDS,
                () -> view.getStatusText().startsWith("Generated")
                        || view.getStatusText().startsWith("ERROR"));

        assertTrue(view.getStatusText().startsWith("Generated"), view.getStatusText());
        assertTrue(new File(out.toFile(), "index.html").exists(), "HTML site must be written");
        assertFalse(view.progressMessages().isEmpty(),
                "the PROGRESS log must show the pipeline's task messages");
    }

    @Test
    @SuppressWarnings("unchecked")
    void theElementsChoiceReachesTheGeneratorAndAnAutomaticSwitchIsReported(@TempDir Path tmp) throws Exception {
        Path xsd = Files.writeString(tmp.resolve("schema.xsd"), XSD);
        var choice = (javafx.scene.control.ComboBox<String>) view.lookup("#docgen-element-scope");
        assertEquals(java.util.List.of("Automatic", "Every path", "Each declaration once"), choice.getItems());
        assertEquals(XsdDocumentationService.ElementScope.AUTOMATIC, view.currentOptions().elementScope());
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> choice.getSelectionModel().select(2));
        assertEquals(XsdDocumentationService.ElementScope.DECLARATIONS,
                DocumentationView.toRunnerOptions(view.currentOptions()).elementScope());

        System.setProperty(XsdDocumentationService.MAX_ELEMENT_PATHS_PROPERTY, "1");
        try {
            generateHtml(xsd, tmp.resolve("docs"));
            WaitForAsyncUtils.waitFor(60, TimeUnit.SECONDS, () -> view.getStatusText().startsWith("Generated")
                    || view.getStatusText().startsWith("ERROR"));
        } finally {
            System.clearProperty(XsdDocumentationService.MAX_ELEMENT_PATHS_PROPERTY);
        }
        assertTrue(view.getStatusText().contains("each declaration is documented once"), view.getStatusText());
    }

    /** GitHub issue #61: a folder with the user's files is never emptied; the user decides where to write. */
    @Test
    void aFolderWithOtherFilesIsAskedAboutAndNeverEmptied(@TempDir Path tmp) throws Exception {
        Path xsd = tmp.resolve("schema.xsd");
        Files.writeString(xsd, XSD);
        Path desktop = Files.createDirectories(tmp.resolve("desktop"));
        Files.writeString(desktop.resolve("letter.docx"), "mine");
        var previous = DocumentationView.folderPrompt;
        java.util.List<File> asked = new java.util.ArrayList<>();
        try {
            // Cancel: nothing is written
            DocumentationView.folderPrompt = (folder, sub) -> {
                asked.add(folder);
                return DocumentationView.FolderChoice.CANCEL;
            };
            generateHtml(xsd, desktop);
            assertEquals(java.util.List.of(desktop.toFile()), asked);
            assertFalse(Files.exists(desktop.resolve("index.html")));

            // Subfolder: the site goes into desktop/schema-documentation
            DocumentationView.folderPrompt = (folder, sub) -> DocumentationView.FolderChoice.SUBFOLDER;
            generateHtml(xsd, desktop);
            WaitForAsyncUtils.waitFor(60, TimeUnit.SECONDS, () -> view.getStatusText().startsWith("Generated")
                    || view.getStatusText().startsWith("ERROR"));
            assertTrue(view.getStatusText().startsWith("Generated"), view.getStatusText());
            assertTrue(Files.isRegularFile(desktop.resolve("schema-documentation/index.html")));

            // Write here: the site is added, the user's file stays
            DocumentationView.folderPrompt = (folder, sub) -> DocumentationView.FolderChoice.WRITE_HERE;
            generateHtml(xsd, desktop);
            WaitForAsyncUtils.waitFor(60, TimeUnit.SECONDS, () -> Files.isRegularFile(desktop.resolve("index.html"))
                    && !view.getStatusText().startsWith("Generating"));
            assertTrue(view.getStatusText().startsWith("Generated"), view.getStatusText());
            assertEquals("mine", Files.readString(desktop.resolve("letter.docx")));
            assertTrue(Files.exists(desktop.resolve("schema-documentation/index.html")), "the earlier site stays");
        } finally {
            DocumentationView.folderPrompt = previous;
        }
    }

    private void generateHtml(Path xsd, Path out) throws Exception {
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.generate(new DocumentationView.DocOptions(xsd.toFile(), out.toFile(), "HTML",
                    XsdDocumentationService.MarkdownMode.ALL, false, false, true, true, false, false, false, false, "SVG",
                    Set.of(), null, false, null, null));
            return null;
        });
    }

    @Test
    void capturesTheFormOptions(@TempDir Path tmp) throws Exception {
        Path xsd = tmp.resolve("schema.xsd");
        Files.writeString(xsd, XSD);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.setFiles(xsd.toFile(), tmp.toFile());
            return null;
        });
        var options = view.currentOptions();
        assertEquals("HTML", options.format(), "HTML is the default format");
        assertEquals(XsdDocumentationService.MarkdownMode.ALL, options.markdown(),
                "Markdown renderer defaults to rendering all documentation");
        assertTrue(options.openAfter(), "open-after defaults to on");
        assertTrue(options.includeTypeDefs(), "type definitions in source code default to on");
        assertTrue(options.svgOverview(), "the SVG overview page defaults to on");
        assertTrue(options.addMetadata(), "metadata in the output defaults to on");
        assertFalse(options.showDocInSvg(), "documentation in the diagrams defaults to off");
        assertTrue(options.showConstraintsInSvg(), "constraints in the diagrams default to on");
        assertFalse(options.showRootConstraintsInSvg(), "by default only the child boxes list constraints");
        assertFalse(options.showConstraintTargets(), "constraints on their target elements default to off");
        javafx.scene.control.CheckBox constraints = (javafx.scene.control.CheckBox) view.lookup("#docgen-show-constraints");
        javafx.scene.control.CheckBox rootConstraints =
                (javafx.scene.control.CheckBox) view.lookup("#docgen-show-root-constraints");
        assertNotNull(rootConstraints, "the option is on the form");
        assertFalse(rootConstraints.isDisabled());
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            constraints.setSelected(false);
            return null;
        });
        assertTrue(rootConstraints.isDisabled(), "no say over the page's own box while no box lists constraints");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            constraints.setSelected(true);
            return null;
        });
        assertNotNull(view.lookup("#docgen-show-constraints"), "the option is on the form");
        assertEquals("SVG", options.imageFormat());
        assertEquals(xsd.toFile(), options.xsd());
        assertNull(options.favicon(), "no favicon by default");

        Path favicon = tmp.resolve("logo.png");
        Files.writeString(favicon, "stub");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.setFavicon(favicon.toFile());
            return null;
        });
        assertEquals(favicon.toFile(), view.currentOptions().favicon(),
                "the chosen favicon must flow into the generation options");
    }

    @Test
    void scansTheDocumentationLanguages(@TempDir Path tmp) throws Exception {
        Path xsd = tmp.resolve("schema.xsd");
        Files.writeString(xsd, XSD);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.setFiles(xsd.toFile(), null);
            view.scanLanguages();
            return null;
        });
        // Read the form on the FX thread: the scan fills the language list there
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> !view.currentOptions().languages().isEmpty()));

        Set<String> languages = WaitForAsyncUtils.waitForAsyncFx(2000, () -> view.currentOptions().languages());
        assertTrue(languages.contains("en") && languages.contains("de"),
                "both documentation languages must be discovered: " + languages);
    }

    @Test
    void generatesPdfWithDetailOptions(@TempDir Path tmp) throws Exception {
        Path xsd = tmp.resolve("schema.xsd");
        Files.writeString(xsd, XSD);
        Path out = tmp.resolve("doc.pdf");

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.generate(new DocumentationView.DocOptions(xsd.toFile(), out.toFile(), "PDF",
                    XsdDocumentationService.MarkdownMode.ALL, false, false, true, true, false, false, false, false, "SVG", Set.of(), null, false, null,
                    new DocumentationView.FormatOptions("Letter", true, false, true, true,
                            false, false, "Professional", "Draft", true, true, "Off", false)));
            return null;
        });
        WaitForAsyncUtils.waitFor(60, TimeUnit.SECONDS,
                () -> view.getStatusText().startsWith("Generated")
                        || view.getStatusText().startsWith("ERROR"));

        assertTrue(view.getStatusText().startsWith("Generated"), view.getStatusText());
        assertTrue(Files.size(out) > 0, "the PDF must be written with the detail options applied");
    }

    @Test
    void formatOptionsSectionFollowsTheFormat() {
        WaitForAsyncUtils.waitForFxEvents();
        assertFalse(view.formatOptionsBoxForTests().isVisible(),
                "HTML (default) has no PDF/Word detail options");

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.selectFormat("PDF");
            return null;
        });
        assertTrue(view.formatOptionsBoxForTests().isVisible(), "PDF shows the options section");
        assertTrue(view.pageSizeChoices().contains("A3"), "PDF offers A3");

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.selectFormat("Word");
            return null;
        });
        assertTrue(view.formatOptionsBoxForTests().isVisible(), "Word shows the options section");
        assertFalse(view.pageSizeChoices().contains("A3"), "Word has no A3 page size");
    }

    @Test
    void formatOptionsFlowIntoTheCapture() {
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.selectFormat("PDF");
            view.formatOptionsBoxForTests().lookupAll(".check-box").stream()
                    .filter(n -> n instanceof javafx.scene.control.CheckBox cb
                            && "Table of contents".equals(cb.getText()))
                    .forEach(n -> ((javafx.scene.control.CheckBox) n).setSelected(false));
            ((javafx.scene.control.ToggleButton) view.formatOptionsBoxForTests()
                    .lookupAll(".fxt-seg").stream()
                    .filter(n -> "Landscape".equals(((javafx.scene.control.ToggleButton) n).getText()))
                    .findFirst().orElseThrow()).setSelected(true);
            return null;
        });

        var format = view.currentOptions().formatOptions();
        assertTrue(format.landscape(), "the orientation choice must be captured");
        assertFalse(format.toc(), "the TOC choice must be captured");
        assertEquals("A4", format.pageSize());
        assertEquals("None", format.watermark());
        assertTrue(format.pageNumbers() && format.bookmarks(), "PDF extras default to on");
        assertTrue(format.elementDiagrams(), "element diagrams default to on");
        assertEquals("One section per declaration", format.elementReference(), "the element reference defaults to declarations");
    }

    @Test
    void refusesToGenerateWithoutOutput(@TempDir Path tmp) throws Exception {
        Path xsd = tmp.resolve("schema.xsd");
        Files.writeString(xsd, XSD);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.generate(new DocumentationView.DocOptions(xsd.toFile(), null, "HTML",
                    XsdDocumentationService.MarkdownMode.ALL, false, false, true, true, false, false, false, false, "SVG", Set.of(), null, false, null, null));
            return null;
        });
        WaitForAsyncUtils.waitForFxEvents();
        assertTrue(view.getStatusText().contains("output"), view.getStatusText());
    }

    @Test
    void pdfOptionBoxesShowTranslatedNamesButKeepTheConfigurationValues() {
        var converter = DocumentationView.translated("DocumentationView.watermark.",
                org.fxt.freexmltoolkit.domain.PdfDocumentationConfig.Watermark.values(),
                org.fxt.freexmltoolkit.domain.PdfDocumentationConfig.Watermark::getDisplayName);
        String shown = converter.toString("Internal Use Only");
        assertEquals(org.fxt.freexmltoolkit.i18n.I18n.t("DocumentationView.watermark.INTERNAL_USE_ONLY"), shown);
        assertEquals("Internal Use Only", converter.fromString(shown));
        assertEquals("something else", converter.toString("something else"));
        for (var mark : org.fxt.freexmltoolkit.domain.PdfDocumentationConfig.Watermark.values()) {
            assertFalse(org.fxt.freexmltoolkit.i18n.I18n.t("DocumentationView.watermark." + mark.name()).isBlank());
        }
    }
}
