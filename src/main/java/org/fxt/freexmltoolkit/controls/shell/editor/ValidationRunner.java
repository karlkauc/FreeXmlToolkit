package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.SchematronService;
import org.fxt.freexmltoolkit.service.SchematronServiceImpl;
import org.fxt.freexmltoolkit.service.XmlService;
import org.fxt.freexmltoolkit.service.sqf.SqfCatalogCache;
import org.fxt.freexmltoolkit.service.sqf.SqfCorrelator;
import org.fxt.freexmltoolkit.service.sqf.SqfFixSuggestion;
import org.fxt.freexmltoolkit.service.sqf.SqfModel.SqfCatalog;
import org.fxt.freexmltoolkit.service.sqf.SvrlNodeLocator;
import org.xml.sax.SAXParseException;

/**
 * UI-free validation orchestration for the Validation activity: validates XML
 * against an XSD (Xerces via {@link XmlService}) and/or a Schematron file
 * ({@link SchematronService}), returning a unified {@link ValidationProblem} list.
 * Both stages degrade gracefully on errors so one failing stage never hides the
 * other.
 */
public final class ValidationRunner {

    private ValidationRunner() {
    }

    /**
     * @param xml        the XML content
     * @param xsd        the XSD to validate against, or {@code null} (well-formedness only)
     * @param schematron the Schematron file, or {@code null} to skip Schematron
     * @return all problems found (empty if valid)
     */
    /**
     * Validates JSON for well-formedness and (optionally) against a JSON Schema,
     * reusing {@link org.fxt.freexmltoolkit.service.JsonService}.
     *
     * @param json       the JSON content
     * @param jsonSchema the JSON Schema file, or {@code null} (well-formedness only)
     * @return all problems found (empty if valid)
     */
    public static List<ValidationProblem> validateJson(String json, File jsonSchema) {
        List<ValidationProblem> problems = new ArrayList<>();
        var service = new org.fxt.freexmltoolkit.service.JsonService();
        String wellFormed = service.validateJson(json);
        if (wellFormed != null) {
            ValidationProblem problem = new ValidationProblem("JSON", "error", parseErrorLine(wellFormed), wellFormed);
            int column = parseErrorColumn(wellFormed);
            problems.add(column > 0 ? problem.withColumn(column) : problem);
            return problems;
        }
        if (jsonSchema != null) {
            var locator = new org.fxt.freexmltoolkit.util.JsonPointerLocator(json);
            org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaResolver resolver = null;
            for (var error : service.validateAgainstSchemaDetailed(json, jsonSchema)) {
                if (resolver == null && "required".equals(error.keyword())) {
                    resolver = jsonSchemaResolver(jsonSchema); // sample values for added properties
                }
                // keyword into ruleId, instance pointer into context — mirroring how
                // Schematron findings use those fields (test expression / location).
                problems.add(new ValidationProblem("JSON Schema", "error",
                        locator.lineOf(error.instanceSegments()), error.message(),
                        error.keyword(), error.instancePointer(),
                        org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaQuickFixes.forError(error, resolver)));
            }
        }
        return problems;
    }

    /**
     * Validates YAML: syntax (YAML 1.2, with line and column) and, optionally, the data against a
     * JSON Schema - the same validator as JSON, problems placed on the line of the key they concern.
     * A file with several documents: each document is validated against the schema on its own (the
     * problems' pointers start with the document's index).
     *
     * @param yaml       the YAML content
     * @param jsonSchema the JSON Schema file, or {@code null} (syntax only)
     * @return all problems found (empty if valid)
     */
    public static List<ValidationProblem> validateYaml(String yaml, File jsonSchema) {
        List<ValidationProblem> problems = new ArrayList<>();
        var document = org.fxt.freexmltoolkit.service.yaml.YamlDocument.parse(yaml);
        if (!document.isValid()) {
            var problem = document.problem();
            ValidationProblem p = new ValidationProblem("YAML", "error", Math.max(1, problem.line()), problem.message());
            problems.add(problem.column() > 0 ? p.withColumn(problem.column()) : p);
            return problems;
        }
        if (jsonSchema != null) {
            var service = new org.fxt.freexmltoolkit.service.JsonService();
            boolean several = document.documentCount() > 1 && document.json() != null && document.json().isJsonArray();
            int count = several ? document.json().getAsJsonArray().size() : 1;
            for (int i = 0; i < count; i++) {
                com.google.gson.JsonElement instance = several ? document.json().getAsJsonArray().get(i) : document.json();
                String json = org.fxt.freexmltoolkit.service.DataFormatConverter.writeJson(instance,
                        org.fxt.freexmltoolkit.service.DataFormatConverter.Options.DEFAULTS.withIndent(0));
                for (var error : service.validateAgainstSchemaDetailed(json, jsonSchema)) {
                    List<Object> segments = new ArrayList<>();
                    if (several) {
                        segments.add(i);
                    }
                    segments.addAll(error.instanceSegments());
                    String pointer = (several ? "/" + i : "") + error.instancePointer();
                    String message = several ? I18n.t("ValidationRunner.yaml-document", i + 1, error.message()) : error.message();
                    // no quick fixes: they are edits of JSON text
                    problems.add(new ValidationProblem("JSON Schema", "error", document.lineOf(segments), message,
                            error.keyword(), pointer, List.of()));
                }
            }
        }
        return problems;
    }

    private static org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaResolver jsonSchemaResolver(File schema) {
        try {
            return new org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaResolver(
                    org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaDocument.load(schema));
        } catch (Exception e) {
            return null; // the fix then adds an empty string
        }
    }

    private static final java.util.regex.Pattern GSON_ERROR_LINE =
            java.util.regex.Pattern.compile("at line (\\d+)");

    private static final java.util.regex.Pattern GSON_ERROR_COLUMN =
            java.util.regex.Pattern.compile("at line \\d+ column (\\d+)");

    /** @return the 1-based column embedded in a Gson parse-error message, or -1 */
    static int parseErrorColumn(String message) {
        return firstNumber(GSON_ERROR_COLUMN, message);
    }

    /** @return the 1-based line embedded in a Gson parse-error message, or -1 */
    static int parseErrorLine(String message) {
        return firstNumber(GSON_ERROR_LINE, message);
    }

    private static int firstNumber(java.util.regex.Pattern pattern, String message) {
        var matcher = pattern.matcher(message);
        if (matcher.find()) {
            try {
                return Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        return -1;
    }

    /**
     * The XSD an XML document refers to, found like the editor does on open:
     * {@code xsi:schemaLocation} / {@code xsi:noNamespaceSchemaLocation} (relative to
     * {@code baseDir}, remote ones downloaded and cached), redirected by the Schema Library
     * and catalogs, else the Schema Library entry for the root namespace or element.
     *
     * @param xml     the XML text
     * @param baseDir the document's folder, may be {@code null}
     * @return the local XSD file, empty when the document names none or it does not resolve
     */
    public static java.util.Optional<File> declaredSchema(String xml, File baseDir) {
        return EditorSchemaBinding.declaredSchemaFile(xml, baseDir);
    }

    /** An {@code xsi:schemaLocation} / {@code xsi:noNamespaceSchemaLocation}, not just a namespace ending in .xsd. */
    private static final java.util.regex.Pattern SCHEMA_LOCATION =
            java.util.regex.Pattern.compile("[sS]chemaLocation\\s*=");

    /**
     * The schema location an XML text declares, as written or resolved. For callers that got nothing from
     * {@link #declaredSchema}: the document names a schema that is missing or may not be read, so a
     * well-formedness check alone must not pass for a validation.
     *
     * @return the location, empty when the document declares none
     */
    public static java.util.Optional<String> declaredSchemaLocation(String xml, File baseDir) {
        if (xml == null || !SCHEMA_LOCATION.matcher(xml).find()) {
            return java.util.Optional.empty();
        }
        return ServiceRegistry.get(XmlService.class).getSchemaNameFromXmlContent(xml, baseDir);
    }

    private static final List<String> SCHEMA_NOT_LOADED = List.of(
            "Schema is invalid or unreadable",      // SaxonXmlValidationService
            "Schema validation error:",             // XercesXmlValidationService, XSD 1.0
            "Could not read schema file");          // both

    /**
     * Whether a problem message without a line says the schema itself did not load — then the document
     * was not validated at all (used by {@code fxt-cli validate} and the {@code validate} tool).
     */
    public static boolean isSchemaNotLoaded(String message) {
        return message != null && SCHEMA_NOT_LOADED.stream().anyMatch(message::startsWith);
    }

    public static List<ValidationProblem> run(String xml, File xsd, File schematron) {
        return runWithReport(xml, xsd, schematron, null).problems();
    }

    /**
     * The outcome of one validation run: the merged problems plus (when a Schematron
     * was involved) the data needed for the detailed Schematron report.
     *
     * @param problems         merged XSD + Schematron problems
     * @param schematronReport detailed Schematron run data, or {@code null} when no
     *                         Schematron was bound or its stage failed to run
     * @param xsdMillis        duration of the XSD/well-formedness stage (0 if it didn't run)
     * @param schematronMillis duration of the Schematron stage (0 if it didn't run)
     */
    public record RunResult(List<ValidationProblem> problems, SchematronReportData schematronReport,
                            long xsdMillis, long schematronMillis,
                            org.fxt.freexmltoolkit.service.telemetry.QueryFailure failure, Throwable error) {

        public RunResult(List<ValidationProblem> problems, SchematronReportData schematronReport) {
            this(problems, schematronReport, 0, 0, null, null);
        }

        public RunResult(List<ValidationProblem> problems, SchematronReportData schematronReport,
                         long xsdMillis, long schematronMillis) {
            this(problems, schematronReport, xsdMillis, schematronMillis, null, null);
        }

        /**
         * @return whether the validation itself could not run (schema or Schematron does not load,
         *         service failure) — then {@link #failure()} classifies it for telemetry and
         *         {@link #error()} is the cause; the problems carry a row describing it
         */
        public boolean failed() {
            return failure != null;
        }
    }

    /**
     * Validates like {@link #run(String, File, File)} but also captures the detailed
     * Schematron report data (findings incl. rule/XPath, raw SVRL) for the report view.
     *
     * @param documentName display name of the validated document (for the report header)
     */
    public static RunResult runWithReport(String xml, File xsd, File schematron, String documentName) {
        return runWithReport(xml, xsd, schematron, documentName, null);
    }

    /**
     * Validates against an XSD, a DTD or a RELAX NG schema (by the bound file's extension); without a
     * bound schema against the DTD or RELAX NG schema the document declares itself
     * ({@code <!DOCTYPE>}, {@code <?xml-model?>}), else for well-formedness. Then the Schematron.
     *
     * @param documentPath the document's file (relative DTD and schema paths resolve against it), or
     *                     {@code null}
     */
    public static RunResult runWithReport(String xml, File xsd, File schematron, String documentName,
                                          java.nio.file.Path documentPath) {
        return runWithReport(xml, xsd, schematron, documentName, documentPath, true);
    }

    /** @param declaredGrammars whether a DTD or RELAX NG schema the document declares is used without a bound schema */
    public static RunResult runWithReport(String xml, File xsd, File schematron, String documentName,
                                          java.nio.file.Path documentPath, boolean declaredGrammars) {
        return runWithReport(xml, xsd, schematron, documentName, documentPath, declaredGrammars,
                org.fxt.freexmltoolkit.service.standards.ValidationStandards.DEFAULT);
    }

    /**
     * As {@link #runWithReport(String, File, File, String, java.nio.file.Path, boolean)} with the standards chosen:
     * the XML version is checked against the declaration (source "XML"), the XSD version forced or detected,
     * and a Schematron without {@code @queryBinding} compiled with the chosen binding.
     */
    public static RunResult runWithReport(String xml, File xsd, File schematron, String documentName,
                                          java.nio.file.Path documentPath, boolean declaredGrammars,
                                          org.fxt.freexmltoolkit.service.standards.ValidationStandards standards) {
        return runWithReport(xml, xsd, schematron, documentName, documentPath, declaredGrammars, standards,
                org.fxt.freexmltoolkit.service.SchematronOptions.DEFAULT);
    }

    /**
     * As {@link #runWithReport(String, File, File, String, java.nio.file.Path, boolean,
     * org.fxt.freexmltoolkit.service.standards.ValidationStandards)} with the Schematron phase and parameter
     * values of {@code schematronOptions} (its binding is replaced by the one of {@code standards}).
     */
    public static RunResult runWithReport(String xml, File xsd, File schematron, String documentName,
                                          java.nio.file.Path documentPath, boolean declaredGrammars,
                                          org.fxt.freexmltoolkit.service.standards.ValidationStandards standards,
                                          org.fxt.freexmltoolkit.service.SchematronOptions schematronOptions) {
        var std = standards == null ? org.fxt.freexmltoolkit.service.standards.ValidationStandards.DEFAULT
                : standards;
        List<ValidationProblem> problems = new ArrayList<>();
        for (var finding : org.fxt.freexmltoolkit.service.standards.XmlVersionCheck.check(xml, std.xml())) {
            problems.add(new ValidationProblem("XML", finding.severity(), 1, finding.message()));
        }
        SchematronReportData reportData = null;
        // Without an XSD this is a well-formedness (structural) check; with one it also
        // validates against the schema. Label problems by their actual source.
        String source = xsd != null ? "XSD" : "Well-formed";
        org.fxt.freexmltoolkit.service.telemetry.QueryFailure failure = null;
        Throwable error = null;
        long xsdStart = System.nanoTime();
        try {
            List<ValidationProblem> grammar = xsd == null && !declaredGrammars ? null
                    : GrammarStage.validate(xml, xsd, documentPath);
            if (grammar != null) {
                problems.addAll(grammar);
            } else
            for (SAXParseException e : ServiceRegistry.get(XmlService.class).validateText(xml, xsd, std.xsd())) {
                problems.add(new ValidationProblem(source, "error", e.getLineNumber(), e.getMessage())
                        .withColumn(e.getColumnNumber()));
            }
        } catch (Throwable t) {
            // The validation itself could not run: the document must not look valid. Counted with
            // its code (a schema that does not load is the user's input, anything else an app failure).
            failure = org.fxt.freexmltoolkit.service.telemetry.QueryFailure.of(t);
            error = t;
            problems.add(new ValidationProblem(source, "error", 0,
                    I18n.t("ValidationRunner.could-not-run", t.getMessage() != null ? t.getMessage() : t.toString())));
        }
        long xsdMillis = (System.nanoTime() - xsdStart) / 1_000_000;
        long schematronMillis = 0;
        if (schematron != null) {
            long schematronStart = System.nanoTime();
            try {
                if (!std.schematron().isDefault()) {
                    // the engine runs every binding on XSLT 3.0: enforce the binding's XPath version here
                    for (var issue : org.fxt.freexmltoolkit.service.standards.SchematronCompatibilityCheck.check(
                            java.nio.file.Files.readString(schematron.toPath()), std.schematron())) {
                        problems.add(new ValidationProblem("Schematron", "error", 0,
                                I18n.t("ValidationRunner.schematron-line", schematron.getName(), String.valueOf(issue.line()), issue.message())));
                    }
                }
                SchematronService service = new SchematronServiceImpl();
                var options = (schematronOptions == null
                        ? org.fxt.freexmltoolkit.service.SchematronOptions.DEFAULT : schematronOptions)
                        .withBinding(std.schematron());
                SchematronService.SchematronReport report = service.validateXmlWithSvrl(xml, schematron, options);
                List<SchematronService.SchematronValidationError> errors = report.errors();
                // SVRL carries the failing node's XPath (context) but no line number;
                // resolve it against the document so problems navigate to their line.
                SvrlNodeLocator resolver = errors.stream().anyMatch(e -> e.lineNumber() <= 0)
                        ? new SvrlNodeLocator(xml) : null;
                Map<String, Deque<List<SqfFixSuggestion>>> fixesByFinding =
                        correlateFixes(report.svrl(), schematron);
                List<ValidationProblem> schematronProblems = new ArrayList<>();
                for (SchematronService.SchematronValidationError e : errors) {
                    int line = e.lineNumber() > 0 ? e.lineNumber()
                            : (resolver != null ? resolver.lineOf(e.context()) : 0);
                    List<SqfFixSuggestion> fixes = List.of();
                    Deque<List<SqfFixSuggestion>> queue =
                            fixesByFinding.get(findingKey(e.ruleId(), e.context()));
                    if (queue != null && !queue.isEmpty()) {
                        fixes = queue.poll();
                    }
                    schematronProblems.add(new ValidationProblem("Schematron",
                            e.severity() != null ? e.severity() : "error", line, messageWithDiagnostics(e),
                            e.ruleId(), e.context(), fixes));
                }
                problems.addAll(schematronProblems);
                reportData = new SchematronReportData(documentName, schematron,
                        List.copyOf(schematronProblems), report.svrl());
            } catch (Exception e) {
                // invalid/unloadable schematron — its stage is shown as a problem, the XSD stage stays
                LogManager.getLogger(ValidationRunner.class)
                        .debug("Schematron stage failed: {}", e.getMessage());
                if (failure == null) {
                    failure = org.fxt.freexmltoolkit.service.telemetry.QueryFailure.of(e);
                    error = e;
                }
                problems.add(new ValidationProblem("Schematron", "error", 0,
                        I18n.t("ValidationRunner.schematron-could-not-run", e.getMessage() != null ? e.getMessage() : e.toString())));
            }
            schematronMillis = (System.nanoTime() - schematronStart) / 1_000_000;
        }
        // Plugins' own checks (only on a well-formed document: they read it as XML)
        if (problems.stream().noneMatch(p -> "Well-formed".equals(p.source()))) {
            for (var found : org.fxt.freexmltoolkit.plugin.PluginManager.getInstance().validate(xml, documentName)) {
                problems.add(fromPlugin(found));
            }
        }
        boolean leis = org.fxt.freexmltoolkit.service.finance.gleif.Gleif.onValidation();
        boolean isins = org.fxt.freexmltoolkit.service.finance.isin.Isin.onValidation();
        boolean mics = org.fxt.freexmltoolkit.service.finance.mic.Mic.onValidation();
        if (leis || isins || mics) {
            problems.addAll(identifierProblems(xml, leis, isins, mics));
        }
        return new RunResult(problems, reportData, xsdMillis, schematronMillis, failure, error);
    }

    /**
     * A Schematron finding's message followed by the texts of its {@code @diagnostics} (each after a dash), so
     * the Problems panel, the report and the command line show them.
     */
    static String messageWithDiagnostics(SchematronService.SchematronValidationError e) {
        StringBuilder text = new StringBuilder(e.message() == null ? "" : e.message());
        for (SchematronService.Diagnostic d : e.diagnostics()) {
            if (d.text() != null && !d.text().isBlank()) {
                text.append(text.isEmpty() ? "" : " \u2013 ").append(d.text());
            }
        }
        return text.toString();
    }

    /**
     * The online stage: the text's LEIs (GLEIF) and/or ISINs (ESMA FIRDS, OpenFIGI) checked online - only when the user
     * or {@code fxt-cli validate --gleif/--isin} turned it on. The Problems panel knows errors and warnings only, so
     * infos (pending registrations, instruments no longer traded, a service not reachable) are warnings here.
     */
    public static List<ValidationProblem> identifierProblems(String text, boolean leis, boolean isins) {
        return identifierProblems(text, leis, isins, false);
    }

    /** As {@link #identifierProblems(String, boolean, boolean)}, with the MICs against the ISO 10383 list. */
    public static List<ValidationProblem> identifierProblems(String text, boolean leis, boolean isins, boolean mics) {
        var progress = ONLINE_PROGRESS.get();
        var result = org.fxt.freexmltoolkit.service.finance.IdentifierCheck.observed("validation", text,
                () -> org.fxt.freexmltoolkit.service.finance.IdentifierCheck.check(text, leis, isins, mics, progress));
        List<ValidationProblem> problems = toProblems(result);
        if (result.cancelled()) {
            problems.add(0, new ValidationProblem(org.fxt.freexmltoolkit.service.finance.gleif.GleifCheck.SOURCE, "warning", 0,
                    I18n.t("ValidationRunner.online-cancelled", result.unchecked())));
        }
        return problems;
    }

    /** Where the online stage of a validation on this thread reports (Validation panel), {@link Progress#NONE} else. */
    private static final ThreadLocal<org.fxt.freexmltoolkit.service.progress.Progress> ONLINE_PROGRESS =
            ThreadLocal.withInitial(() -> org.fxt.freexmltoolkit.service.progress.Progress.NONE);

    /**
     * Runs a validation whose online stage (GLEIF, ESMA FIRDS, OpenFIGI) reports to {@code progress}; cancelling it
     * ends only that stage (its findings so far stay, the schema and rule findings are complete).
     */
    public static <T> T withOnlineProgress(org.fxt.freexmltoolkit.service.progress.Progress progress,
                                           java.util.function.Supplier<T> validation) {
        ONLINE_PROGRESS.set(progress);
        try {
            return validation.get();
        } finally {
            ONLINE_PROGRESS.remove();
        }
    }

    /** @return whether a validation runs the online stage ("on every validation" settings) */
    public static boolean onlineStageOn() {
        return org.fxt.freexmltoolkit.service.finance.gleif.Gleif.onValidation()
                || org.fxt.freexmltoolkit.service.finance.isin.Isin.onValidation()
                || org.fxt.freexmltoolkit.service.finance.mic.Mic.onValidation();
    }

    /** @return a plugin validator's problem with its rule, category and subject */
    public static ValidationProblem fromPlugin(org.fxt.freexmltoolkit.plugin.PluginManager.ValidatorProblem found) {
        var p = found.problem();
        ValidationProblem problem = new ValidationProblem(found.source(), found.severity(), found.line(), found.message(),
                p == null ? null : p.rule(), null);
        if (p == null) {
            return problem.withCategory(ProblemCategory.of(problem));
        }
        if (p.column() > 0) {
            problem = problem.withColumn(p.column());
        }
        if (p.subjectKey() != null && !p.subjectKey().isBlank()) {
            ProblemSubject subject;
            if (p.subjectKind() == null || "ASSET".equalsIgnoreCase(p.subjectKind())) {
                subject = ProblemSubject.ofAsset(p.subjectKey(), p.subjectLabel());
            } else {
                ProblemSubject.Kind kind;
                try {
                    kind = ProblemSubject.Kind.valueOf(p.subjectKind().strip().toUpperCase(java.util.Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    kind = ProblemSubject.Kind.RECORD;
                }
                subject = new ProblemSubject(kind, p.subjectKey(), p.subjectLabel());
            }
            problem = problem.withSubject(subject);
        }
        ProblemCategory category = null;
        if (p.category() != null) {
            try {
                category = ProblemCategory.valueOf(p.category().strip());
            } catch (IllegalArgumentException e) {
                category = null;
            }
        }
        return problem.withCategory(category != null ? category : ProblemCategory.of(problem));
    }

    /** @return the security (ISIN) or entity (LEI) an online finding is about, with its name when known */
    static ProblemSubject subjectOf(org.fxt.freexmltoolkit.service.finance.IdentifierCheck.Result result,
                                    org.fxt.freexmltoolkit.service.finance.IdentifierCheck.Finding f) {
        if (f.id() == null || f.id().isBlank()) {
            return null;
        }
        if (org.fxt.freexmltoolkit.service.finance.gleif.GleifCheck.SOURCE.equals(f.source())) {
            var record = result.leiRecords().get(f.id());
            return new ProblemSubject(ProblemSubject.Kind.LEI, f.id(), record == null ? null : record.legalName());
        }
        if (org.fxt.freexmltoolkit.service.finance.IdentifierCheck.MIC_SOURCE.equals(f.source())) {
            var record = result.micRecords() == null ? null : result.micRecords().get(f.id());
            return new ProblemSubject(ProblemSubject.Kind.MIC, f.id(), record == null ? null : record.name());
        }
        var record = result.isinRecords().get(f.id());
        return new ProblemSubject(ProblemSubject.Kind.ISIN, f.id(), record == null ? null : record.name());
    }

    /** @return the findings and failures of an online check as problems */
    public static List<ValidationProblem> toProblems(org.fxt.freexmltoolkit.service.finance.IdentifierCheck.Result result) {
        List<ValidationProblem> problems = new ArrayList<>();
        for (var f : result.failures()) {
            problems.add(new ValidationProblem(f.source(), "warning", 0, "Not checked online: " + f.message())
                    .withCategory(ProblemCategory.ONLINE_SERVICE));
        }
        for (var f : result.findings()) {
            ValidationProblem p = new ValidationProblem(f.source(), switch (f.severity()) {
                case ERROR -> "error";
                case WARNING -> "warning";
                case INFO -> "info"; // a hint: not traded in the EU, pending registration …
            }, f.line(), f.message(), f.rule(), null).withColumn(f.column()).withLink(entryUrl(result, f));
            problems.add(p.withSubject(subjectOf(result, f)).withCategory(ProblemCategory.of(p)));
        }
        return problems;
    }

    /** @return the page of the identifier a finding is about at the service that answered, or {@code null} */
    private static String entryUrl(org.fxt.freexmltoolkit.service.finance.IdentifierCheck.Result result,
                                   org.fxt.freexmltoolkit.service.finance.IdentifierCheck.Finding f) {
        if (f.id() == null) {
            return null;
        }
        if (org.fxt.freexmltoolkit.service.finance.gleif.GleifCheck.SOURCE.equals(f.source())) {
            var r = result.leiRecords() == null ? null : result.leiRecords().get(f.id());
            return r == null ? null : r.searchUrl();
        }
        if (org.fxt.freexmltoolkit.service.finance.IdentifierCheck.MIC_SOURCE.equals(f.source())) {
            return org.fxt.freexmltoolkit.service.finance.mic.MicRecord.LIST_URL; // the list has no page per code
        }
        var r = result.isinRecords() == null ? null : result.isinRecords().get(f.id());
        return r == null ? null : r.searchUrl();
    }

    /**
     * Correlates SVRL findings with the Schematron's SQF catalog and indexes the
     * per-finding fix lists by (test, location) — as a queue, so several findings
     * sharing the same key are consumed in document order.
     */
    private static Map<String, Deque<List<SqfFixSuggestion>>> correlateFixes(String svrl, File schematron) {
        try {
            SqfCatalog catalog = SqfCatalogCache.forFile(schematron);
            if (catalog.isEmpty()) {
                return Map.of();
            }
            Map<String, Deque<List<SqfFixSuggestion>>> byKey = new HashMap<>();
            for (SqfCorrelator.SqfFinding finding : SqfCorrelator.correlate(svrl, catalog)) {
                byKey.computeIfAbsent(findingKey(finding.test(), finding.location()),
                        k -> new ArrayDeque<>()).add(finding.fixes());
            }
            return byKey;
        } catch (Exception e) {
            LogManager.getLogger(ValidationRunner.class)
                    .debug("SQF correlation skipped: {}", e.getMessage());
            return Map.of();
        }
    }

    private static String findingKey(String test, String location) {
        return (test == null ? "" : test) + "\0" + (location == null ? "" : location);
    }

    /**
     * The per-file outcome of a batch validation run (one entry per input file).
     * Backs the Validation panel's RESULTS list.
     *
     * @param file      the validated file
     * @param problems  the problems found (empty when valid or unreadable)
     * @param readError a message when the file could not be read, else {@code null}
     */
    public record FileValidationResult(File file, List<ValidationProblem> problems, String readError) {

        /** @return {@code true} when the file is unreadable or has at least one non-warning problem */
        public boolean failed() {
            return readError != null || errorCount() > 0;
        }

        /** @return the number of error-severity problems (an unreadable file counts as one) */
        public long errorCount() {
            if (readError != null) {
                return 1;
            }
            return problems.stream().filter(p -> !isWarning(p)).count();
        }

        /** @return the number of warning-severity problems */
        public long warningCount() {
            return problems.stream().filter(FileValidationResult::isWarning).count();
        }

        private static boolean isWarning(ValidationProblem p) {
            return "warning".equalsIgnoreCase(p.severity());
        }
    }

    /**
     * Validates several XML files against the given XSD and/or Schematron,
     * returning one structured {@link FileValidationResult} per file (in input order).
     */
    public static List<FileValidationResult> batch(List<File> xmlFiles, File xsd, File schematron) {
        return batch(xmlFiles, xsd, schematron, null, null);
    }

    /**
     * Cancellable, progress-reporting variant of {@link #batch(List, File, File)}.
     * After each file is validated, {@code onFileDone} is called with the number of
     * files completed so far (for a determinate progress bar). Before each file,
     * {@code cancelled} is polled; when it returns {@code true} the run stops early
     * and the already-computed (partial) results are returned.
     *
     * @param xmlFiles   the files to validate, in order
     * @param xsd        the XSD to validate against (may be null)
     * @param schematron the Schematron to validate against (may be null)
     * @param onFileDone called with the running completed-file count (may be null)
     * @param cancelled  polled before each file to allow early cancellation (may be null)
     * @return one result per <em>processed</em> file (fewer than the input on cancel)
     */
    public static List<FileValidationResult> batch(List<File> xmlFiles, File xsd, File schematron,
                                                   java.util.function.IntConsumer onFileDone,
                                                   java.util.function.BooleanSupplier cancelled) {
        return batch(xmlFiles, xsd, schematron, onFileDone, cancelled,
                org.fxt.freexmltoolkit.service.standards.ValidationStandards.DEFAULT);
    }

    /** As {@link #batch(List, File, File, java.util.function.IntConsumer, java.util.function.BooleanSupplier)} with the standards chosen. */
    public static List<FileValidationResult> batch(List<File> xmlFiles, File xsd, File schematron,
                                                   java.util.function.IntConsumer onFileDone,
                                                   java.util.function.BooleanSupplier cancelled,
                                                   org.fxt.freexmltoolkit.service.standards.ValidationStandards standards) {
        return batch(xmlFiles, xsd, schematron, onFileDone, cancelled, standards,
                org.fxt.freexmltoolkit.service.SchematronOptions.DEFAULT);
    }

    /** As {@link #batch(List, File, File, java.util.function.IntConsumer, java.util.function.BooleanSupplier,
     * org.fxt.freexmltoolkit.service.standards.ValidationStandards)} with the Schematron's phase and parameters. */
    public static List<FileValidationResult> batch(List<File> xmlFiles, File xsd, File schematron,
                                                   java.util.function.IntConsumer onFileDone,
                                                   java.util.function.BooleanSupplier cancelled,
                                                   org.fxt.freexmltoolkit.service.standards.ValidationStandards standards,
                                                   org.fxt.freexmltoolkit.service.SchematronOptions schematronOptions) {
        List<FileValidationResult> results = new ArrayList<>();
        int done = 0;
        for (File file : xmlFiles) {
            if (cancelled != null && cancelled.getAsBoolean()) {
                break;
            }
            try {
                String content = org.fxt.freexmltoolkit.controls.shell.editor.search.EncodingSniffer.load(file.toPath()).text();
                // One execution-statistics entry per file (mass validations are the
                // main sizing scenario for server/cloud offloading).
                var probe = org.fxt.freexmltoolkit.service.ExecutionStatsService.getInstance().begin(
                        org.fxt.freexmltoolkit.service.ExecutionStats.OperationType.VALIDATION, file.getName());
                RunResult runResult = runWithReport(content, xsd, schematron, file.getName(), file.toPath(), true,
                        standards, schematronOptions);
                probe.phase("XSD", runResult.xsdMillis());
                probe.phase("Schematron", runResult.schematronMillis());
                probe.finish(content.length(), -1, runResult.problems().isEmpty(),
                        runResult.problems().isEmpty() ? "" : runResult.problems().get(0).message());
                results.add(new FileValidationResult(file, runResult.problems(), null));
            } catch (Exception e) {
                results.add(new FileValidationResult(file, List.of(), String.valueOf(e.getMessage())));
            }
            done++;
            if (onFileDone != null) {
                onFileDone.accept(done);
            }
        }
        return results;
    }

    /**
     * Validates the files of a project, each against what the project binds to it: its schema (XSD,
     * DTD, RELAX NG; a JSON Schema for JSON files; without one the schema the file declares) and its
     * Schematron.
     *
     * @param onFileDone called with the running completed-file count (may be null)
     * @param cancelled  polled before each file (may be null); a cancelled run returns the results so far
     */
    public static List<FileValidationResult> batchProject(org.fxt.freexmltoolkit.service.project.FxtProject project,
                                                          List<File> files,
                                                          java.util.function.IntConsumer onFileDone,
                                                          java.util.function.BooleanSupplier cancelled) {
        return batchProject(project, files, onFileDone, cancelled, file -> org.fxt.freexmltoolkit.service.standards
                .ValidationStandards.of(project.standardsFor(file.toPath())));
    }

    /**
     * As {@link #batchProject(org.fxt.freexmltoolkit.service.project.FxtProject, List,
     * java.util.function.IntConsumer, java.util.function.BooleanSupplier)} with the standards of each file
     * decided by {@code standardsFor} (layers: global, project binding, tool, command line).
     */
    public static List<FileValidationResult> batchProject(org.fxt.freexmltoolkit.service.project.FxtProject project,
            List<File> files, java.util.function.IntConsumer onFileDone, java.util.function.BooleanSupplier cancelled,
            java.util.function.Function<File, org.fxt.freexmltoolkit.service.standards.ValidationStandards> standardsFor) {
        List<FileValidationResult> results = new ArrayList<>();
        for (File file : files) {
            if (cancelled != null && cancelled.getAsBoolean()) {
                break;
            }
            var assignment = project.assignmentFor(file.toPath());
            File schema = assignment.schema() == null ? null : assignment.schema().toFile();
            File schematron = assignment.schematron() == null ? null : assignment.schematron().toFile();
            try {
                String content = org.fxt.freexmltoolkit.controls.shell.editor.search.EncodingSniffer.load(file.toPath()).text();
                String name = file.getName().toLowerCase(java.util.Locale.ROOT);
                List<ValidationProblem> problems;
                if (name.endsWith(".json") || name.endsWith(".json5")) {
                    problems = validateJson(content, schema);
                } else {
                    if (schema == null) {
                        File baseDir = file.getAbsoluteFile().getParentFile();
                        schema = declaredSchema(content, baseDir).orElse(null);
                    }
                    problems = runWithReport(content, schema, schematron, file.getName(), file.toPath(), true,
                            standardsFor.apply(file)).problems();
                }
                results.add(new FileValidationResult(file, problems, null));
            } catch (Exception e) {
                results.add(new FileValidationResult(file, List.of(), String.valueOf(e.getMessage())));
            }
            if (onFileDone != null) {
                onFileDone.accept(results.size());
            }
        }
        return results;
    }

    /**
     * Validates several XML files against the given XSD and/or Schematron and
     * returns a plain-text report (one line per file). Delegates to {@link #batch}.
     */
    public static String batchReport(List<File> xmlFiles, File xsd, File schematron) {
        return report(batch(xmlFiles, xsd, schematron), xsd, schematron);
    }

    /** Renders already-computed batch results as the plain-text report. */
    public static String report(List<FileValidationResult> results, File xsd, File schematron) {
        StringBuilder report = new StringBuilder("Batch Validation Report\n=======================\n");
        if (xsd != null) {
            report.append("XSD: ").append(xsd.getName()).append('\n');
        }
        if (schematron != null) {
            report.append("Schematron: ").append(schematron.getName()).append('\n');
        }
        report.append('\n');
        for (FileValidationResult result : results) {
            report.append(result.file().getName()).append(": ");
            if (result.readError() != null) {
                report.append("ERROR ").append(result.readError());
            } else if (result.problems().isEmpty()) {
                report.append("valid");
            } else {
                report.append(result.problems().size()).append(" problem(s)");
            }
            report.append('\n');
        }
        return report.toString();
    }
}
