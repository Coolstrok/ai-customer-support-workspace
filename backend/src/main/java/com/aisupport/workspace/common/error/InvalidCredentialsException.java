package com.aisupport.workspace.common.error;

/**
 * A login attempt failed. Mapped to 401 with one generic message for every cause (unknown email, wrong password,
 * deactivated account), so the response never reveals whether an email is registered (FR-AUTH-7).
 */
public class InvalidCredentialsException extends RuntimeException {

    public static final String MESSAGE = "Invalid email or password";

    public InvalidCredentialsException() {
        super(MESSAGE);
    }
}
