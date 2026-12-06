package com.aisupport.workspace.common.error;

/**
 * An action is not allowed in the resource's current state, for example reopening a closed ticket
 * or approving a draft on a resolved ticket. Mapped to 409.
 */
public class InvalidStateTransitionException extends RuntimeException {

    public InvalidStateTransitionException(String message) {
        super(message);
    }

    public static InvalidStateTransitionException between(Enum<?> from, Enum<?> to) {
        return new InvalidStateTransitionException("Cannot change status from " + from.name() + " to " + to.name());
    }
}
