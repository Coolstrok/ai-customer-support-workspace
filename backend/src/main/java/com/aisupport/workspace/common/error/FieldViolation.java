package com.aisupport.workspace.common.error;

/** One entry of the {@code errors} array in a 400 validation problem. */
public record FieldViolation(String field, String message) {
}
