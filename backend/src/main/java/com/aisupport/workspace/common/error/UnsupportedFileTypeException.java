package com.aisupport.workspace.common.error;

/** The uploaded file's type is not allowed, or its content does not match its extension. Mapped to 415. The message is shown to the client, so it must not contain internal details. */
public class UnsupportedFileTypeException extends RuntimeException {

    public UnsupportedFileTypeException(String message) {
        super(message);
    }
}
