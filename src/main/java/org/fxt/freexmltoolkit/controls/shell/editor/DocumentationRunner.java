package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.File;
import java.util.LinkedHashSet;
import java.util.Set;

import org.fxt.freexmltoolkit.domain.XsdDocumentationData;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.TaskProgressListener;
import org.fxt.freexmltoolkit.service.XsdDocumentationImageService;
import org.fxt.freexmltoolkit.service.XsdDocumentationPdfService;
import org.fxt.freexmltoolkit.service.XsdDocumentationService;
import org.fxt.freexmltoolkit.service.XsdDocumentationWordService;

/**
 * UI-free XSD documentation generation, shared by the Documentation page ({@link DocumentationView})
 * and {@code fxt-cli xsd-doc}: the HTML site from {@link XsdDocumentationService}, PDF and Word from
 * their services fed with the parsed {@link XsdDocumentationData}, all configured by
 * {@link DocumentationOptions}. Diagrams are rendered with Batik and need no JavaFX toolkit.
 *
 * <p>Run off the UI thread — generation walks the whole schema and can be slow.</p>
 */
public final class DocumentationRunner {

    private DocumentationRunner() {
    }

    /**
     * Generates the documentation of {@code xsd}.
     *
     * @param output   the output folder (HTML) or file (PDF, Word)
     * @param options  every generator option
     * @param listener progress of the pipeline steps (nullable)
     * @return whether each declaration was documented once, chosen or because the schema has too many paths
     * @throws Exception when the schema cannot be read or the output cannot be written
     */
    public static boolean generate(File xsd, File output, DocumentationOptions options,
                                TaskProgressListener listener) throws Exception {
        XsdDocumentationService service = new XsdDocumentationService();
        service.setXsdFilePath(xsd.getAbsolutePath());
        service.setMarkdownMode(options.markdown());
        service.setParallelProcessing(options.parallel());
        service.setIncludeTypeDefinitionsInSourceCode(options.typeDefinitionsInSource());
        service.setShowDocumentationInSvg(options.diagramDocumentation());
        service.setShowConstraintsInSvg(options.diagramConstraints());
        service.setShowRootConstraintsInSvg(options.rootConstraints());
        service.setShowConstraintTargets(options.constraintTargets());
        service.setGenerateSvgOverviewPage(options.svgOverview());
        service.setAddMetadataInOutput(options.metadata());
        service.setDeduplicateDataDictionaryByType(options.deduplicateDataDictionary());
        if (options.languages() != null) {
            service.setIncludedLanguages(options.languages()); // before parsing: it filters while reading
        }
        if (options.fallbackLanguage() != null) {
            service.setFallbackLanguage(options.fallbackLanguage());
        }
        if (options.favicon() != null) {
            service.setFaviconPath(options.favicon().getAbsolutePath());
        }
        service.setSiteUrl(options.siteUrl());
        service.setMethod(options.imageFormat());
        if (listener != null) {
            service.setProgressListener(listener);
        }

        service.setElementScope(options.elementScope());
        switch (options.format()) {
            case PDF -> {
                service.processForDocumentation(options.markdown());
                XsdDocumentationPdfService pdf = new XsdDocumentationPdfService();
                if (listener != null) {
                    pdf.setProgressListener(listener);
                }
                if (options.languages() != null) {
                    pdf.setIncludedLanguages(options.languages());
                }
                pdf.setConfig(options.pdf());
                pdf.setDeduplicateDataDictionaryByType(options.deduplicateDataDictionary());
                pdf.setImageService(imageService(service, options));
                pdf.generatePdfDocumentation(output, service.xsdDocumentationData);
            }
            case DOCX -> {
                service.processForDocumentation(options.markdown());
                XsdDocumentationWordService word = new XsdDocumentationWordService();
                if (listener != null) {
                    word.setProgressListener(listener);
                }
                if (options.languages() != null) {
                    word.setIncludedLanguages(options.languages());
                }
                word.setConfig(options.word());
                word.setDeduplicateDataDictionaryByType(options.deduplicateDataDictionary());
                word.setImageService(imageService(service, options));
                word.generateWordDocumentation(output, service.xsdDocumentationData);
            }
            default -> {
                // never delete the user's files: only what an earlier run listed in its manifest
                if (!options.allowNonEmptyFolder() && org.fxt.freexmltoolkit.service.DocumentationOutputFolder.stateOf(output.toPath())
                        == org.fxt.freexmltoolkit.service.DocumentationOutputFolder.State.FOREIGN) {
                    throw new org.fxt.freexmltoolkit.service.DocumentationOutputFolder.FolderNotEmptyException(output.toPath());
                }
                var run = org.fxt.freexmltoolkit.service.DocumentationOutputFolder.prepare(output.toPath());
                service.generateXsdDocumentation(output);
                org.fxt.freexmltoolkit.service.DocumentationOutputFolder.finish(run);
            }
        }
        return service.xsdDocumentationData.isDocumentedByDeclaration();
    }

    /** The diagram renderer of PDF and Word, with the diagram options of the HTML site. */
    private static XsdDocumentationImageService imageService(XsdDocumentationService service,
                                                             DocumentationOptions options) {
        XsdDocumentationImageService images = new XsdDocumentationImageService(
                service.xsdDocumentationData.getExtendedXsdElementMap());
        images.setShowDocumentation(options.diagramDocumentation());
        images.setShowConstraints(options.diagramConstraints());
        images.setShowRootConstraints(options.rootConstraints());
        images.setShowConstraintTargets(options.constraintTargets());
        return images;
    }

    /**
     * The documentation languages ({@code xml:lang}) used in {@code xsd}; "default" stands for
     * documentation without a language.
     */
    public static Set<String> discoverLanguages(File xsd) throws Exception {
        XsdDocumentationService service = new XsdDocumentationService();
        service.setXsdFilePath(xsd.getAbsolutePath());
        return new LinkedHashSet<>(service.readLanguages()); // off the FX thread: started by the page's worker
    }

    /** Generates an HTML documentation site with the default options. @return {@code "OK: <index.html>"} or error. */
    public static String exportHtml(File xsd, File outputDir) {
        String result = run(xsd, outputDir, htmlInAppFolder());
        return result.startsWith("OK:") ? "OK: " + new File(outputDir, "index.html").getAbsolutePath() : result;
    }

    /**
     * Like {@link #exportHtml(File, File)}, reporting each pipeline step as the progress message (the steps cannot
     * be cancelled).
     */
    public static String exportHtml(File xsd, File outputDir, org.fxt.freexmltoolkit.service.progress.Progress progress) {
        if (!xsd.isFile()) {
            return "ERROR: file not found: " + xsd;
        }
        try {
            generate(xsd, outputDir, htmlInAppFolder(), update -> {
                if (update.status() == org.fxt.freexmltoolkit.service.TaskProgressListener.ProgressUpdate.Status.STARTED) {
                    progress.message(I18n.t("DocumentationRunner.step", update.taskName()));
                }
            });
            return "OK: " + new File(outputDir, "index.html").getAbsolutePath();
        } catch (Exception e) {
            return "ERROR: " + (e.getMessage() != null ? e.getMessage() : e.toString());
        }
    }

    /**
     * The default HTML options for {@link #exportHtml}: its callers (the industry extensions) write into
     * folders of their own under the app's data folder, where an interrupted earlier run may have left
     * files without a manifest.
     */
    private static DocumentationOptions htmlInAppFolder() {
        return new DocumentationOptions().format(DocumentationOptions.Format.HTML).allowNonEmptyFolder(true);
    }

    /** Generates a PDF document with the default options. @return {@code "OK: <path>"} or error. */
    public static String exportPdf(File xsd, File outputFile) {
        return run(xsd, outputFile, new DocumentationOptions().format(DocumentationOptions.Format.PDF));
    }

    /** Generates a Word (.docx) document with the default options. @return {@code "OK: <path>"} or error. */
    public static String exportWord(File xsd, File outputFile) {
        return run(xsd, outputFile, new DocumentationOptions().format(DocumentationOptions.Format.DOCX));
    }

    /**
     * {@link #generate} with the result as text.
     *
     * @return {@code "OK: <output>"} or {@code "ERROR: …"}
     */
    public static String run(File xsd, File output, DocumentationOptions options) {
        if (!xsd.isFile()) {
            return "ERROR: file not found: " + xsd;
        }
        try {
            generate(xsd, output, options, null);
            return "OK: " + output.getAbsolutePath();
        } catch (Exception e) {
            return "ERROR: " + (e.getMessage() != null ? e.getMessage() : e.toString());
        }
    }
}
