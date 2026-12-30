package org.fxt.freexmltoolkit.service.ai.agent;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.fxt.freexmltoolkit.service.xmledit.EditPlan;
import org.fxt.freexmltoolkit.service.xmledit.XPathMatchLocator;
import org.fxt.freexmltoolkit.service.xmledit.XPathReplacePlanner;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * The change a model proposes as JSON (xpath, namespaces, mode, replacement), planned on a document but not applied.
 *
 * @param plan            the edits, or {@code null} when the proposal cannot be applied
 * @param changed         the document with the edits
 * @param deletes         the mode is {@code DELETE}
 * @param removedElements how many elements the changed document has less (0 when it has as many or more)
 * @param failure         why the proposal cannot be applied, or {@code null}
 */
record FixProposal(EditPlan plan, String changed, boolean deletes, int removedElements, Verification failure) {

    private static final Pattern START_TAG = Pattern.compile("<[\\p{L}_][^\\s/>]*");

    private static FixProposal failed(Verification failure) {
        return new FixProposal(null, null, false, 0, failure);
    }

    static FixProposal of(String xml, String candidate) {
        return of(xml, candidate, Map.of());
    }

    /** @param known prefixes that need not be declared in the proposal; its own declarations win */
    static FixProposal of(String xml, String candidate, Map<String, String> known) {
        JsonObject proposal;
        try {
            proposal = JsonParser.parseString(candidate).getAsJsonObject();
        } catch (RuntimeException e) {
            return failed(Verification.failed("Answer format", "The fix is not a JSON object: " + e.getMessage()));
        }
        String xpath = string(proposal, "xpath");
        String modeName = string(proposal, "mode");
        String replacement = string(proposal, "replacement");
        Map<String, String> namespaces = new LinkedHashMap<>(known);
        if (proposal.has("namespaces") && proposal.get("namespaces").isJsonObject()) {
            proposal.getAsJsonObject("namespaces").entrySet().forEach(e -> namespaces.put(e.getKey(),
                    e.getValue().getAsString()));
        }
        XPathReplacePlanner.ReplaceMode mode;
        try {
            mode = XPathReplacePlanner.ReplaceMode.valueOf(modeName);
        } catch (IllegalArgumentException e) {
            return failed(Verification.failed("Answer format", "mode must be REPLACE_FRAGMENT, SET_VALUE or DELETE, "
                    + "not '" + modeName + "'"));
        }
        if (mode == XPathReplacePlanner.ReplaceMode.COMPUTE_VALUE) {
            return failed(Verification.failed("Answer format", "mode COMPUTE_VALUE is not allowed; use SET_VALUE"));
        }
        try {
            XPathMatchLocator.XPathQuery query = new XPathMatchLocator.XPathQuery(xpath, namespaces);
            List<XPathMatchLocator.NodeMatch> matches = XPathMatchLocator.locate(xml, query);
            if (matches.isEmpty()) {
                return failed(new Verification(Verification.Status.FAILED, List.of(new Check("XPath selects a node",
                        false, "no match")), "The xpath '" + xpath + "' selects nothing in the document."));
            }
            if (matches.size() > 1) {
                return failed(new Verification(Verification.Status.FAILED, List.of(new Check("XPath selects one node",
                        false, matches.size() + " matches")), "The xpath selects " + matches.size()
                        + " nodes; make it select exactly the node to change."));
            }
            EditPlan plan = XPathReplacePlanner.plan(xml, query, mode, replacement, matches).plan();
            String changed = plan.applyTo(xml);
            return new FixProposal(plan, changed, mode == XPathReplacePlanner.ReplaceMode.DELETE,
                    Math.max(0, countElements(xml) - countElements(changed)), null);
        } catch (XPathMatchLocator.XPathEditException e) {
            return failed(new Verification(Verification.Status.FAILED,
                    List.of(new Check("Fix can be applied", false, e.getMessage())),
                    "Fix can be applied: " + e.getMessage(), "The fix cannot be applied: check the xpath"));
        }
    }

    /** The passed check of a proposal that can be applied. */
    Check applied() {
        return new Check("Fix can be applied", true, sizeOf(plan));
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

    static String string(JsonObject o, String name) {
        return o.has(name) && !o.get(name).isJsonNull() ? o.get(name).getAsString() : "";
    }
}
