package com.aisupport.workspace.knowledge;

/**
 * Normalized text of one PDF page, or of a whole TXT/MD file.
 *
 * @param pageNumber 1-based for PDFs; {@code null} for text files, which have no pages
 */
public record ExtractedPage(Integer pageNumber, String text) {
}
