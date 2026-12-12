package com.aisupport.workspace.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import com.aisupport.workspace.config.AiProperties;
import com.aisupport.workspace.support.FakeEmbeddingModel;
import com.google.genai.errors.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingOptions;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.web.client.ResourceAccessException;

/** Task 5.6: retry with backoff on transient errors only, and the vector checks. */
class EmbeddingServiceTests {

    private static final AiProperties PROPERTIES = new AiProperties("key", new AiProperties.Embedding(
            "gemini-embedding-001", 768, 4, Duration.ofSeconds(2), Duration.ofSeconds(10)),
            new AiProperties.Chat("model", Duration.ofSeconds(30), 0.2),
            new AiProperties.Classification(true, 0.5, Duration.ofSeconds(20)));
    private static final EmbeddingOptions DOCUMENTS = EmbeddingOptions.builder().model("docs").build();
    private static final EmbeddingOptions QUERY = EmbeddingOptions.builder().model("query").build();

    private final List<Duration> sleeps = new ArrayList<>();
    private final FakeEmbeddingModel fake = new FakeEmbeddingModel();

    private EmbeddingService service(EmbeddingModel model) {
        return new EmbeddingService(model, PROPERTIES, new EmbeddingRequestOptions() {
            @Override
            public EmbeddingOptions forDocuments() {
                return DOCUMENTS;
            }

            @Override
            public EmbeddingOptions forQuery() {
                return QUERY;
            }
        }, sleeps::add);
    }

    /** A model whose response is computed from the request. */
    private static EmbeddingModel model(Function<EmbeddingRequest, EmbeddingResponse> handler) {
        return new EmbeddingModel() {
            @Override
            public EmbeddingResponse call(EmbeddingRequest request) {
                return handler.apply(request);
            }

            @Override
            public float[] embed(Document document) {
                throw new UnsupportedOperationException();
            }
        };
    }

    private static EmbeddingResponse vectors(int count, int dimensions) {
        List<Embedding> results = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            results.add(new Embedding(new float[dimensions], i));
        }
        return new EmbeddingResponse(results);
    }

    @Test
    void returnsOneVectorPerTextInOrder() {
        List<float[]> vectors = service(fake).embedDocuments(List.of("refund", "shipping"));

        assertThat(vectors).hasSize(2);
        assertThat(vectors.get(0)).isEqualTo(FakeEmbeddingModel.vectorOf("refund"));
        assertThat(vectors.get(1)).isEqualTo(FakeEmbeddingModel.vectorOf("shipping"));
        assertThat(service(fake).embedDocuments(List.of())).isEmpty();
    }

    @Test
    void documentsAndQueriesUseTheirOwnOptions() {
        List<String> models = new ArrayList<>();
        EmbeddingService service = service(model(request -> {
            models.add(request.getOptions().getModel());
            return vectors(request.getInstructions().size(), 768);
        }));

        service.embedDocuments(List.of("a"));
        service.embedQuery("b");

        assertThat(models).containsExactly("docs", "query");
    }

    @Test
    void rateLimitIsRetriedWithGrowingBackoffThenSucceeds() {
        fake.failNext(2, () -> new ApiException(429, "RESOURCE_EXHAUSTED", "quota"));

        assertThat(service(fake).embedDocuments(List.of("refund"))).hasSize(1);
        assertThat(fake.calls()).isEqualTo(3);
        assertThat(sleeps).containsExactly(Duration.ofSeconds(2), Duration.ofSeconds(6));
    }

    @Test
    void serverAndNetworkErrorsAreRetriedAndBackoffIsCapped() {
        fake.failNext(1, () -> new ApiException(503, "UNAVAILABLE", "busy"));
        fake.failNext(1, () -> new ResourceAccessException("timeout"));
        fake.failNext(1, () -> new ApiException(500, "INTERNAL", "oops"));

        service(fake).embedDocuments(List.of("refund"));

        assertThat(sleeps).containsExactly(Duration.ofSeconds(2), Duration.ofSeconds(6), Duration.ofSeconds(10));
    }

    @Test
    void givesUpAfterMaxAttemptsWithASafeMessage() {
        fake.failNext(10, () -> new ApiException(429, "RESOURCE_EXHAUSTED", "secret request details"));

        assertThatThrownBy(() -> service(fake).embedDocuments(List.of("refund")))
                .isInstanceOf(EmbeddingFailedException.class)
                .hasMessage("The embedding provider rate limit or daily quota was exceeded (HTTP 429) after 4 attempts")
                .message().doesNotContain("secret");
        assertThat(fake.calls()).isEqualTo(4);
    }

    @Test
    void permanentErrorsFailAtOnce() {
        fake.failNext(1, () -> new ApiException(403, "PERMISSION_DENIED", "API key not valid"));

        assertThatThrownBy(() -> service(fake).embedDocuments(List.of("refund")))
                .isInstanceOf(EmbeddingFailedException.class)
                .hasMessage("The embedding provider rejected the API key (HTTP 403)");
        assertThat(fake.calls()).isEqualTo(1);
        assertThat(sleeps).isEmpty();
    }

    @Test
    void wrongDimensionIsAnErrorAndNotRetried() {
        int[] calls = {0};
        EmbeddingService service = service(model(request -> {
            calls[0]++;
            return vectors(1, 3072);
        }));

        assertThatThrownBy(() -> service.embedDocuments(List.of("refund")))
                .isInstanceOf(EmbeddingFailedException.class)
                .hasMessage("The embedding model returned 3072 dimensions, expected 768. Check AI_EMBEDDING_MODEL");
        assertThat(calls[0]).isEqualTo(1);
    }

    @Test
    void missingVectorsOrInvalidNumbersAreErrors() {
        assertThatThrownBy(() -> service(model(request -> vectors(1, 768))).embedDocuments(List.of("a", "b")))
                .isInstanceOf(EmbeddingFailedException.class)
                .hasMessage("The embedding provider returned 1 vectors for 2 texts");

        float[] nan = new float[768];
        nan[5] = Float.NaN;
        assertThatThrownBy(() -> service(model(request -> new EmbeddingResponse(List.of(new Embedding(nan, 0)))))
                .embedQuery("a"))
                .isInstanceOf(EmbeddingFailedException.class)
                .hasMessage("The embedding model returned a vector with invalid numbers");
    }
}
