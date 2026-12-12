package com.aisupport.workspace.common.error;

import java.util.Map;

import org.springframework.http.HttpStatus;

/**
 * An external dependency (the AI provider) failed the request: 503 when trying again later may work, 502 when the
 * provider answered with something unusable. {@code properties} are added to the ProblemDetail, e.g. the id of the
 * FAILED draft that records the attempt.
 */
public class UpstreamFailureException extends RuntimeException {

    private final boolean temporary;
    private final Map<String, Object> properties;

    public UpstreamFailureException(boolean temporary, String message, Map<String, Object> properties) {
        super(message);
        this.temporary = temporary;
        this.properties = Map.copyOf(properties);
    }

    public HttpStatus status() {
        return temporary ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.BAD_GATEWAY;
    }

    public Map<String, Object> properties() {
        return properties;
    }
}
