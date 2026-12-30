package org.fxt.freexmltoolkit.service.ai.eval;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.fxt.freexmltoolkit.controls.shell.editor.ValidationProblem;
import org.fxt.freexmltoolkit.controls.shell.editor.ValidationRunner;
import org.fxt.freexmltoolkit.service.SandboxedQuery;
import org.fxt.freexmltoolkit.service.ai.context.AiContext;
import org.fxt.freexmltoolkit.service.ai.context.ContextBudget;
import org.fxt.freexmltoolkit.service.ai.context.ContextBuilder;
import org.fxt.freexmltoolkit.service.ai.context.DataLevel;
import org.fxt.freexmltoolkit.service.ai.context.DomainKnowledge;
import org.fxt.freexmltoolkit.service.ai.context.ValidationProblemFacts;
import org.fxt.freexmltoolkit.service.fundsxml.FundsXmlDataQuality;
import org.fxt.freexmltoolkit.service.fundsxml.knowledge.FundsXmlContextKnowledge;
import org.fxt.freexmltoolkit.service.fundsxml.knowledge.FundsXmlKnowledge;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * The evaluation set ({@code src/test/resources/ai/evals/cases.json}) and the requests built from it: used with a real
 * model by {@link AiEvalRunner} and without one by {@code EvalContextTest}, which checks what a request contains.
 */
final class EvalSet {

    /**
     * One case.
     *
     * @param kind         {@code xpath}, {@code xquery}, {@code xslt}, {@code fix}, {@code explain}, or {@code fix_xslt} /
     *                     {@code fix_schematron} for an error in code (the file is {@code xml}), or {@code fix_group}
     *                     ({@code editAll} breaks the document in many places), or {@code schematron_rule} for a rule
     *                     from the description {@code question}
     * @param language     the language of the question ({@code en}, {@code de})
     * @param schema       the schema of the document, or {@code null}
     * @param targetSchema the schema of a stylesheet's output, or {@code null}
     * @param question     the question or the notes for a stylesheet
     * @param expected     the expected result of a query, what the corrected code must contain (a group: the whole
     *                     document), or {@code null}
     * @param target       the wanted output of a stylesheet, or {@code null}
     * @param problem      what a fix is about, or {@code null}
     * @param needs        ends of the element paths a solution needs
     * @param rule         texts of the Schematron rule that say what the problem means
     * @param wrong        a document a new rule must report; neither the model nor the verifier sees it
     * @param right        another document it must accept, or {@code null}
     */
    record Case(String id, String kind, String language, String xml, Path schema, Path targetSchema, Path schematron,
                String question, String expected, String target, ValidationProblemFacts problem, List<String> needs,
                List<String> rule, String wrong, String right) {
    }

    /** The knowledge pack named by {@code FXT_FUNDSXML_KNOWLEDGE_PACK}; without it the requests go without. */
    static final DomainKnowledge.Source KNOWLEDGE = knowledge(System.getenv("FXT_FUNDSXML_KNOWLEDGE_PACK"));

    private final JsonObject set;
    private final Map<String, Path> schemas = new HashMap<>();
    private final Map<String, String> documents = new HashMap<>();

    EvalSet(Path work) throws IOException {
        try (InputStream in = EvalSet.class.getResourceAsStream("/ai/evals/cases.json")) {
            set = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
        for (Map.Entry<String, JsonElement> e : set.getAsJsonObject("schemas").entrySet()) {
            schemas.put(e.getKey(), Files.writeString(work.resolve(e.getKey() + ".xsd"), e.getValue().getAsString()));
        }
    }

    /** The ids in the order of the file. */
    List<String> ids() {
        List<String> ids = new ArrayList<>();
        set.getAsJsonArray("cases").forEach(c -> ids.add(c.getAsJsonObject().get("id").getAsString()));
        return ids;
    }

    /** Reads a case; expected results and problems are computed from the document, not typed in. */
    Case load(String id) throws Exception {
        for (JsonElement element : set.getAsJsonArray("cases")) {
            if (element.getAsJsonObject().get("id").getAsString().equals(id)) {
                return load(element.getAsJsonObject());
            }
        }
        throw new IllegalArgumentException("no case " + id);
    }

    private Case load(JsonObject c) throws Exception {
        String kind = c.get("kind").getAsString();
        String xml = c.has("docFile") ? document(c.get("docFile").getAsString())
                : c.has("doc") ? set.getAsJsonObject("documents").get(c.get("doc").getAsString()).getAsString()
                : c.get("xml").getAsString();
        if (c.has("edit")) {
            String from = c.getAsJsonArray("edit").get(0).getAsString();
            int at = xml.indexOf(from);
            if (at < 0) {
                throw new IllegalStateException(text(c, "id") + ": the document has no " + from);
            }
            xml = xml.substring(0, at) + c.getAsJsonArray("edit").get(1).getAsString()
                    + xml.substring(at + from.length());
        }
        String correct = xml;
        if (c.has("editAll")) {
            xml = xml.replaceAll(c.getAsJsonArray("editAll").get(0).getAsString(),
                    c.getAsJsonArray("editAll").get(1).getAsString());
        }
        boolean xslt = "xslt".equals(kind);
        Path named = c.has("schema") ? schemas.get(text(c, "schema")) : null;
        Path schema = c.has("schemaFile") ? resource(text(c, "schemaFile")) : xslt ? null : named;
        Path targetSchema = c.has("targetSchema") ? schemas.get(text(c, "targetSchema")) : xslt ? named : null;
        Path schematron = c.has("schematronFile") ? resource(text(c, "schematronFile")) : null;
        String reference = text(c, "reference");
        String result = reference == null ? null : run(xml, reference, xslt || "xquery".equals(kind));
        ValidationProblemFacts problem = "fix_group".equals(kind) ? group(xml, schema, schematron).getFirst()
                : kind.startsWith("fix_") ? checked(xml, "fix_xslt".equals(kind))
                : !"fix".equals(kind) && !"explain".equals(kind) ? null
                : c.has("message") ? new ValidationProblemFacts("XSD", "error", c.get("line").getAsInt(), 0,
                        text(c, "message"), null, null)
                : reported(xml, schema, schematron, text(c, "source"));
        return new Case(text(c, "id"), kind, c.has("lang") ? text(c, "lang") : "en", xml, schema, targetSchema,
                schematron, xslt ? c.has("notes") ? text(c, "notes") : "" : text(c, "question"),
                xslt ? null : c.has("editAll") ? correct : result != null ? result : text(c, "expected"),
                !xslt ? null : result != null ? result : text(c, "target"), problem, list(c, "needs"), list(c, "rule"),
                edited(c, "wrong", xml), edited(c, "right", xml));
    }

    private static String edited(JsonObject c, String name, String xml) {
        if (!c.has(name)) {
            return null;
        }
        String from = c.getAsJsonArray(name).get(0).getAsString();
        if (!xml.contains(from)) {
            throw new IllegalStateException(text(c, "id") + ": the document has no " + from);
        }
        return xml.replaceFirst(java.util.regex.Pattern.quote(from), java.util.regex.Matcher.quoteReplacement(
                c.getAsJsonArray(name).get(1).getAsString()));
    }

    /** Whether a rule reports the wrong document and accepts the other one, which it was never checked with. */
    static boolean separates(Case c, String rule) {
        var wrong = org.fxt.freexmltoolkit.service.SchematronServiceImpl.runIsolated(c.wrong(), rule);
        var right = org.fxt.freexmltoolkit.service.SchematronServiceImpl.runIsolated(c.right(), rule);
        return wrong.ran() && right.ran() && !wrong.findings().isEmpty() && right.findings().isEmpty();
    }

    /** The request the application would build, or {@code null} when it would send nothing at this level. */
    static AiContext request(Case c, DataLevel level) {
        return request(c, level, Locale.of(c.language()));
    }

    /** @param answers the language of explanations, or {@code null} to leave it to the model */
    static AiContext request(Case c, DataLevel level, Locale answers) {
        ContextBuilder builder = new ContextBuilder(level, ContextBudget.DEFAULT, answers, KNOWLEDGE);
        return switch (c.kind()) {
            case "xpath", "xquery" -> builder.lacksSchema(c.schema()) ? null
                    : builder.forQuery(c.xml(), c.schema(), c.question(), "xquery".equals(c.kind()));
            case "xslt" -> builder.lacksSchema(c.schema()) || builder.lacksSchema(c.targetSchema()) ? null
                    : builder.forStylesheet(c.xml(), c.schema(), c.target(), c.targetSchema(), c.question(), "3.0", null);
            case "schematron_rule" -> builder.lacksSchema(c.schema()) ? null
                    : builder.forSchematronRule(c.xml(), c.schema(), c.question(), null, true);
            case "fix_xslt", "fix_schematron" -> !level.allows(DataLevel.EXCERPTS) ? null : builder.forCodeProblem(c.xml(),
                    "fix_xslt".equals(c.kind()) ? "XSLT stylesheet" : "Schematron schema", c.problem());
            case "fix_group" -> builder.forProblemGroup(c.xml(), c.schema(), c.schematron(), group(c.xml(), c.schema(),
                    c.schematron()));
            default -> builder.forProblem(c.xml(), c.schema(), c.schematron(), c.problem(), !"explain".equals(c.kind()));
        };
    }

    /** What a query result means: string values, one space for any white space, no trailing zeros of a number. */
    static String normalise(String text) {
        return text == null ? "" : text.replaceAll("<[^>]+>", " ").strip().replaceAll("\\s+", " ")
                .replaceAll("\\.0+(?=\\s|$)", "");
    }

    /** Whether a text reads as German: its most frequent small words. */
    static boolean isGerman(String text) {
        String words = " " + text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}]+", " ") + " ";
        return count(words, "der", "die", "das", "und", "ist", "nicht", "muss", "wird", "ein", "eine")
                > count(words, "the", "and", "is", "not", "must", "of", "to", "a", "that", "be");
    }

    private static long count(String words, String... wanted) {
        return java.util.Arrays.stream(words.strip().split(" ")).filter(List.of(wanted)::contains).count();
    }

    private static DomainKnowledge.Source knowledge(String pack) {
        if (pack == null || pack.isBlank()) {
            return DomainKnowledge.Source.NONE;
        }
        try {
            DomainKnowledge knowledge = new FundsXmlContextKnowledge(FundsXmlKnowledge.load(Path.of(pack)));
            return xml -> FundsXmlDataQuality.isFundsXml(xml) ? Optional.of(knowledge) : Optional.empty();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    static Path resource(String name) throws Exception {
        return Path.of(EvalSet.class.getResource("/" + name).toURI());
    }

    private String document(String name) throws Exception {
        String text = documents.get(name);
        if (text == null) {
            text = Files.readString(resource(name));
            documents.put(name, text);
        }
        return text;
    }

    private static String run(String xml, String query, boolean xquery) {
        SandboxedQuery.Outcome outcome = SandboxedQuery.run(xquery ? SandboxedQuery.Language.XQUERY
                : SandboxedQuery.Language.XPATH, xml, null, query, null, Map.of(), Map.of(), Duration.ofSeconds(60),
                List.of(), false);
        if (!outcome.ok() || outcome.output().isBlank()) {
            throw new IllegalStateException("reference query " + query + ": " + outcome.errorMessage());
        }
        return outcome.output();
    }

    /** The first error the check of the editor reports. */
    private static ValidationProblemFacts checked(String code, boolean xslt) {
        if (xslt) {
            var d = org.fxt.freexmltoolkit.service.XsltTransformationEngine.getInstance().checkStylesheet(code, null, null)
                    .getFirst();
            return new ValidationProblemFacts("XSLT", "error", d.line(), d.column(), d.problemText(), d.code(), null);
        }
        var e = org.fxt.freexmltoolkit.controls.shell.editor.SchematronCheckRunner.check(code).getFirst();
        return new ValidationProblemFacts("Schematron", "error", e.line(), e.column(), e.message(), e.type().name(), null);
    }

    /** The problems of the same kind as the first one, as the problems panel groups them by rule. */
    static List<ValidationProblemFacts> group(String xml, Path schema, Path schematron) {
        List<ValidationProblem> problems = ValidationRunner.run(xml, schema == null ? null : schema.toFile(),
                schematron == null ? null : schematron.toFile());
        String kind = org.fxt.freexmltoolkit.controls.shell.editor.ProblemGroups.ruleKey(problems.getFirst());
        return problems.stream().filter(p -> kind.equals(org.fxt.freexmltoolkit.controls.shell.editor.ProblemGroups
                .ruleKey(p))).map(EvalSet::facts).toList();
    }

    private static ValidationProblemFacts reported(String xml, Path schema, Path schematron, String source) {
        List<ValidationProblem> problems = ValidationRunner.run(xml, schema == null ? null : schema.toFile(),
                schematron == null ? null : schematron.toFile());
        ValidationProblem p = problems.stream().filter(x -> source.equals(x.source())).findFirst().orElseThrow(() ->
                new IllegalStateException("no " + source + " problem reported, only " + problems));
        return facts(p);
    }

    private static ValidationProblemFacts facts(ValidationProblem p) {
        return new ValidationProblemFacts(p.source(), p.severity(), p.line(), p.column(), p.message(), p.ruleId(),
                p.context());
    }

    private static String text(JsonObject c, String name) {
        return c.has(name) ? c.get(name).getAsString() : null;
    }

    private static List<String> list(JsonObject c, String name) {
        List<String> values = new ArrayList<>();
        if (c.has(name)) {
            c.getAsJsonArray(name).forEach(v -> values.add(v.getAsString()));
        }
        return values;
    }
}
