package org.fxt.freexmltoolkit.service.ai.agent;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.fxt.freexmltoolkit.service.ai.context.ValidationProblemFacts;
import org.fxt.freexmltoolkit.service.ai.provider.CancelToken;
import org.fxt.freexmltoolkit.service.ai.tool.ToolContext;
import org.fxt.freexmltoolkit.service.sqf.XmlNodeSpanLocator;
import org.fxt.freexmltoolkit.service.xmledit.EditPlan;

import net.sf.saxon.s9api.XdmNodeKind;

/**
 * Checks one change for many places: every problem of the group must be gone and nothing new reported, only places
 * with a problem of the group may change, and different values must not become one. The last two are what a validation
 * cannot see: a constant in all places is valid and destroys the data.
 */
public final class GroupFixVerifier implements FixVerifier {

    /**
     * One changed place, for the list the user sees.
     *
     * @param line 1-based, 0 when unknown
     * @param path the changed element or attribute
     */
    public record Change(int line, String path, String before, String after) {
    }

    private static final int LINES_SHOWN = 5;

    private final String xml;
    private final List<ValidationProblemFacts> group;
    private final DocumentValidation validation;
    private final Map<String, FixProposal> proposals = new ConcurrentHashMap<>();
    private ProblemComparison.Report before;

    public GroupFixVerifier(String xml, List<ValidationProblemFacts> group, Path schema, Path schematron,
                            ToolContext context) {
        this.xml = xml;
        this.group = List.copyOf(group);
        this.validation = new DocumentValidation(schema, schematron, context);
    }

    @Override
    public EditPlan planFor(String candidate) {
        FixProposal proposal = proposals.get(candidate);
        return proposal == null ? null : proposal.plan();
    }

    /** Every place a candidate changes, by position; empty when it cannot be applied. */
    public List<Change> changesFor(String candidate) {
        FixProposal proposal = proposals.get(candidate);
        return proposal == null ? List.of() : proposal.changes().stream()
                .sorted(java.util.Comparator.comparingInt(c -> c.match().span().start()))
                .map(c -> new Change(c.match().line(), c.path().replaceAll("Q\\{[^}]*}", ""), c.before(), c.after()))
                .toList();
    }

    @Override
    public Verification verify(String candidate, CancelToken cancel) {
        FixProposal proposal = FixProposal.ofGroup(xml, candidate, FixProposal.rootPrefixes(xml));
        if (proposal.failure() != null) {
            return proposal.failure();
        }
        proposals.put(candidate, proposal); // kept also when a later check fails: "Apply unverified" needs it
        List<Check> checks = new ArrayList<>(List.of(proposal.applied()));
        List<String> feedback = new ArrayList<>();
        int removed = proposal.removedElements();
        check(checks, feedback, "No content removed", removed == 0, removed + " element(s) fewer",
                "The change removes elements. Correct the values instead.");
        boolean collapsed = distinct(proposal, true) > 1 && distinct(proposal, false) == 1;
        check(checks, feedback, "Different values stay different", !collapsed, "every place gets the same value",
                "Different values become one value, which loses data. Compute the new value from the old one with "
                        + "COMPUTE_VALUE.");
        int outside = outside(proposal);
        check(checks, feedback, "Only places with a problem change", outside == 0, outside + " other place(s)",
                "The change also touches places without a problem. Select only the wrong values.");
        if (!feedback.isEmpty()) {
            return failed(checks, feedback);
        }
        if (before == null) {
            before = validation.run(xml);
        }
        if (!before.ran()) {
            return ProblemFixVerifier.notCheckable(checks, before.notRunReason());
        }
        Map<String, Integer> expected = groupTexts();
        if (expected == null) {
            return ProblemFixVerifier.notCheckable(checks, "the validation does not report all problems of the group, so "
                    + "it cannot confirm that they are gone");
        }
        ProblemComparison.Report after = validation.run(proposal.changed());
        if (!after.ran()) {
            return ProblemFixVerifier.notCheckable(checks, after.notRunReason());
        }
        int left = left(expected, after.problems());
        check(checks, feedback, "All problems of the group are gone", left == 0, left + " of " + group.size()
                + " left, lines " + lines(expected.keySet(), after.problems()), left + " problems of the group are still "
                + "reported.");
        List<String> fresh = ProblemComparison.newProblems(before.problems(), after.problems(), severities(expected));
        List<String> shown = fresh.stream().distinct().limit(LINES_SHOWN).toList();
        check(checks, feedback, "No new problem", fresh.isEmpty(), fresh.size() + ": " + String.join("\n", shown),
                "New problems:\n" + String.join("\n", shown));
        return feedback.isEmpty() ? new Verification(Verification.Status.VERIFIED, checks, "") : failed(checks, feedback);
    }

    private static void check(List<Check> checks, List<String> feedback, String label, boolean passed, String detail,
                              String forModel) {
        checks.add(new Check(label, passed, passed ? "" : detail));
        if (!passed) {
            feedback.add(forModel);
        }
    }

    /** Below the level Excerpts only the labels go back: even a number may have been computed from values. */
    private static Verification failed(List<Check> checks, List<String> feedback) {
        return new Verification(Verification.Status.FAILED, checks, String.join("\n", feedback));
    }

    private static long distinct(FixProposal proposal, boolean old) {
        return proposal.changes().stream().map(c -> old ? c.before().strip() : c.after().strip()).distinct().count();
    }

    // ---------------------------------------------------------------- places

    /** How many changed places have no problem of the group; without exact positions, how many are too many. */
    private int outside(FixProposal proposal) {
        int tooMany = Math.max(0, proposal.changes().size() - group.size());
        if (group.stream().anyMatch(p -> p.line() <= 0 || p.column() <= 0 || !"XSD".equals(p.source()))) {
            return tooMany;
        }
        int[] starts = lineStarts(xml);
        int[] places = group.stream().mapToInt(p -> p.line() > starts.length ? -1
                : starts[p.line() - 1] + p.column() - 1).sorted().toArray();
        XmlNodeSpanLocator.Index index = new XmlNodeSpanLocator.Index(xml);
        int outside = 0;
        for (FixProposal.Change change : proposal.changes()) {
            Optional<XmlNodeSpanLocator.ElementRegion> region = index.region(change.match().path());
            if (region.isEmpty()) {
                outside++;
                continue;
            }
            // a validator reports the position after the start tag (attributes) or the end tag (content)
            int from = region.get().span().start();
            int to = change.match().kind() == XdmNodeKind.ATTRIBUTE ? region.get().startTagEnd() + 1
                    : region.get().span().end();
            int at = Arrays.binarySearch(places, from + 1);
            int next = at >= 0 ? at : -at - 1;
            if (next >= places.length || places[next] > to) {
                outside++;
            }
        }
        return Math.max(outside, tooMany);
    }

    private static int[] lineStarts(String text) {
        List<Integer> starts = new ArrayList<>(List.of(0));
        for (int i = text.indexOf('\n'); i >= 0; i = text.indexOf('\n', i + 1)) {
            starts.add(i + 1);
        }
        return starts.stream().mapToInt(Integer::intValue).toArray();
    }

    // ---------------------------------------------------------------- problems

    /** The reported texts of the group with their number, or {@code null} when one is not reported. */
    private Map<String, Integer> groupTexts() {
        Map<Integer, List<ProblemComparison.Found>> byLine = new HashMap<>();
        before.problems().forEach(f -> byLine.computeIfAbsent(f.line(), l -> new ArrayList<>()).add(f));
        Map<String, Integer> texts = new HashMap<>();
        for (ValidationProblemFacts problem : group) {
            List<ProblemComparison.Found> candidates = byLine.getOrDefault(problem.line(), List.of());
            ProblemComparison.Found found = candidates.stream().filter(f -> f.message().contains(problem.message()))
                    .findFirst().orElse(null);
            if (found == null) {
                return null;
            }
            candidates.remove(found);
            texts.merge(found.text(), 1, Integer::sum);
        }
        return texts;
    }

    /** How many problems of the group remain: the same texts outside the group do not count. */
    private int left(Map<String, Integer> expected, List<ProblemComparison.Found> after) {
        Map<String, Integer> was = ProblemComparison.count(before.problems());
        Map<String, Integer> is = ProblemComparison.count(after);
        return expected.entrySet().stream().mapToInt(e -> Math.max(0, is.getOrDefault(e.getKey(), 0)
                - (was.getOrDefault(e.getKey(), 0) - e.getValue()))).sum();
    }

    private static String lines(Set<String> texts, List<ProblemComparison.Found> after) {
        List<String> lines = after.stream().filter(f -> texts.contains(f.text())).map(f -> String.valueOf(f.line()))
                .distinct().limit(LINES_SHOWN + 1L).toList();
        return lines.size() > LINES_SHOWN ? String.join(", ", lines.subList(0, LINES_SHOWN)) + ", …"
                : String.join(", ", lines);
    }

    /** Errors always count as new; warnings when the group has warnings. */
    private static Set<String> severities(Map<String, Integer> expected) {
        Set<String> severities = new HashSet<>(Set.of("error"));
        expected.keySet().forEach(t -> severities.add(t.substring(0, t.indexOf(": "))));
        return severities;
    }
}
