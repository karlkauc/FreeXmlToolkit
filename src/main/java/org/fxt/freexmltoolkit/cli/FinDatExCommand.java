package org.fxt.freexmltoolkit.cli;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;

import org.fxt.freexmltoolkit.plugins.findatex.FinDatExCheck;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding.Severity;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExOnline;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExReport;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExRunner;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExRunner.FileResult;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExRunner.Status;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExScore;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExTemplates;
import org.fxt.freexmltoolkit.service.progress.Progress;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

/** {@code fxt-cli findatex}: checks FinDatEx template files (EMT, EET, EPT, TPT; CSV or Excel), one or a folder. */
@Command(name = "findatex",
        mixinStandardHelpOptions = true,
        header = "Check FinDatEx template files (EMT, EET, EPT, TPT; CSV or Excel) against fields, profiles and rules.",
        description = {
                "Checks every given file - and every CSV, text and Excel file of a given folder - against the field "
                        + "definitions of its template, the mandatory and conditional fields of the profiles and the "
                        + "cross-field rules, and prints the findings with a quality score. A file is recognised by its "
                        + "version field; files of a folder that are no template files are skipped. Exit code 1 when a "
                        + "file has errors, 3 when a file could not be read or none is a template file."
        },
        footerHeading = "%nExamples:%n",
        footer = {
                "  # One TPT delivery for a Solvency II insurer",
                "  fxt-cli findatex tpt.xlsx --profile SOLVENCY_II",
                "",
                "  # A folder of deliveries, one Excel report for all of them",
                "  fxt-cli findatex deliveries/ --report findatex-batch-report.xlsx",
                "",
                "  # With GLEIF and ESMA FIRDS lookups, as JSON",
                "  fxt-cli findatex emt.csv --online -f json",
                "",
                "  # A file whose columns are named by field numbers only",
                "  fxt-cli findatex positions.csv --template TPT --template-version V7.0"
        },
        sortOptions = false)
final class FinDatExCommand implements Callable<Integer> {

    @Spec
    CommandLine.Model.CommandSpec spec;

    @Parameters(arity = "1..*", paramLabel = "FILE|DIR", description = "Template files, or folders with template files.")
    List<Path> inputs = new ArrayList<>();

    @Option(names = "--profile", paramLabel = "CODE", split = ",",
            description = "Profile to check (repeatable): SOLVENCY_II, NW_675, SST, IORP_EIOPA_ECB (TPT), PRIIPS_KID, "
                    + "UCITS_KIID (EPT), the SFDR / MiFID / IDD profiles of EET. Default: the template's main profile.")
    List<String> profiles = new ArrayList<>();

    @Option(names = "--template", paramLabel = "NAME",
            description = "Treat every file as this template (EMT, EET, EPT, TPT) instead of recognising it; columns "
                    + "may then be named by field numbers alone.")
    String template;

    @Option(names = "--template-version", paramLabel = "VERSION",
            description = "With --template: the version (V7.0). Default: the newest.")
    String templateVersion;

    @Option(names = {"-r", "--recursive"}, description = "Look into sub-folders too.")
    boolean recursive;

    @Option(names = "--online", description = "Also ask GLEIF and ESMA FIRDS / OpenFIGI about the LEIs and ISINs.")
    boolean online;

    @Option(names = "--report", paramLabel = "FILE",
            description = "Write a report: .xlsx (one file: findings, field coverage, marked data; several: one line "
                    + "per file and all findings) or .html (one file).")
    Path report;

    @Option(names = "--max-findings", paramLabel = "N", defaultValue = "50",
            description = "Findings printed per file as text; 0 prints all (default: ${DEFAULT-VALUE}).")
    int maxFindings;

    @Option(names = "--fail-on-warning", description = "Exit code 1 for warnings too.")
    boolean failOnWarning;

    @Option(names = {"-f", "--format"}, paramLabel = "FORMAT", defaultValue = "text",
            description = "text or json (default: ${DEFAULT-VALUE}).")
    String format;

    @Override
    public Integer call() throws Exception {
        CommandLine commandLine = spec.commandLine();
        boolean json;
        switch (format.strip().toLowerCase(Locale.ROOT)) {
            case "text" -> json = false;
            case "json" -> json = true;
            default -> throw new CommandLine.ParameterException(commandLine, "--format: text or json, not " + format);
        }
        FinDatExTemplates.Template wanted = null;
        if (template != null) {
            String name = template.strip().toUpperCase(Locale.ROOT);
            wanted = (templateVersion == null ? FinDatExTemplates.byName(name)
                    : FinDatExTemplates.byName(name, templateVersion.strip())).orElseThrow(
                    () -> new CommandLine.ParameterException(commandLine, "--template: no " + template
                            + (templateVersion == null ? "" : " " + templateVersion) + "; known: " + known()));
        } else if (templateVersion != null) {
            throw new CommandLine.ParameterException(commandLine, "--template-version needs --template");
        }
        List<String> codes = profiles.stream().map(p -> p.strip().toUpperCase(Locale.ROOT)).filter(p -> !p.isEmpty()).toList();
        for (String code : codes) {
            if (FinDatExTemplates.all().stream().noneMatch(t -> t.profileCodes().contains(code))) {
                throw new CommandLine.ParameterException(commandLine, "--profile: no profile " + code);
            }
        }
        String reportKind = report == null ? "" : CliSupport.extension(report).toLowerCase(Locale.ROOT);
        if (report != null && !reportKind.equals("xlsx") && !reportKind.equals("html")) {
            throw new CommandLine.ParameterException(commandLine, "--report: a .xlsx or .html file, not " + report);
        }
        for (Path input : inputs) {
            if (!Files.exists(input)) {
                throw new CommandLine.ParameterException(commandLine, "Not found: " + input);
            }
        }
        CliSupport.initServices();
        PrintWriter err = commandLine.getErr(); // NOPMD - picocli's stream, owned by CommandLine
        if (online && !FinDatExOnline.allowed()) {
            err.println("fxt-cli findatex: online lookups are turned off by the administrator");
            return ExitCodes.NOT_RUN;
        }
        List<Path> files = FinDatExRunner.collect(inputs, recursive);
        if (files.isEmpty()) {
            err.println("fxt-cli findatex: no CSV, text or Excel file found");
            return ExitCodes.NOT_RUN;
        }
        if (reportKind.equals("html") && files.size() > 1) {
            throw new CommandLine.ParameterException(commandLine, "--report: an HTML report is of one file; use .xlsx for several");
        }
        List<FileResult> results;
        Progress progress = CliProgress.forTerminal(err);
        try {
            results = FinDatExRunner.checkAll(files, FinDatExRunner.Options.of(wanted, codes, online), progress);
        } finally {
            CliProgress.end(progress);
        }
        List<FileResult> checked = results.stream().filter(r -> r.status() == Status.CHECKED).toList();
        if (report != null && !checked.isEmpty()) {
            writeReport(results, checked, reportKind);
        }
        PrintWriter out = commandLine.getOut(); // NOPMD - picocli's stream, owned by CommandLine
        if (json) {
            out.println(new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(json(results)));
        } else {
            results.forEach(r -> print(out, r));
            if (results.size() > 1) {
                out.println(checked.size() + " checked, " + (results.size() - checked.size()) + " not checked, "
                        + checked.stream().mapToLong(r -> r.count(Severity.ERROR)).sum() + " errors, "
                        + checked.stream().mapToLong(r -> r.count(Severity.WARNING)).sum() + " warnings");
            }
            if (report != null && !checked.isEmpty()) {
                out.println("Report: " + report);
            }
        }
        // a skipped file of a folder is no fault; a file named on the command line must be a template file
        boolean notRun = checked.isEmpty() || results.stream().anyMatch(r -> r.status() == Status.FAILED
                || (r.status() == Status.SKIPPED && inputs.contains(r.path())));
        if (notRun) {
            return ExitCodes.NOT_RUN;
        }
        boolean failed = checked.stream().anyMatch(r -> r.count(Severity.ERROR) > 0
                || (failOnWarning && r.count(Severity.WARNING) > 0));
        return failed ? ExitCodes.FAILED : ExitCodes.OK;
    }

    private void writeReport(List<FileResult> results, List<FileResult> checked, String kind) throws IOException {
        Path parent = report.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        if (kind.equals("html")) {
            CliSupport.write(report, FinDatExReport.html(checked.getFirst().result(), checked.getFirst().name()));
        } else if (results.size() == 1) {
            FinDatExReport.writeXlsx(checked.getFirst().result(), checked.getFirst().name(), report);
        } else {
            FinDatExReport.writeBatchXlsx(results, inputs.size() == 1 ? String.valueOf(inputs.getFirst().getFileName())
                    : results.size() + " files", report);
        }
    }

    private void print(PrintWriter out, FileResult r) {
        if (r.status() != Status.CHECKED) {
            out.println(r.path() + ": " + (r.status() == Status.FAILED ? "not readable - " : "skipped - ") + r.message());
            return;
        }
        FinDatExCheck.Result result = r.result();
        FinDatExTemplates.Template t = result.file().template();
        out.println(r.path() + ": " + t.title() + ", " + result.file().records().size() + " instruments, profiles "
                + (result.profiles().isEmpty() ? "none" : String.join(", ", result.profiles())) + " - score "
                + FinDatExScore.percent(r.score().overall()) + " %, " + r.count(Severity.ERROR) + " errors, "
                + r.count(Severity.WARNING) + " warnings");
        if (!r.message().isEmpty()) {
            out.println("  warning  online lookups incomplete: " + r.message());
        }
        int printed = 0;
        for (FinDatExFinding finding : result.findings()) {
            if (maxFindings > 0 && printed == maxFindings) {
                out.println("  … and " + (result.findings().size() - printed) + " more (--max-findings 0 or --report lists all)");
                break;
            }
            printed++;
            out.println("  " + String.format(Locale.ROOT, "%-7s", finding.severity().key()) + "  " + finding.rule() + "  "
                    + FinDatExRunner.describe(result.file(), finding));
        }
    }

    private static JsonObject json(List<FileResult> results) {
        JsonArray files = new JsonArray();
        for (FileResult r : results) {
            JsonObject file = new JsonObject();
            file.addProperty("file", r.path().toString());
            file.addProperty("status", r.status().name().toLowerCase(Locale.ROOT));
            if (!r.message().isEmpty()) {
                file.addProperty("message", r.message());
            }
            if (r.result() != null) {
                FinDatExTemplates.Template t = r.result().file().template();
                file.addProperty("template", t.template);
                file.addProperty("version", t.version);
                JsonArray profiles = new JsonArray();
                r.result().profiles().forEach(profiles::add);
                file.add("profiles", profiles);
                file.addProperty("instruments", r.result().file().records().size());
                file.addProperty("score", FinDatExScore.percent(r.score().overall()));
                JsonObject parts = new JsonObject();
                parts.addProperty("mandatory", FinDatExScore.percent(r.score().mandatory()));
                parts.addProperty("format", FinDatExScore.percent(r.score().format()));
                parts.addProperty("codeLists", FinDatExScore.percent(r.score().codeList()));
                parts.addProperty("crossField", FinDatExScore.percent(r.score().crossField()));
                parts.addProperty("profiles", FinDatExScore.percent(r.score().profile()));
                file.add("scoreParts", parts);
                file.addProperty("errors", r.count(Severity.ERROR));
                file.addProperty("warnings", r.count(Severity.WARNING));
                file.addProperty("hints", r.count(Severity.INFO));
                JsonArray findings = new JsonArray();
                for (FinDatExFinding f : r.result().findings()) {
                    JsonObject finding = new JsonObject();
                    finding.addProperty("severity", f.severity().key());
                    finding.addProperty("rule", f.rule());
                    finding.addProperty("kind", f.kind().name().toLowerCase(Locale.ROOT));
                    if (f.field() != null) {
                        finding.addProperty("fieldNo", f.field().num);
                        finding.addProperty("field", f.field().code);
                    }
                    if (f.record() > 0) {
                        finding.addProperty("instrument", f.record());
                    }
                    if (f.line() > 0) {
                        finding.addProperty("line", f.line());
                    }
                    if (!f.instrument().isEmpty()) {
                        finding.addProperty("instrumentCode", f.instrument());
                    }
                    if (!f.fund().isEmpty()) {
                        finding.addProperty("portfolio", f.fund());
                    }
                    if (!f.value().isEmpty()) {
                        finding.addProperty("value", f.value());
                    }
                    if (!f.profiles().isEmpty()) {
                        JsonArray of = new JsonArray();
                        f.profiles().forEach(of::add);
                        finding.add("profiles", of);
                    }
                    if (f.occurrences() > 1) {
                        finding.addProperty("instrumentsAffected", f.occurrences());
                    }
                    finding.addProperty("message", f.message());
                    findings.add(finding);
                }
                file.add("findings", findings);
            }
            files.add(file);
        }
        JsonObject root = new JsonObject();
        root.add("files", files);
        return root;
    }

    private static String known() {
        return String.join(", ", FinDatExTemplates.all().stream().map(FinDatExTemplates.Template::title).toList());
    }
}
