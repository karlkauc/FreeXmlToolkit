package org.fxt.freexmltoolkit.cli;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;

import org.fxt.freexmltoolkit.controls.shell.editor.TransformRunner;
import org.fxt.freexmltoolkit.service.XmlStructuralDiff;
import org.fxt.freexmltoolkit.service.XsltTransformationEngine;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

/**
 * {@code fxt-cli query}: evaluates an XPath, XQuery (3.1 or an older version) or JSONPath expression against files,
 * like the Query Console of the application ({@link TransformRunner}). Exits like grep: 0 when a
 * result was found, 1 when all results are empty.
 */
@Command(name = "query",
        mixinStandardHelpOptions = true,
        header = "Evaluate an XPath, XQuery or JSONPath expression against files.",
        footer = {
                "  # How many positions does the fund have?",
                "  fxt-cli query -e 'count(//Position)' fund.xml",
                "",
                "  # The ISINs of all positions above 10 %%, in every XML file of a folder",
                "  fxt-cli query -e '//Position[xs:decimal(TotalPercentage) gt 10]/Identifiers/ISIN/string()' data/",
                "",
                "  # An XQuery file with an external variable; a query without input",
                "  fxt-cli query --query-file report.xq --var year=2026 orders.xml",
                "  fxt-cli query -l xquery -e 'string-join((1 to 5) ! string(), \",\")'",
                "",
                "  # Develop for an XPath 2.0 engine: XPath 3.x syntax and functions are errors",
                "  fxt-cli query --lang-version 2.0 -e 'string-join(//ISIN, \",\")' fund.xml",
                "",
                "  # JSONPath (chosen for .json, .yaml and .yml files); input from a pipe",
                "  fxt-cli query -e '$.items[*].name' data.json",
                "  fxt-cli query -e '$.jobs.*.runs-on' .github/workflows/ci.yml",
                "  curl -s https://example.org/feed.xml | fxt-cli query -e '//title/string()' -",
                "",
                "  # A file of any size, record by record: the orders above 1000 (or how many there are)",
                "  fxt-cli query --records /shop/orders -e 'xs:decimal(amount) gt 1000' orders-130g.xml",
                "  fxt-cli query --records /shop/orders --count -e '@status = \"open\"' orders-130g.xml"
        },
        description = {
                "Evaluates an expression with Saxon (XPath and XQuery 3.1; map:, array: and math: are declared) "
                        + "or JSONPath, against each file, a folder's files or standard input (-). YAML files are "
                        + "queried with JSONPath on their data (several documents form an array).",
                "--lang-version picks an older XPath (1.0 on the JDK's XPath 1.0 engine, 2.0, 3.0) or XQuery "
                        + "(1.0, 3.0: checked for newer constructs before running).",
                "--records PATH reads one XML file of any size as a stream: the expression is a condition "
                        + "tested with each child of the element at PATH (names from the root, optional "
                        + "positions) as the context item, and the matching records are printed as they are in "
                        + "the file, one after another (--count: only their number). The file's index is kept in "
                        + "the Large File Viewer's cache (~/.freeXmlToolkit/cache/largefile) for files of 64 MB "
                        + "or more, so a second query reads it once.",
                "Exit code 0 when at least one result is not empty, 1 when all are empty, 3 when the expression "
                        + "or an input fails (the other inputs still run)."
        },
        sortOptions = false)
final class QueryCommand implements Callable<Integer> {

    /** Query languages. */
    enum Language { xpath, xquery, jsonpath }

    /** Output formats. */
    enum Format { text, json }

    @Spec
    CommandLine.Model.CommandSpec spec;

    @Option(names = {"-e", "--expression"}, paramLabel = "EXPR", description = "The expression.")
    String expression;

    @Option(names = "--query-file", paramLabel = "FILE",
            description = "Read the expression from FILE instead (.xq, .xquery, .xqy, .xql, .xqm: XQuery).")
    Path queryFile;

    @Option(names = {"-l", "--language"}, paramLabel = "LANG",
            description = "xpath, xquery or jsonpath. Default: from --query-file's extension, jsonpath for "
                    + ".json, .yaml and .yml inputs, else xpath.")
    Language language;

    @Option(names = "--lang-version", paramLabel = "VERSION",
            description = "Language version: XPath 1.0, 2.0, 3.0, 3.1 (default) or XQuery 1.0, 3.0, 3.1 (default).")
    String langVersion;

    @Option(names = "--var", paramLabel = "NAME=VALUE",
            description = "An external XQuery variable (string value); repeatable.")
    Map<String, String> variables = new LinkedHashMap<>();

    @Parameters(arity = "0..*", paramLabel = "INPUT",
            description = "Files, folders (searched recursively, see --include) or - for standard input.")
    List<Path> inputs = new ArrayList<>();

    @Option(names = "--include", split = ",", paramLabel = "GLOB", defaultValue = "*.xml,*.json,*.yaml,*.yml",
            description = "File names to query inside folders (default: ${DEFAULT-VALUE}).")
    List<String> include;

    @Option(names = "--with-filename", negatable = true,
            description = "Prefix each result line with its file (default: when there is more than one input).")
    Boolean withFilename;

    @Option(names = "--records", paramLabel = "PATH",
            description = "Test each child of the element at PATH (such as /shop/orders) with the expression and "
                    + "print the matching records; reads one XML file of any size as a stream.")
    String records;

    @Option(names = "--count", description = "With --records: print only the number of matching records.")
    boolean count;

    @Option(names = "--threads", paramLabel = "N", defaultValue = "0",
            description = "With --records: parts of the file read at once (0 = automatic, up to 4; 1 for hard "
                    + "disks and network drives).")
    int threads;

    @Option(names = {"-f", "--format"}, paramLabel = "FORMAT", defaultValue = "text",
            description = "text or json (one object per input: file, result, error). Default: ${DEFAULT-VALUE}.")
    Format format;

    @Option(names = {"-o", "--output"}, paramLabel = "FILE", description = "Write the results to FILE.")
    Path output;

    /** The standard input, for {@code -}; tests replace it. */
    static java.util.function.Supplier<java.io.InputStream> stdin = () -> System.in;

    private static final Path STDIN = Path.of("-");

    private static final java.util.regex.Pattern XML_DECLARATION = java.util.regex.Pattern.compile("^\\s*<\\?xml\\s[^>]*\\?>\\s*");

    /** One input: a file or standard input. */
    private record Input(String name, Path file) {
    }

    @Override
    public Integer call() throws IOException {
        CommandLine commandLine = spec.commandLine();
        if ((expression == null) == (queryFile == null)) {
            throw new CommandLine.ParameterException(commandLine, "Give the expression with -e or --query-file (one of them)");
        }
        String query = expression;
        if (queryFile != null) {
            CliSupport.requireFile(commandLine, queryFile, "Query file");
            query = CliSupport.read(queryFile);
        }
        if (records != null) {
            return queryRecords(commandLine, query);
        }
        if (count) {
            throw new CommandLine.ParameterException(commandLine, "--count is for --records");
        }
        List<Input> sources = inputs(commandLine);
        Language lang = language != null ? language : languageFor(sources);
        if (sources.isEmpty() && lang != Language.xquery) {
            throw new CommandLine.ParameterException(commandLine,
                    "Give a file to query (only an XQuery runs without input)");
        }
        if (!variables.isEmpty() && lang != Language.xquery) {
            throw new CommandLine.ParameterException(commandLine, "--var is for XQuery only");
        }
        org.fxt.freexmltoolkit.service.standards.XPathVersion xpathVersion = null;
        org.fxt.freexmltoolkit.service.standards.XQueryVersion xqueryVersion = null;
        if (langVersion != null) {
            switch (lang) {
                case xpath -> xpathVersion = CliSupport.version(commandLine,
                        org.fxt.freexmltoolkit.service.standards.XPathVersion.class, langVersion, "XPath");
                case xquery -> xqueryVersion = CliSupport.version(commandLine,
                        org.fxt.freexmltoolkit.service.standards.XQueryVersion.class, langVersion, "XQuery");
                case jsonpath -> throw new CommandLine.ParameterException(commandLine,
                        "--lang-version is for XPath and XQuery only");
            }
        }
        CliSupport.initServices();

        boolean prefix = withFilename != null ? withFilename : sources.size() > 1;
        StringBuilder text = new StringBuilder();
        JsonArray json = new JsonArray();
        boolean found = false;
        boolean failed = false;
        List<Input> runs = sources.isEmpty() ? java.util.Collections.singletonList(null) : sources;
        for (Input source : runs) {
            String name = source == null ? "" : source.name();
            String content;
            try {
                content = source == null ? "" : source.file() == STDIN
                        ? new String(stdin.get().readAllBytes(), StandardCharsets.UTF_8) : CliSupport.read(source.file());
            } catch (IOException e) {
                commandLine.getErr().println(name + ": error: cannot read: " + e.getMessage());
                failed = true;
                json.add(entry(name, null, "cannot read: " + e.getMessage()));
                continue;
            }
            String error = null;
            String result = null;
            org.fxt.freexmltoolkit.service.query.QueryError queryError = null;
            if (lang == Language.xquery && !content.isBlank()) {
                // the engine would run an XQuery without context on a broken document
                error = XmlStructuralDiff.wellFormednessError(content);
            }
            boolean yaml = source != null && source.file() != STDIN && isYaml(source.file());
            if (yaml && lang != Language.jsonpath) {
                error = "YAML files are queried with JSONPath (-l jsonpath)";
            }
            if (error == null) {
                String baseUri = source == null || source.file() == STDIN ? null
                        : source.file().toAbsolutePath().toUri().toString();
                TransformRunner.QueryRun run = switch (lang) {
                    case xpath -> TransformRunner.xpath(content, query, xpathVersion, baseUri);
                    case jsonpath -> yaml ? TransformRunner.yamlPath(content, query)
                            : TransformRunner.jsonPath(content, query);
                    case xquery -> TransformRunner.xquery(content, query, new LinkedHashMap<>(variables),
                            XsltTransformationEngine.OutputFormat.XML, xqueryVersion, baseUri);
                };
                if (run.failure() != null) {
                    error = run.text().startsWith("ERROR: ") ? run.text().substring(7) : run.text();
                    queryError = run.error();
                } else {
                    // like grep, results only: the serializer's XML declaration is not one
                    result = stripTrailingNewline(XML_DECLARATION.matcher(run.text()).replaceFirst(""));
                }
            }
            if (error != null) {
                failed = true;
                commandLine.getErr().println((name.isEmpty() ? "" : name + ": ") + "error: " + error);
            } else if (!result.isBlank()) {
                found = true;
                if (format == Format.text) {
                    append(text, result, prefix ? name + ": " : "");
                }
            }
            json.add(queryError == null ? entry(name, result, error) : entry(name, queryError));
        }

        String out = format == Format.json
                ? new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(json) + "\n"
                : text.toString();
        if (output != null) {
            CliSupport.write(output, out);
        } else {
            // picocli owns the stream: print and flush, never close it
            commandLine.getOut().print(out);
            commandLine.getOut().flush();
        }
        if (failed) {
            return ExitCodes.NOT_RUN;
        }
        return found ? ExitCodes.OK : ExitCodes.FAILED;
    }

    /** {@code --records}: the matching children of one element of a file of any size, as a stream. */
    private int queryRecords(CommandLine commandLine, String condition) throws IOException {
        if (inputs.size() != 1 || inputs.getFirst().equals(STDIN) || !java.nio.file.Files.isRegularFile(inputs.getFirst())) {
            throw new CommandLine.ParameterException(commandLine, "--records reads one XML file (not a folder or -)");
        }
        if (language != null && language != Language.xpath || langVersion != null || !variables.isEmpty()) {
            throw new CommandLine.ParameterException(commandLine,
                    "--records takes an XPath 3.1 condition (no --language, --lang-version or --var)");
        }
        if (threads < 0) {
            throw new CommandLine.ParameterException(commandLine, "--threads must be 0 or more");
        }
        Path file = inputs.getFirst();
        int parts = threads > 0 ? threads : Math.min(4, Runtime.getRuntime().availableProcessors());
        var cache = org.fxt.freexmltoolkit.service.largefile.LargeFileIndexCache.inUserCache(
                org.fxt.freexmltoolkit.service.largefile.LargeFileIndexCache.maxMb(
                        System.getProperty("fxt." + org.fxt.freexmltoolkit.service.largefile.LargeFileIndexCache.MAX_MB_PROPERTY)));
        boolean printRecords = !count && format == Format.text;
        java.io.OutputStream[] opened = new java.io.OutputStream[1];
        var progress = CliProgress.forTerminal(commandLine.getErr());
        org.fxt.freexmltoolkit.service.largefile.LargeRecordQuery.Result result;
        try { // NOPMD - the output is opened lazily inside and closed in finally
            result = org.fxt.freexmltoolkit.service.largefile.LargeRecordQuery.run(file, records, condition,
                    !printRecords ? null : charset -> {
                        opened[0] = output != null ? openOutput(commandLine) : new DecodingStream(commandLine.getOut(), charset);
                        return opened[0];
                    }, parts, cache, progress);
        } catch (IllegalArgumentException | IOException | java.io.UncheckedIOException e) {
            commandLine.getErr().println(file + ": error: " + e.getMessage());
            if (format == Format.json) {
                JsonArray json = new JsonArray();
                json.add(entry(file.toString(), null, e.getMessage()));
                print(commandLine, new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(json) + "\n");
            }
            return ExitCodes.NOT_RUN;
        } finally {
            CliProgress.end(progress);
            if (opened[0] != null && output != null) {
                opened[0].close();
            }
        }
        if (result.skipped() > 0) {
            commandLine.getErr().println(file + ": " + result.skipped() + " records could not be tested (too large or not "
                    + "well-formed on their own)");
        }
        if (format == Format.json) {
            JsonObject entry = new JsonObject();
            entry.addProperty("file", file.toString());
            entry.addProperty("records", result.parent());
            entry.addProperty("matched", result.matched());
            entry.addProperty("tested", result.scanned());
            entry.addProperty("skipped", result.skipped());
            print(commandLine, new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(entry) + "\n");
        } else if (count) {
            print(commandLine, result.matched() + "\n");
        }
        return result.matched() > 0 ? ExitCodes.OK : ExitCodes.FAILED;
    }

    private java.io.OutputStream openOutput(CommandLine commandLine) {
        try {
            return new java.io.BufferedOutputStream(java.nio.file.Files.newOutputStream(output), 1 << 16);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** Writes text to -o or standard output. */
    private void print(CommandLine commandLine, String text) throws IOException {
        if (output != null) {
            CliSupport.write(output, text);
        } else {
            commandLine.getOut().print(text);
            commandLine.getOut().flush();
        }
    }

    /** Bytes in the file's charset to picocli's writer, decoded at each flush (always at a record's end). */
    private static final class DecodingStream extends java.io.OutputStream {
        private final java.io.PrintWriter out;
        private final java.nio.charset.Charset charset;
        private final java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();

        DecodingStream(java.io.PrintWriter out, java.nio.charset.Charset charset) {
            this.out = out;
            this.charset = charset;
        }

        @Override
        public void write(int b) {
            buffer.write(b);
        }

        @Override
        public void write(byte[] bytes, int offset, int length) {
            buffer.write(bytes, offset, length);
        }

        @Override
        public void flush() {
            out.print(buffer.toString(charset));
            out.flush();
            buffer.reset();
        }
    }

    private List<Input> inputs(CommandLine commandLine) {
        List<Input> sources = new ArrayList<>();
        List<Path> files = new ArrayList<>();
        for (Path input : inputs) {
            if (input.equals(STDIN)) {
                sources.add(new Input("-", STDIN));
            } else {
                files.add(input);
            }
        }
        for (Path file : CliSupport.expand(commandLine, files, include)) {
            sources.add(new Input(file.toString(), file));
        }
        return sources;
    }

    /** The language when none is given: from the query file's extension, else from the inputs. */
    private Language languageFor(List<Input> sources) {
        if (queryFile != null) {
            String ext = CliSupport.extension(queryFile).toLowerCase(Locale.ROOT);
            if (List.of("xq", "xquery", "xqy", "xql", "xqm").contains(ext)) {
                return Language.xquery;
            }
        }
        boolean allJson = !sources.isEmpty() && sources.stream().allMatch(
                s -> s.file() != STDIN && (CliSupport.extension(s.file()).equalsIgnoreCase("json") || isYaml(s.file())));
        return allJson ? Language.jsonpath : Language.xpath;
    }

    private static boolean isYaml(Path file) {
        String extension = CliSupport.extension(file).toLowerCase(Locale.ROOT);
        return extension.equals("yaml") || extension.equals("yml");
    }

    /** A failed XPath / XQuery: message plus code, kind, position, hint and corrections. */
    private static JsonObject entry(String file, org.fxt.freexmltoolkit.service.query.QueryError e) {
        JsonObject o = entry(file, null, e.message());
        if (e.code() != null) {
            o.addProperty("code", e.code());
        }
        o.addProperty("kind", e.kind().name().toLowerCase(java.util.Locale.ROOT));
        if (e.hasPosition()) {
            o.addProperty("line", e.line());
            o.addProperty("column", e.column());
        }
        if (e.hasDocumentPosition()) {
            // kind "document": the input is not well-formed; the position is in the input, not in the query
            o.addProperty("documentLine", e.documentLine());
            if (e.documentColumn() > 0) {
                o.addProperty("documentColumn", e.documentColumn());
            }
        }
        if (e.hint() != null) {
            o.addProperty("hint", e.hint());
        }
        if (!e.suggestions().isEmpty()) {
            com.google.gson.JsonArray suggestions = new com.google.gson.JsonArray();
            e.suggestions().forEach(sg -> suggestions.add(sg.label()));
            o.add("suggestions", suggestions);
        }
        return o;
    }

    private static JsonObject entry(String file, String result, String error) {
        JsonObject o = new JsonObject();
        if (!file.isEmpty()) {
            o.addProperty("file", file);
        }
        if (result != null) {
            o.addProperty("result", result);
        }
        if (error != null) {
            o.addProperty("error", error);
        }
        return o;
    }

    private static void append(StringBuilder text, String result, String prefix) {
        for (String line : result.split("\\R", -1)) {
            text.append(prefix).append(line).append('\n');
        }
    }

    private static String stripTrailingNewline(String text) {
        String t = text == null ? "" : text;
        while (t.endsWith("\n") || t.endsWith("\r")) {
            t = t.substring(0, t.length() - 1);
        }
        return t;
    }
}
