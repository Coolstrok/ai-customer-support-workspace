package com.aisupport.workspace.common.error;

/** The upload is larger than allowed. Mapped to 413. The message is shown to the client, so it must not contain internal details. */
public class PayloadTooLargeException extends RuntimeException {

    public PayloadTooLargeException(String message) {
        super(message);
    }
}
