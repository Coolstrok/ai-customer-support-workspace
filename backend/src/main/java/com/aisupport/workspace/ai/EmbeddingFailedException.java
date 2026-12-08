package com.aisupport.workspace.ai;

/**
 * Embedding did not succeed. The message is written by our code (never the provider's raw text, which could
 * echo request details), so it can be stored as a document's {@code error_message} and shown to admins.
 */
public class EmbeddingFailedException extends RuntimeException {

    public EmbeddingFailedException(String message) {
        super(message);
    }

    public EmbeddingFailedException(String message, Throwable cause) {
        super(message, cause);
    }
}
