package com.aisupport.workspace.support;

import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

/**
 * A scriptable stand-in for the chat model. Each call takes the next scripted step (a reply, an error, or a wait
 * for a latch followed by a reply); unscripted calls use the default responder, which classifies every ticket as
 * GENERAL/LOW with high confidence, so tests that only create tickets see no escalation. Every prompt is
 * recorded.
 */
public class FakeChatModel implements ChatModel {

    public static final String MODEL = "fake-chat-model";
    public static final String DEFAULT_CLASSIFICATION =
            "{\"category\":\"GENERAL\",\"priority\":\"LOW\",\"confidence\":0.9,\"rationale\":\"Test default\"}";

    private final ConcurrentLinkedQueue<Function<Prompt, String>> script = new ConcurrentLinkedQueue<>();
    private final List<Prompt> prompts = new CopyOnWriteArrayList<>();
    private volatile Function<Prompt, String> responder = prompt -> DEFAULT_CLASSIFICATION;

    public void reply(String text) {
        script.add(prompt -> text);
    }

    public void fail(RuntimeException error) {
        script.add(prompt -> {
            throw error;
        });
    }

    /** The next call waits until {@code release} is counted down (at most 30 s), then replies. */
    public void replyAfter(CountDownLatch release, String text) {
        script.add(prompt -> {
            try {
                release.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
            return text;
        });
    }

    /** Replaces the default responder until {@link #reset()}. */
    public void respondWith(Function<Prompt, String> responder) {
        this.responder = responder;
    }

    public void reset() {
        script.clear();
        prompts.clear();
        responder = prompt -> DEFAULT_CLASSIFICATION;
    }

    public List<Prompt> prompts() {
        return prompts;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        prompts.add(prompt);
        Function<Prompt, String> step = script.poll();
        String text = (step != null ? step : responder).apply(prompt);
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))),
                ChatResponseMetadata.builder().model(MODEL).build());
    }
}
