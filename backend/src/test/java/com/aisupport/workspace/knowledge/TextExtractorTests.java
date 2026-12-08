package com.aisupport.workspace.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import com.aisupport.workspace.common.error.UnprocessableContentException;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/** Task 5.4: page-aware PDF extraction, UTF-8 text, normalization, and unusable files. */
class TextExtractorTests {

    private final TextExtractor extractor = new TextExtractor();

    private static ValidatedUpload upload(DocumentType type, byte[] content) {
        return new ValidatedUpload("file." + type.extension(), type, content, UploadValidator.sha256(content));
    }

    @Test
    void pdfGivesOnePagePerPageWithPageNumbersAndSkipsEmptyPages() {
        byte[] pdf = PdfFixtures.pdf("Refunds take five business days.", null, "Shipping is free over 50 euros.");

        assertThat(extractor.extract(upload(DocumentType.PDF, pdf)))
                .extracting(ExtractedPage::pageNumber, ExtractedPage::text)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(1, "Refunds take five business days."),
                        org.assertj.core.groups.Tuple.tuple(3, "Shipping is free over 50 euros."));
    }

    @Test
    void textFileIsOneNormalizedPageWithoutPageNumber() throws IOException {
        byte[] faq = new ClassPathResource("fixtures/faq.txt").getContentAsByteArray();

        assertThat(extractor.extract(upload(DocumentType.TEXT, faq))).singleElement().satisfies(page -> {
            assertThat(page.pageNumber()).isNull();
            assertThat(page.text()).isEqualTo("Frequently asked questions\n\n"
                    + "Q: How do I reset my password?\nA: Use the \"Forgot password\" link on the sign-in page.");
        });
    }

    @Test
    void markdownKeepsItsStructure() throws IOException {
        byte[] md = new ClassPathResource("fixtures/refund-policy.md").getContentAsByteArray();

        assertThat(extractor.extract(upload(DocumentType.MARKDOWN, md)).getFirst().text())
                .startsWith("# Refund policy\n\nCustomers can request")
                .contains("\n\n## Duplicate charges\n\n");
    }

    @Test
    void pdfWithoutTextIsRefusedClearly() {
        assertThatThrownBy(() -> extractor.extract(upload(DocumentType.PDF, PdfFixtures.pdf(null, null))))
                .isInstanceOf(UnprocessableContentException.class)
                .hasMessageContaining("no extractable text");
    }

    @Test
    void damagedPdfIsRefusedWithoutInternalDetails() {
        byte[] broken = "%PDF-1.7\nthis is not really a pdf".getBytes(StandardCharsets.US_ASCII);

        assertThatThrownBy(() -> extractor.extract(upload(DocumentType.PDF, broken)))
                .isInstanceOf(UnprocessableContentException.class)
                .hasMessage("The PDF could not be read. It may be damaged or password-protected");
    }

    @Test
    void whitespaceOnlyTextIsRefused() {
        assertThatThrownBy(() -> extractor.extract(upload(DocumentType.TEXT, " \n\t\u200B\n".getBytes(StandardCharsets.UTF_8))))
                .isInstanceOf(UnprocessableContentException.class)
                .hasMessage("The file contains no text");
    }

    @Test
    void normalizerCleansControlCharactersAndSpacing() {
        assertThat(TextNormalizer.normalize("\uFEFFa\u0000b\u200Bc \t d  \r\n\r\n\r\n\n  e\u00A0f  \n"))
                .isEqualTo("abc d\n\ne f");
        assertThat(TextNormalizer.normalize("Cafe\u0301")).isEqualTo("Caf\u00E9");
    }
}
