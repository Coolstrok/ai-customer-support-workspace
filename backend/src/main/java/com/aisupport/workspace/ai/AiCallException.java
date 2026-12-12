package com.aisupport.workspace.ai;

/**
 * An AI call that produced no usable answer. The message is our own wording (never the provider's text), so it
 * can be stored on a draft or ticket and shown to users.
 */
public class AiCallException extends RuntimeException {

    public enum Kind {
        /** No answer within the configured time. */
        TIMEOUT,
        /** 429: rate limit or daily quota. */
        RATE_LIMITED,
        /** 5xx or network failure. */
        UNAVAILABLE,
        /** The reply was not the requested JSON, or failed validation. */
        INVALID_OUTPUT,
        /** Any other provider error, e.g. a bad key or an unknown model. */
        PROVIDER_ERROR;

        /** Worth trying again later: the provider was busy or slow, not wrong. */
        public boolean isTemporary() {
            return this == TIMEOUT || this == RATE_LIMITED || this == UNAVAILABLE;
        }
    }

    private final Kind kind;

    public AiCallException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public AiCallException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
