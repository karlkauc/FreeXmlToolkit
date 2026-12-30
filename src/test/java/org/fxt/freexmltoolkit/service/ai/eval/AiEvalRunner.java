package org.fxt.freexmltoolkit.service.ai.eval;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.fxt.freexmltoolkit.service.SandboxedQuery;
import org.fxt.freexmltoolkit.service.ai.agent.CandidateExtractor;
import org.fxt.freexmltoolkit.service.ai.agent.CodeFixVerifier;
import org.fxt.freexmltoolkit.service.ai.agent.InAppToolContext;
import org.fxt.freexmltoolkit.service.ai.agent.ProblemFixVerifier;
import org.fxt.freexmltoolkit.service.ai.agent.QueryVerifier;
import org.fxt.freexmltoolkit.service.ai.agent.VerifiedGeneration;
import org.fxt.freexmltoolkit.service.ai.agent.Verifier;
import org.fxt.freexmltoolkit.service.ai.agent.XsltVerifier;
import org.fxt.freexmltoolkit.service.ai.context.AiContext;
import org.fxt.freexmltoolkit.service.ai.context.DataLevel;
import org.fxt.freexmltoolkit.service.ai.provider.AuthHeader;
import org.fxt.freexmltoolkit.service.ai.provider.CancelToken;
import org.fxt.freexmltoolkit.service.ai.provider.ChatMessage;
import org.fxt.freexmltoolkit.service.ai.provider.ChatProvider;
import org.fxt.freexmltoolkit.service.ai.provider.ChatRequest;
import org.fxt.freexmltoolkit.service.ai.provider.OpenAiCompatibleProvider;
import org.fxt.freexmltoolkit.service.ai.provider.ProviderConfig;
import org.fxt.freexmltoolkit.service.ai.provider.ProviderKind;
import org.fxt.freexmltoolkit.service.ai.provider.ProviderPreset;
import org.fxt.freexmltoolkit.service.ai.provider.anthropic.AnthropicProvider;
import org.fxt.freexmltoolkit.service.ai.tool.ToolContext;
import org.fxt.freexmltoolkit.service.ai.tool.ToolLimits;


/**
 * Runs the evaluation set ({@code src/test/resources/ai/evals/cases.json}) against a real model and writes
 * {@code build/ai-eval.md}: per case whether the candidate was verified on the first try, after repair rounds, or not
 * at all, and whether a query's result equals the expected one. Not part of {@code test}; started by
 * {@code ./gradlew aiEval -Pai.baseUrl=… -Pai.model=… [-Pai.kind=anthropic] [-Pai.levels=SCHEMA,STRUCTURE,EXCERPTS]}, the key from {@code FXT_AI_KEY}.
 */
public final class AiEvalRunner {

    private record Result(String id, String kind, String language, DataLevel level, String status, int repairs,
                          boolean expectedMatched, long millis, String note) {
    }

    public static void main(String[] args) throws Exception {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        String baseUrl = require("ai.baseUrl");
        String model = require("ai.model");
        boolean anthropic = "anthropic".equalsIgnoreCase(System.getProperty("ai.kind", ""));
        String key = System.getenv("FXT_AI_KEY");
        ProviderPreset preset = anthropic ? ProviderPreset.ANTHROPIC : ProviderPreset.CUSTOM;
        ProviderConfig config = new ProviderConfig("eval", "eval", anthropic ? ProviderKind.ANTHROPIC
                : ProviderKind.OPENAI_COMPATIBLE, preset, baseUrl, model, null, AuthHeader.BEARER, null, 4096, 900);
        ChatProvider provider = anthropic ? new AnthropicProvider(config, key) : new OpenAiCompatibleProvider(config, key);
        String only = System.getProperty("ai.cases", "");

        List<DataLevel> levels = Stream.of(System.getProperty("ai.levels", "EXCERPTS").split(","))
                .map(l -> DataLevel.valueOf(l.strip().toUpperCase(Locale.ROOT))).toList();
        EvalSet set = new EvalSet(Files.createTempDirectory("fxt-ai-eval"));
        List<Result> results = new ArrayList<>();
        for (String id : set.ids()) {
            if (!only.isBlank() && !List.of(only.split(",")).contains(id)) {
                continue;
            }
            EvalSet.Case c = set.load(id);
            for (DataLevel level : levels) {
                results.add(run(c, level, provider));
                System.out.println(results.getLast());
            }
        }
        report(results, model, baseUrl);
        System.exit(0);
    }

    private static Result run(EvalSet.Case c, DataLevel level, ChatProvider provider) {
        // -Pai.answers=none asks without naming a language, to compare
        AiContext ai = "none".equals(System.getProperty("ai.answers")) ? EvalSet.request(c, level, null)
                : EvalSet.request(c, level);
        if (ai == null) {
            return new Result(c.id(), c.kind(), c.language(), level, "not sent", 0, false, 0,
                    "the level needs a schema");
        }
        List<File> files = Stream.of(c.schema(), c.targetSchema(), c.schematron()).filter(Objects::nonNull)
                .map(Path::toFile).toList();
        ToolContext context = InAppToolContext.forFiles(files, List.of(), ToolLimits.DEFAULTS);
        if (c.kind().equals("explain")) {
            return explain(c, level, ai, provider);
        }
        CandidateExtractor extractor;
        Verifier verifier;
        switch (c.kind()) {
            case "xpath", "xquery" -> {
                boolean xquery = c.kind().equals("xquery");
                extractor = xquery ? CandidateExtractor.xquery() : CandidateExtractor.xpath();
                verifier = new QueryVerifier(xquery ? SandboxedQuery.Language.XQUERY : SandboxedQuery.Language.XPATH,
                        c.xml(), null, context);
            }
            case "xslt" -> {
                extractor = CandidateExtractor.xslt();
                verifier = new XsltVerifier(c.xml(), c.target(), c.targetSchema(), context);
            }
            case "fix_xslt", "fix_schematron" -> {
                extractor = CandidateExtractor.json();
                verifier = "fix_xslt".equals(c.kind())
                        ? CodeFixVerifier.xslt(c.xml(), c.problem(), null, java.util.Map.of(), ToolLimits.DEFAULTS)
                        : CodeFixVerifier.schematron(c.xml(), c.problem(), null, ToolLimits.DEFAULTS);
            }
            case "schematron_rule" -> {
                extractor = CandidateExtractor.schematron();
                verifier = new org.fxt.freexmltoolkit.service.ai.agent.SchematronRuleVerifier(c.xml(), null, null, null,
                        ToolLimits.DEFAULTS);
            }
            case "fix_group" -> {
                extractor = CandidateExtractor.json();
                verifier = new org.fxt.freexmltoolkit.service.ai.agent.GroupFixVerifier(c.xml(),
                        EvalSet.group(c.xml(), c.schema(), c.schematron()), c.schema(), c.schematron(), context);
            }
            default -> {
                extractor = CandidateExtractor.json();
                verifier = new ProblemFixVerifier(c.xml(), c.problem(), c.schema(), c.schematron(), context);
            }
        }
        long start = System.nanoTime();
        String status;
        int repairs = 0;
        boolean matched = false;
        String note = "";
        try {
            VerifiedGeneration.Outcome outcome = new VerifiedGeneration().run(provider, new ChatRequest(
                    ai.systemPrompt(), List.of(ChatMessage.user(ai.userText())), List.of(), 0, null), extractor,
                    verifier, 3, null, CancelToken.none(), level);
            repairs = outcome.repairRounds();
            status = outcome.status() == VerifiedGeneration.Status.VERIFIED
                    ? (repairs == 0 ? "verified first try" : "verified after repair")
                    : outcome.status().name().toLowerCase(Locale.ROOT);
            if (c.expected() != null && verifier instanceof QueryVerifier q && q.lastOutcome() != null) {
                String got = EvalSet.normalise(q.lastOutcome().output());
                matched = got.equals(EvalSet.normalise(c.expected()));
                note = matched ? "" : "`" + oneLine(outcome.candidate()) + "` got: " + oneLine(got);
            } else if (c.kind().startsWith("fix_")
                    && verifier instanceof org.fxt.freexmltoolkit.service.ai.agent.FixVerifier fix) {
                var plan = outcome.candidate() == null ? null : fix.planFor(outcome.candidate());
                matched = plan != null && plan.applyTo(c.xml()).contains(c.expected());
                note = matched ? "" : oneLine(outcome.candidate()) + " — " + oneLine(outcome.verification() == null ? ""
                        : outcome.verification().feedbackForModel());
            } else if (c.kind().equals("schematron_rule")) {
                matched = outcome.candidate() != null && EvalSet.separates(c, outcome.candidate());
                note = matched ? "" : oneLine(outcome.verification() == null ? "" : outcome.verification()
                        .feedbackForModel()) + " — " + oneLine(outcome.candidate());
            } else if (verifier instanceof XsltVerifier) {
                matched = outcome.verification() != null && outcome.verification().checks().stream()
                        .anyMatch(ch -> ch.detail() != null && ch.detail().contains("identical"));
            } else {
                matched = outcome.status() == VerifiedGeneration.Status.VERIFIED;
            }
        } catch (Exception e) {
            status = "error";
            note = e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        return new Result(c.id(), c.kind(), c.language(), level, status, repairs, matched,
                (System.nanoTime() - start) / 1_000_000, note);
    }

    /** An explanation is not verified; what can be measured is whether it is in the user's language. */
    private static Result explain(EvalSet.Case c, DataLevel level, AiContext ai, ChatProvider provider) {
        long start = System.nanoTime();
        try {
            String answer = provider.chat(new ChatRequest(ai.systemPrompt(), List.of(ChatMessage.user(ai.userText())),
                    List.of(), 0, null), null, CancelToken.none()).text();
            boolean german = EvalSet.isGerman(answer);
            return new Result(c.id(), c.kind(), c.language(), level, "answered", 0, german == c.language().equals("de"),
                    (System.nanoTime() - start) / 1_000_000, oneLine(answer));
        } catch (Exception e) {
            return new Result(c.id(), c.kind(), c.language(), level, "error", 0, false, 0, e.getClass().getSimpleName()
                    + ": " + e.getMessage());
        }
    }

    private static void report(List<Result> results, String model, String baseUrl) throws IOException {
        StringBuilder md = new StringBuilder("# AI evaluation\n\nModel `" + model + "` at `" + baseUrl + "`, "
                + java.time.LocalDate.now() + "\n\n| Case | Kind | Language | Level | Outcome | Repairs | Expected result"
                + " | ms | Note |\n|---|---|---|---|---|---|---|---|---|\n");
        for (Result r : results) {
            md.append("| ").append(r.id()).append(" | ").append(r.kind()).append(" | ").append(r.language())
                    .append(" | ").append(r.level()).append(" | ").append(r.status()).append(" | ").append(r.repairs())
                    .append(" | ").append(r.expectedMatched() ? "yes" : "no").append(" | ").append(r.millis())
                    .append(" | ").append(r.note().replace("|", "\\|").replace("\n", " ")).append(" |\n");
        }
        md.append("\n| Level | Language | Cases | Verified first try | After repair | Expected result |\n"
                + "|---|---|---|---|---|---|\n");
        results.stream().filter(r -> !r.status().equals("not sent")).collect(Collectors.groupingBy(r -> r.level()
                + " | " + r.language(), TreeMap::new, Collectors.toList())).forEach((group, rows) -> md.append("| ")
                .append(group).append(" | ").append(rows.size()).append(" | ")
                .append(rows.stream().filter(r -> r.status().equals("verified first try")).count()).append(" | ")
                .append(rows.stream().filter(r -> r.status().equals("verified after repair")).count()).append(" | ")
                .append(rows.stream().filter(Result::expectedMatched).count()).append(" |\n"));
        Path out = Path.of("build", "ai-eval.md");
        Files.createDirectories(out.getParent());
        Files.writeString(out, md);
        System.out.println(md);
    }

    private static String oneLine(String text) {
        String line = text == null ? "" : text.strip().replaceAll("\\s+", " ").replace("|", "\\|").replace("`", "'");
        return line.length() > 120 ? line.substring(0, 120) + "…" : line;
    }

    private static String require(String name) {
        String value = System.getProperty(name);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Set -P" + name + "=…");
        }
        return value;
    }
}
