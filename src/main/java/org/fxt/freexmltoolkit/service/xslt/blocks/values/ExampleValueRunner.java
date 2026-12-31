package org.fxt.freexmltoolkit.service.xslt.blocks.values;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import org.fxt.freexmltoolkit.service.XsltTransformationEngine;
import org.fxt.freexmltoolkit.service.XsltTransformationEngine.OutputFormat;
import org.fxt.freexmltoolkit.service.XsltTransformationEngine.SandboxedTransformation;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValues.Status;

/**
 * Runs a copy of a stylesheet with probes over an example input and returns what its blocks gave. The run is sandboxed: it
 * writes nothing, has no network and reads only in the folders of the stylesheet and the input.
 */
public final class ExampleValueRunner {

    /** After this time a run is stopped. */
    public static final Duration LIMIT = Duration.ofSeconds(5);

    private ExampleValueRunner() {
    }

    /**
     * @param tree          the blocks of the stylesheet, with a root
     * @param stylesheetUri where the stylesheet lies, or {@code null}
     * @param inputUri      where the input lies, or {@code null}
     * @param format        how the result is serialized; some stylesheets only run with the one they declare
     */
    public record Request(XsltBlockTree tree, String stylesheetUri, String input, String inputUri,
                          Map<String, Object> parameters, OutputFormat format) {
    }

    /**
     * Not for the FX thread.
     *
     * @param stop asked again and again; {@code true} ends the run, the values up to there are returned
     */
    public static ExampleValues run(Request request, BooleanSupplier stop) {
        return run(request, stop, LIMIT);
    }

    static ExampleValues run(Request request, BooleanSupplier stop, Duration limit) {
        ProbeInstrumenter.Instrumented copy = ProbeInstrumenter.instrument(request.tree());
        ProbeCollector collector = new ProbeCollector(copy);
        SandboxedTransformation run = XsltTransformationEngine.getInstance().transformSandboxed(request.input(),
                request.inputUri(), copy.text(), request.stylesheetUri(), request.parameters(), request.format(), limit,
                folders(request), collector::accept, () -> collector.isFull() || stop.getAsBoolean());
        boolean success = run.result().isSuccess();
        Status status = success ? Status.DONE : run.timedOut() || collector.isFull() ? Status.LIMIT : Status.FAILED;
        String message = status == Status.FAILED ? String.valueOf(run.result().getErrorMessage()) : "";
        int line = status != Status.FAILED ? 0 : Math.max(0, run.result().getErrorLine());
        return new ExampleValues(request.tree(), status, message, line, collector.passes(), collector.tallies(),
                copy.loops());
    }

    private static List<Path> folders(Request request) {
        List<Path> folders = new ArrayList<>();
        for (String uri : new String[] {request.stylesheetUri(), request.inputUri()}) {
            if (uri != null && uri.startsWith("file:")) {
                Path folder = Path.of(URI.create(uri)).getParent();
                if (folder != null && Files.isDirectory(folder)) {
                    folders.add(folder);
                }
            }
        }
        return folders;
    }
}
