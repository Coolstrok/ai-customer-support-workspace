package com.aisupport.workspace.knowledge;

import java.util.List;

import com.aisupport.workspace.ai.EmbeddingService;
import com.aisupport.workspace.config.RagProperties;
import org.springframework.stereotype.Service;

/**
 * Semantic search over the knowledge base (task 6.5, FR-RAG-1): embed the query, take the top-k nearest chunks
 * of READY documents, and mark those at or above {@code RAG_MIN_SIMILARITY} as relevant. Only relevant chunks
 * may be given to the model as context (the retrieval gate, FR-RAG-2).
 */
@Service
public class RetrievalService {

    /** Kept well below the embedding model's input limit (2,048 tokens for gemini-embedding-001). */
    public static final int MAX_QUERY_CHARS = 4000;

    private final EmbeddingService embeddings;
    private final ChunkStore chunks;
    private final RagProperties properties;

    public RetrievalService(EmbeddingService embeddings, ChunkStore chunks, RagProperties properties) {
        this.embeddings = embeddings;
        this.chunks = chunks;
        this.properties = properties;
    }

    /** Uses {@code RAG_TOP_K}. */
    public Retrieval retrieve(String query) {
        return retrieve(query, properties.topK());
    }

    /**
     * @throws com.aisupport.workspace.ai.EmbeddingFailedException if the query cannot be embedded
     */
    public Retrieval retrieve(String query, int k) {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("query must not be blank");
        }
        if (k < 1 || k > RagProperties.MAX_K) {
            throw new IllegalArgumentException("k must be 1 to " + RagProperties.MAX_K);
        }
        String text = query.strip();
        if (text.length() > MAX_QUERY_CHARS) {
            text = text.substring(0, MAX_QUERY_CHARS);
        }
        List<ChunkMatch> nearest = chunks.findNearest(embeddings.embedQuery(text), k);
        return new Retrieval(nearest, properties.minSimilarity());
    }

    /**
     * The query for a ticket: its subject plus the latest customer message, the text most likely to name the
     * customer's current problem (FR-RAG-1).
     */
    public static String ticketQuery(String subject, String latestCustomerMessage) {
        String message = latestCustomerMessage == null ? "" : latestCustomerMessage.strip();
        return message.isEmpty() ? subject.strip() : subject.strip() + "\n\n" + message;
    }

    /**
     * @param matches   the nearest chunks, most similar first, relevant or not
     * @param threshold the similarity a match needed
     */
    public record Retrieval(List<ChunkMatch> matches, double threshold) {

        public Retrieval {
            matches = List.copyOf(matches);
        }

        public boolean isRelevant(ChunkMatch match) {
            return match.similarity() >= threshold;
        }

        /** The context the model may use; empty means "insufficient context" without asking the model. */
        public List<ChunkMatch> relevant() {
            return matches.stream().filter(this::isRelevant).toList();
        }

        /** The best similarity found, or {@code null} if the knowledge base has nothing READY. */
        public Double topSimilarity() {
            return matches.isEmpty() ? null : matches.getFirst().similarity();
        }
    }
}
