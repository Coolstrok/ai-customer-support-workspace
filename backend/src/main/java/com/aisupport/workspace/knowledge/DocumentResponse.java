package com.aisupport.workspace.knowledge;

import java.time.Instant;

/** A knowledge document's metadata (API_DOCUMENTATION.md, "Knowledge base"). Never includes the text. */
public record DocumentResponse(Long id, String title, String originalFilename, String contentType, long sizeBytes,
                               DocumentStatus status, String errorMessage, int chunkCount, String embeddingModel,
                               Uploader uploadedBy, Instant createdAt, Instant updatedAt) {

    public record Uploader(Long id, String fullName) {
    }

    static DocumentResponse from(KnowledgeDocument document) {
        return new DocumentResponse(document.getId(), document.getTitle(), document.getOriginalFilename(),
                document.getContentType(), document.getSizeBytes(), document.getStatus(), document.getErrorMessage(),
                document.getChunkCount(), document.getEmbeddingModel(),
                new Uploader(document.getUploadedBy().getId(), document.getUploadedBy().getFullName()),
                document.getCreatedAt(), document.getUpdatedAt());
    }
}
