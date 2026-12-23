package org.fxt.freexmltoolkit.service.ai.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.fxt.freexmltoolkit.service.ai.context.Redactor;
import org.fxt.freexmltoolkit.service.SandboxedQuery;
import org.fxt.freexmltoolkit.service.ai.provider.CancelToken;
import org.fxt.freexmltoolkit.service.ai.tool.ToolContext;

/**
 * Checks an XPath expression or an XQuery query: it compiles, runs on the document in the sandbox and returns the
 * item count and the first results. The document's namespace prefixes are declared, as the Query Console declares
 * them, so a verified {@code //fx:Fund} runs the same there. The default namespace is not bound: a verified
 * expression uses {@code *:Name} or a prefix and so also runs with the console's default-namespace option off.
 */
public final class QueryVerifier implements Verifier {

    private final SandboxedQuery.Language language;
    private final String xml;
    private final String xmlBaseUri;
    private final ToolContext context;
    private final Map<String, String> prefixes;
    private volatile SandboxedQuery.Outcome lastOutcome;
    /** The document's names, read once when the first candidate needs them. */
    private volatile QueryNames.DocumentNames documentNames;

    public QueryVerifier(SandboxedQuery.Language language, String xml, String xmlBaseUri, ToolContext context) {
        this.language = language;
        this.xml = xml;
        this.xmlBaseUri = xmlBaseUri;
        this.context = context;
        this.prefixes = org.fxt.freexmltoolkit.service.query.DocumentNamespaces.forQueries(xml).prefixes();
    }

    /** The result of the last check (shown under the expression). */
    public SandboxedQuery.Outcome lastOutcome() {
        return lastOutcome;
    }

    @Override
    public Verification verify(String candidate, CancelToken cancel) {
        SandboxedQuery.Outcome outcome = SandboxedQuery.run(language, xml, xmlBaseUri, candidate, null, Map.of(),
                prefixes, context.limits().timeout(), List.of(), false); // the provider wrote it: no other files
        lastOutcome = outcome;
        String kind = language == SandboxedQuery.Language.XPATH ? "XPath" : "XQuery";
        List<Check> checks = new ArrayList<>();
        if (!outcome.ok()) {
            String where = outcome.errorLine() > 0 ? " at line " + outcome.errorLine() : "";
            String code = outcome.errorCode() != null ? " [" + outcome.errorCode() + "]" : "";
            boolean compiled = !"compile".equals(outcome.errorPhase());
            checks.add(new Check("Compiles", compiled, compiled ? "" : outcome.errorMessage()));
            if (compiled) {
                checks.add(new Check("Runs on the document", false, outcome.errorMessage()));
            }
            return new Verification(Verification.Status.FAILED, checks, kind + " "
                    + (outcome.errorPhase() == null ? "" : outcome.errorPhase() + " ") + "error" + where + code + ": "
                    + outcome.errorMessage() + (outcome.timedOut() ? " (time limit)" : ""),
                    // compiled without a document or files, so the message only knows the expression itself
                    !compiled ? kind + " compile error" + where + code + ": " + outcome.errorMessage()
                            : kind + " error while running" + where + Redactor.runtimeCode(outcome.errorCode())
                            + (outcome.timedOut() ? " (time limit)" : ""));
        }
        checks.add(new Check("Compiles", true, ""));
        checks.add(new Check("Runs on the document", true, outcome.itemCount() + " item"
                + (outcome.itemCount() == 1 ? "" : "s")));
        String unknown = unknownNames(candidate);
        if (outcome.itemCount() == 0) {
            if (!unknown.isEmpty()) {
                // names the document does not have and nothing found: the model guessed the names (a small model
                // wrote //fund-share-class/@nav for FundsXML); repair instead of offering it
                checks.add(new Check("Names exist in the document", false, unknown));
                return new Verification(Verification.Status.FAILED, checks, kind + " returned no items. These names "
                        + "do not occur in the document: " + unknown + ". Use only element and attribute names from "
                        + "the document outline; names are case-sensitive.", kind + " returned no items. These names do "
                        + "not occur in the document: " + unknown.replaceAll(" \\(similar: [^)]*\\)", "")
                        + ". Names are case-sensitive.");
            }
            // an empty result is often a namespace mistake: say so, but do not reject (the answer may be "none")
            checks.add(Check.info("Result", "empty — check namespaces (*:name) if items were expected"));
        } else {
            if (!unknown.isEmpty()) {
                checks.add(Check.info("Names not in the document", unknown));
            }
            checks.add(Check.info("First results", firstLines(outcome.output(), 5)));
        }
        return new Verification(Verification.Status.VERIFIED, checks, "");
    }

    /** The names {@code candidate} asks for that the document lacks, with look-alikes it has; empty when none. */
    private String unknownNames(String candidate) {
        QueryNames.Referenced referenced = QueryNames.referenced(candidate);
        if (referenced.elements().isEmpty() && referenced.attributes().isEmpty()) {
            return "";
        }
        QueryNames.DocumentNames names = documentNames();
        if (names.elements().isEmpty()) {
            return ""; // not readable as XML: nothing to compare with
        }
        List<String> parts = new ArrayList<>();
        for (String name : referenced.elements()) {
            if (!names.contains(name)) {
                parts.add(describe(name, name, names));
            }
        }
        for (String name : referenced.attributes()) {
            if (!names.contains(name)) {
                parts.add(describe("@" + name, name, names));
            }
        }
        return String.join(", ", parts);
    }

    private static String describe(String shown, String name, QueryNames.DocumentNames names) {
        List<String> similar = QueryNames.similar(name, names, 3);
        return similar.isEmpty() ? shown : shown + " (similar: " + String.join(", ", similar) + ")";
    }

    private QueryNames.DocumentNames documentNames() {
        QueryNames.DocumentNames names = documentNames;
        if (names == null) {
            names = QueryNames.of(xml);
            documentNames = names;
        }
        return names;
    }

    private static String firstLines(String text, int count) {
        String[] lines = text.strip().split("\\R");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < Math.min(count, lines.length); i++) {
            String line = lines[i].length() > 160 ? lines[i].substring(0, 160) + "…" : lines[i];
            out.append(i == 0 ? "" : "\n").append(line);
        }
        if (lines.length > count) {
            out.append("\n…");
        }
        return out.toString();
    }
}
