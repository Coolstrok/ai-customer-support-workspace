package com.aisupport.workspace.common.error;

/**
 * The caller is authenticated and may see the resource, but may not perform this action on it,
 * for example an agent assigning a ticket to someone else. Mapped to 403.
 *
 * <p>Do not use this for tickets the caller cannot see: those must look missing
 * ({@link ResourceNotFoundException}).
 */
public class ForbiddenException extends RuntimeException {

    public ForbiddenException(String message) {
        super(message);
    }
}
