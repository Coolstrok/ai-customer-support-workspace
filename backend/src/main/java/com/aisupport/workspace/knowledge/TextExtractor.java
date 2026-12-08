package com.aisupport.workspace.knowledge;

import java.nio.charset.StandardCharsets;
import java.util.List;

import com.aisupport.workspace.common.error.UnprocessableContentException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.reader.pdf.config.PdfDocumentReaderConfig;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Component;

/**
 * Turns a validated upload into normalized text (FR-KB-2): one {@link ExtractedPage} per PDF page (Spring AI's
 * PDFBox reader), or one for a whole TXT/MD file. Pages with no text are skipped.
 */
@Component
public class TextExtractor {

    private static final Logger log = LoggerFactory.getLogger(TextExtractor.class);

    public List<ExtractedPage> extract(ValidatedUpload upload) {
        List<ExtractedPage> pages = upload.type() == DocumentType.PDF ? pdfPages(upload) : List.of(
                new ExtractedPage(null, TextNormalizer.normalize(new String(upload.content(), StandardCharsets.UTF_8))));
        List<ExtractedPage> withText = pages.stream().filter(page -> !page.text().isEmpty()).toList();
        if (withText.isEmpty()) {
            throw new UnprocessableContentException(upload.type() == DocumentType.PDF
                    ? "The PDF contains no extractable text. Scanned PDFs (images of text) are not supported"
                    : "The file contains no text");
        }
        return withText;
    }

    private static List<ExtractedPage> pdfPages(ValidatedUpload upload) {
        List<Document> documents;
        try {
            documents = new PagePdfDocumentReader(new NamedResource(upload.content(), upload.filename()),
                    PdfDocumentReaderConfig.builder().withPagesPerDocument(1).build()).get();
        } catch (RuntimeException e) {
            // Corrupt, truncated or password-protected. PDFBox's message is logged, not shown.
            log.info("Could not read PDF '{}': {}", upload.filename(), e.toString());
            throw new UnprocessableContentException("The PDF could not be read. It may be damaged or "
                    + "password-protected");
        }
        return documents.stream()
                .map(document -> new ExtractedPage(pageNumber(document), TextNormalizer.normalize(
                        document.getText() == null ? "" : document.getText())))
                .toList();
    }

    private static Integer pageNumber(Document document) {
        return document.getMetadata().get(PagePdfDocumentReader.METADATA_START_PAGE_NUMBER) instanceof Number number
                ? number.intValue()
                : null;
    }

    /** The PDF reader puts the resource's filename into metadata, and a plain byte resource has none. */
    private static final class NamedResource extends ByteArrayResource {

        private final String filename;

        NamedResource(byte[] content, String filename) {
            super(content);
            this.filename = filename;
        }

        @Override
        public String getFilename() {
            return filename;
        }
    }
}
