package org.fxt.freexmltoolkit.service.largefile;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.Node;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.Step;
import org.fxt.freexmltoolkit.service.progress.Progress;

/**
 * The records of a large XML file that match an XPath condition, read as a stream - what
 * {@code fxt-cli query --records} runs: the children of the element at a path are tested one at a time
 * ({@link LargeRecordFilter#xpath}) and the matching ones written byte for byte, or only counted. The row
 * index and the structure index come from the cache when the viewer (or an earlier run) made them, and
 * are stored there otherwise; with the structure index the records are read on several threads.
 */
public final class LargeRecordQuery {

    /** The page size of the checkpoints the viewer uses, so both share the cached structure index. */
    static final int PAGE = 1000;

    /**
     * The outcome.
     *
     * @param matched the records that match
     * @param scanned the records tested
     * @param skipped the records that could not be tested (larger than the XPath record limit, or not
     *                well-formed on their own)
     * @param parent  the XPath of the element whose children were tested
     */
    public record Result(long matched, long scanned, long skipped, String parent) {
    }

    private LargeRecordQuery() {
    }

    /**
     * Runs the query.
     *
     * @param recordsPath the element whose children are the records, as names from the root with optional
     *                    positions ({@code /shop/orders} or {@code /db/table[2]})
     * @param condition   an XPath 3.1 expression evaluated with each record as the context item
     * @param output      gives, for the file's charset, the stream that receives each matching record (its
     *                    bytes as in the file) followed by a newline, flushed after each batch; {@code null}
     *                    only counts
     * @param cache       the index cache (may be {@code null})
     * @throws IllegalArgumentException when the path matches nothing or the expression does not compile
     *                                  (message = the reason)
     */
    public static Result run(Path file, String recordsPath, String condition,
                             java.util.function.Function<java.nio.charset.Charset, OutputStream> output, int threads,
                             LargeFileIndexCache cache, Progress progress) throws IOException {
        Progress report = progress == null ? Progress.NONE : progress;
        long size = java.nio.file.Files.size(file);
        report.message("Indexing " + file.getFileName());
        try (LargeFileIndex index = LargeFileIndex.open(file, cache, done -> report.progress(done, size),
                report::isCancelled)) {
            OutputStream out = output == null ? null : output.apply(index.charset()); // NOPMD - the caller owns the output stream
            LargeXmlStructure structure = new LargeXmlStructure(index);
            report.message("Reading the structure of " + file.getFileName());
            structure.setCheckpoints(LargeXmlCheckpoints.open(structure, cache, LargeXmlCheckpoints.DEFAULT_INTERVAL,
                    PAGE, report::isCancelled, done -> report.progress(done, size)));
            List<Node> chain = elements(structure, recordsPath);
            Node parent = chain.getLast();
            List<Node> ancestors = new ArrayList<>(chain.subList(0, chain.size() - 1));
            Predicate<Node> filter = LargeRecordFilter.xpath(structure, parent, ancestors, condition);
            IOException[] failure = new IOException[1];
            report.message("Testing the records of " + parent.xpath());
            LargeRecordFilter.Result result = LargeRecordFilter.run(structure, parent, filter,
                    out == null ? 0 : LargeRecordFilter.STREAM, out == null ? null : batch -> {
                        for (Node match : batch) {
                            if (failure[0] != null) {
                                return;
                            }
                            try {
                                LargeRecordFilter.copy(index, match.start(), match.end(), out);
                                out.write('\n');
                            } catch (IOException e) {
                                failure[0] = e;
                            }
                        }
                        try {
                            out.flush();
                        } catch (IOException e) {
                            failure[0] = e;
                        }
                    }, report::isCancelled, done -> report.progress(done - parent.start(), parent.end() - parent.start()),
                    Math.max(1, threads));
            if (failure[0] != null) {
                throw failure[0];
            }
            if (out != null) {
                out.flush();
            }
            return new Result(result.matched(), result.scanned(), result.skipped(), parent.xpath());
        }
    }

    /** @return the elements from the root down to the one at {@code path} */
    static List<Node> elements(LargeXmlStructure structure, String path) throws IOException {
        List<Step> steps = structure.resolve(path, PAGE, null, null);
        List<Node> chain = new ArrayList<>();
        Node current = structure.root();
        chain.add(current);
        for (Step step : steps.subList(1, steps.size())) {
            current = structure.childAt(current, step);
            chain.add(current);
        }
        return chain;
    }
}
