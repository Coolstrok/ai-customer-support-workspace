package com.aisupport.workspace.knowledge;

import java.util.Objects;

import com.aisupport.workspace.common.UpdatableEntity;
import com.aisupport.workspace.common.error.InvalidStateTransitionException;
import com.aisupport.workspace.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A knowledge-base document (FR-KB-1..4). Only metadata lives here; the text lives in {@code document_chunks}
 * (see {@link ChunkStore}). Status changes go through the methods below, so an illegal change cannot happen.
 */
@Entity
@Table(name = "knowledge_documents")
public class KnowledgeDocument extends UpdatableEntity {

    static final int MAX_ERROR_LENGTH = 1000;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(name = "original_filename", nullable = false, length = 255)
    private String originalFilename;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @JdbcTypeCode(SqlTypes.CHAR)  // a fixed-length CHAR(64) column; Hibernate maps a String to VARCHAR by default
    @Column(name = "checksum_sha256", nullable = false, length = 64)
    private String checksumSha256;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DocumentStatus status = DocumentStatus.UPLOADED;

    @Column(name = "error_message", length = MAX_ERROR_LENGTH)
    private String errorMessage;

    @Column(name = "chunk_count", nullable = false)
    private int chunkCount;

    @Column(name = "embedding_model", length = 100)
    private String embeddingModel;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "uploaded_by_id", nullable = false)
    private User uploadedBy;

    protected KnowledgeDocument() {
        // for JPA
    }

    public KnowledgeDocument(String title, String originalFilename, DocumentType type, long sizeBytes,
                             String checksumSha256, int chunkCount, User uploadedBy) {
        this.title = Objects.requireNonNull(title, "title");
        this.originalFilename = Objects.requireNonNull(originalFilename, "originalFilename");
        this.contentType = type.contentType();
        this.sizeBytes = sizeBytes;
        this.checksumSha256 = Objects.requireNonNull(checksumSha256, "checksumSha256");
        this.chunkCount = chunkCount;
        this.uploadedBy = Objects.requireNonNull(uploadedBy, "uploadedBy");
    }

    /** The ingestion worker takes the document. */
    public void startProcessing() {
        require(DocumentStatus.UPLOADED, DocumentStatus.PROCESSING);
        status = DocumentStatus.PROCESSING;
        errorMessage = null;
    }

    public void markReady(String embeddingModel) {
        require(DocumentStatus.PROCESSING, DocumentStatus.READY);
        status = DocumentStatus.READY;
        this.embeddingModel = embeddingModel;
    }

    public void markFailed(String message) {
        require(DocumentStatus.PROCESSING, DocumentStatus.FAILED);
        status = DocumentStatus.FAILED;
        errorMessage = message.length() > MAX_ERROR_LENGTH ? message.substring(0, MAX_ERROR_LENGTH) : message;
    }

    /** Queue the document again: an admin's reprocess of a FAILED one, or startup recovery of an interrupted one. */
    public void requeue() {
        if (status != DocumentStatus.FAILED && status != DocumentStatus.PROCESSING) {
            throw InvalidStateTransitionException.between(status, DocumentStatus.UPLOADED);
        }
        status = DocumentStatus.UPLOADED;
    }

    private void require(DocumentStatus expected, DocumentStatus target) {
        if (status != expected) {
            throw InvalidStateTransitionException.between(status, target);
        }
    }

    public String getTitle() {
        return title;
    }

    public String getOriginalFilename() {
        return originalFilename;
    }

    public String getContentType() {
        return contentType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public String getChecksumSha256() {
        return checksumSha256;
    }

    public DocumentStatus getStatus() {
        return status;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public int getChunkCount() {
        return chunkCount;
    }

    public String getEmbeddingModel() {
        return embeddingModel;
    }

    public User getUploadedBy() {
        return uploadedBy;
    }
}
