package com.aisupport.workspace.ai;

/**
 * A validated structured answer from the chat model.
 *
 * @param model     the model that answered, for traceability (FR-RAG-6)
 * @param latencyMs the whole call, retries included
 */
public record StructuredReply<T>(T value, String model, long latencyMs) {
}
