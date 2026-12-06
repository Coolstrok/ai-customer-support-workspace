package com.aisupport.workspace.common.error;

/**
 * A request parameter has a value that Bean Validation cannot check, such as an unknown sort field.
 * Mapped to 400 with the same {@code errors} shape as other validation failures.
 */
public class InvalidRequestParameterException extends RuntimeException {

    private final String parameter;

    public InvalidRequestParameterException(String parameter, String message) {
        super(message);
        this.parameter = parameter;
    }

    public String getParameter() {
        return parameter;
    }
}
