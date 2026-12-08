package com.aisupport.workspace.knowledge;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import com.aisupport.workspace.common.error.InvalidRequestParameterException;
import com.aisupport.workspace.common.error.PayloadTooLargeException;
import com.aisupport.workspace.common.error.UnsupportedFileTypeException;
import com.aisupport.workspace.config.KnowledgeProperties;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/**
 * Checks an upload before anything is stored (FR-KB-1, NFR-SEC): size, extension allowlist, and that the bytes
 * really are what the extension claims. The client's {@code Content-Type} is ignored, since anyone can set it.
 */
@Component
public class UploadValidator {

    private static final byte[] PDF_MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);

    private final KnowledgeProperties properties;

    public UploadValidator(KnowledgeProperties properties) {
        this.properties = properties;
    }

    public ValidatedUpload validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new InvalidRequestParameterException("file", "must not be empty");
        }
        if (file.getSize() > properties.maxFileSize().toBytes()) {
            throw tooLarge();
        }
        String filename = FileNames.sanitize(file.getOriginalFilename());
        DocumentType type = DocumentType.forExtension(FileNames.extension(filename))
                .orElseThrow(() -> new UnsupportedFileTypeException("Only PDF, TXT and MD files are allowed"));
        byte[] content = bytesOf(file);
        if (content.length == 0) {
            throw new InvalidRequestParameterException("file", "must not be empty");
        }
        if (content.length > properties.maxFileSize().toBytes()) {
            throw tooLarge();
        }
        if (!matches(type, content)) {
            throw new UnsupportedFileTypeException("The file content does not match its ." + type.extension()
                    + " extension");
        }
        return new ValidatedUpload(filename, type, content, sha256(content));
    }

    static boolean matches(DocumentType type, byte[] content) {
        return type == DocumentType.PDF ? startsWith(content, PDF_MAGIC) : isUtf8Text(content);
    }

    /** Strict UTF-8 with no NUL bytes: binaries (an {@code .exe} renamed to {@code .txt}) fail both checks. */
    static boolean isUtf8Text(byte[] content) {
        for (byte b : content) {
            if (b == 0) {
                return false;
            }
        }
        try {
            StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(content));
            return true;
        } catch (CharacterCodingException e) {
            return false;
        }
    }

    private static boolean startsWith(byte[] content, byte[] prefix) {
        if (content.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (content[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private PayloadTooLargeException tooLarge() {
        return new PayloadTooLargeException("The file is larger than the " + properties.maxFileSize().toMegabytes()
                + " MB limit");
    }

    private static byte[] bytesOf(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the uploaded file", e);
        }
    }

    static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}
