package org.fxt.freexmltoolkit.controls.shell.editor.debug;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.fxt.freexmltoolkit.service.XsltTransformationEngine.OutputFormat;

/**
 * UI-free multi-file transform runner: applies one stylesheet / XQuery to each XML file
 * independently, collecting a {@link BatchFileResult} per file. Run off the UI thread.
 */
public final class BatchTransformRunner {

    private BatchTransformRunner() {
    }

    private static List<BatchFileResult> runBatch(List<File> files,
            org.fxt.freexmltoolkit.service.ExecutionStats.OperationType operationType,
            java.util.function.BiFunction<File, String, org.fxt.freexmltoolkit.service.XsltTransformationResult> perFile) {
        long t0 = System.nanoTime();
        List<BatchFileResult> results = new ArrayList<>();
        for (File file : files) {
            // One execution-statistics entry per file — mass transformations are the
            // main sizing scenario for server/cloud offloading.
            var probe = org.fxt.freexmltoolkit.service.ExecutionStatsService.getInstance()
                    .begin(operationType, file.getName() + " (batch)");
            try {
                String xml = org.fxt.freexmltoolkit.controls.shell.editor.search.EncodingSniffer.load(file.toPath()).text();
                org.fxt.freexmltoolkit.service.XsltTransformationResult r = perFile.apply(file, xml);
                boolean ok = r.isSuccess();
                if (ok) {
                    probe.phase("Compile", r.getCompilationTime());
                    probe.phase("Transform", r.getTransformationTime());
                }
                long ms = probe.finish(xml.length(), ok ? r.getOutputContent().length() : -1, ok,
                        ok ? "" : r.getErrorMessage());
                results.add(new BatchFileResult(file, ok ? r.getOutputContent() : null, ok,
                        ok ? null : r.getErrorMessage(), ms));
            } catch (Exception e) {
                long ms = probe.finish(-1, -1, false, String.valueOf(e.getMessage()));
                results.add(new BatchFileResult(file, null, false, "ERROR: " + e.getMessage(), ms));
            }
        }
        org.fxt.freexmltoolkit.service.telemetry.UsageEvents.batchTransformed(
                operationType == org.fxt.freexmltoolkit.service.ExecutionStats.OperationType.XQUERY,
                results.size(), (int) results.stream().filter(r -> !r.ok()).count(), t0);
        return results;
    }

    /** Applies {@code xsltContent} to every file; errors are captured per file, never thrown. */
    public static List<BatchFileResult> runXsltBatch(List<File> files, String xsltContent,
            Map<String, Object> parameters, OutputFormat format) {
        return runXsltBatch(files, xsltContent, null, parameters, format);
    }

    /**
     * As {@link #runXsltBatch(List, String, Map, OutputFormat)} for a stylesheet read from a file:
     * {@code xsltSystemId} (its {@code file:} URI, or {@code null}) lets relative
     * {@code xsl:import}/{@code xsl:include} hrefs resolve against the stylesheet's folder; each
     * input is run under its own file URI, so relative URIs in it resolve against its folder.
     */
    public static List<BatchFileResult> runXsltBatch(List<File> files, String xsltContent, String xsltSystemId,
            Map<String, Object> parameters, OutputFormat format) {
        return runXsltBatch(files, xsltContent, xsltSystemId, parameters, format, null);
    }

    /**
     * As {@link #runXsltBatch(List, String, String, Map, OutputFormat)} on an external XSLT processor (one process per
     * file; {@code null} = Saxon HE).
     */
    public static List<BatchFileResult> runXsltBatch(List<File> files, String xsltContent, String xsltSystemId,
            Map<String, Object> parameters, OutputFormat format,
            org.fxt.freexmltoolkit.service.xsltproc.XsltProcessorConfig processor) {
        if (processor != null) {
            return runBatch(files, org.fxt.freexmltoolkit.service.ExecutionStats.OperationType.XSLT,
                    (file, xml) -> org.fxt.freexmltoolkit.controls.shell.editor.TransformRunner.xsltTransformResult(
                            xml, file.toURI().toString(), xsltContent, xsltSystemId, parameters, format, null, processor));
        }
        return runBatch(files, org.fxt.freexmltoolkit.service.ExecutionStats.OperationType.XSLT,
                (file, xml) -> org.fxt.freexmltoolkit.service.XsltTransformationEngine.getInstance()
                        .transform(xml, xsltContent, xsltSystemId, file.toURI().toString(), parameters, format));
    }

    /** Runs {@code xqueryContent} against every file's context independently. */
    public static List<BatchFileResult> runXQueryBatch(List<File> files, String xqueryContent,
            Map<String, Object> externalVariables, OutputFormat format) {
        return runXQueryBatch(files, xqueryContent, null, externalVariables, format);
    }

    /**
     * As {@link #runXQueryBatch(List, String, Map, OutputFormat)} for a query read from a file:
     * {@code querySystemId} (its {@code file:} URI, or {@code null}) lets relative
     * {@code import module} locations resolve against the query's folder; each input is run under
     * its own file URI.
     */
    public static List<BatchFileResult> runXQueryBatch(List<File> files, String xqueryContent, String querySystemId,
            Map<String, Object> externalVariables, OutputFormat format) {
        return runBatch(files, org.fxt.freexmltoolkit.service.ExecutionStats.OperationType.XQUERY,
                (file, xml) -> org.fxt.freexmltoolkit.service.XsltTransformationEngine.getInstance()
                        .transformXQuery(xml, file.toURI().toString(), xqueryContent, querySystemId,
                                externalVariables, format));
    }

    /**
     * Writes each successful result to {@code targetDir} as {@code <basename>.<extension>}.
     *
     * @return the number of files written
     */
    public static int writeAll(List<BatchFileResult> results, Path targetDir, String extension) {
        int written = 0;
        java.util.Set<String> used = new java.util.HashSet<>();
        for (BatchFileResult r : results) {
            if (!r.ok() || r.output() == null) {
                continue;
            }
            String base = r.file().getName().replaceFirst("\\.[^.]+$", "");
            String name = base;
            int n = 1;
            while (!used.add(name + "." + extension)) {
                name = base + "_" + (n++);
            }
            try {
                Files.writeString(targetDir.resolve(name + "." + extension), r.output(),
                        StandardCharsets.UTF_8);
                written++;
            } catch (Exception ignored) {
                // skip unwritable files; caller reports the written count
            }
        }
        return written;
    }
}
