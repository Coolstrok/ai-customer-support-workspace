package com.aisupport.workspace.common.error;

/**
 * The request conflicts with existing data, for example a duplicate email or document checksum. Mapped to 409.
 * The message is shown to the client, so it must not contain internal details.
 */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
