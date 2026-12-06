package com.aisupport.workspace.common.error;

/**
 * A requested resource does not exist, or the caller may not know that it exists. Mapped to 404.
 *
 * <p>Ticket access checks also throw this exception, with the same message as a truly missing ticket,
 * so an agent cannot learn that another agent's ticket exists (FR-TKT-9).
 */
public class ResourceNotFoundException extends RuntimeException {

    public ResourceNotFoundException(String resource, Object id) {
        super(resource + " " + id + " not found");
    }
}
