package com.aisupport.workspace.ai;

import java.time.Duration;
import java.util.List;

import com.aisupport.workspace.config.AiProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingOptions;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * The only way the app creates embeddings (task 5.6). It wraps Spring AI's {@link EmbeddingModel}, so the
 * provider is a configuration choice, and adds what the free tier needs:
 * <ul>
 *   <li>retry with exponential backoff on rate limits (429), server errors and network failures; other errors
 *       (bad key, unknown model) fail at once;</li>
 *   <li>a check that every vector has the configured size and only finite numbers, so a misconfigured model
 *       can never write unusable vectors;</li>
 *   <li>separate options for stored passages and for queries ({@link EmbeddingRequestOptions}).</li>
 * </ul>
 * Callers batch: one call here is one provider request.
 */
@Service
public class EmbeddingService {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingService.class);
    private static final String PROVIDER = "embedding provider";

    /** Lets tests skip the real waits. */
    @FunctionalInterface
    interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;
    }

    private final EmbeddingModel model;
    private final AiProperties.Embedding settings;
    private final EmbeddingRequestOptions options;
    private final Sleeper sleeper;

    @Autowired
    public EmbeddingService(EmbeddingModel model, AiProperties properties,
                            ObjectProvider<EmbeddingRequestOptions> options) {
        this(model, properties, options.getIfAvailable(() -> defaultOptions(properties.embedding())),
                duration -> Thread.sleep(duration));
    }

    EmbeddingService(EmbeddingModel model, AiProperties properties, EmbeddingRequestOptions options, Sleeper sleeper) {
        this.model = model;
        this.settings = properties.embedding();
        this.options = options;
        this.sleeper = sleeper;
    }

    /** Vectors for passages to store, in input order. */
    public List<float[]> embedDocuments(List<String> texts) {
        if (texts.isEmpty()) {
            return List.of();
        }
        return call(texts, options.forDocuments());
    }

    /** The vector for a search query. */
    public float[] embedQuery(String text) {
        return call(List.of(text), options.forQuery()).getFirst();
    }

    /** Stored with each document, so it is known which model produced its vectors. */
    public String modelName() {
        return settings.model();
    }

    private List<float[]> call(List<String> texts, EmbeddingOptions requestOptions) {
        Duration backoff = settings.initialBackoff();
        for (int attempt = 1; ; attempt++) {
            try {
                return checked(model.call(new EmbeddingRequest(texts, requestOptions)), texts.size());
            } catch (EmbeddingFailedException e) {
                throw e;
            } catch (RuntimeException e) {
                if (!AiErrors.isTransient(e) || attempt >= settings.maxAttempts()) {
                    log.warn("Embedding failed after {} attempt(s): {}", attempt, e.toString());
                    throw new EmbeddingFailedException(AiErrors.describe(e, PROVIDER)
                            + (attempt > 1 ? " after " + attempt + " attempts" : ""), e);
                }
                log.info("Embedding attempt {} failed ({}); retrying in {}", attempt, AiErrors.describe(e, PROVIDER), backoff);
                pause(backoff);
                backoff = min(backoff.multipliedBy(3), settings.maxBackoff());
            }
        }
    }

    private List<float[]> checked(EmbeddingResponse response, int expected) {
        List<Embedding> results = response == null ? List.of() : response.getResults();
        if (results.size() != expected) {
            throw new EmbeddingFailedException("The embedding provider returned " + results.size()
                    + " vectors for " + expected + " texts");
        }
        List<float[]> vectors = results.stream().map(Embedding::getOutput).toList();
        for (float[] vector : vectors) {
            if (vector == null || vector.length != settings.dimensions()) {
                throw new EmbeddingFailedException("The embedding model returned " + (vector == null ? 0 : vector.length)
                        + " dimensions, expected " + settings.dimensions() + ". Check AI_EMBEDDING_MODEL");
            }
            for (float value : vector) {
                if (!Float.isFinite(value)) {
                    throw new EmbeddingFailedException("The embedding model returned a vector with invalid numbers");
                }
            }
        }
        return vectors;
    }

    private void pause(Duration duration) {
        try {
            sleeper.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EmbeddingFailedException("Embedding was interrupted", e);
        }
    }

    private static Duration min(Duration a, Duration b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    private static EmbeddingRequestOptions defaultOptions(AiProperties.Embedding settings) {
        EmbeddingOptions plain = EmbeddingOptions.builder().model(settings.model()).dimensions(settings.dimensions())
                .build();
        return new EmbeddingRequestOptions() {
            @Override
            public EmbeddingOptions forDocuments() {
                return plain;
            }

            @Override
            public EmbeddingOptions forQuery() {
                return plain;
            }
        };
    }
}
