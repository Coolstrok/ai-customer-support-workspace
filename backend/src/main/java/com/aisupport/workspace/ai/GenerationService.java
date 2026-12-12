package com.aisupport.workspace.ai;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.aisupport.workspace.config.AiProperties;
import org.springframework.stereotype.Service;

/**
 * Asks the chat model for a grounded reply draft (task 6.9, FR-RAG-3). Pure AI logic, like
 * {@link ClassificationService}: it neither reads nor writes the database. An unusable reply is sent back once
 * with the problem described (one correction round); after that the call fails with {@code INVALID_OUTPUT}.
 */
@Service
public class GenerationService {

    public static final String PROMPT_VERSION = "answer-v1";
    static final int MAX_NAME_CHARS = 120;
    static final int MAX_SUBJECT_CHARS = 300;
    static final int MAX_MESSAGE_CHARS = 4000;
    static final int MAX_TITLE_CHARS = 200;
    static final int MAX_CONTEXT_CHARS = 4000;

    private final StructuredChat chat;
    private final AiProperties properties;

    public GenerationService(StructuredChat chat, AiProperties properties) {
        this.chat = chat;
        this.properties = properties;
    }

    /**
     * @param contexts the relevant chunks, most similar first; must not be empty (the retrieval gate comes first)
     * @throws AiCallException on a timeout, a provider error or unusable output
     */
    public StructuredReply<GeneratedAnswer> generate(String customerName, String subject, String latestMessage,
                                                     List<AnswerContext> contexts) {
        if (contexts.isEmpty()) {
            throw new IllegalArgumentException("contexts must not be empty: no relevant chunks means no LLM call");
        }
        return chat.call(systemPrompt(), requestPrompt(customerName, subject, latestMessage, contexts),
                GeneratedAnswer.class, GeneratedAnswer::problem, properties.chat().timeout(), 1);
    }

    static String systemPrompt() {
        return Prompts.render(PROMPT_VERSION, Map.of());
    }

    static String requestPrompt(String customerName, String subject, String latestMessage, List<AnswerContext> contexts) {
        return Prompts.render(PROMPT_VERSION + "-request", Map.of(
                "customer_name", PromptText.untrusted(customerName, MAX_NAME_CHARS),
                "subject", PromptText.untrusted(subject, MAX_SUBJECT_CHARS),
                "message", PromptText.untrusted(latestMessage == null ? "" : latestMessage, MAX_MESSAGE_CHARS),
                "contexts", contexts.stream().map(GenerationService::block).collect(Collectors.joining("\n\n"))));
    }

    /** The label and source are ours; the title and text are untrusted, so they cannot close the tag. */
    private static String block(AnswerContext context) {
        String source = PromptText.untrusted(context.documentTitle(), MAX_TITLE_CHARS).replace("\"", "'")
                + (context.pageNumber() == null ? "" : ", page " + context.pageNumber());
        return "<context id=\"" + context.label() + "\" source=\"" + source + "\">\n"
                + PromptText.untrusted(context.content(), MAX_CONTEXT_CHARS) + "\n</context>";
    }
}
