package org.fxt.freexmltoolkit.service.ai.agent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.fxt.freexmltoolkit.service.SandboxedQuery;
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
 * @param changes         the changed nodes in document order as selected
 * @param failure         why the proposal cannot be applied, or {@code null}
 */
record FixProposal(EditPlan plan, String changed, boolean deletes, int removedElements, List<Change> changes,
                   Verification failure) {

    /** One changed node: its {@code fn:path()} and its value (or its source text) before and after. */
    record Change(XPathMatchLocator.NodeMatch match, String path, String before, String after) {
    }

    private static final Pattern START_TAG = Pattern.compile("<[\\p{L}_][^\\s/>]*");

    private static FixProposal failed(Verification failure) {
        return new FixProposal(null, null, false, 0, List.of(), failure);
    }

    static FixProposal of(String xml, String candidate) {
        return of(xml, candidate, Map.of());
    }

    /** @param known prefixes that need not be declared in the proposal; its own declarations win */
    static FixProposal of(String xml, String candidate, Map<String, String> known) {
        return of(xml, candidate, known, false);
    }

    /** One change for many nodes; values may be computed, and nodes that keep their value are left out. */
    static FixProposal ofGroup(String xml, String candidate, Map<String, String> known) {
        return of(xml, candidate, known, true);
    }

    private static FixProposal of(String xml, String candidate, Map<String, String> known, boolean group) {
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
        if (mode == XPathReplacePlanner.ReplaceMode.COMPUTE_VALUE && !group) {
            return failed(Verification.failed("Answer format", "mode COMPUTE_VALUE is not allowed; use SET_VALUE"));
        }
        boolean computes = mode == XPathReplacePlanner.ReplaceMode.COMPUTE_VALUE;
        try {
            Selection selection = select(xml, xpath, computes ? replacement : null, namespaces);
            List<XPathMatchLocator.NodeMatch> matches = XPathMatchLocator.locatePaths(xml, selection.paths());
            if (matches.isEmpty()) {
                return failed(new Verification(Verification.Status.FAILED, List.of(new Check("XPath selects a node",
                        false, "no match")), "The xpath '" + xpath + "' selects nothing in the document."));
            }
            if (matches.size() > 1 && !group) {
                return failed(new Verification(Verification.Status.FAILED, List.of(new Check("XPath selects one node",
                        false, matches.size() + " matches")), "The xpath selects " + matches.size()
                        + " nodes; make it select exactly the node to change."));
            }
            for (XPathMatchLocator.NodeMatch match : matches) {
                if (!match.located()) {
                    throw new XPathMatchLocator.XPathEditException(match.error());
                }
            }
            boolean values = computes || mode == XPathReplacePlanner.ReplaceMode.SET_VALUE;
            List<Change> changes = new ArrayList<>();
            for (int i = 0; i < matches.size(); i++) {
                XPathMatchLocator.NodeMatch match = matches.get(i);
                String before = values ? match.node().getStringValue() : match.matchedText();
                String after = computes ? selection.values().get(i) : mode == XPathReplacePlanner.ReplaceMode.DELETE ? ""
                        : replacement;
                if (!group || !before.equals(after)) {
                    changes.add(new Change(match, selection.paths().get(i), before, after));
                }
            }
            if (changes.isEmpty()) {
                return failed(new Verification(Verification.Status.FAILED, List.of(new Check("The fix changes something",
                        false, "")), "The fix leaves every selected value as it is."));
            }
            List<XPathMatchLocator.NodeMatch> changed = changes.stream().map(Change::match).toList();
            EditPlan plan = values ? XPathReplacePlanner.planValues(changed, changes.stream().map(Change::after).toList())
                    : XPathReplacePlanner.plan(xml, new XPathMatchLocator.XPathQuery(xpath, namespaces), mode, replacement,
                            changed).plan();
            String result = plan.applyTo(xml);
            return new FixProposal(plan, result, mode == XPathReplacePlanner.ReplaceMode.DELETE,
                    Math.max(0, countElements(xml) - countElements(result)), changes, null);
        } catch (XPathMatchLocator.XPathEditException e) {
            return failed(new Verification(Verification.Status.FAILED,
                    List.of(new Check("Fix can be applied", false, e.getMessage())),
                    "Fix can be applied: " + e.getMessage(), "The fix cannot be applied: check the xpath"
                    + (group ? " and the value expression" : "")));
        }
    }

    /** What the expressions of a proposal select and compute, one path and (for computed values) one value a node. */
    private record Selection(List<String> paths, List<String> values) {
    }

    /**
     * Evaluates what the model wrote in the sandbox, without files, environment and network, and for a limited time.
     * Only paths and values come back; nothing else evaluates these expressions.
     */
    private static Selection select(String xml, String xpath, String expression, Map<String, String> namespaces)
            throws XPathMatchLocator.XPathEditException {
        if (xpath.isBlank()) {
            throw new XPathMatchLocator.XPathEditException("XPath error: the xpath is empty");
        }
        String query = "for $fxt-node in (" + xpath + "\n) return (path($fxt-node)" + (expression == null ? ")"
                : ", 'v' || encode-for-uri(string-join($fxt-node ! (" + expression + "\n) ! string(.), ' ')))");
        SandboxedQuery.Outcome outcome;
        try {
            outcome = TimeLimit.run(TimeLimit.DEFAULT, () -> SandboxedQuery.run(SandboxedQuery.Language.XPATH, xml, null,
                    query, null, Map.of(), namespaces, TimeLimit.DEFAULT, List.of(), false));
        } catch (TimeLimit.NotFinishedException e) {
            throw new XPathMatchLocator.XPathEditException(e.getMessage(), e);
        }
        if (!outcome.ok()) {
            throw new XPathMatchLocator.XPathEditException("XPath error: " + outcome.errorMessage());
        }
        List<String> lines = outcome.output().isEmpty() ? List.of() : outcome.output().lines().toList();
        if (expression == null) {
            return new Selection(lines, List.of());
        }
        List<String> paths = new ArrayList<>();
        List<String> values = new ArrayList<>();
        for (int i = 0; i + 1 < lines.size(); i += 2) {
            paths.add(lines.get(i));
            values.add(java.net.URLDecoder.decode(lines.get(i + 1).substring(1), java.nio.charset.StandardCharsets.UTF_8));
        }
        return new Selection(paths, values);
    }

    /** The prefixes the root element declares: a fragment of the same file may use them. */
    static Map<String, String> rootPrefixes(String text) {
        Map<String, String> prefixes = new LinkedHashMap<>(XPathMatchLocator.extractRootNamespaces(text));
        prefixes.keySet().removeIf(String::isEmpty); // a default namespace would change what the xpath selects
        return prefixes;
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
