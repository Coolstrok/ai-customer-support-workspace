package com.aisupport.workspace.ai;

import java.util.Map;

import com.aisupport.workspace.config.AiProperties;
import org.springframework.stereotype.Service;

/**
 * Asks the chat model for a ticket's category and priority (task 6.2, FR-CLS-1..2). Pure AI logic: it reads
 * nothing from and writes nothing to the database; {@code ticket/TicketClassificationWorker} applies the result.
 * Invalid output is not corrected by a second round: a failed classification simply keeps the defaults, and an
 * agent can retry it.
 */
@Service
public class ClassificationService {

    public static final String PROMPT_VERSION = "classify-v1";
    static final int MAX_SUBJECT_CHARS = 300;
    static final int MAX_MESSAGE_CHARS = 4000;

    private final StructuredChat chat;
    private final AiProperties properties;

    public ClassificationService(StructuredChat chat, AiProperties properties) {
        this.chat = chat;
        this.properties = properties;
    }

    /** @throws AiCallException on a timeout, a provider error or unusable output */
    public StructuredReply<ClassificationResult> classify(String subject, String message) {
        StructuredReply<ClassificationResult> reply = chat.call(systemPrompt(), ticketPrompt(subject, message),
                ClassificationResult.class, ClassificationResult::problem, properties.classification().timeout(), 0);
        ClassificationResult result = reply.value();
        String rationale = result.rationale() == null ? "" : result.rationale().strip();
        if (rationale.length() > ClassificationResult.MAX_RATIONALE) {
            rationale = rationale.substring(0, ClassificationResult.MAX_RATIONALE);
        }
        return new StructuredReply<>(new ClassificationResult(result.category(), result.priority(), result.confidence(),
                rationale), reply.model(), reply.latencyMs());
    }

    static String systemPrompt() {
        return Prompts.render(PROMPT_VERSION, Map.of());
    }

    static String ticketPrompt(String subject, String message) {
        return Prompts.render(PROMPT_VERSION + "-ticket", Map.of(
                "subject", PromptText.untrusted(subject, MAX_SUBJECT_CHARS),
                "message", PromptText.untrusted(message, MAX_MESSAGE_CHARS)));
    }
}
