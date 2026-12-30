package org.fxt.freexmltoolkit.service.ai.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.fxt.freexmltoolkit.service.ai.context.Redactor;
import org.fxt.freexmltoolkit.service.ai.context.ValidationProblemFacts;
import org.fxt.freexmltoolkit.service.xmledit.EditPlan;

/** Compares what a check reported before and after a proposed fix: is the problem gone, is anything new? */
final class ProblemComparison {

    private ProblemComparison() {
    }

    /**
     * One check of the document or of its changed copy.
     *
     * @param problems     every problem, not cut to the limit of a tool answer
     * @param notRunReason why the document was not checked, or {@code null}: no problems then means nothing
     */
    record Report(List<Found> problems, String notRunReason) {
        boolean ran() {
            return notRunReason == null;
        }
    }

    /** A reported problem; line and column are 1-based, 0 = unknown. */
    record Found(String severity, String message, int line, int column) {
        String text() {
            return severity + ": " + message;
        }
    }

    /** The outcome of a fix whose checks ran before and after the change. */
    static Verification verdict(List<Check> checks, boolean gone, List<String> fresh) {
        checks.add(new Check("The problem is gone", gone, gone ? "" : "still reported"));
        checks.add(new Check("No new problem", fresh.isEmpty(), fresh.isEmpty() ? "" : String.join("\n", fresh)));
        if (gone && fresh.isEmpty()) {
            return new Verification(Verification.Status.VERIFIED, checks, "");
        }
        StringBuilder feedback = new StringBuilder("After the fix:\n");
        if (!gone) {
            feedback.append("- the problem is still reported\n");
        }
        String valueFree = feedback + (fresh.isEmpty() ? "" : "- new problems:\n" + Redactor.rules(fresh));
        fresh.forEach(p -> feedback.append("- new problem: ").append(p).append('\n'));
        return new Verification(Verification.Status.FAILED, checks, feedback.toString(), valueFree);
    }

    /**
     * Whether the picked problem is gone, although the same message may stand at other places: there are fewer of
     * them, fewer at the place of the problem, and none at its exact position. Places after the change are moved
     * along with the text.
     *
     * @param was the same message before the change (at least one)
     * @param is  the same message after it
     */
    static boolean isGone(String xml, FixProposal proposal, ValidationProblemFacts problem, List<Found> was,
                          List<Found> is) {
        EditPlan plan = proposal.plan();
        String changed = proposal.changed();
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
    static List<String> newErrors(List<Found> was, List<Found> is) {
        return newProblems(was, is, java.util.Set.of("error"));
    }

    /** The problems of these severities that occur more often than before, once per additional occurrence. */
    static List<String> newProblems(List<Found> was, List<Found> is, java.util.Set<String> severities) {
        Map<String, Integer> known = count(was);
        List<String> fresh = new ArrayList<>();
        for (Found f : is) {
            if (severities.contains(f.severity()) && known.merge(f.text(), -1, Integer::sum) < 0) {
                fresh.add(f.text());
            }
        }
        return fresh;
    }

    /** How often each text is reported. */
    static Map<String, Integer> count(List<Found> found) {
        Map<String, Integer> number = new java.util.HashMap<>();
        found.forEach(f -> number.merge(f.text(), 1, Integer::sum));
        return number;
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
}
