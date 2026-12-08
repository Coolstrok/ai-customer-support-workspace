package com.aisupport.workspace.common.error;

/** The request is well-formed but its content cannot be used, e.g. a PDF with no extractable text. Mapped to 422. The message is shown to the client, so it must not contain internal details. */
public class UnprocessableContentException extends RuntimeException {

    public UnprocessableContentException(String message) {
        super(message);
    }
}
