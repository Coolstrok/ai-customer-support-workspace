package com.aisupport.workspace.ai;

import com.aisupport.workspace.config.AiProperties;
import com.google.genai.Client;
import com.google.genai.types.HttpOptions;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Gemini chat (decision D-1). Spring AI's auto-configuration builds the {@code ChatModel} from this
 * {@link Client}, which uses the API-key mode with {@code AI_PROVIDER_API_KEY} and an HTTP timeout. As with
 * embeddings, without our client a missing key would fall back to Vertex AI and fail with an unclear message.
 * Off when {@code spring.ai.model.chat} names another provider (or {@code none}, as in tests).
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(GoogleGenAiChatModel.class)
@ConditionalOnProperty(name = "spring.ai.model.chat", havingValue = "google-genai", matchIfMissing = true)
class GeminiChatConfig {

    @Bean
    Client googleGenAiClient(AiProperties properties) {
        if (!properties.hasApiKey()) {
            throw new IllegalStateException("AI_PROVIDER_API_KEY is not set. It is the Gemini API key "
                    + "(see DEPLOYMENT.md); the app needs it for classification and AI drafts");
        }
        return Client.builder()
                .apiKey(properties.apiKey())
                .httpOptions(HttpOptions.builder().timeout((int) properties.chat().timeout().toMillis()).build())
                .build();
    }
}
