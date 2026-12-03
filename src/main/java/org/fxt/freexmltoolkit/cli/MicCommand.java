package org.fxt.freexmltoolkit.cli;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import org.fxt.freexmltoolkit.service.AdminPolicy;
import org.fxt.freexmltoolkit.service.finance.FinancialIdentifiers;
import org.fxt.freexmltoolkit.service.finance.mic.Mic;
import org.fxt.freexmltoolkit.service.finance.mic.MicElements;
import org.fxt.freexmltoolkit.service.finance.mic.MicRecord;

import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

/** {@code fxt-cli mic}: looks MICs up in the ISO 10383 list - given on the command line or found in XML files. */
@Command(name = "mic",
        mixinStandardHelpOptions = true,
        header = "Look MICs (market identifier codes) up in the ISO 10383 list.",
        description = {
                "Checks the given MICs, and every MIC in the XML files given with --file (StockMarket, Exchange, "
                        + "TradVn, TradgVn, MIC, AIIExchangeCode, MarketCode of type MIC), against the ISO 10383 list. "
                        + "The list is downloaded once from www.iso20022.org and renewed after a week (Settings → MIC "
                        + "list); no code is sent anywhere. Exit code 1 when a MIC is invalid, not in the list or expired."
        },
        footerHeading = "%nExamples:%n",
        footer = {
                "  # Two MICs",
                "  fxt-cli mic XLUX WBAH",
                "",
                "  # Every MIC of a FundsXML file, as JSON",
                "  fxt-cli mic --file fund.xml -f json"
        },
        sortOptions = false)
final class MicCommand implements Callable<Integer> {

    enum Format { TEXT, JSON }

    @Spec
    CommandLine.Model.CommandSpec spec;

    @Parameters(arity = "0..*", paramLabel = "MIC", description = "MICs to look up.")
    List<String> mics = new ArrayList<>();

    @Option(names = "--file", paramLabel = "FILE", description = "Look up every MIC found in this XML file (repeatable).")
    List<Path> files = new ArrayList<>();

    @Option(names = {"-f", "--format"}, paramLabel = "FORMAT", defaultValue = "text",
            description = "text or json (default: ${DEFAULT-VALUE}).")
    String format;

    @Override
    public Integer call() throws Exception {
        CommandLine commandLine = spec.commandLine();
        Format fmt;
        try {
            fmt = Format.valueOf(format.strip().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new CommandLine.ParameterException(commandLine, "--format: text or json, not " + format, e);
        }
        if (mics.isEmpty() && files.isEmpty()) {
            throw new CommandLine.ParameterException(commandLine, "Give MICs or --file");
        }
        CliSupport.initServices();
        if (!Mic.allowed()) {
            commandLine.getErr().println("fxt-cli mic: the MIC list is turned off by the administrator ("
                    + AdminPolicy.KEY_MIC_ALLOWED + "=false)");
            return ExitCodes.NOT_RUN;
        }
        Set<String> wanted = new LinkedHashSet<>();
        List<String> invalid = new ArrayList<>();
        for (String mic : mics) {
            String m = mic.strip().toUpperCase(java.util.Locale.ROOT);
            String problem = FinancialIdentifiers.checkMic(m);
            if (problem == null) {
                wanted.add(m);
            } else {
                invalid.add(problem);
            }
        }
        for (Path file : files) {
            CliSupport.requireFile(commandLine, file, "File");
            for (MicElements.Found found : MicElements.scan(CliSupport.read(file))) {
                wanted.add(found.mic());
            }
        }
        Map<String, MicRecord> records;
        try {
            records = wanted.isEmpty() ? Map.of() : Mic.list().lookup(wanted, Mic.maxAge());
        } catch (java.io.IOException e) {
            commandLine.getErr().println("fxt-cli mic: the ISO 10383 list could not be downloaded: " + e.getMessage());
            return ExitCodes.NOT_RUN;
        }
        // in the order asked, unknown codes included
        Map<String, MicRecord> answers = new LinkedHashMap<>();
        wanted.forEach(m -> answers.put(m, records.get(m)));
        var out = commandLine.getOut(); // NOPMD - picocli's stream, owned by CommandLine
        boolean problems = !invalid.isEmpty();
        if (fmt == Format.JSON) {
            JsonArray array = new JsonArray();
            for (var entry : answers.entrySet()) {
                MicRecord.Problem p = problem(entry.getKey(), entry.getValue());
                problems |= p != null;
                array.add(json(entry.getKey(), entry.getValue(), p));
            }
            JsonObject root = new JsonObject();
            root.add("records", array);
            JsonArray bad = new JsonArray();
            invalid.forEach(bad::add);
            root.add("invalid", bad);
            Mic.list().lastUpdated().ifPresent(t -> root.addProperty("listDate", t.toString()));
            out.println(new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(root));
        } else {
            invalid.forEach(out::println);
            for (var entry : answers.entrySet()) {
                MicRecord r = entry.getValue();
                MicRecord.Problem p = problem(entry.getKey(), r);
                problems |= p != null;
                out.println(r != null ? r.summary() : MicRecord.isNoMarket(entry.getKey())
                        ? entry.getKey() + ": no market / off exchange" : entry.getKey() + ": not in the list");
                if (p != null) {
                    out.println("  " + p.severity().name().toLowerCase(java.util.Locale.ROOT) + ": " + p.message());
                }
            }
            if (answers.isEmpty() && invalid.isEmpty()) {
                out.println("No MIC found.");
            }
        }
        out.flush();
        return problems ? ExitCodes.FAILED : ExitCodes.OK;
    }

    private static MicRecord.Problem problem(String mic, MicRecord r) {
        if (r != null) {
            return r.problem();
        }
        return MicRecord.isNoMarket(mic) ? null : MicRecord.unknown(mic);
    }

    private static JsonObject json(String mic, MicRecord r, MicRecord.Problem p) {
        JsonObject o = new JsonObject();
        o.addProperty("mic", mic);
        o.addProperty("found", r != null);
        if (r != null) {
            o.addProperty("name", r.name());
            o.addProperty("operatingMic", r.operatingMic());
            o.addProperty("segment", r.segment());
            o.addProperty("country", r.country());
            o.addProperty("city", r.city());
            o.addProperty("status", r.status());
            o.addProperty("expiry", r.expiryDate().isEmpty() ? null : r.expiryDate());
        }
        o.addProperty("problem", p == null ? null : p.message());
        o.addProperty("severity", p == null ? null : p.severity().name().toLowerCase(java.util.Locale.ROOT));
        return o;
    }
}
