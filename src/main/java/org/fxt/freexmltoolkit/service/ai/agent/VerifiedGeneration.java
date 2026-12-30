package org.fxt.freexmltoolkit.service.ai.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.fxt.freexmltoolkit.service.ai.context.ContextBuilder;
import org.fxt.freexmltoolkit.service.ai.provider.CancelToken;
import org.fxt.freexmltoolkit.service.ai.provider.ChatMessage;
import org.fxt.freexmltoolkit.service.ai.provider.ChatProvider;
import org.fxt.freexmltoolkit.service.ai.provider.ChatRequest;
import org.fxt.freexmltoolkit.service.ai.provider.ChatResponse;
import org.fxt.freexmltoolkit.service.ai.provider.ProviderException;
import org.fxt.freexmltoolkit.service.ai.provider.StopReason;

/**
 * Generate → verify → repair (decision D8): asks the model, takes the artefact out of the answer, checks it with the
 * application's engines, and on failure sends the facts back (as data) for another round, at most {@code maxRepairs}
 * times. The conversation is append-only — earlier turns go back unchanged (Anthropic thinking blocks require it).
 * A refusal, a candidate that cannot be checked and an answer cut at the length limit end the run at once.
 */
public final class VerifiedGeneration {

    /**
     * {@code NOT_CHECKABLE}: a candidate exists, but nothing could check it; never repaired, never "verified".
     * {@code ANSWER_CUT}: the length limit cut the answer before a usable candidate; asking again would be cut again.
     */
    public enum Status { VERIFIED, FAILED, NOT_CHECKABLE, ANSWER_CUT, REFUSED, CANCELLED }

    /**
     * @param candidate    the last candidate (verified or not), or {@code null} when the model gave none
     * @param verification its verification, or {@code null}
     * @param answer       the model's last answer as text (shown next to the proposal)
     */
    public record Outcome(Status status, String candidate, Verification verification, int repairRounds, String answer,
                          List<ChatMessage> transcript, long inputTokens, boolean inputTruncated) {

        /** An outcome without token figures (the provider reported none). */
        public Outcome(Status status, String candidate, Verification verification, int repairRounds, String answer,
                       List<ChatMessage> transcript) {
            this(status, candidate, verification, repairRounds, answer, transcript, -1, false);
        }
    }

    /**
     * More characters per input token than any text has (XML and English take 3–4): the provider read only part of
     * the request. Ollama does this silently when its context window is smaller than the request; the model then
     * answers without the question or the document outline (a local model invented FundsXML names that way).
     */
    static final double TRUNCATED_CHARS_PER_TOKEN = 7.0;

    /** @return whether the provider evidently cut {@code request} (see {@link #TRUNCATED_CHARS_PER_TOKEN}) */
    public static boolean inputTruncated(ChatRequest request, ChatResponse response) {
        long tokens = response.usage().inputTokens();
        if (tokens <= 0) {
            return false;
        }
        long chars = requestCharacters(request);
        return chars > 2_000 && (double) chars / tokens > TRUNCATED_CHARS_PER_TOKEN;
    }

    static long requestCharacters(ChatRequest request) {
        long chars = request.system() == null ? 0 : request.system().length();
        for (ChatMessage message : request.messages()) {
            chars += message.text() == null ? 0 : message.text().length();
        }
        return chars;
    }

    /** Progress for the UI. */
    public interface Listener {
        void round(int round, Phase phase);

        default void text(String delta) {
        }
    }

    public enum Phase { GENERATING, CHECKING }

    public Outcome run(ChatProvider provider, ChatRequest first, CandidateExtractor extractor, Verifier verifier,
                       int maxRepairs, Listener progress, CancelToken cancel) throws ProviderException {
        return run(provider, first, extractor, verifier, maxRepairs, progress, cancel,
                org.fxt.freexmltoolkit.service.ai.context.DataLevel.EXCERPTS);
    }

    /** @param level what the provider may get: below {@code EXCERPTS} a repair request quotes no document values */
    public Outcome run(ChatProvider provider, ChatRequest first, CandidateExtractor extractor, Verifier verifier,
                       int maxRepairs, Listener progress, CancelToken cancel,
                       org.fxt.freexmltoolkit.service.ai.context.DataLevel level) throws ProviderException {
        Listener listener = progress != null ? progress : (r, p) -> { };
        CancelToken token = cancel == null ? CancelToken.none() : cancel;
        List<ChatMessage> transcript = new ArrayList<>(first.messages());
        ChatRequest request = first;
        String lastCandidate = null;
        Verification lastVerification = null;
        String lastAnswer = "";
        long inputTokens = -1;
        boolean truncated = false;
        for (int round = 0; round <= maxRepairs; round++) {
            token.throwIfCancelled();
            listener.round(round, Phase.GENERATING);
            Consumer<String> deltas = listener::text;
            ChatResponse response = provider.chat(request, deltas, token);
            inputTokens = response.usage().inputTokens();
            truncated |= inputTruncated(request, response);
            transcript.add(response.message());
            lastAnswer = response.text();
            if (response.stop() == StopReason.REFUSED) {
                return new Outcome(Status.REFUSED, lastCandidate, lastVerification, round, lastAnswer,
                        List.copyOf(transcript), inputTokens, truncated);
            }
            CandidateExtractor.Extraction extraction = extractor.extract(response.text());
            String feedback;
            if (!extraction.ok()) {
                lastVerification = Verification.failed("Answer format", extraction.problem());
                feedback = extraction.problem();
            } else {
                token.throwIfCancelled();
                listener.round(round, Phase.CHECKING);
                lastCandidate = extraction.candidate();
                lastVerification = verifier.verify(lastCandidate, token);
                if (lastVerification.status() != Verification.Status.FAILED) {
                    return new Outcome(lastVerification.verified() ? Status.VERIFIED : Status.NOT_CHECKABLE, lastCandidate,
                            lastVerification, round, lastAnswer, List.copyOf(transcript), inputTokens, truncated);
                }
                feedback = lastVerification.feedbackFor(level);
            }
            if (response.stop() == StopReason.MAX_TOKENS) {
                return new Outcome(Status.ANSWER_CUT, lastCandidate, lastVerification, round, lastAnswer,
                        List.copyOf(transcript), inputTokens, truncated);
            }
            if (round == maxRepairs) {
                break;
            }
            ChatMessage repair = ChatMessage.user(ContextBuilder.repairMessage(feedback));
            transcript.add(repair);
            request = request.plus(List.of(response.message(), repair));
        }
        return new Outcome(Status.FAILED, lastCandidate, lastVerification, maxRepairs, lastAnswer,
                List.copyOf(transcript), inputTokens, truncated);
    }
}
