package com.aisupport.workspace.common;

import java.util.Locale;
import java.util.Objects;

/** Emails are stored trimmed and lower-case; the database enforces lower case with a CHECK constraint. */
public final class EmailAddresses {

    private EmailAddresses() {
    }

    public static String normalize(String email) {
        return Objects.requireNonNull(email, "email").trim().toLowerCase(Locale.ROOT);
    }
}
