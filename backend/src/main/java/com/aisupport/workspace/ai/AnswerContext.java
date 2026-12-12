package com.aisupport.workspace.ai;

/**
 * One knowledge-base chunk given to the model, labelled {@code C1}, {@code C2}, … in retrieval order.
 *
 * @param pageNumber PDF page, or {@code null}
 */
public record AnswerContext(String label, String documentTitle, Integer pageNumber, String content) {

    public static String label(int index) {
        return "C" + (index + 1);
    }
}
