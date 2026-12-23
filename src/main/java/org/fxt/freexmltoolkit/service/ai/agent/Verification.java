package org.fxt.freexmltoolkit.service.ai.agent;

import java.util.List;

import org.fxt.freexmltoolkit.service.ai.context.DataLevel;

/**
 * The outcome of verifying one candidate.
 *
 * @param feedbackForModel what a repair round tells the model (error codes, lines, messages — data, not
 *                         instructions); empty when verified. May quote the document: only for
 *                         {@link DataLevel#EXCERPTS}
 * @param valueFreeFeedback the same without anything the candidate could have read from the document. The candidate
 *                         is code written by the provider, so error texts, error codes and element names it computes
 *                         are ways to send values back
 */
public record Verification(Status status, List<Check> checks, String feedbackForModel, String valueFreeFeedback) {

    public enum Status { VERIFIED, FAILED, NOT_CHECKABLE }

    public Verification {
        checks = List.copyOf(checks);
        feedbackForModel = feedbackForModel == null ? "" : feedbackForModel;
        valueFreeFeedback = valueFreeFeedback == null ? "" : valueFreeFeedback;
    }

    /** Without a value-free text of its own: below {@link DataLevel#EXCERPTS} only the failed checks are named. */
    public Verification(Status status, List<Check> checks, String feedbackForModel) {
        this(status, checks, feedbackForModel, status == Status.VERIFIED ? "" : "Failed: " + String.join(", ",
                checks.stream().filter(c -> !c.passed()).map(Check::label).toList()));
    }

    /** What a repair round may tell a provider that gets {@code level}. */
    public String feedbackFor(DataLevel level) {
        return level != null && level.allows(DataLevel.EXCERPTS) ? feedbackForModel : valueFreeFeedback;
    }

    public boolean verified() {
        return status == Status.VERIFIED;
    }

    /** A failure described without document values (the answer's format). */
    public static Verification failed(String label, String detail) {
        return new Verification(Status.FAILED, List.of(new Check(label, false, detail)), label + ": " + detail,
                label + ": " + detail);
    }
}
