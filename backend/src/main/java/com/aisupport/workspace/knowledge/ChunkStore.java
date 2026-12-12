package com.aisupport.workspace.knowledge;

import java.sql.PreparedStatement;
import java.sql.Types;
import java.util.List;
import java.util.Optional;
import java.util.StringJoiner;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/**
 * {@code document_chunks} through plain SQL (task 5.7, decision D-6): JPA has no built-in pgvector type, and
 * explicit SQL keeps the vector operations visible and testable. Vectors are sent as pgvector's text form
 * ({@code [0.1,0.2,…]}) with a {@code ::vector} cast. Deleting a document removes its chunks through
 * {@code ON DELETE CASCADE}, so there is no delete method here.
 */
@Repository
public class ChunkStore {

    private static final RowMapper<StoredChunk> CHUNK = (rs, i) -> new StoredChunk(rs.getLong("id"),
            rs.getInt("chunk_index"), (Integer) rs.getObject("page_number"), rs.getString("content"),
            rs.getInt("token_count"));

    private final JdbcTemplate jdbc;

    public ChunkStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Stores chunks without vectors; the worker adds them. */
    public void insert(long documentId, List<ChunkDraft> chunks) {
        jdbc.batchUpdate("""
                INSERT INTO document_chunks (document_id, chunk_index, page_number, content, token_count)
                VALUES (?, ?, ?, ?, ?)""", chunks, 500, (PreparedStatement ps, ChunkDraft chunk) -> {
            ps.setLong(1, documentId);
            ps.setInt(2, chunk.index());
            if (chunk.pageNumber() == null) {
                ps.setNull(3, Types.INTEGER);
            } else {
                ps.setInt(3, chunk.pageNumber());
            }
            ps.setString(4, chunk.content());
            ps.setInt(5, chunk.tokenCount());
        });
    }

    /** The next chunks still waiting for a vector, in document order. */
    public List<StoredChunk> findUnembedded(long documentId, int limit) {
        return jdbc.query("""
                SELECT id, chunk_index, page_number, content, token_count FROM document_chunks
                WHERE document_id = ? AND embedding IS NULL ORDER BY chunk_index LIMIT ?""",
                CHUNK, documentId, limit);
    }

    /** {@code vectors.get(i)} belongs to {@code chunks.get(i)}. */
    public void saveEmbeddings(List<StoredChunk> chunks, List<float[]> vectors) {
        if (chunks.size() != vectors.size()) {
            throw new IllegalArgumentException(chunks.size() + " chunks but " + vectors.size() + " vectors");
        }
        jdbc.batchUpdate("UPDATE document_chunks SET embedding = ?::vector WHERE id = ?", new IndexedSetter(
                chunks.size(), (ps, i) -> {
                    ps.setString(1, toVectorLiteral(vectors.get(i)));
                    ps.setLong(2, chunks.get(i).id());
                }));
    }

    public int countEmbedded(long documentId) {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM document_chunks WHERE document_id = ? AND embedding IS NOT NULL",
                Integer.class, documentId);
        return count == null ? 0 : count;
    }

    /** For the chunk-inspection endpoint: text only, never vectors. Always in document order. */
    public Page<StoredChunk> findByDocument(long documentId, Pageable pageable) {
        List<StoredChunk> content = jdbc.query("""
                SELECT id, chunk_index, page_number, content, token_count FROM document_chunks
                WHERE document_id = ? ORDER BY chunk_index LIMIT ? OFFSET ?""",
                CHUNK, documentId, pageable.getPageSize(), pageable.getOffset());
        Integer total = jdbc.queryForObject("SELECT count(*) FROM document_chunks WHERE document_id = ?",
                Integer.class, documentId);
        return new PageImpl<>(content, pageable, total == null ? 0 : total);
    }

    public Optional<float[]> findEmbedding(long chunkId) {
        return jdbc.query("SELECT embedding::text FROM document_chunks WHERE id = ?",
                        (rs, i) -> rs.getString(1), chunkId).stream()
                .findFirst()
                .map(text -> text == null ? null : parseVector(text));
    }

    /**
     * The {@code k} chunks of READY documents nearest to {@code query} by cosine distance, nearest first
     * (DATABASE.md, retrieval query). Ordering by the distance operator lets PostgreSQL use the HNSW index; the
     * similarity threshold is applied by the caller for the same reason.
     */
    public List<ChunkMatch> findNearest(float[] query, int k) {
        String vector = toVectorLiteral(query);
        return jdbc.query("""
                SELECT c.id, c.document_id, d.title, c.chunk_index, c.page_number, c.content,
                       1 - (c.embedding <=> ?::vector) AS similarity
                FROM document_chunks c
                JOIN knowledge_documents d ON d.id = c.document_id AND d.status = 'READY'
                WHERE c.embedding IS NOT NULL
                ORDER BY c.embedding <=> ?::vector, c.id
                LIMIT ?""", (rs, i) -> new ChunkMatch(rs.getLong("id"), rs.getLong("document_id"),
                        rs.getString("title"), rs.getInt("chunk_index"), (Integer) rs.getObject("page_number"),
                        rs.getString("content"), rs.getDouble("similarity")),
                vector, vector, k);
    }

    static String toVectorLiteral(float[] vector) {
        StringJoiner joiner = new StringJoiner(",", "[", "]");
        for (float value : vector) {
            joiner.add(Float.toString(value));
        }
        return joiner.toString();
    }

    static float[] parseVector(String literal) {
        String body = literal.substring(1, literal.length() - 1);
        if (body.isBlank()) {
            return new float[0];
        }
        String[] parts = body.split(",");
        float[] vector = new float[parts.length];
        for (int i = 0; i < parts.length; i++) {
            vector[i] = Float.parseFloat(parts[i]);
        }
        return vector;
    }

    private record IndexedSetter(int size, Setter setter)
            implements org.springframework.jdbc.core.BatchPreparedStatementSetter {

        interface Setter {
            void set(PreparedStatement ps, int i) throws java.sql.SQLException;
        }

        @Override
        public void setValues(PreparedStatement ps, int i) throws java.sql.SQLException {
            setter.set(ps, i);
        }

        @Override
        public int getBatchSize() {
            return size;
        }
    }
}
