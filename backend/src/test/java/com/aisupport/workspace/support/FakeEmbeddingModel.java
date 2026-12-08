package com.aisupport.workspace.support;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

/**
 * A deterministic stand-in for the provider: each word is hashed into one of 768 dimensions, so texts that
 * share words get similar vectors (useful for retrieval tests later) and no network is involved. Tests can
 * script the next calls with {@link #failNext} and {@link #succeedNext}; unscripted calls succeed.
 */
public class FakeEmbeddingModel implements EmbeddingModel {

    public static final int DIMENSIONS = 768;

    private final ConcurrentLinkedQueue<Optional<Supplier<RuntimeException>>> script = new ConcurrentLinkedQueue<>();
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicInteger texts = new AtomicInteger();

    /** The next {@code times} calls throw the given error. */
    public void failNext(int times, Supplier<RuntimeException> error) {
        for (int i = 0; i < times; i++) {
            script.add(Optional.of(error));
        }
    }

    /** The next {@code times} calls succeed; use before {@link #failNext} to fail a later call. */
    public void succeedNext(int times) {
        for (int i = 0; i < times; i++) {
            script.add(Optional.empty());
        }
    }

    public void reset() {
        script.clear();
        calls.set(0);
        texts.set(0);
    }

    public int calls() {
        return calls.get();
    }

    /** Texts embedded successfully. */
    public int textsEmbedded() {
        return texts.get();
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        calls.incrementAndGet();
        Optional<Supplier<RuntimeException>> step = script.poll();
        if (step != null && step.isPresent()) {
            throw step.get().get();
        }
        List<Embedding> results = new ArrayList<>();
        List<String> inputs = request.getInstructions();
        for (int i = 0; i < inputs.size(); i++) {
            results.add(new Embedding(vectorOf(inputs.get(i)), i));
        }
        texts.addAndGet(inputs.size());
        return new EmbeddingResponse(results);
    }

    @Override
    public float[] embed(Document document) {
        return vectorOf(document.getText());
    }

    @Override
    public int dimensions() {
        return DIMENSIONS;
    }

    public static float[] vectorOf(String text) {
        float[] vector = new float[DIMENSIONS];
        for (String word : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (!word.isEmpty()) {
                vector[Math.floorMod(word.hashCode(), DIMENSIONS)] += 1;
            }
        }
        double norm = 0;
        for (float value : vector) {
            norm += value * value;
        }
        if (norm == 0) {
            vector[0] = 1;  // pgvector's cosine distance is undefined for a zero vector
            return vector;
        }
        float scale = (float) (1 / Math.sqrt(norm));
        for (int i = 0; i < vector.length; i++) {
            vector[i] *= scale;
        }
        return vector;
    }
}
