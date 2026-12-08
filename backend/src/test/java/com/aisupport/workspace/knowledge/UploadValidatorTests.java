package com.aisupport.workspace.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import com.aisupport.workspace.common.error.InvalidRequestParameterException;
import com.aisupport.workspace.common.error.PayloadTooLargeException;
import com.aisupport.workspace.common.error.UnsupportedFileTypeException;
import com.aisupport.workspace.config.KnowledgeProperties;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.util.unit.DataSize;

/** Task 5.2: size, extension allowlist, content sniffing, filename sanitizing and checksum. */
class UploadValidatorTests {

    private final UploadValidator validator =
            new UploadValidator(new KnowledgeProperties(DataSize.ofKilobytes(100), 500, 50, 2000, 50));

    private static MockMultipartFile file(String name, byte[] content) {
        // The client's content type is deliberately wrong everywhere: the validator must ignore it.
        return new MockMultipartFile("file", name, "application/octet-stream", content);
    }

    private static byte[] fixture(String name) throws IOException {
        return new ClassPathResource("fixtures/" + name).getContentAsByteArray();
    }

    @Test
    void acceptsPdfTxtAndMdAndDetectsTheirType() throws IOException {
        assertThat(validator.validate(file("guide.pdf", PdfFixtures.pdf("Hello"))).type()).isEqualTo(DocumentType.PDF);
        assertThat(validator.validate(file("faq.txt", fixture("faq.txt"))).type()).isEqualTo(DocumentType.TEXT);
        ValidatedUpload markdown = validator.validate(file("Refund Policy.MD", fixture("refund-policy.md")));
        assertThat(markdown.type()).isEqualTo(DocumentType.MARKDOWN);
        assertThat(markdown.filename()).isEqualTo("Refund Policy.MD");
    }

    @Test
    void oversizedFileIsRejected() {
        byte[] big = new byte[(int) DataSize.ofKilobytes(100).toBytes() + 1];
        java.util.Arrays.fill(big, (byte) 'a');

        assertThatThrownBy(() -> validator.validate(file("big.txt", big)))
                .isInstanceOf(PayloadTooLargeException.class)
                .hasMessageStartingWith("The file is larger than the");
    }

    @Test
    void renamedExecutableIsRejected() {
        byte[] exe = {'M', 'Z', (byte) 0x90, 0, 3, 0, 0, 0, 4, 0};

        assertThatThrownBy(() -> validator.validate(file("invoice.txt", exe)))
                .isInstanceOf(UnsupportedFileTypeException.class)
                .hasMessage("The file content does not match its .txt extension");
        assertThatThrownBy(() -> validator.validate(file("invoice.pdf", exe)))
                .isInstanceOf(UnsupportedFileTypeException.class)
                .hasMessage("The file content does not match its .pdf extension");
    }

    @Test
    void disallowedOrMissingExtensionIsRejected() {
        byte[] text = "hello".getBytes(StandardCharsets.UTF_8);
        for (String name : new String[] {"setup.exe", "notes.docx", "README", "archive.tar.gz", "script.md.sh"}) {
            assertThatThrownBy(() -> validator.validate(file(name, text)))
                    .as(name).isInstanceOf(UnsupportedFileTypeException.class)
                    .hasMessage("Only PDF, TXT and MD files are allowed");
        }
    }

    @Test
    void textThatIsNotUtf8IsRejected() throws IOException {
        assertThatThrownBy(() -> validator.validate(file("menu.txt", fixture("windows-1252.txt"))))
                .isInstanceOf(UnsupportedFileTypeException.class);
    }

    @Test
    void emptyFileIsRejected() {
        assertThatThrownBy(() -> validator.validate(file("empty.txt", new byte[0])))
                .isInstanceOf(InvalidRequestParameterException.class);
    }

    @Test
    void sameBytesGiveTheSameChecksumWhateverTheName() {
        byte[] content = "Refunds take 5 days".getBytes(StandardCharsets.UTF_8);

        String first = validator.validate(file("a.txt", content)).checksumSha256();

        assertThat(first).hasSize(64).matches("[0-9a-f]{64}")
                .isEqualTo(validator.validate(file("copy of a.md", content)).checksumSha256());
    }

    @Test
    void filenamesAreSanitized() {
        assertThat(FileNames.sanitize("../../etc/passwd.txt")).isEqualTo("passwd.txt");
        assertThat(FileNames.sanitize("C:\\Users\\dana\\Refunds.pdf")).isEqualTo("Refunds.pdf");
        assertThat(FileNames.sanitize("<b>\"quote\"|pipe.md")).isEqualTo("_b_quote_pipe.md");
        assertThat(FileNames.sanitize("<script>alert(1)</script>.md")).as("'/' is a path separator").isEqualTo("script_.md");
        assertThat(FileNames.sanitize("bad\u0000name\u202E.txt")).isEqualTo("bad_name_.txt");
        assertThat(FileNames.sanitize(".hidden.txt")).isEqualTo("hidden.txt");
        assertThat(FileNames.sanitize("  report .pdf")).isEqualTo("report .pdf");
        assertThat(FileNames.sanitize("   .pdf")).as("a dot-file: no name and no extension").isEqualTo("pdf");
        assertThat(FileNames.sanitize("_.pdf")).isEqualTo("_.pdf");
        assertThat(FileNames.sanitize("/.pdf.")).isEqualTo("pdf.");
        assertThat(FileNames.sanitize(null)).isEqualTo("document");
        assertThat(FileNames.sanitize("Café menu.md")).isEqualTo("Café menu.md");
        assertThat(FileNames.sanitize("x".repeat(400) + ".pdf")).hasSize(255).endsWith(".pdf");
    }
}
