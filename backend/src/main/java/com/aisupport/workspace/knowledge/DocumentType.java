package com.aisupport.workspace.knowledge;

import java.util.Arrays;
import java.util.Optional;

/** The file types the knowledge base accepts (FR-KB-1), keyed by extension. */
public enum DocumentType {
    PDF("pdf", "application/pdf"),
    TEXT("txt", "text/plain"),
    MARKDOWN("md", "text/markdown");

    private final String extension;
    private final String contentType;

    DocumentType(String extension, String contentType) {
        this.extension = extension;
        this.contentType = contentType;
    }

    public String extension() {
        return extension;
    }

    public String contentType() {
        return contentType;
    }

    static Optional<DocumentType> forExtension(String extension) {
        return Arrays.stream(values()).filter(type -> type.extension.equalsIgnoreCase(extension)).findFirst();
    }
}
