package org.fxt.freexmltoolkit.plugins.findatex;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.stream.Stream;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding.Severity;
import org.fxt.freexmltoolkit.service.progress.Progress;

/**
 * Checks FinDatEx template files from disk, one or a whole folder: the UI-free workhorse behind
 * {@code fxt-cli findatex} and the panel's "Check Folder…". Workbooks are read directly, text files as UTF-8,
 * UTF-16 or Windows-1252.
 */
public final class FinDatExRunner {

    /** How a file's check ended. */
    public enum Status {
        /** The file is a template file and was checked */
        CHECKED,
        /** The file is no template file (no version field found) */
        SKIPPED,
        /** The file could not be read */
        FAILED
    }

    /**
     * What to hold the files against.
     *
     * @param template the template every file is said to be (its columns may then be named by bare field
     *                 numbers), or {@code null} to recognise each file by its version field
     * @param profiles per template the profile codes to check ({@code null} from the function: the template's
     *                 default)
     * @param online   whether to ask GLEIF and ESMA FIRDS / OpenFIGI about the identifiers
     */
    public record Options(FinDatExTemplates.Template template,
                          Function<FinDatExTemplates.Template, List<String>> profiles, boolean online) {

        /** @return options that recognise each file and check its template's default profiles, offline */
        public static Options defaults() {
            return new Options(null, t -> null, false);
        }

        /** @return options with the same profile codes for every template (those a template lacks are left out) */
        public static Options of(FinDatExTemplates.Template template, Collection<String> profiles, boolean online) {
            List<String> codes = profiles == null || profiles.isEmpty() ? null : List.copyOf(profiles);
            return new Options(template, t -> codes, online);
        }
    }

    /**
     * The outcome of one file.
     *
     * @param path    the file
     * @param status  how the check ended
     * @param message why the file was skipped or failed, or what the online lookups could not do; else {@code ""}
     * @param result  the check's result, or {@code null} when the file was not checked
     * @param score   its quality score, or {@code null}
     * @param millis  how long reading and checking took
     */
    public record FileResult(Path path, Status status, String message, FinDatExCheck.Result result,
                             FinDatExScore score, long millis) {

        /** @return the number of findings of a severity, 0 for a file that was not checked */
        public long count(Severity severity) {
            return result == null ? 0 : result.count(severity);
        }

        /** @return the file's name */
        public String name() {
            return String.valueOf(path.getFileName());
        }
    }

    private FinDatExRunner() {
    }

    /** @return whether a file's name is one the folder check looks at: CSV, text or an Excel workbook */
    public static boolean isCandidate(Path file) {
        String name = String.valueOf(file.getFileName()).toLowerCase(Locale.ROOT);
        // Excel's lock files and our own reports are no deliveries
        if (name.startsWith("~$") || name.startsWith(".") || name.endsWith("-findatex-report.xlsx")
                || name.endsWith("findatex-batch-report.xlsx")) {
            return false;
        }
        return name.endsWith(".csv") || name.endsWith(".txt") || name.endsWith(".tsv") || FinDatExWorkbook.isWorkbook(file);
    }

    /**
     * @param inputs    files and folders
     * @param recursive whether to descend into sub-folders
     * @return the files to check: every given file, and of a folder its CSV, text and Excel files by name
     */
    public static List<Path> collect(List<Path> inputs, boolean recursive) throws IOException {
        List<Path> files = new ArrayList<>();
        for (Path input : inputs) {
            if (Files.isDirectory(input)) {
                try (Stream<Path> found = Files.walk(input, recursive ? Integer.MAX_VALUE : 1)) {
                    found.filter(Files::isRegularFile).filter(FinDatExRunner::isCandidate).sorted().forEach(files::add);
                }
            } else {
                files.add(input);
            }
        }
        return files;
    }

    /** Reads and checks one file; never throws for a file's own faults. */
    public static FileResult check(Path file, Options options, Progress progress) {
        long started = System.nanoTime();
        FinDatExFile read;
        try {
            read = FinDatExFile.read(file, options.template()).orElse(null);
        } catch (IOException | RuntimeException e) {
            return new FileResult(file, Status.FAILED, e.getMessage() == null ? e.toString() : e.getMessage(), null,
                    null, millis(started));
        }
        if (read == null) {
            return new FileResult(file, Status.SKIPPED, I18n.t("FinDatEx.file.unknown"), null, null, millis(started));
        }
        FinDatExCheck.Result result = FinDatExCheck.run(read, options.profiles().apply(read.template()));
        String message = "";
        if (options.online()) {
            FinDatExOnline.Outcome outcome = FinDatExOnline.check(read, progress);
            result = FinDatExCheck.withOnline(result, outcome.findings());
            message = String.join("; ", outcome.failures());
        }
        return new FileResult(file, Status.CHECKED, message, result, FinDatExScore.of(result), millis(started));
    }

    /** Checks the files one after the other, reporting each to the progress; stops when it is cancelled. */
    public static List<FileResult> checkAll(List<Path> files, Options options, Progress progress) {
        List<FileResult> results = new ArrayList<>(files.size());
        for (int i = 0; i < files.size(); i++) {
            progress.checkCancelled();
            progress.message(I18n.t("FinDatExPlugin.batch.file", i + 1, files.size(), files.get(i).getFileName()));
            progress.progress(i, files.size());
            results.add(check(files.get(i), options, progress));
        }
        progress.progress(files.size(), files.size());
        return results;
    }

    /** @return one line saying where and what a finding is ({@code Row 3 (ISIN): FIELD "value": message.}) */
    public static String describe(FinDatExFile file, FinDatExFinding finding) {
        return FinDatExValidator.text(file, finding);
    }

    private static long millis(long started) {
        return (System.nanoTime() - started) / 1_000_000;
    }
}
