package org.fxt.freexmltoolkit.service.ai.agent;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.fxt.freexmltoolkit.service.ai.context.ValidationProblemFacts;
import org.fxt.freexmltoolkit.service.ai.provider.CancelToken;
import org.fxt.freexmltoolkit.service.ai.tool.ToolContext;
import org.fxt.freexmltoolkit.service.ai.tool.ToolLimits;
import org.fxt.freexmltoolkit.service.ai.tool.ToolRegistry;
import org.fxt.freexmltoolkit.service.ai.tool.ToolResult;
import org.fxt.freexmltoolkit.service.xmledit.EditPlan;
import org.fxt.freexmltoolkit.service.xmledit.XPathMatchLocator;
import org.fxt.freexmltoolkit.service.xmledit.XPathReplacePlanner;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Checks a proposed fix of a validation problem. The model answers with a {@code FixProposal} (JSON: xpath,
 * namespaces, mode, replacement); it is planned with the editor's formatting-preserving machinery
 * ({@link XPathMatchLocator} → {@link XPathReplacePlanner} → {@link EditPlan}), applied to a copy, and the copy is
 * validated the same way as the document: the problem must be gone, no new problem may appear, and no element may
 * disappear unless the mode is {@code DELETE}. "Gone" needs proof: a validation that did not run, or that does not
 * report the problem before the change either (messages of the live checks of XSLT, Schematron and XProc), makes the
 * fix {@link Verification.Status#NOT_CHECKABLE}. The {@link EditPlan} of every applicable candidate is kept for
 * applying (one undo step).
 */
public final class ProblemFixVerifier implements Verifier {

    private static final Pattern START_TAG = Pattern.compile("<[\\p{L}_][^\\s/>]*");

    private final String xml;
    private final ValidationProblemFacts problem;
    private final Path schema;
    private final Path schematron;
    private final ToolRegistry tools = ToolRegistry.standard();
    private final ToolContext context;
    private final Map<String, EditPlan> plans = new ConcurrentHashMap<>();
    private Validation before;

    public ProblemFixVerifier(String xml, ValidationProblemFacts problem, Path schema, Path schematron,
                              ToolContext context) {
        this.xml = xml;
        this.problem = problem;
        this.schema = schema;
        this.schematron = schematron;
        // every problem is compared, so none may be left out; the limit is for answers to a model
        ToolLimits limits = context.limits();
        this.context = ToolContext.of(context.files(), new ToolLimits(limits.timeout(), limits.maxOutputChars(),
                limits.maxInputBytes(), Integer.MAX_VALUE));
    }

    /** The plan of a candidate that could be applied (verified or not), or {@code null}. */
    public EditPlan planFor(String candidate) {
        return plans.get(candidate);
    }

    @Override
    public Verification verify(String candidate, CancelToken cancel) {
        List<Check> checks = new ArrayList<>();
        JsonObject proposal;
        try {
            JsonElement json = JsonParser.parseString(candidate);
            proposal = json.getAsJsonObject();
        } catch (RuntimeException e) {
            return Verification.failed("Answer format", "The fix is not a JSON object: " + e.getMessage());
        }
        String xpath = string(proposal, "xpath");
        String modeName = string(proposal, "mode");
        String replacement = string(proposal, "replacement");
        Map<String, String> namespaces = new LinkedHashMap<>();
        if (proposal.has("namespaces") && proposal.get("namespaces").isJsonObject()) {
            proposal.getAsJsonObject("namespaces").entrySet().forEach(e -> namespaces.put(e.getKey(),
                    e.getValue().getAsString()));
        }
        XPathReplacePlanner.ReplaceMode mode;
        try {
            mode = XPathReplacePlanner.ReplaceMode.valueOf(modeName);
        } catch (IllegalArgumentException e) {
            return Verification.failed("Answer format", "mode must be REPLACE_FRAGMENT, SET_VALUE or DELETE, not '"
                    + modeName + "'");
        }
        if (mode == XPathReplacePlanner.ReplaceMode.COMPUTE_VALUE) {
            return Verification.failed("Answer format", "mode COMPUTE_VALUE is not allowed; use SET_VALUE");
        }
        EditPlan plan;
        String changed;
        try {
            XPathMatchLocator.XPathQuery query = new XPathMatchLocator.XPathQuery(xpath, namespaces);
            List<XPathMatchLocator.NodeMatch> matches = XPathMatchLocator.locate(xml, query);
            if (matches.isEmpty()) {
                return new Verification(Verification.Status.FAILED, List.of(new Check("XPath selects a node", false,
                        "no match")), "The xpath '" + xpath + "' selects nothing in the document.");
            }
            if (matches.size() > 1) {
                return new Verification(Verification.Status.FAILED, List.of(new Check("XPath selects one node", false,
                        matches.size() + " matches")), "The xpath selects " + matches.size()
                        + " nodes; make it select exactly the node to change.");
            }
            plan = XPathReplacePlanner.plan(xml, query, mode, replacement, matches).plan();
            changed = plan.applyTo(xml);
        } catch (XPathMatchLocator.XPathEditException e) {
            return new Verification(Verification.Status.FAILED,
                    List.of(new Check("Fix can be applied", false, e.getMessage())),
                    "Fix can be applied: " + e.getMessage(), "The fix cannot be applied: check the xpath");
        }
        checks.add(new Check("Fix can be applied", true, sizeOf(plan)));
        plans.put(candidate, plan); // kept also when a later check fails: "Apply unverified" needs it
        int elementsBefore = countElements(xml);
        int elementsAfter = countElements(changed);
        if (elementsAfter < elementsBefore && mode != XPathReplacePlanner.ReplaceMode.DELETE) {
            checks.add(new Check("No content removed", false, (elementsBefore - elementsAfter) + " element(s) fewer"));
            return new Verification(Verification.Status.FAILED, checks, "The fix removes "
                    + (elementsBefore - elementsAfter) + " element(s). Change the value or add what is missing instead "
                    + "of removing content.");
        }
        checks.add(new Check("No content removed", true, ""));
        if (before == null) {
            before = validate(xml);
        }
        if (!before.ran()) {
            return notCheckable(checks, before.notRunReason());
        }
        if (before.problems().stream().noneMatch(this::sameProblem)) {
            return notCheckable(checks, "the validation does not report this problem, so it cannot confirm that it is "
                    + "gone");
        }
        Validation revalidated = validate(changed);
        if (!revalidated.ran()) {
            return notCheckable(checks, revalidated.notRunReason());
        }
        boolean gone = isGone(plan, changed, before.problems().stream().filter(this::sameProblem).toList(),
                revalidated.problems().stream().filter(this::sameProblem).toList());
        List<String> fresh = newErrors(before.problems(), revalidated.problems());
        checks.add(new Check("The problem is gone", gone, gone ? "" : "still reported"));
        checks.add(new Check("No new problem", fresh.isEmpty(), fresh.isEmpty() ? "" : String.join("\n", fresh)));
        if (gone && fresh.isEmpty()) {
            return new Verification(Verification.Status.VERIFIED, checks, "");
        }
        StringBuilder feedback = new StringBuilder("After the fix:\n");
        if (!gone) {
            feedback.append("- the problem is still reported\n");
        }
        String valueFree = feedback + (fresh.isEmpty() ? "" : "- new problems:\n"
                + org.fxt.freexmltoolkit.service.ai.context.Redactor.rules(fresh));
        fresh.forEach(p -> feedback.append("- new problem: ").append(p).append('\n'));
        return new Verification(Verification.Status.FAILED, checks, feedback.toString(), valueFree);
    }

    private static Verification notCheckable(List<Check> checks, String reason) {
        checks.add(new Check("The fix could be checked", false, reason));
        return new Verification(Verification.Status.NOT_CHECKABLE, checks, "");
    }

    /**
     * One validation of the document or of its changed copy.
     *
     * @param problems     every problem, not cut to the limit of a tool answer
     * @param notRunReason why the document was not validated, or {@code null}: no problems then means nothing
     */
    private record Validation(List<Found> problems, String notRunReason) {
        boolean ran() {
            return notRunReason == null;
        }
    }

    private Validation validate(String document) {
        JsonObject args = new JsonObject();
        args.addProperty("xml_content", document);
        args.addProperty("declared_schema", schema == null);
        if (schema != null) {
            args.addProperty("xsd_path", schema.toString());
        }
        if (schematron != null) {
            args.addProperty("schematron_path", schematron.toString());
        }
        ToolResult result = tools.call("validate", args, context);
        JsonObject report = result.structured();
        if (report == null || !report.has("problems")) {
            return new Validation(List.of(), result.text()); // refused, crashed or over the time limit
        }
        if (report.get("not_run").getAsBoolean()) {
            return new Validation(List.of(), string(report, "not_run_reason"));
        }
        List<Found> found = new ArrayList<>();
        for (JsonElement p : report.getAsJsonArray("problems")) {
            JsonObject o = p.getAsJsonObject();
            found.add(new Found(o.get("severity").getAsString(), o.get("message").getAsString(),
                    o.get("line").getAsInt(), o.get("column").getAsInt()));
        }
        return new Validation(found, null);
    }

    /** A reported problem; line and column are 1-based, 0 = unknown. */
    private record Found(String severity, String message, int line, int column) {
        String text() {
            return severity + ": " + message;
        }
    }

    private boolean sameProblem(Found found) {
        return found.message().contains(problem.message());
    }

    /**
     * Whether the picked problem is gone, although the same message may stand at other places: there are fewer of
     * them, fewer at the place of the problem, and none at its exact position. Places after the change are moved
     * along with the text.
     *
     * @param was the same message before the change (at least one)
     * @param is  the same message after it
     */
    private boolean isGone(EditPlan plan, String changed, List<Found> was, List<Found> is) {
        if (is.size() >= was.size()) {
            return false;
        }
        int line = problem.line();
        if (was.stream().noneMatch(f -> f.line() == line)) {
            return true; // reported without a usable place: the number decides
        }
        int firstEdited = lineOf(xml, plan.minStart());
        int lastEdited = lineOf(xml, plan.maxEnd());
        int moved = lineOf(changed, changed.length()) - lineOf(xml, xml.length());
        boolean edited = line >= firstEdited && line <= lastEdited;
        int from = edited ? firstEdited : line;
        int to = edited ? lastEdited : line;
        int fromAfter = line > lastEdited ? from + moved : from;
        int toAfter = line >= firstEdited ? to + moved : to;
        if (countBetween(is, fromAfter, toAfter) >= countBetween(was, from, to)) {
            return false;
        }
        int offset = problem.column() <= 0 ? -1 : offsetOf(xml, line, problem.column());
        if (offset < 0 || offset > plan.minStart() && offset < plan.maxEnd()) {
            return true;
        }
        int offsetAfter = offset <= plan.minStart() ? offset : offset + changed.length() - xml.length();
        int lineAfter = lineOf(changed, offsetAfter);
        int columnAfter = offsetAfter - changed.lastIndexOf('\n', offsetAfter - 1);
        return is.stream().noneMatch(f -> f.line() == lineAfter && f.column() == columnAfter);
    }

    /** The errors that occur more often than before, once per additional occurrence. */
    private static List<String> newErrors(List<Found> was, List<Found> is) {
        Map<String, Integer> known = new java.util.HashMap<>();
        was.forEach(f -> known.merge(f.text(), 1, Integer::sum));
        List<String> fresh = new ArrayList<>();
        for (Found f : is) {
            if (f.severity().equals("error") && known.merge(f.text(), -1, Integer::sum) < 0) {
                fresh.add(f.text());
            }
        }
        return fresh;
    }

    private static long countBetween(List<Found> found, int from, int to) {
        return found.stream().filter(f -> f.line() >= from && f.line() <= to).count();
    }

    /** The 1-based line of an offset. */
    private static int lineOf(String text, int offset) {
        return 1 + (int) text.substring(0, Math.min(offset, text.length())).chars().filter(c -> c == '\n').count();
    }

    /** The offset of a 1-based line and column, or -1 when the text has no such line. */
    private static int offsetOf(String text, int line, int column) {
        int start = 0;
        for (int i = 1; i < line; i++) {
            int next = text.indexOf('\n', start);
            if (next < 0) {
                return -1;
            }
            start = next + 1;
        }
        return start + column - 1;
    }

    private static int countElements(String text) {
        Matcher m = START_TAG.matcher(text);
        int count = 0;
        while (m.find()) {
            count++;
        }
        return count;
    }

    private static String sizeOf(EditPlan plan) {
        int removed = plan.edits().stream().mapToInt(e -> e.end() - e.start()).sum();
        int added = plan.edits().stream().mapToInt(e -> e.replacement().length()).sum();
        return plan.edits().size() + " edit(s): " + removed + " characters replaced by " + added;
    }

    private static String string(JsonObject o, String name) {
        return o.has(name) && !o.get(name).isJsonNull() ? o.get(name).getAsString() : "";
    }
}
