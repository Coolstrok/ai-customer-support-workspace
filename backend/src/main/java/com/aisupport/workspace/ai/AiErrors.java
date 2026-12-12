package com.aisupport.workspace.ai;

import java.io.IOException;
import java.util.OptionalInt;

import com.google.genai.errors.ApiException;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.web.client.ResourceAccessException;

/**
 * Sorts provider failures into "worth retrying" and "not". Spring AI's retry only knows its own exception types,
 * and the Gemini SDK throws {@link ApiException} with an HTTP code, so a 429 would otherwise not be retried.
 * This is the one place outside configuration that knows the Gemini SDK.
 */
final class AiErrors {

    private AiErrors() {
    }

    /** Rate limits (429), server errors (5xx) and network failures. */
    static boolean isTransient(Throwable error) {
        for (Throwable e = error; e != null; e = e.getCause()) {
            if (e instanceof NonTransientAiException) {
                return false;
            }
            if (e instanceof TransientAiException || e instanceof ResourceAccessException || e instanceof IOException) {
                return true;
            }
            if (e instanceof ApiException api) {
                return api.code() == 429 || api.code() >= 500;
            }
        }
        return false;
    }

    static OptionalInt httpStatus(Throwable error) {
        for (Throwable e = error; e != null; e = e.getCause()) {
            if (e instanceof ApiException api) {
                return OptionalInt.of(api.code());
            }
        }
        return OptionalInt.empty();
    }

    /**
     * A message safe to store and show: the status code and our wording, never the provider's text.
     *
     * @param provider e.g. "embedding provider" or "AI provider"
     */
    static String describe(Throwable error, String provider) {
        OptionalInt status = httpStatus(error);
        if (status.isPresent()) {
            int code = status.getAsInt();
            String reason = switch (code) {
                case 400 -> "rejected the request";
                case 401, 403 -> "rejected the API key";
                case 404 -> "does not know the configured model";
                case 429 -> "rate limit or daily quota was exceeded";
                default -> code >= 500 ? "had a server error" : "returned an error";
            };
            return "The " + provider + " " + reason + " (HTTP " + code + ")";
        }
        return isTransient(error)
                ? "The " + provider + " could not be reached"
                : "The call to the " + provider + " failed (" + error.getClass().getSimpleName() + ")";
    }
}
