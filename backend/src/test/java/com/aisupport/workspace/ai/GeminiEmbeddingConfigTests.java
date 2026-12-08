package com.aisupport.workspace.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.aisupport.workspace.config.AiProperties;
import org.junit.jupiter.api.Test;
import org.springframework.ai.google.genai.embedding.GoogleGenAiEmbeddingConnectionDetails;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingOptions;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/** Task 5.10: the Gemini wiring uses the key from AI_PROVIDER_API_KEY, and says clearly when it is missing. */
class GeminiEmbeddingConfigTests {

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(AiProperties.class)
    static class Properties {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Properties.class, GeminiEmbeddingConfig.class);

    @Test
    void missingKeyStopsStartupWithAClearMessage() {
        runner.withPropertyValues("app.ai.api-key=${AI_PROVIDER_API_KEY}")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().rootCause().hasMessageStartingWith("AI_PROVIDER_API_KEY is not set"));
    }

    @Test
    void keyConfiguresApiKeyModeAndRetrievalTaskTypes() {
        runner.withPropertyValues("app.ai.api-key=test-key-not-real").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(GoogleGenAiEmbeddingConnectionDetails.class).getApiKey())
                    .isEqualTo("test-key-not-real");
            EmbeddingRequestOptions options = context.getBean(EmbeddingRequestOptions.class);
            assertThat(((GoogleGenAiTextEmbeddingOptions) options.forDocuments()).getTaskType())
                    .isEqualTo(GoogleGenAiTextEmbeddingOptions.TaskType.RETRIEVAL_DOCUMENT);
            assertThat(((GoogleGenAiTextEmbeddingOptions) options.forQuery()).getTaskType())
                    .isEqualTo(GoogleGenAiTextEmbeddingOptions.TaskType.RETRIEVAL_QUERY);
            assertThat(options.forQuery().getDimensions()).isEqualTo(768);
            assertThat(context.getBean(AiProperties.class).toString()).doesNotContain("test-key-not-real");
        });
    }

    @Test
    void anotherProviderSwitchesThisOff() {
        runner.withPropertyValues("spring.ai.model.embedding.text=ollama")
                .run(context -> assertThat(context).hasNotFailed()
                        .doesNotHaveBean(GoogleGenAiEmbeddingConnectionDetails.class));
    }
}
