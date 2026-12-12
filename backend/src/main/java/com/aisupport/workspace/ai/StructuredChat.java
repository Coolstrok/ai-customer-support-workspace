package com.aisupport.workspace.ai;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;

import com.aisupport.workspace.config.AiProperties;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * The one way the app asks the chat model for structured data (ARCHITECTURE §9). Provider-neutral: it uses
 * Spring AI's {@link ChatClient}, and adds what every caller needs:
 * <ul>
 *   <li>a hard time limit on the whole call, retries included, enforced here and not only by the HTTP client;</li>
 *   <li>one retry after a short pause on a rate limit, server error or network failure;</li>
 *   <li>JSON parsing into a record (Spring AI's {@link BeanOutputConverter} adds the schema to the prompt), then the
 *       caller's validation; an optional correction retry shows the model its invalid reply and asks again;</li>
 *   <li>failures as {@link AiCallException} with a safe message and a {@link AiCallException.Kind}.</li>
 * </ul>
 */
@Component
public class StructuredChat {

    static final String PROVIDER = "AI provider";
    private static final Logger log = LoggerFactory.getLogger(StructuredChat.class);

    private final ChatClient chat;
    private final AiProperties properties;
    private final Duration transientRetryDelay;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    @Autowired
    public StructuredChat(ChatModel chatModel, AiProperties properties) {
        this(chatModel, properties, Duration.ofSeconds(2));
    }

    StructuredChat(ChatModel chatModel, AiProperties properties, Duration transientRetryDelay) {
        this.chat = ChatClient.create(chatModel);
        this.properties = properties;
        this.transientRetryDelay = transientRetryDelay;
    }

    /**
     * @param validator         returns a problem description, or {@code null} if the value is acceptable
     * @param correctionRetries how many times an unparseable or invalid reply is sent back for correction
     */
    public <T> StructuredReply<T> call(String system, String user, Class<T> type, Function<T, String> validator,
                                       Duration timeout, int correctionRetries) {
        Future<StructuredReply<T>> future = executor.submit(() -> attempt(system, user, type, validator,
                correctionRetries));
        try {
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new AiCallException(AiCallException.Kind.TIMEOUT,
                    "The AI provider did not answer within " + timeout.toSeconds() + " seconds");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof AiCallException ai) {
                throw ai;
            }
            throw new AiCallException(AiCallException.Kind.PROVIDER_ERROR, "The AI call failed unexpectedly", e.getCause());
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new AiCallException(AiCallException.Kind.TIMEOUT, "The AI call was interrupted", e);
        }
    }

    private <T> StructuredReply<T> attempt(String system, String user, Class<T> type, Function<T, String> validator,
                                           int correctionRetries) {
        long start = System.nanoTime();
        BeanOutputConverter<T> converter = new BeanOutputConverter<>(type);
        List<Message> messages = new ArrayList<>(List.of(new SystemMessage(system),
                new UserMessage(user + "\n\n" + converter.getFormat())));
        String problem = null;
        for (int round = 0; round <= correctionRetries; round++) {
            ChatResponse response = send(messages);
            String text = response.getResult() == null || response.getResult().getOutput() == null
                    ? null : response.getResult().getOutput().getText();
            try {
                T value = text == null ? null : converter.convert(text);
                problem = value == null ? "the reply was empty" : validator.apply(value);
                if (problem == null) {
                    long latency = (System.nanoTime() - start) / 1_000_000;
                    return new StructuredReply<>(value, modelOf(response), latency);
                }
            } catch (RuntimeException e) {
                problem = "the reply was not a JSON object matching the schema";
            }
            log.info("Invalid structured AI reply (round {}): {}", round + 1, problem);
            messages.add(new AssistantMessage(text == null ? "" : text));
            messages.add(new UserMessage("Your previous reply could not be used: " + problem
                    + ". Reply again with only the JSON object that matches the schema."));
        }
        throw new AiCallException(AiCallException.Kind.INVALID_OUTPUT,
                "The AI reply could not be used (" + problem + ")");
    }

    private ChatResponse send(List<Message> messages) {
        Prompt prompt = new Prompt(List.copyOf(messages),
                ChatOptions.builder().temperature(properties.chat().temperature()).build());
        for (int attempt = 1; ; attempt++) {
            try {
                ChatResponse response = chat.prompt(prompt).call().chatResponse();
                if (response == null) {
                    throw new AiCallException(AiCallException.Kind.INVALID_OUTPUT, "The AI provider returned nothing");
                }
                return response;
            } catch (AiCallException e) {
                throw e;
            } catch (RuntimeException e) {
                if (attempt == 1 && AiErrors.isTransient(e)) {
                    log.info("AI call failed ({}); retrying once", AiErrors.describe(e, PROVIDER));
                    pause();
                    continue;
                }
                log.warn("AI call failed: {}", e.toString());
                throw new AiCallException(kindOf(e), AiErrors.describe(e, PROVIDER), e);
            }
        }
    }

    private static AiCallException.Kind kindOf(RuntimeException e) {
        var status = AiErrors.httpStatus(e);
        if (status.isPresent() && status.getAsInt() == 429) {
            return AiCallException.Kind.RATE_LIMITED;
        }
        return AiErrors.isTransient(e) ? AiCallException.Kind.UNAVAILABLE : AiCallException.Kind.PROVIDER_ERROR;
    }

    private String modelOf(ChatResponse response) {
        String model = response.getMetadata() == null ? null : response.getMetadata().getModel();
        return model == null || model.isBlank() ? properties.chat().model() : model;
    }

    private void pause() {
        try {
            Thread.sleep(transientRetryDelay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiCallException(AiCallException.Kind.TIMEOUT, "The AI call was interrupted", e);
        }
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
