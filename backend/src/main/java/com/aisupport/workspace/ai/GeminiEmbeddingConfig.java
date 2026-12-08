package com.aisupport.workspace.ai;

import com.aisupport.workspace.config.AiProperties;
import org.springframework.ai.google.genai.embedding.GoogleGenAiEmbeddingConnectionDetails;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingModel;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingOptions;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingOptions.TaskType;
import org.springframework.ai.embedding.EmbeddingOptions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Gemini embeddings (decision D-1), active when the Gemini starter is on the classpath and
 * {@code spring.ai.model.embedding.text} is {@code google-genai} or unset. Spring AI's auto-configuration creates
 * the {@code EmbeddingModel}; this class gives it the connection, using the API-key mode with
 * {@code AI_PROVIDER_API_KEY}. Without our bean, a missing key would make Spring AI fall back to Vertex AI and
 * fail with a confusing "project-id must be set".
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(GoogleGenAiTextEmbeddingModel.class)
@ConditionalOnProperty(name = "spring.ai.model.embedding.text", havingValue = "google-genai", matchIfMissing = true)
class GeminiEmbeddingConfig {

    @Bean
    GoogleGenAiEmbeddingConnectionDetails geminiEmbeddingConnectionDetails(AiProperties properties) {
        if (!properties.hasApiKey()) {
            throw new IllegalStateException("AI_PROVIDER_API_KEY is not set. It is the Gemini API key "
                    + "(see DEPLOYMENT.md); the app needs it to embed knowledge-base documents");
        }
        return GoogleGenAiEmbeddingConnectionDetails.builder().apiKey(properties.apiKey()).build();
    }

    /** RETRIEVAL_DOCUMENT for stored chunks and RETRIEVAL_QUERY for searches: Gemini tunes each vector for its role. */
    @Bean
    EmbeddingRequestOptions geminiEmbeddingRequestOptions(AiProperties properties) {
        AiProperties.Embedding settings = properties.embedding();
        EmbeddingOptions documents = options(settings, TaskType.RETRIEVAL_DOCUMENT);
        EmbeddingOptions query = options(settings, TaskType.RETRIEVAL_QUERY);
        return new EmbeddingRequestOptions() {
            @Override
            public EmbeddingOptions forDocuments() {
                return documents;
            }

            @Override
            public EmbeddingOptions forQuery() {
                return query;
            }
        };
    }

    private static EmbeddingOptions options(AiProperties.Embedding settings, TaskType taskType) {
        return GoogleGenAiTextEmbeddingOptions.builder()
                .model(settings.model())
                .dimensions(settings.dimensions())
                .taskType(taskType)
                .build();
    }
}
