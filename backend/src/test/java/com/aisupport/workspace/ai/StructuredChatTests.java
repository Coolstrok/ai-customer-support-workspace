package com.aisupport.workspace.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;

import com.aisupport.workspace.config.AiProperties;
import com.aisupport.workspace.support.FakeChatModel;
import com.aisupport.workspace.ticket.TicketCategory;
import com.aisupport.workspace.ticket.TicketPriority;
import com.google.genai.errors.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.MessageType;

/** Task 6.2 (and 6.9): structured output, validation, correction retry, provider errors and the time limit. */
class StructuredChatTests {

    static final AiProperties PROPERTIES = new AiProperties("key", new AiProperties.Embedding(
            "gemini-embedding-001", 768, 4, Duration.ofSeconds(2), Duration.ofSeconds(10)),
            new AiProperties.Chat("configured-model", Duration.ofSeconds(30), 0.2),
            new AiProperties.Classification(true, 0.5, Duration.ofSeconds(20)));

    private final FakeChatModel model = new FakeChatModel();
    private final StructuredChat chat = new StructuredChat(model, PROPERTIES, Duration.ZERO);

    private StructuredReply<ClassificationResult> call(int correctionRetries, Duration timeout) {
        return chat.call("system", "user", ClassificationResult.class, ClassificationResult::problem, timeout,
                correctionRetries);
    }

    @Test
    void parsesAndValidatesTheReplyAndReportsModelAndLatency() {
        model.reply("{\"category\":\"BILLING\",\"priority\":\"HIGH\",\"confidence\":0.93,\"rationale\":\"Duplicate charge\"}");

        StructuredReply<ClassificationResult> reply = call(0, Duration.ofSeconds(5));

        assertThat(reply.value()).isEqualTo(new ClassificationResult(TicketCategory.BILLING, TicketPriority.HIGH, 0.93,
                "Duplicate charge"));
        assertThat(reply.model()).isEqualTo(FakeChatModel.MODEL);
        assertThat(reply.latencyMs()).isNotNegative();
        String userText = model.prompts().getFirst().getUserMessage().getText();
        assertThat(userText).startsWith("user").contains("\"category\"").as("schema added").contains("BILLING");
    }

    @Test
    void jsonInsideAMarkdownFenceIsAccepted() {
        model.reply("```json\n{\"category\":\"SHIPPING\",\"priority\":\"LOW\",\"confidence\":0.7,\"rationale\":\"x\"}\n```");

        assertThat(call(0, Duration.ofSeconds(5)).value().category()).isEqualTo(TicketCategory.SHIPPING);
    }

    @Test
    void unknownEnumIsInvalidOutput() {
        model.reply("{\"category\":\"REFUNDS\",\"priority\":\"HIGH\",\"confidence\":0.9,\"rationale\":\"x\"}");

        assertThatThrownBy(() -> call(0, Duration.ofSeconds(5)))
                .isInstanceOfSatisfying(AiCallException.class, e -> assertThat(e.kind())
                        .isEqualTo(AiCallException.Kind.INVALID_OUTPUT))
                .hasMessageContaining("not a JSON object matching the schema");
    }

    @Test
    void malformedJsonIsInvalidOutput() {
        model.reply("Sure! The category is billing.");

        assertThatThrownBy(() -> call(0, Duration.ofSeconds(5))).isInstanceOfSatisfying(AiCallException.class,
                e -> assertThat(e.kind()).isEqualTo(AiCallException.Kind.INVALID_OUTPUT));
    }

    @Test
    void validationFailureIsInvalidOutput() {
        model.reply("{\"category\":\"BILLING\",\"priority\":\"HIGH\",\"confidence\":1.7,\"rationale\":\"x\"}");

        assertThatThrownBy(() -> call(0, Duration.ofSeconds(5)))
                .isInstanceOf(AiCallException.class)
                .hasMessage("The AI reply could not be used (confidence must be a number from 0 to 1)");
    }

    @Test
    void correctionRoundShowsTheModelItsReplyAndAcceptsTheFix() {
        model.reply("not json");
        model.reply("{\"category\":\"ACCOUNT\",\"priority\":\"URGENT\",\"confidence\":0.8,\"rationale\":\"x\"}");

        assertThat(call(1, Duration.ofSeconds(5)).value().priority()).isEqualTo(TicketPriority.URGENT);
        var second = model.prompts().get(1).getInstructions();
        assertThat(second).extracting(message -> message.getMessageType())
                .containsExactly(MessageType.SYSTEM, MessageType.USER, MessageType.ASSISTANT, MessageType.USER);
        assertThat(second.get(2).getText()).isEqualTo("not json");
        assertThat(second.get(3).getText()).startsWith("Your previous reply could not be used");
    }

    @Test
    void rateLimitIsRetriedOnceThenReported() {
        model.fail(new ApiException(429, "RESOURCE_EXHAUSTED", "quota"));
        model.reply(FakeChatModel.DEFAULT_CLASSIFICATION);
        assertThat(call(0, Duration.ofSeconds(5)).value().category()).isEqualTo(TicketCategory.GENERAL);

        model.fail(new ApiException(429, "RESOURCE_EXHAUSTED", "quota"));
        model.fail(new ApiException(429, "RESOURCE_EXHAUSTED", "secret detail"));
        assertThatThrownBy(() -> call(0, Duration.ofSeconds(5)))
                .isInstanceOfSatisfying(AiCallException.class, e -> assertThat(e.kind())
                        .isEqualTo(AiCallException.Kind.RATE_LIMITED))
                .hasMessage("The AI provider rate limit or daily quota was exceeded (HTTP 429)");
    }

    @Test
    void serverErrorBecomesUnavailableAndBadKeyIsNotRetried() {
        model.fail(new ApiException(503, "UNAVAILABLE", "busy"));
        model.fail(new ApiException(503, "UNAVAILABLE", "busy"));
        assertThatThrownBy(() -> call(0, Duration.ofSeconds(5))).isInstanceOfSatisfying(AiCallException.class,
                e -> assertThat(e.kind()).isEqualTo(AiCallException.Kind.UNAVAILABLE));

        model.reset();
        model.fail(new ApiException(403, "PERMISSION_DENIED", "API key not valid"));
        assertThatThrownBy(() -> call(0, Duration.ofSeconds(5))).isInstanceOfSatisfying(AiCallException.class,
                e -> assertThat(e.kind()).isEqualTo(AiCallException.Kind.PROVIDER_ERROR));
        assertThat(model.prompts()).hasSize(1);
    }

    @Test
    void slowProviderTimesOut() {
        CountDownLatch never = new CountDownLatch(1);
        model.replyAfter(never, FakeChatModel.DEFAULT_CLASSIFICATION);

        long start = System.nanoTime();
        assertThatThrownBy(() -> call(0, Duration.ofMillis(200)))
                .isInstanceOfSatisfying(AiCallException.class, e -> assertThat(e.kind())
                        .isEqualTo(AiCallException.Kind.TIMEOUT));
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
        never.countDown();
    }
}
