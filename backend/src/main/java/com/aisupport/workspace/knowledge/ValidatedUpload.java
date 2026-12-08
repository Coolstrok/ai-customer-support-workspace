package com.aisupport.workspace.knowledge;

/**
 * A file that passed {@link UploadValidator}. Held in memory only for the upload request (decision D-2).
 *
 * @param filename      sanitized, safe to store and show
 * @param type          detected from the content and the extension, which agree
 * @param checksumSha256 lowercase hex, for duplicate detection (FR-KB-3)
 */
public record ValidatedUpload(String filename, DocumentType type, byte[] content, String checksumSha256) {

    public long size() {
        return content.length;
    }
}
